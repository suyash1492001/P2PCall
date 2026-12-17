import {requireNativeComponent, ViewProps} from 'react-native';

export interface P2PVideoViewProps extends ViewProps {
  /** Which stream to render. */
  streamType: 'local' | 'remote';
  /** Mirror horizontally (use for the front camera preview). */
  mirror?: boolean;
  /** "fill" crops to cover the view, "fit" letterboxes. Default: fill. */
  scaling?: 'fill' | 'fit';
  /** Draw above other video surfaces (picture-in-picture). Must be stable for the view's lifetime. */
  overlay?: boolean;
}

/** Native SurfaceViewRenderer (see P2PVideoView.kt / P2PVideoViewManager.kt). */
export const P2PVideoView = requireNativeComponent<P2PVideoViewProps>('P2PVideoView');
