import type { ReactNode } from 'react';
import { act, create, type ReactTestRenderer } from 'react-test-renderer';
import { HostsScreen } from '../src/components/HostsScreen';
import { browserRegistry } from '../src/browser/registry';
import { hapticPress } from '../src/services/interactionFeedback';
import { GlobalCallContext } from '../src/lib/globalCallContext';

jest.mock('react-native-css-interop/jsx-runtime', () =>
  jest.requireActual('react/jsx-runtime'),
);
jest.mock('react-native', () => ({
  View: 'View',
  FlatList: ({ ListHeaderComponent }: { ListHeaderComponent: ReactNode }) => ListHeaderComponent,
  Pressable: 'Pressable',
  StyleSheet: {create: (styles: unknown) => styles},
  Platform: { OS: 'android' },
  NativeModules: { WhipBrowser: {} },
}));
jest.mock('react-native-whip-ssh', () =>
  require('./mockWhipSsh').createMockWhipSshModule(),
);
jest.mock('react-native-reanimated', () => ({}));
jest.mock('expo-haptics', () => ({
  selectionAsync: jest.fn(() => Promise.resolve()),
}));
jest.mock('react-native-safe-area-context', () => ({
  useSafeAreaInsets: () => ({ bottom: 0 }),
}));
jest.mock('react-i18next', () => ({
  useTranslation: () => ({ t: (key: string) => key }),
}));
jest.mock('../src/components/ServerArt', () => ({ ServerArt: 'ServerArt' }));
jest.mock('../src/components/ui/scaled-text', () => ({ AppText: 'Text', AppTextInput: 'Input' }));
jest.mock('lucide-react-native/icons/terminal', () => 'Terminal');
jest.mock('lucide-react-native/icons/arrow-right', () => 'ArrowRight');
jest.mock('lucide-react-native/icons/search', () => 'Search');
jest.mock('lucide-react-native/icons/layers', () => 'Layers');
jest.mock('lucide-react-native/icons/square-terminal', () => 'SquareTerminal');
jest.mock('lucide-react-native/icons/x', () => 'X');
jest.mock('lucide-react-native/icons/circle-alert', () => (undefined));
jest.mock('lucide-react-native/icons/earth', () => ('Globe2'));
jest.mock('lucide-react-native/icons/ellipsis', () => 'Ellipsis');
jest.mock('lucide-react-native/icons/key-round', () => ('KeyRound'));
jest.mock('lucide-react-native/icons/lock-keyhole', () => (undefined));
jest.mock('lucide-react-native/icons/log-in', () => (undefined));
jest.mock('lucide-react-native/icons/log-out', () => (undefined));
jest.mock('lucide-react-native/icons/network', () => (undefined));
jest.mock('lucide-react-native/icons/plus', () => ('Plus'));
jest.mock('lucide-react-native/icons/phone', () => ('Phone'));
jest.mock('lucide-react-native/icons/server', () => ('Server'));
jest.mock('lucide-react-native/icons/trash', () => (undefined));
jest.mock('../src/theme', () => ({
  useTheme: () => ({ colors: {} }),
}));
jest.mock('../src/components/app-ui', () => ({
  hapticPress: (handler: () => void) => handler,
}));
jest.mock('../src/components/GlassSurface', () => ({ GlassSurface: 'GlassSurface' }));
jest.mock('../src/components/ui/button', () => ({ Button: 'Button' }));
jest.mock('../src/components/ui/icon', () => ({ Icon: 'Icon' }));
jest.mock('../src/components/ui/text', () => ({ Text: 'Text' }));
jest.mock('../src/services/remoteNotifications', () => ({
  remoteNotificationStates: jest.fn().mockResolvedValue([]),
  subscribeRemoteNotifications: jest.fn(() => jest.fn()),
}));

test('unavailable optional recovery still permits manual host setup', async () => {
  const onAdd = jest.fn();
  const onManual = jest.fn();
  let view!: ReactTestRenderer;
  try {
    await act(async () => {
      view = create(<HostsScreen
        hosts={[]}
        error={null}
        credentialRecovery={{ state: 'unavailable', count: 0 }}
        credentialRecoveryBusy={false}
        onAdd={onAdd} onManual={onManual} onResume={jest.fn()} wallpaper={false}
        onConnect={jest.fn()}
        onDelete={jest.fn()}
        onDisconnect={jest.fn()}
        onEdit={jest.fn()}
        onManageGlobalKeychain={jest.fn()}
        onUnlockCredentials={jest.fn()}
      />);
    });
    expect(view.root.findByProps({ children: 'hosts.recoveryUnavailable' })).toBeTruthy();
    const add = view.root.findByProps({ accessibilityLabel: 'hosts.add' });
    await act(async () => add.props.onPress());
    expect(onAdd).toHaveBeenCalledTimes(1);
    const tailnet = view.root.findByProps({children:'hosts.tailscale'}).parent!;
    await act(async () => tailnet.props.onPress());
    const field = view.root.findByProps({accessibilityLabel:'connection.hostOrIp'});
    await act(async () => field.props.onChangeText(' studio.example.ts.net '));
    await act(async () => field.props.onSubmitEditing());
    expect(onManual).toHaveBeenCalledWith('studio.example.ts.net');
  } finally {
    if (view) await act(async () => view.unmount());
  }
});

test('the Hosts header offers global calls and reuses its browser without any connected hosts', async () => {
  const onAdd = jest.fn();
  const onManual = jest.fn();
  const onGlobalCall = jest.fn();
  let view!: ReactTestRenderer;
  try {
    await act(async () => {
      view = create(
        <GlobalCallContext value={onGlobalCall}><HostsScreen
          hosts={[]}
          error={null}
          credentialRecovery={{ state: 'ready', count: 0 }}
          credentialRecoveryBusy={false}
          onAdd={onAdd} onManual={onManual} onResume={jest.fn()} wallpaper={false}
          onConnect={jest.fn()}
          onDelete={jest.fn()}
          onDisconnect={jest.fn()}
          onEdit={jest.fn()}
          onManageGlobalKeychain={jest.fn()}
          onUnlockCredentials={jest.fn()}
        /></GlobalCallContext>,
      );
    });
    const toggle = () => view.root.findByProps({accessibilityLabel: 'nav.more'}).props.onPress();
    expect(view.root.findAllByProps({ accessibilityLabel: 'terminal.openBrowser' })).toHaveLength(0);
    await act(async () => toggle());
    const call = view.root.findByProps({ accessibilityLabel: 'globalCall.open' });
    await act(async () => call.props.onPress());
    expect(onGlobalCall).toHaveBeenCalledTimes(1);
    const add = view.root.findByProps({ accessibilityLabel: 'hosts.add' });
    const pressBrowser = async () => {
      await act(async () => toggle());
      const browser = view.root.findByProps({ accessibilityLabel: 'terminal.openBrowser' });
      await act(async () => hapticPress(browser.props.onPress)());
    };
    await pressBrowser();
    const entry = browserRegistry.entries.get(browserRegistry.visibleId!)!;
    expect(entry.reverseControl).toBe(false);
    expect(entry.controller.tabs).toHaveLength(1);
    browserRegistry.hide();
    await pressBrowser();
    expect(browserRegistry.entries.get(browserRegistry.visibleId!)).toBe(entry);
    await act(async () => add.props.onPress());
    expect(onAdd).toHaveBeenCalledTimes(1);
  } finally {
    await act(async () => {
      view?.unmount();
      for (const id of browserRegistry.entries.keys()) await browserRegistry.close(id);
    });
  }
});
