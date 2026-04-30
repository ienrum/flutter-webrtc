import 'package:webrtc_interface/webrtc_interface.dart';

import 'media_stream_impl.dart';
import 'media_stream_track_impl.dart';

MediaStream mediaStreamFromNativeId(
  String streamId, {
  String ownerTag = '',
  MediaStreamTrack? videoTrack,
}) {
  final stream = MediaStreamNative(streamId, ownerTag);
  if (videoTrack != null) {
    stream.setMediaTracks(const [], [
      {
        'id': videoTrack.id,
        'label': videoTrack.label,
        'kind': videoTrack.kind,
        'enabled': videoTrack.enabled,
        'settings': videoTrack.getSettings(),
      },
    ]);
  }
  return stream;
}

MediaStreamTrack mediaStreamTrackFromNativeMap(
  Map<dynamic, dynamic> map, {
  String peerConnectionId = '',
}) {
  return MediaStreamTrackNative.fromMap(map, peerConnectionId);
}
