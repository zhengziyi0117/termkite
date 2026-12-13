import SquareTerminal from 'lucide-react-native/icons/square-terminal';
import { memo } from 'react';
import { Platform, ScrollView, View } from 'react-native';
import { useTranslation } from 'react-i18next';

import { useCommittedCallbacks } from '../hooks/useCommittedCallbacks';
import type { TerminalSessionStatus } from '../terminalSessions';
import { sessionTabStatusColor, useTheme } from '../theme';
import type { AgentStatus, TabInfo } from '../types';
import { AnimatedAgentStatusGlyph, hapticPress } from './app-ui';
import { RailAction, RailItemButton } from './RailItemButton';
import { Button } from './ui/button';
import { Text } from './ui/text';

export interface TerminalTab {
  id: string;
  label: string;
  agentStatus: AgentStatus;
  status?: TerminalSessionStatus;
  paneCount: number;
  herdrTab?: TabInfo;
}

interface Props {
  tabs: TerminalTab[];
  selectedTabId: string | null | undefined;
  readOnly: boolean;
  busy: boolean;
  onSelect: (tab: TerminalTab) => void;
  onNew: () => void;
  onRenameTab: (tab: TabInfo) => void;
  onRenameSshTab: (tab: TerminalTab) => void;
  onCloseTab: (tab: TabInfo) => Promise<void>;
  onCloseTerminal: (terminalId: string) => void;
}

export function TerminalTabRail({
  tabs,
  selectedTabId,
  readOnly,
  busy,
  onSelect,
  onNew,
  onRenameTab,
  onRenameSshTab,
  onCloseTab,
  onCloseTerminal,
}: Props) {
  const { t } = useTranslation();
  const actions = useCommittedCallbacks({
    onNew,
    onSelect: (id: string) => {
      const tab = tabs.find(item => item.id === id);
      if (tab) onSelect(tab);
    },
    onRename: (id: string) => {
      const tab = tabs.find(item => item.id === id);
      if (tab?.herdrTab) onRenameTab(tab.herdrTab);
      else if (tab) onRenameSshTab(tab);
    },
    onClose: (id: string) => {
      const tab = tabs.find(item => item.id === id);
      if (tab?.herdrTab) return onCloseTab(tab.herdrTab);
      if (tab) onCloseTerminal(tab.id);
    },
  });
  return (
    <ScrollView
      style={{ minWidth: 0, flex: 1 }}
      horizontal
      showsHorizontalScrollIndicator={false}
      contentContainerStyle={{ alignItems: 'center', paddingHorizontal: 6, gap: 8 }}
    >
      {tabs.length === 0 && !readOnly && (
        <Button
          accessibilityLabel={t('session.newTab')}
          disabled={busy}
          variant="ghost"
          onPress={hapticPress(onNew)}
        >
          <Text>{t('session.newTab')}</Text>
        </Button>
      )}
      {tabs.map(item => (
        <TerminalTabPill
          key={item.id}
          id={item.id}
          label={item.label}
          agentStatus={item.agentStatus}
          status={item.status}
          paneCount={item.paneCount}
          herdr={Boolean(item.herdrTab)}
          active={item.id === selectedTabId}
          readOnly={readOnly}
          busy={busy}
          {...actions}
        />
      ))}
    </ScrollView>
  );
}

type TabPillProps = Pick<TerminalTab, 'id' | 'label' | 'agentStatus' | 'status' | 'paneCount'> & {
  herdr: boolean;
  active: boolean;
  readOnly: boolean;
  busy: boolean;
  onNew: () => void;
  onSelect: (id: string) => void;
  onRename: (id: string) => void;
  onClose: (id: string) => unknown;
};

const TerminalTabPill = memo(function TabPill({
  id,
  label,
  agentStatus,
  status,
  paneCount,
  herdr,
  active,
  readOnly,
  busy,
  onSelect,
  onNew,
  onRename,
  onClose,
}: TabPillProps) {
  const { colors, isDark } = useTheme();
  const activeBg = colors.surfaceRaised ?? (isDark ? '#292E42' : '#EAEEF2');
  const inactiveBg = colors.surface ?? (isDark ? '#24283B' : '#F6F8FA');
  const activeBorder = colors.primary ?? (isDark ? '#7AA2F7' : '#0969DA');
  const inactiveBorder = colors.divider ?? (isDark ? '#414868' : '#D0D7DE');
  const textColor = active
    ? colors.text ?? (isDark ? '#C0CAF5' : '#24292F')
    : colors.textSecondary ?? (isDark ? '#A9B1D6' : '#57606A');
  const { t } = useTranslation();
  const isIpad = Platform.OS === 'ios' && Platform.isPad;
  const tabHeight = isIpad ? 40 : 36;
  return (
    <View
      style={{
        height: tabHeight,
        maxWidth: active ? undefined : isIpad ? 220 : 164,
        overflow: 'hidden',
        backgroundColor: active ? activeBg : inactiveBg,
        borderColor: active ? activeBorder : inactiveBorder,
        borderWidth: 1,
        borderRadius: 10,
      }}
    >
      <RailItemButton
        label={label}
        accessibilityLabel={t('session.openTab', { tab: label })}
        accessibilityRole="radio"
        accessibilityState={{ selected: active }}
        className="rounded-none active:bg-transparent active:opacity-70 dark:active:bg-transparent"
        style={{
          height: tabHeight,
          flexDirection: 'row',
          alignItems: 'center',
          justifyContent: 'flex-start',
          gap: 6,
          paddingHorizontal: isIpad ? 12 : 10,
          paddingVertical: 0,
        }}
        variant="ghost"
        onPress={() => onSelect(id)}
        actionsDisabled={readOnly || busy}
        actions={
          readOnly
            ? undefined
            : [
                { id: RailAction.NewTab, accessibilityLabel: t('session.newTab'), onPress: onNew },
                {
                  id: RailAction.Rename,
                  accessibilityLabel: t('session.renameTab'),
                  onPress: () => onRename(id),
                },
                {
                  id: RailAction.Close,
                  accessibilityLabel: t('session.closeTab', { tab: label }),
                  onPress: () => onClose(id),
                },
              ]
        }
      >
        {herdr ? (
          <AnimatedAgentStatusGlyph
            status={agentStatus}
            color={sessionTabStatusColor(agentStatus, status, colors)}
            size={isIpad ? 15 : 13}
          />
        ) : (
          <SquareTerminal
            size={isIpad ? 15 : 13}
            color={sessionTabStatusColor(agentStatus, status, colors)}
          />
        )}
        <Text
          numberOfLines={1}
          style={{
            flexShrink: 1,
            fontSize: isIpad ? 14 : 12,
            lineHeight: 16,
            fontWeight: active ? '600' : '500',
            color: textColor,
          }}
        >
          {label}
        </Text>
        {paneCount > 1 && (
          <Text numberOfLines={1} style={{ fontSize: 10, opacity: 0.75, color: textColor }}>
            {paneCount}
          </Text>
        )}
      </RailItemButton>
    </View>
  );
});
