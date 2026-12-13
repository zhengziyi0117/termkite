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
import { DEFAULT_SSH_PORT, hostDisplayName } from '../lib/hostProfiles';
import { guiFontFamilies } from '../lib/guiFonts';
import { useTheme } from '../theme';
import { hapticPress } from './app-ui';
import { AppText as Text, AppTextInput } from './ui/scaled-text';
import type { HostProfile } from '../types';

function withAlpha(color: string, alphaHex: string) {
  return /^#[0-9a-fA-F]{6}$/.test(color) ? `${color}${alphaHex}` : color;
}

function useHostPalette() {
  const { colors, isDark } = useTheme();
  const dark = Boolean(isDark);
  const primary = colors.primary ?? (dark ? '#7AA2F7' : '#0969DA');
  const online = colors.done ?? colors.working ?? (dark ? '#9ECE6A' : '#1A7F37');
  const warning = colors.warning ?? (dark ? '#E0AF68' : '#9A6700');
  return {
    dark,
    canvas: colors.canvas ?? (dark ? '#1A1B26' : '#FFFFFF'),
    surface: colors.surface ?? (dark ? '#24283B' : '#F6F8FA'),
    raised: colors.surfaceRaised ?? (dark ? '#292E42' : '#EAEEF2'),
    border: colors.divider ?? (dark ? '#414868' : '#D0D7DE'),
    text: colors.text ?? (dark ? '#C0CAF5' : '#24292F'),
    secondary: colors.textSecondary ?? (dark ? '#A9B1D6' : '#57606A'),
    tertiary: colors.textTertiary ?? (dark ? '#545C7E' : '#6E7781'),
    primary,
    onPrimary: colors.onPrimary ?? (dark ? '#16161E' : '#FFFFFF'),
    primaryTint: withAlpha(primary, dark ? '22' : '14'),
    online,
    onlineTint: withAlpha(online, dark ? '22' : '14'),
    warning,
  };
}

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
      style={({ pressed }) => [styles.action, style, { opacity: pressed ? 0.65 : 1 }]}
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
  const p = useHostPalette();
  const { t } = useTranslation();
  const [expanded, setExpanded] = useState(false);
  return (
    <View style={[styles.headerWrap, { borderBottomColor: p.border }]}>
      <View style={styles.toolbar}>
        <View style={[styles.logo, { backgroundColor: p.primaryTint, borderColor: withAlpha(p.primary, '40') }]}>
          <Terminal strokeWidth={2.2} color={p.primary} size={17} />
        </View>
        <Text accessibilityRole="header" style={[styles.wordmark, { color: p.text }]}>
          TermKite
        </Text>
        <Action
          accessibilityLabel={t('settings.globalKeychain')}
          style={[styles.iconButton, { backgroundColor: p.surface, borderColor: p.border }]}
          onPress={onKeys}
        >
          <KeyRound size={17} color={p.secondary} />
        </Action>
        <Action
          accessibilityLabel={t('nav.more')}
          accessibilityState={{ expanded }}
          style={[styles.iconButton, { backgroundColor: expanded ? p.primaryTint : p.surface, borderColor: expanded ? p.primary : p.border }]}
          onPress={() => setExpanded(!expanded)}
        >
          {expanded ? <X size={18} color={p.primary} /> : <Ellipsis size={18} color={p.secondary} />}
        </Action>
      </View>
      {expanded && (
        <View style={[styles.menu, { backgroundColor: p.surface, borderColor: p.border }]}>
          <Action
            accessibilityLabel={t('globalCall.open')}
            style={styles.menuItem}
            onPress={() => {
              setExpanded(false);
              onCall();
            }}
          >
            <Phone color={p.primary} size={17} />
            <Text style={[styles.menuText, { color: p.text }]}>{t('globalCall.open')}</Text>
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
              <Globe color={p.primary} size={17} />
              <Text style={[styles.menuText, { color: p.text }]}>{t('terminal.openBrowser')}</Text>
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
  const p = useHostPalette();
  const [guide, setGuide] = useState(false);
  const [target, setTarget] = useState('');
  const continueSetup = () => {
    setGuide(false);
    onManual(target.trim());
    setTarget('');
  };

  return (
    <View style={styles.overview}>
      {current && (
        <View style={[styles.activeBanner, { backgroundColor: p.surface, borderColor: withAlpha(p.online, '55') }]}>
          <View style={styles.activeInfo}>
            <View style={styles.activeMeta}>
              <View style={[styles.dot, { backgroundColor: p.online }]} />
              <Text style={[styles.activeLabel, { color: p.online }]}>
                {t('status.connected')}
                {latency != null ? ` · ${t('hosts.latencyShort', { value: latency })}` : ''}
              </Text>
            </View>
            <Text style={[styles.activeName, { color: p.text }]} numberOfLines={1}>
              {hostDisplayName(current)}
            </Text>
            <Text style={[styles.activeAddr, { color: p.secondary }]} numberOfLines={1}>
              {address(current)}
            </Text>
          </View>
          <Action
            style={[styles.resumeBtn, { backgroundColor: p.primary }]}
            onPress={onResume}
          >
            <SquareTerminal color={p.onPrimary} size={15} />
            <Text style={[styles.resumeText, { color: p.onPrimary }]}>{t('hosts.resume')}</Text>
          </Action>
        </View>
      )}

      <View style={styles.shortcuts}>
        <Action
          style={[styles.shortcut, { backgroundColor: p.surface, borderColor: p.border }]}
          onPress={() => onManual()}
        >
          <Terminal color={p.primary} size={16} />
          <Text style={[styles.shortcutText, { color: p.text }]}>{t('hosts.newSsh')}</Text>
        </Action>
        <Action
          style={[
            styles.shortcut,
            {
              backgroundColor: guide ? p.primaryTint : p.surface,
              borderColor: guide ? p.primary : p.border,
            },
          ]}
          accessibilityState={{ expanded: guide }}
          onPress={() => setGuide(!guide)}
        >
          <Network color={p.primary} size={16} />
          <Text style={[styles.shortcutText, { color: p.text }]}>{t('hosts.tailscale')}</Text>
        </Action>
      </View>

      {guide && (
        <View style={[styles.guide, { backgroundColor: p.surface, borderColor: p.border }]}>
          <Text style={[styles.guideText, { color: p.secondary }]}>{t('hosts.tailnet')}</Text>
          <View style={styles.guideRow}>
            <AppTextInput
              accessibilityLabel={t('connection.hostOrIp')}
              placeholder={t('hosts.example')}
              autoCorrect={false}
              autoCapitalize="none"
              returnKeyType="next"
              value={target}
              style={[
                styles.input,
                { color: p.text, backgroundColor: p.canvas, borderColor: p.border },
              ]}
              placeholderTextColor={p.tertiary}
              onChangeText={setTarget}
              onSubmitEditing={continueSetup}
            />
            <Action
              style={[styles.guideSubmit, { backgroundColor: p.primary }]}
              onPress={continueSetup}
            >
              <ArrowRight size={17} color={p.onPrimary} />
            </Action>
          </View>
        </View>
      )}

      <View style={styles.listHeader}>
        {query === null ? (
          <>
            <Text accessibilityRole="header" style={[styles.heading, { color: p.text }]}>
              {t('nav.hosts')}
            </Text>
            <View style={[styles.countPill, { backgroundColor: p.raised }]}>
              <Text style={[styles.countText, { color: p.secondary }]}>{count}</Text>
            </View>
            <View style={styles.fill} />
            {count > 0 && (
              <Action
                accessibilityLabel={t('herd.search')}
                style={[styles.smallIconBtn, { backgroundColor: p.surface, borderColor: p.border }]}
                onPress={() => onQuery('')}
              >
                <Search size={17} color={p.secondary} />
              </Action>
            )}
          </>
        ) : (
          <>
            <AppTextInput
              autoFocus
              placeholder={t('herd.search')}
              placeholderTextColor={p.tertiary}
              accessibilityLabel={t('herd.search')}
              style={[styles.input, { color: p.text, backgroundColor: p.surface, borderColor: p.border }]}
              autoCorrect={false}
              autoCapitalize="none"
              value={query}
              onChangeText={onQuery}
            />
            <Action
              accessibilityLabel={t('common.close')}
              style={[styles.smallIconBtn, { backgroundColor: p.surface, borderColor: p.border }]}
              onPress={() => onQuery(null)}
            >
              <X size={17} color={p.secondary} />
            </Action>
          </>
        )}
        <Action
          accessibilityLabel={t('hosts.add')}
          style={[styles.addBtn, { backgroundColor: p.primary }]}
          onPress={onAdd}
        >
          <Plus size={18} color={p.onPrimary} />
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
  const p = useHostPalette();
  const name = hostDisplayName(host);
  const Icon =
    host.tailcatEnabled || host.jumpHostId ? Network : host.herdrEnabled !== false ? Layers : Server;
  const state = connecting ? t('hosts.opening') : connected ? t('status.connected') : t('hosts.offline');
  const statusLabel =
    connected && !connecting && latency != null ? t('hosts.latencyShort', { value: latency }) : state;

  return (
    <View
      style={[
        styles.card,
        {
          backgroundColor: p.surface,
          borderColor: connected ? withAlpha(p.online, '55') : p.border,
        },
      ]}
    >
      <Action
        accessibilityLabel={t('hosts.connectTo', { host: name })}
        accessibilityHint={[state, ...details].join(', ')}
        style={styles.row}
        onPress={onConnect}
      >
        <View
          style={[
            styles.avatar,
            { backgroundColor: connected ? p.onlineTint : p.raised },
          ]}
        >
          <Icon size={18} color={connected ? p.online : p.secondary} />
          {(connected || connecting) && (
            <View
              style={[
                styles.indicator,
                { backgroundColor: connecting ? p.warning : p.online, borderColor: p.surface },
              ]}
            />
          )}
        </View>
        <View style={styles.fill}>
          <View style={styles.nameRow}>
            <Text style={[styles.name, { color: p.text }]} numberOfLines={1}>
              {name}
            </Text>
            <View
              style={[
                styles.statusBadge,
                {
                  backgroundColor: connected ? p.onlineTint : p.raised,
                },
              ]}
            >
              <Text
                style={[
                  styles.statusBadgeText,
                  { color: connected ? p.online : connecting ? p.warning : p.secondary },
                ]}
              >
                {statusLabel}
              </Text>
            </View>
          </View>
          <Text style={[styles.addr, { color: p.secondary }]} numberOfLines={1}>
            {address(host)}
          </Text>
          {details.length > 0 && (
            <Text style={[styles.metaLine, { color: p.tertiary }]} numberOfLines={1}>
              {details.join(' · ')}
            </Text>
          )}
        </View>
      </Action>
      <Action
        accessibilityLabel={t('hosts.edit', { host: name })}
        style={styles.editBtn}
        onPress={onEdit}
      >
        <Ellipsis size={18} color={p.secondary} />
      </Action>
    </View>
  );
}

const styles = StyleSheet.create({
  fill: { flex: 1, minWidth: 0 },
  action: {
    minHeight: 38,
    minWidth: 38,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'center',
    gap: 6,
  },
  headerWrap: {
    borderBottomWidth: StyleSheet.hairlineWidth,
  },
  toolbar: {
    flexDirection: 'row',
    alignItems: 'center',
    paddingHorizontal: 16,
    height: 54,
    gap: 8,
  },
  logo: {
    width: 30,
    height: 30,
    borderRadius: 9,
    borderWidth: 1,
    alignItems: 'center',
    justifyContent: 'center',
  },
  wordmark: {
    flex: 1,
    fontSize: 19,
    fontWeight: '700',
    letterSpacing: -0.4,
  },
  iconButton: {
    width: 36,
    height: 36,
    minWidth: 36,
    minHeight: 36,
    borderRadius: 10,
    borderWidth: 1,
  },
  menu: {
    marginHorizontal: 16,
    marginBottom: 12,
    padding: 6,
    borderRadius: 12,
    borderWidth: 1,
  },
  menuItem: {
    justifyContent: 'flex-start',
    paddingHorizontal: 12,
    height: 40,
    gap: 10,
  },
  menuText: {
    fontSize: 14,
    fontWeight: '500',
  },
  overview: {
    paddingTop: 10,
    paddingBottom: 4,
  },
  activeBanner: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 12,
    padding: 14,
    borderRadius: 14,
    borderWidth: 1,
    marginBottom: 10,
  },
  activeInfo: {
    flex: 1,
    minWidth: 0,
  },
  activeMeta: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 6,
    marginBottom: 2,
  },
  dot: {
    width: 7,
    height: 7,
    borderRadius: 4,
  },
  activeLabel: {
    fontSize: 12,
    fontWeight: '600',
  },
  activeName: {
    fontSize: 16,
    fontWeight: '700',
    lineHeight: 21,
  },
  activeAddr: {
    fontFamily: guiFontFamilies.mono,
    fontSize: 12,
    lineHeight: 17,
  },
  resumeBtn: {
    borderRadius: 10,
    paddingHorizontal: 12,
    height: 36,
    minHeight: 36,
  },
  resumeText: {
    fontSize: 13,
    fontWeight: '600',
  },
  shortcuts: {
    flexDirection: 'row',
    gap: 8,
  },
  shortcut: {
    flex: 1,
    borderRadius: 12,
    borderWidth: 1,
    height: 40,
    minHeight: 40,
    paddingHorizontal: 12,
  },
  shortcutText: {
    fontSize: 13,
    fontWeight: '600',
    flexShrink: 1,
  },
  guide: {
    marginTop: 10,
    padding: 12,
    borderRadius: 12,
    borderWidth: 1,
  },
  guideText: {
    fontSize: 12.5,
    lineHeight: 18,
    marginBottom: 10,
  },
  guideRow: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 8,
  },
  guideSubmit: {
    width: 38,
    height: 38,
    borderRadius: 10,
  },
  listHeader: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 8,
    marginTop: 16,
    marginBottom: 10,
  },
  heading: {
    fontSize: 15,
    fontWeight: '700',
  },
  countPill: {
    paddingHorizontal: 8,
    paddingVertical: 2,
    borderRadius: 999,
  },
  countText: {
    fontSize: 12,
    fontWeight: '600',
  },
  input: {
    flex: 1,
    height: 38,
    borderRadius: 10,
    borderWidth: 1,
    paddingHorizontal: 12,
    fontSize: 13.5,
  },
  smallIconBtn: {
    width: 36,
    height: 36,
    minWidth: 36,
    minHeight: 36,
    borderRadius: 10,
    borderWidth: 1,
  },
  addBtn: {
    width: 36,
    height: 36,
    minWidth: 36,
    minHeight: 36,
    borderRadius: 10,
  },
  card: {
    flexDirection: 'row',
    alignItems: 'center',
    borderRadius: 14,
    borderWidth: 1,
    paddingLeft: 12,
    paddingRight: 4,
    paddingVertical: 10,
  },
  row: {
    flex: 1,
    justifyContent: 'flex-start',
    gap: 11,
  },
  avatar: {
    width: 38,
    height: 38,
    borderRadius: 11,
    alignItems: 'center',
    justifyContent: 'center',
  },
  indicator: {
    position: 'absolute',
    right: -2,
    bottom: -2,
    width: 10,
    height: 10,
    borderRadius: 5,
    borderWidth: 2,
  },
  nameRow: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    gap: 8,
  },
  name: {
    flex: 1,
    fontSize: 15,
    fontWeight: '600',
    lineHeight: 20,
  },
  statusBadge: {
    paddingHorizontal: 7,
    paddingVertical: 2,
    borderRadius: 6,
  },
  statusBadgeText: {
    fontSize: 11,
    fontWeight: '600',
  },
  addr: {
    fontFamily: guiFontFamilies.mono,
    fontSize: 12,
    lineHeight: 17,
    marginTop: 1,
  },
  metaLine: {
    fontSize: 11.5,
    lineHeight: 16,
    marginTop: 2,
  },
  editBtn: {
    width: 36,
    height: 36,
    minWidth: 36,
    minHeight: 36,
  },
});
