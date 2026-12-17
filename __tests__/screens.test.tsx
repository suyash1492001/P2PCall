import React from 'react';
import {Pressable, ScrollView} from 'react-native';
import {act, create} from 'react-test-renderer';
import {HomeScreen} from '../src/screens/HomeScreen';
import {HostScreen} from '../src/screens/HostScreen';
import {ClientScreen} from '../src/screens/ClientScreen';
import {CallScreen} from '../src/screens/CallScreen';
import {IncomingCallScreen} from '../src/screens/IncomingCallScreen';
import {P2PCall} from '../src/native/P2PCall';

jest.mock('../src/native/P2PVideoView', () => ({P2PVideoView: 'VideoView'}));
jest.mock('../src/native/P2PCall', () => ({
  P2PCall: {
    startLocalServer: jest.fn().mockResolvedValue(undefined),
    startDiscovery: jest.fn().mockResolvedValue(undefined),
    stopDiscovery: jest.fn().mockResolvedValue(undefined),
    rejectCall: jest.fn().mockResolvedValue(undefined),
    endCall: jest.fn().mockResolvedValue(undefined),
  },
}));
jest.mock('../src/store/callStore', () => ({
  useP2PState: () => ({
    role: 'none',
    hosts: [],
    call: 'active',
    cameraOn: true,
    remoteCameraOn: true,
  }),
}));
beforeEach(() => {
  jest.useFakeTimers();
});
afterEach(() => {
  jest.useRealTimers();
});
it('offers both room roles', () => {
  const select = jest.fn();
  const tree = create(<HomeScreen onSelect={select} />);
  expect(tree.root.findByType(ScrollView).props.showsVerticalScrollIndicator).toBe(false);
  tree.root.findAllByType(Pressable).forEach(button => button.props.onPress());
  expect(select.mock.calls).toEqual([['host'], ['client']]);
  act(() => tree.unmount());
});
it('starts a room on the default port', async () => {
  const tree = create(<HostScreen onBack={jest.fn()} />);
  expect(tree.root.findByType(ScrollView).props.showsVerticalScrollIndicator).toBe(false);
  await act(async () => {
    await tree.root.findAllByType(Pressable)[1].props.onPress();
  });
  expect(P2PCall.startLocalServer).toHaveBeenCalledWith(8765);
  act(() => tree.unmount());
});
it('starts discovery with manual connect disabled until details are entered', async () => {
  const tree = create(<ClientScreen onBack={jest.fn()} />);
  expect(tree.root.findByType(ScrollView).props.showsVerticalScrollIndicator).toBe(false);
  await act(async () => {});
  expect(P2PCall.startDiscovery).toHaveBeenCalled();
  expect(tree.root.findAllByType(Pressable)[1].props.disabled).toBe(true);
  act(() => tree.unmount());
});
it('routes decline to the native client', () => {
  const tree = create(<IncomingCallScreen />);
  expect(tree.root.findByType(ScrollView).props.showsVerticalScrollIndicator).toBe(false);
  tree.root.findAllByType(Pressable)[0].props.onPress();
  expect(P2PCall.rejectCall).toHaveBeenCalled();
  act(() => tree.unmount());
});
it('shows all active call controls and routes hangup', () => {
  const tree = create(<CallScreen />);
  const buttons = tree.root.findAllByType(Pressable);
  expect(buttons).toHaveLength(5);
  buttons[4].props.onPress();
  expect(P2PCall.endCall).toHaveBeenCalled();
  act(() => tree.unmount());
});
