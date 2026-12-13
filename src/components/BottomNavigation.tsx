import CircleEllipsis from 'lucide-react-native/icons/circle-ellipsis';
import Layers from 'lucide-react-native/icons/layers';
import Server from 'lucide-react-native/icons/server';
import SquareTerminal from 'lucide-react-native/icons/square-terminal';
import { Pressable, StyleSheet, View } from 'react-native';
import { useTranslation } from 'react-i18next';
import { useSafeAreaInsets } from 'react-native-safe-area-context';

import { BOTTOM_NAVIGATION_BASE_HEIGHT, BOTTOM_NAVIGATION_BOTTOM_OFFSET } from '@/src/lib/floatingChrome';
import { useTheme } from '@/src/theme';
import type { AppTab } from '@/src/types';
import { hapticPress } from './app-ui';
import { Text } from './ui/text';

function withAlpha(color: string, alphaHex: string) {
  return /^#[0-9a-fA-F]{6}$/.test(color) ? `${color}${alphaHex}` : color;
}

const items = [
  { tab: 'hosts', icon: Server },
  { tab: 'terminal', icon: SquareTerminal },
  { tab: 'herd', icon: Layers },
  { tab: 'more', icon: CircleEllipsis },
] as const;

export function BottomNavigation({
  activeTab,
  onSelect,
}: {
  activeTab: AppTab;
  onSelect: (tab: AppTab) => void;
}) {
  const { colors, isDark } = useTheme();
  const { t } = useTranslation();
  const { bottom } = useSafeAreaInsets();
  const barBackground = colors.sidebar ?? (isDark ? '#16161E' : '#F6F8FA');
  const borderColor = colors.divider ?? (isDark ? '#292E42' : '#D0D7DE');
  const primary = colors.primary ?? (isDark ? '#7AA2F7' : '#0969DA');
  const activeText = colors.text ?? (isDark ? '#C0CAF5' : '#24292F');
  const inactiveText = colors.textSecondary ?? (isDark ? '#A9B1D6' : '#57606A');
  const activePillBg = withAlpha(primary, isDark ? '24' : '16');

  return (
    <View
      className="z-30"
      style={[
        styles.bar,
        {
          bottom: BOTTOM_NAVIGATION_BOTTOM_OFFSET,
          height: BOTTOM_NAVIGATION_BASE_HEIGHT + bottom,
          paddingBottom: bottom,
          backgroundColor: barBackground,
          borderTopColor: borderColor,
        },
      ]}
    >
      {items.map(({ tab, icon: Icon }) => {
        const active = tab === activeTab;
        const label = t(`nav.${tab}`);
        return (
          <Pressable
            key={tab}
            accessibilityLabel={label}
            accessibilityRole="tab"
            accessibilityState={{ selected: active }}
            style={({ pressed }) => [styles.item, pressed && styles.pressed]}
            onPress={hapticPress(() => onSelect(tab))}
          >
            <View
              style={[
                styles.pill,
                active ? { backgroundColor: activePillBg } : null,
              ]}
            >
              <Icon
                size={20}
                strokeWidth={active ? 2.2 : 1.75}
                color={active ? primary : inactiveText}
              />
            </View>
            <Text
              numberOfLines={1}
              style={[
                styles.label,
                {
                  fontWeight: active ? '600' : '500',
                  color: active ? activeText : inactiveText,
                },
              ]}
            >
              {label}
            </Text>
          </Pressable>
        );
      })}
    </View>
  );
}

const styles = StyleSheet.create({
  bar: {
    position: 'absolute',
    left: 0,
    right: 0,
    zIndex: 30,
    flexDirection: 'row',
    borderTopWidth: StyleSheet.hairlineWidth,
  },
  item: {
    flex: 1,
    alignItems: 'center',
    justifyContent: 'center',
    gap: 2,
    paddingTop: 5,
  },
  pressed: {
    opacity: 0.72,
  },
  pill: {
    width: 52,
    height: 28,
    alignItems: 'center',
    justifyContent: 'center',
    borderRadius: 14,
  },
  label: {
    fontSize: 11,
    lineHeight: 14,
  },
});
