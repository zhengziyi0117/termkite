import AlertCircle from 'lucide-react-native/icons/circle-alert';
import LockKeyhole from 'lucide-react-native/icons/lock-keyhole';
import LogIn from 'lucide-react-native/icons/log-in';
import LogOut from 'lucide-react-native/icons/log-out';
import Trash2 from 'lucide-react-native/icons/trash';
import { useContext, useEffect, useRef, useState } from 'react';
import { FlatList, PanResponder, Platform, View } from 'react-native';
import Animated, { cancelAnimation, useAnimatedStyle, useSharedValue, withSpring } from 'react-native-reanimated';
import { useTranslation } from 'react-i18next';
import type { TFunction } from 'i18next';
import { useSafeAreaInsets } from 'react-native-safe-area-context';

import { supportsBrowserControl } from '@/src/browser/native';
import { browserRegistry } from '@/src/browser/registry';
import { orderByConnectionAndAgentStatusPriority } from '@/src/herdQueue';
import { bottomNavigationInset } from '@/src/lib/floatingChrome';
import { hostDisplayName } from '@/src/lib/hostProfiles';
import type { HostRuntimeSummary } from '@/src/lib/hostRuntimeSummary';
import { DEFAULT_SPRING_CONFIG } from '@/src/lib/motion';
import {
  HOST_SWIPE_ACTION_WIDTH,
  hostSwipeOffset,
  shouldClaimHostSwipe,
  shouldOpenHostSwipe,
} from '@/src/lib/hostSwipeActions';
import type { CredentialRecoveryStatus } from '@/src/services/credentialVault';
import { reportBackgroundFailure } from '@/src/services/backgroundOperations';
import { remoteNotificationStates, subscribeRemoteNotifications } from '@/src/services/remoteNotifications';
import type { HostProfile } from '@/src/types';
import { hapticPress } from './app-ui';
import { GlassSurface } from './GlassSurface';
import { Button } from './ui/button';
import { Icon } from './ui/icon';
import { Text } from './ui/text';

import { HostCard, HostHeader, HostOverview } from './HostDashboard';
import { GlobalCallContext } from '../lib/globalCallContext';
import { useTheme } from '../theme';

interface Props {
  hosts: HostProfile[];
  connectingHostIds?: string[];
  error: string | null;
  activeHostId?: string | null;
  connectedHostIds?: string[];
  latencyMsByHostId?: Record<string, number | null | undefined>;
  runtimeByHostId?: Record<string, HostRuntimeSummary | undefined>;
  credentialRecovery: CredentialRecoveryStatus;
  credentialRecoveryBusy: boolean;
  onAdd: () => void;
  onResume: () => void;
  onManual: (host?: string) => void;
  wallpaper: boolean;
  onConnect: (host: HostProfile) => void;
  onDelete: (host: HostProfile) => void;
  onDisconnect: (host: HostProfile) => void;
  onEdit: (host: HostProfile) => void;
  onManageGlobalKeychain: () => void;
  onUnlockCredentials: () => Promise<boolean>;
}

export function HostsScreen({ hosts, connectingHostIds = [], error, activeHostId, connectedHostIds = [], latencyMsByHostId = {}, runtimeByHostId = {}, credentialRecovery, credentialRecoveryBusy, onAdd, onManual, onResume, wallpaper, onConnect, onDelete, onDisconnect, onEdit, onManageGlobalKeychain, onUnlockCredentials }: Props) {
  const { t } = useTranslation();
  const { colors, isDark } = useTheme();
  const canvasColor = colors.canvas ?? (isDark ? '#1A1B26' : '#FFFFFF');
  const secondaryTextColor = colors.textSecondary ?? (isDark ? '#A9B1D6' : '#57606A');
  const onCall = useContext(GlobalCallContext);
  const [query, setQuery] = useState<string | null>(null);
  const { bottom } = useSafeAreaInsets();
  const [pushEnabledHostIds, setPushEnabledHostIds] = useState<Set<string>>(() => new Set());
  useEffect(() => {
    let active = true;
    let request = 0;
    const refresh = () => {
      const currentRequest = ++request;
      reportBackgroundFailure(remoteNotificationStates().then(states => {
        if (active && currentRequest === request) {
          setPushEnabledHostIds(new Set(states.filter(state => state.enabled).map(state => state.hostId)));
        }
      }), 'hosts-push-state');
    };
    const unsubscribe = subscribeRemoteNotifications(refresh);
    refresh();
    return () => {
      active = false;
      unsubscribe();
    };
  }, []);
  const connectingHostIdSet = new Set(connectingHostIds);
  const connectedHostIdSet = new Set(connectedHostIds);
  const hostsById = new Map(hosts.map(host => [host.id, host]));
  const orderedHosts = orderByConnectionAndAgentStatusPriority(
    hosts,
    host => connectedHostIdSet.has(host.id),
    host => runtimeByHostId[host.id]?.agentStatus ?? 'unknown',
  );
  const current = activeHostId && connectedHostIdSet.has(activeHostId) ? hostsById.get(activeHostId) : undefined;
  const search = query?.trim().toLowerCase();
  const filtered = search ? orderedHosts.filter(host =>
    [host.name, host.host, host.username].some(value => value.toLowerCase().includes(search)),
  ) : orderedHosts;
  return (
    <View className="flex-1" style={wallpaper ? undefined : { backgroundColor: canvasColor }}>
      <HostHeader onKeys={onManageGlobalKeychain} onCall={onCall} onBrowser={supportsBrowserControl()
        ? () => reportBackgroundFailure(browserRegistry.openLocal(), 'browser-open-local') : undefined} />

      {error ? (
        <View
          accessibilityLiveRegion="polite"
          className="mx-4 mt-4 flex-row items-start gap-2 rounded-md border border-destructive/20 bg-destructive/10 p-3">
          <Icon as={AlertCircle} className="text-destructive" size={18} />
          <View className="min-w-0 flex-1">
            <Text className="text-sm font-semibold text-destructive">{t('hosts.errorTitle')}</Text>
            <Text className="mt-0.5 text-[13px] leading-[18px] text-destructive">{error}</Text>
          </View>
        </View>
      ) : null}

      {Platform.OS === 'android' && credentialRecovery.state === 'locked' ? (
        <GlassSurface className="mx-4 mt-4 flex-row items-center gap-3 rounded-lg border border-white/30 p-3.5 dark:border-white/10">
          <View className="size-10 items-center justify-center rounded-full bg-primary/10"><Icon as={LockKeyhole} className="text-primary" size={19} /></View>
          <View className="min-w-0 flex-1"><Text className="text-sm font-semibold">{t('hosts.recoveryLocked')}</Text><Text className="mt-0.5 text-xs leading-[17px] text-muted-foreground">{t('hosts.recoveryCopy', { count: credentialRecovery.count })}</Text></View>
          <Button className="rounded-full px-3.5" size="sm" disabled={credentialRecoveryBusy} onPress={hapticPress(async () => { await onUnlockCredentials(); })}><Text>{credentialRecoveryBusy ? t('hosts.unlocking') : t('hosts.unlock')}</Text></Button>
        </GlassSurface>
      ) : null}

      {Platform.OS === 'android' && credentialRecovery.state === 'unavailable' ? (
        <View className="mx-4 mt-4 flex-row items-start gap-2 rounded-md bg-destructive/10 p-3">
          <Icon as={AlertCircle} className="text-destructive" size={18} />
          <Text className="flex-1 text-[13px] leading-[18px] text-destructive">{t('hosts.recoveryUnavailable')}</Text>
        </View>
      ) : null}

      <FlatList
        className="flex-1"
        contentContainerStyle={{ paddingHorizontal: 16, paddingTop: 6, paddingBottom: bottomNavigationInset(bottom) + 24 }}
        keyboardShouldPersistTaps="handled"
        data={filtered}
        keyExtractor={host => host.id}
        ItemSeparatorComponent={HostRowSeparator}
        ListHeaderComponent={
          <HostOverview current={current} latency={current && latencyMsByHostId[current.id]}
            count={hosts.length} query={query} onQuery={setQuery}
            onAdd={onAdd} onManual={onManual} onResume={onResume} />
        }
        ListEmptyComponent={<Text className="p-5 text-center" style={{color:secondaryTextColor}}>
          {t(search ? 'hosts.noMatch' : 'hosts.emptyCopy')}
        </Text>}
        renderItem={({ item: host }) => {
          const connecting = connectingHostIdSet.has(host.id);
          const connected = connectedHostIdSet.has(host.id);
          const displayName = hostDisplayName(host);
          const jumpHost = host.jumpHostId ? hostsById.get(host.jumpHostId) : undefined;
          const runtime = connected ? runtimeByHostId[host.id] : undefined;
          const details = [host.authMode === 'none' ? t('connection.tunnelAuthentication') : host.authMode === 'key' ? t('hosts.sshKey') : t('hosts.password')];
          if (host.tailcatEnabled) details.push(t('connection.tailcat'));
          if (jumpHost) details.push(t('hosts.jumpHost', { host: hostDisplayName(jumpHost) }));
          if (runtime?.protocol != null) details.push(t('hosts.herdrProtocol', { version: runtime.protocol }),
            t('hosts.agents', {count:runtime.agentTotal}), t('status.' + runtime.agentStatus));
          if (pushEnabledHostIds.has(host.id)) details.push(t('settings.notifications'));
          if (!connected && host.lastConnectedAt) details.push(t('hosts.lastConnected', {value:formatLastUsed(host.lastConnectedAt,t)}));
          return (
            <SwipeableHostRow connected={connected} connecting={connecting} displayName={displayName}
              onConnect={() => onConnect(host)} onDelete={() => onDelete(host)} onDisconnect={() => onDisconnect(host)}>
              {({ closeActions, actionsOpen }) => (
                <HostCard host={host} connected={connected} connecting={connecting} latency={latencyMsByHostId[host.id]}
                  details={details} onConnect={actionsOpen ? closeActions : () => onConnect(host)}
                  onEdit={actionsOpen ? closeActions : () => onEdit(host)} />
              )}
            </SwipeableHostRow>
          );
        }}
      />
    </View>
  );
}

function HostRowSeparator() {
  return <View className="h-2" />;
}

function SwipeableHostRow({
  children,
  connected,
  connecting,
  displayName,
  onConnect,
  onDelete,
  onDisconnect,
}: {
  children: (controls: { actionsOpen: boolean; closeActions: () => void }) => React.ReactNode;
  connected: boolean;
  connecting: boolean;
  displayName: string;
  onConnect: () => void;
  onDelete: () => void;
  onDisconnect: () => void;
}) {
  const { t } = useTranslation();
  const translateX = useSharedValue(0);
  const openRef = useRef(false);
  const [actionsOpen, setActionsOpen] = useState(false);
  const animatedStyle = useAnimatedStyle(() => ({
    transform: [{ translateX: translateX.value }],
  }));
  const actionRevealStyle = useAnimatedStyle(() => ({
    width: Math.max(0, -translateX.value),
  }));

  useEffect(() => () => cancelAnimation(translateX), [translateX]);

  const settle = (open: boolean) => {
    openRef.current = open;
    setActionsOpen(open);
    translateX.value = withSpring(open ? -HOST_SWIPE_ACTION_WIDTH : 0, DEFAULT_SPRING_CONFIG);
  };

  const panResponder = useRef(PanResponder.create({
    onMoveShouldSetPanResponderCapture: (_event, gesture) => (
      shouldClaimHostSwipe(gesture.dx, gesture.dy, openRef.current)
    ),
    onPanResponderGrant: () => cancelAnimation(translateX),
    onPanResponderMove: (_event, gesture) => {
      translateX.value = hostSwipeOffset(gesture.dx, openRef.current);
    },
    onPanResponderRelease: (_event, gesture) => {
      settle(shouldOpenHostSwipe(gesture.dx, gesture.vx, openRef.current));
    },
    onPanResponderTerminate: () => settle(openRef.current),
    onPanResponderTerminationRequest: () => false,
  })).current;

  const runAction = (action: () => void) => {
    settle(false);
    action();
  };

  return (
    <View className="relative overflow-hidden rounded-[22px]">
      <Animated.View
        accessibilityElementsHidden={!actionsOpen}
        className="absolute inset-y-0 right-0 overflow-hidden"
        importantForAccessibility={actionsOpen ? 'auto' : 'no-hide-descendants'}
        style={actionRevealStyle}>
        <View className="absolute inset-y-0 right-0 flex-row" style={{ width: HOST_SWIPE_ACTION_WIDTH }}>
          <Button
            accessibilityLabel={t(connected ? 'hosts.disconnectHost' : 'hosts.connectTo', { host: displayName })}
            className={connected
              ? 'h-full w-[76px] flex-col gap-1 rounded-l-lg rounded-r-none bg-warning'
              : 'h-full w-[76px] flex-col gap-1 rounded-l-lg rounded-r-none bg-primary'}
            disabled={connecting}
            size="content"
            onPress={hapticPress(() => runAction(connected ? onDisconnect : onConnect))}>
            <Icon as={connected ? LogOut : LogIn} className={connected ? 'text-black' : 'text-primary-foreground'} size={19} />
            <Text className={connected ? 'text-[11px] font-semibold text-black' : 'text-[11px] font-semibold text-primary-foreground'}>
              {t(connected ? 'hosts.disconnect' : 'common.connect')}
            </Text>
          </Button>
          <Button
            accessibilityLabel={t('hosts.deleteHost', { host: displayName })}
            className="h-full w-[76px] flex-col gap-1 rounded-none"
            size="content"
            variant="destructive"
            onPress={hapticPress(() => runAction(onDelete))}>
            <Icon as={Trash2} className="text-destructive-foreground" size={19} />
            <Text className="text-[11px] font-semibold">{t('hosts.delete')}</Text>
          </Button>
        </View>
      </Animated.View>
      <Animated.View
        style={animatedStyle}
        {...panResponder.panHandlers}>
        {children({ actionsOpen, closeActions: () => settle(false) })}
      </Animated.View>
    </View>
  );
}

function formatLastUsed(value: string, t: TFunction): string {
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return t('hosts.usedBefore');
  const elapsed = Date.now() - date.getTime();
  if (elapsed < 60_000) return t('hosts.justNow');
  if (elapsed < 3_600_000) return t('hosts.minutesAgo', { count: Math.floor(elapsed / 60_000) });
  if (elapsed < 86_400_000) return t('hosts.hoursAgo', { count: Math.floor(elapsed / 3_600_000) });
  return t('hosts.daysAgo', { count: Math.floor(elapsed / 86_400_000) });
}
