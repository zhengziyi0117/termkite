import CircleEllipsis from 'lucide-react-native/icons/circle-ellipsis';
import Layers from 'lucide-react-native/icons/layers';
import Server from 'lucide-react-native/icons/server';
import SquareTerminal from 'lucide-react-native/icons/square-terminal';
import { Pressable, View } from 'react-native';
import { useTranslation } from 'react-i18next';
import { useSafeAreaInsets } from 'react-native-safe-area-context';

import { BOTTOM_NAVIGATION_BASE_HEIGHT, BOTTOM_NAVIGATION_BOTTOM_OFFSET } from '@/src/lib/floatingChrome';
import { useMaterialPalette } from '@/src/lib/materialPalette';
import type { AppTab } from '@/src/types';
import { hapticPress } from './app-ui';
import { Text } from './ui/text';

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
  const p = useMaterialPalette();
  const { t } = useTranslation();
  const { bottom } = useSafeAreaInsets();
  return (
    <View
      className="z-30"
      style={{
        position: 'absolute',
        left: 0,
        right: 0,
        zIndex: 30,
        flexDirection: 'row',
        bottom: BOTTOM_NAVIGATION_BOTTOM_OFFSET,
        height: BOTTOM_NAVIGATION_BASE_HEIGHT + bottom,
        paddingBottom: bottom,
        backgroundColor: p.bar,
      }}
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
            onPress={hapticPress(() => onSelect(tab))}
            style={({ pressed }) => ({
              flex: 1,
              alignItems: 'center',
              justifyContent: 'center',
              gap: 4,
              opacity: pressed ? 0.6 : 1,
            })}
          >
            <View
              style={{
                width: 64,
                height: 32,
                alignItems: 'center',
                justifyContent: 'center',
                borderRadius: 18,
                backgroundColor: active ? p.container : 'transparent',
              }}
            >
              <Icon
                size={22}
                strokeWidth={active ? 2.3 : 1.85}
                color={active ? p.onContainer : p.secondary}
              />
            </View>
            <Text
              numberOfLines={1}
              style={{
                fontSize: 12,
                lineHeight: 17,
                fontWeight: active ? '600' : '500',
                color: active ? p.text : p.secondary,
              }}
            >
              {label}
            </Text>
          </Pressable>
        );
      })}
    </View>
  );
}
