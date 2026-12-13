import ArrowRight from 'lucide-react-native/icons/arrow-right';
import Ellipsis from 'lucide-react-native/icons/ellipsis';
import Globe from 'lucide-react-native/icons/earth';
import KeyRound from 'lucide-react-native/icons/key-round';
import Layers from 'lucide-react-native/icons/layers';
import Network from 'lucide-react-native/icons/network';
import Phone from 'lucide-react-native/icons/phone';
import Plus from 'lucide-react-native/icons/plus';
import Search from 'lucide-react-native/icons/search';
import Server from 'lucide-react-native/icons/server';
import SquareTerminal from 'lucide-react-native/icons/square-terminal';
import Terminal from 'lucide-react-native/icons/terminal';
import X from 'lucide-react-native/icons/x';
import { useState } from 'react';
import { Pressable, StyleSheet, View, type PressableProps } from 'react-native';
import { useTranslation } from 'react-i18next';
import { useMaterialPalette } from '../lib/materialPalette';
import { DEFAULT_SSH_PORT, hostDisplayName } from '../lib/hostProfiles';
import { hapticPress } from './app-ui';
import { ServerArt } from './ServerArt';
import { AppText as Text, AppTextInput } from './ui/scaled-text';
import type { HostProfile } from '../types';

function Action({
  children,
  style,
  onPress,
  ...props
}: Omit<PressableProps, 'onPress' | 'style'> & {
  onPress: () => void;
  style?: React.ComponentProps<typeof View>['style'];
}) {
  return (
    <Pressable
      accessibilityRole="button"
      {...props}
      onPress={hapticPress(onPress)}
      style={({ pressed }) => [styles.action, style, { opacity: pressed ? 0.6 : 1 }]}
    >
      {children}
    </Pressable>
  );
}

export function HostHeader({
  onKeys,
  onCall,
  onBrowser,
}: {
  onKeys: () => void;
  onCall: () => void;
  onBrowser?: () => void;
}) {
  const p = useMaterialPalette();
  const { t } = useTranslation();
  const [expanded, setExpanded] = useState(false);
  return (
    <View>
      <View style={styles.toolbar}>
        <View style={[styles.logo, { backgroundColor: p.primary }]}>
          <Terminal strokeWidth={2.6} color={p.onPrimary} size={23} />
        </View>
        <Text accessibilityRole="header" style={[styles.wordmark, { color: p.text }]}>
          TermKite
        </Text>
        <Action accessibilityLabel={t('settings.globalKeychain')} onPress={onKeys}>
          <KeyRound size={21} color={p.secondary} />
        </Action>
        <Action
          accessibilityLabel={t('nav.more')}
          accessibilityState={{ expanded }}
          onPress={() => setExpanded(!expanded)}
        >
          {expanded ? <X size={23} color={p.text} /> : <Ellipsis size={25} color={p.text} />}
        </Action>
      </View>
      {expanded && (
        <View style={[styles.menu, { backgroundColor: p.surface }]}>
          <Action
            accessibilityLabel={t('globalCall.open')}
            style={styles.menuItem}
            onPress={() => {
              setExpanded(false);
              onCall();
            }}
          >
            <Phone color={p.primary} size={19} />
            <Text style={{ color: p.text }}>{t('globalCall.open')}</Text>
          </Action>
          {onBrowser && (
            <Action
              accessibilityLabel={t('terminal.openBrowser')}
              style={styles.menuItem}
              onPress={() => {
                setExpanded(false);
                onBrowser();
              }}
            >
              <Globe color={p.primary} size={19} />
              <Text style={{ color: p.text }}>{t('terminal.openBrowser')}</Text>
            </Action>
          )}
        </View>
      )}
    </View>
  );
}

function address(host: HostProfile) {
  const port = host.port === DEFAULT_SSH_PORT ? '' : `:${host.port}`;
  return host.tailcatEnabled && host.host === `tailcat-${host.id}.invalid`
    ? `${host.username} · Tailcat`
    : `${host.username}@${host.host}${port}`;
}

function TailnetIcon() {
  const p = useMaterialPalette();
  return (
    <View style={styles.dots}>
      {Array.from({ length: 9 }, (_, i) => (
        <View
          key={i}
          style={{
            width: 5,
            height: 5,
            borderRadius: 3,
            backgroundColor: p.primary,
            opacity: [3, 4, 5, 7].includes(i) ? 1 : 0.36,
          }}
        />
      ))}
    </View>
  );
}

export function HostOverview({
  current,
  latency,
  count,
  onResume,
  onAdd,
  onManual,
  query,
  onQuery,
}: {
  current?: HostProfile;
  latency?: number | null;
  count: number;
  onResume: () => void;
  onAdd: () => void;
  onManual: (host?: string) => void;
  query: string | null;
  onQuery: (query: string | null) => void;
}) {
  const { t } = useTranslation();
  const p = useMaterialPalette();
  const [guide, setGuide] = useState(false);
  const [target, setTarget] = useState('');
  const continueSetup = () => {
    setGuide(false);
    onManual(target.trim());
    setTarget('');
  };
  return (
    <View>
      <View style={[styles.hero, { backgroundColor: p.container }]}>
        <View pointerEvents="none" style={styles.art}>
          <ServerArt />
        </View>
        <View style={styles.status}>
          {current && <View style={[styles.dot, { backgroundColor: p.online }]} />}
          <Text style={[styles.label, { color: p.onContainer }]}>
            {current ? t('status.connected') : t('hosts.protocols')}
            {current && latency != null ? `   ·   ${t('hosts.latencyShort', { value: latency })}` : ''}
          </Text>
        </View>
        <Text style={[styles.title, { color: p.onContainer }]} numberOfLines={1}>
          {current ? hostDisplayName(current) : t('hosts.subtitle')}
        </Text>
        <Text style={[styles.address, { color: p.onContainer }]} numberOfLines={current ? 1 : 2}>
          {current ? address(current) : t('hosts.setup')}
        </Text>
        <Action style={[styles.cta, { backgroundColor: p.primary }]} onPress={current ? onResume : onAdd}>
          {current ? (
            <SquareTerminal color={p.onPrimary} size={18} />
          ) : (
            <Plus color={p.onPrimary} size={19} />
          )}
          <Text style={[styles.buttonText, { color: p.onPrimary }]}>
            {current ? t('hosts.resume') : t('hosts.add')}
          </Text>
        </Action>
      </View>
      <View style={styles.shortcuts}>
        <Action
          style={[styles.shortcut, { backgroundColor: p.surface, borderColor: p.line }]}
          onPress={() => onManual()}
        >
          <Terminal color={p.primary} size={21} />
          <Text style={[styles.buttonText, { color: p.text }]}>{t('hosts.newSsh')}</Text>
        </Action>
        <Action
          style={[styles.shortcut, { backgroundColor: guide ? p.container : p.surface, borderColor: p.line }]}
          accessibilityState={{ expanded: guide }}
          onPress={() => setGuide(!guide)}
        >
          <TailnetIcon />
          <Text style={[styles.buttonText, { color: p.text }]}>{t('hosts.tailscale')}</Text>
        </Action>
      </View>
      {guide && (
        <View style={[styles.guide, { backgroundColor: p.bar }]}>
          <Text style={[styles.guideText, { color: p.text }]}>{t('hosts.tailnet')}</Text>
          <AppTextInput
            accessibilityLabel={t('connection.hostOrIp')}
            placeholder={t('hosts.example')}
            autoCorrect={false}
            autoCapitalize="none"
            returnKeyType="next"
            value={target}
            style={[
              styles.input,
              { flex: undefined, marginTop: 12, color: p.text, backgroundColor: p.surface },
            ]}
            placeholderTextColor={p.secondary}
            onChangeText={setTarget}
            onSubmitEditing={continueSetup}
          />
          <Action style={{ alignSelf: 'flex-start' }} onPress={continueSetup}>
            <Text style={[styles.buttonText, { color: p.primary }]}>{t('hosts.newSsh')}</Text>
            <ArrowRight size={18} color={p.primary} />
          </Action>
        </View>
      )}
      <View style={styles.listHeader}>
        {query === null ? (
          <>
            <Text accessibilityRole="header" style={[styles.heading, { color: p.text }]}>
              {t('nav.hosts')}
            </Text>
            <Text style={[styles.count, { color: p.secondary, backgroundColor: p.bar }]}>{count}</Text>
            <View style={styles.fill} />
            {count > 0 && (
              <Action accessibilityLabel={t('herd.search')} onPress={() => onQuery('')}>
                <Search size={21} color={p.secondary} />
              </Action>
            )}
          </>
        ) : (
          <>
            <AppTextInput
              autoFocus
              placeholder={t('herd.search')}
              placeholderTextColor={p.secondary}
              accessibilityLabel={t('herd.search')}
              style={[styles.input, { color: p.text, backgroundColor: p.surface }]}
              autoCorrect={false}
              autoCapitalize="none"
              value={query}
              onChangeText={onQuery}
            />
            <Action accessibilityLabel={t('common.close')} onPress={() => onQuery(null)}>
              <X size={21} color={p.secondary} />
            </Action>
          </>
        )}
        <Action
          accessibilityLabel={t('hosts.add')}
          style={{ backgroundColor: p.container, borderRadius: 16 }}
          onPress={onAdd}
        >
          <Plus size={23} color={p.onContainer} />
        </Action>
      </View>
    </View>
  );
}

export function HostCard({
  host,
  connected,
  connecting,
  latency,
  details,
  onConnect,
  onEdit,
}: {
  host: HostProfile;
  connected: boolean;
  connecting: boolean;
  latency?: number | null;
  details: string[];
  onConnect: () => void;
  onEdit: () => void;
}) {
  const { t } = useTranslation();
  const p = useMaterialPalette();
  const [expanded, setExpanded] = useState(false);
  const name = hostDisplayName(host);
  const Icon =
    host.tailcatEnabled || host.jumpHostId ? Network : host.herdrEnabled !== false ? Layers : Server;
  const state = connecting ? t('hosts.opening') : connected ? t('status.connected') : t('hosts.offline');
  return (
    <View style={[styles.card, { backgroundColor: p.surface }]}>
      <Action
        accessibilityLabel={t('hosts.connectTo', { host: name })}
        accessibilityHint={[state, ...details].join(', ')}
        style={styles.row}
        onLongPress={() => setExpanded(!expanded)}
        onPress={onConnect}
      >
        <View style={[styles.avatar, { backgroundColor: connected ? p.container : p.bar }]}>
          <Icon size={21} color={connected ? p.primary : p.secondary} />
          {(connected || connecting) && (
            <View
              style={[
                styles.indicator,
                { backgroundColor: connecting ? p.middle : p.online, borderColor: p.surface },
              ]}
            />
          )}
        </View>
        <View style={styles.fill}>
          <View style={styles.nameRow}>
            <Text style={[styles.name, { color: p.text }]} numberOfLines={1}>
              {name}
            </Text>
            <Text style={[styles.small, { color: connected ? p.online : p.secondary }]}>
              {connected && !connecting && latency != null ? t('hosts.latencyShort', { value: latency }) : state}
            </Text>
          </View>
          <Text style={[styles.small, { color: p.secondary }]} numberOfLines={1}>
            {address(host)}
          </Text>
          {expanded && (
            <Text style={[styles.small, { color: p.secondary, marginTop: 6 }]}>{details.join(' · ')}</Text>
          )}
        </View>
      </Action>
      <Action accessibilityLabel={t('hosts.edit', { host: name })} onPress={onEdit}>
        <Ellipsis size={21} color={p.secondary} />
      </Action>
    </View>
  );
}

const styles = StyleSheet.create({
  fill: { flex: 1, minWidth: 0 },
  action: {
    minHeight: 44,
    minWidth: 44,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'center',
    gap: 8,
  },
  toolbar: { flexDirection: 'row', alignItems: 'center', paddingLeft: 22, paddingRight: 12, minHeight: 72 },
  logo: { width: 34, height: 34, borderRadius: 12, alignItems: 'center', justifyContent: 'center' },
  wordmark: { flex: 1, fontSize: 26, fontWeight: '700', letterSpacing: -0.8, marginLeft: 10 },
  menu: { marginHorizontal: 16, padding: 8, borderRadius: 22 },
  menuItem: { justifyContent: 'flex-start', paddingHorizontal: 14, gap: 14 },
  hero: { borderRadius: 30, padding: 22, paddingRight: '43%', overflow: 'hidden' },
  art: { position: 'absolute', width: '41%', height: '100%', top: '2%', right: '2%' },
  status: { flexDirection: 'row', gap: 7, alignItems: 'center' },
  dot: { width: 8, height: 8, borderRadius: 4 },
  label: { fontSize: 13, fontWeight: '500', lineHeight: 19 },
  title: { fontSize: 27, fontWeight: '600', lineHeight: 35, letterSpacing: -0.65, marginTop: 9 },
  address: { fontSize: 14, lineHeight: 21, opacity: 0.8 },
  cta: { alignSelf: 'flex-start', borderRadius: 28, paddingHorizontal: 18, marginTop: 20 },
  buttonText: { fontSize: 15, fontWeight: '600', flexShrink: 1 },
  shortcuts: { flexDirection: 'row', gap: 12, marginTop: 12 },
  shortcut: { flex: 1, borderRadius: 20, borderWidth: 1, minHeight: 56, gap: 10 },
  dots: { width: 21, height: 21, flexWrap: 'wrap', flexDirection: 'row', gap: 3 },
  guide: { marginTop: 10, paddingHorizontal: 18, paddingTop: 16, paddingBottom: 5, borderRadius: 20 },
  guideText: { fontSize: 14, lineHeight: 22 },
  listHeader: {
    marginTop: 19,
    marginBottom: 12,
    paddingLeft: 4,
    flexDirection: 'row',
    alignItems: 'center',
    gap: 8,
  },
  heading: { fontSize: 21, fontWeight: '600' },
  count: {
    fontSize: 13,
    fontWeight: '500',
    paddingHorizontal: 8,
    lineHeight: 22,
    borderRadius: 11,
    overflow: 'hidden',
  },
  input: { flex: 1, minHeight: 44, paddingHorizontal: 15, borderRadius: 18, fontSize: 16 },
  card: { borderRadius: 22, flexDirection: 'row', alignItems: 'center', paddingRight: 4 },
  row: {
    flex: 1,
    justifyContent: 'flex-start',
    gap: 14,
    minHeight: 76,
    paddingVertical: 14,
    paddingLeft: 16,
  },
  avatar: { width: 44, height: 44, borderRadius: 22, alignItems: 'center', justifyContent: 'center' },
  indicator: {
    position: 'absolute',
    right: 0,
    bottom: 0,
    width: 13,
    height: 13,
    borderRadius: 7,
    borderWidth: 2.5,
  },
  nameRow: { flexDirection: 'row', alignItems: 'center', gap: 6, marginBottom: 3 },
  name: { flex: 1, fontSize: 16, fontWeight: '600', lineHeight: 22 },
  small: { fontSize: 13, lineHeight: 19 },
});
