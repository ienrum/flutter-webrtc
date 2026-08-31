package org.webrtc.video;

import android.util.Log;

import org.webrtc.EncodedImage;
import org.webrtc.VideoCodecStatus;
import org.webrtc.VideoDecoder;

import java.nio.ByteBuffer;

/** Diagnostics only: logs the first few SPS/PPS NAL units fed to the decoder. */
class SpsProbeVideoDecoder implements VideoDecoder {
  private static final String TAG = "KTALK-SPS";
  private static final int MAX_LOGS = 8;

  private final VideoDecoder inner;
  private int logs = 0;

  SpsProbeVideoDecoder(VideoDecoder inner) {
    this.inner = inner;
  }

  @Override
  public VideoCodecStatus initDecode(Settings settings, Callback callback) {
    Log.w(TAG, "initDecode inner=" + inner.getImplementationName());
    return inner.initDecode(settings, callback);
  }

  @Override
  public VideoCodecStatus decode(EncodedImage frame, DecodeInfo info) {
    if (logs < MAX_LOGS && frame.buffer != null) {
      logParameterSets(frame.buffer);
    }
    return inner.decode(frame, info);
  }

  @Override
  public VideoCodecStatus release() {
    return inner.release();
  }

  @Override
  public String getImplementationName() {
    return inner.getImplementationName();
  }

  private void logParameterSets(ByteBuffer buffer) {
    ByteBuffer slice = buffer.slice();
    byte[] data = new byte[Math.min(slice.remaining(), 4096)];
    slice.get(data);
    for (int i = 0; i + 4 < data.length; i++) {
      if (data[i] != 0 || data[i + 1] != 0) continue;
      int nalStart;
      if (data[i + 2] == 1) nalStart = i + 3;
      else if (data[i + 2] == 0 && data[i + 3] == 1) nalStart = i + 4;
      else continue;
      int type = data[nalStart] & 0x1f;
      if (type == 7 || type == 8) {
        int end = nalStart;
        while (end + 2 < data.length
            && !(data[end] == 0 && data[end + 1] == 0 && (data[end + 2] == 1
                || (data[end + 2] == 0 && end + 3 < data.length && data[end + 3] == 1)))) {
          end++;
        }
        if (end + 2 >= data.length) end = data.length;
        StringBuilder hex = new StringBuilder();
        for (int j = nalStart; j < Math.min(end, nalStart + 64); j++) {
          hex.append(String.format("%02x", data[j]));
        }
        Log.w(TAG, "nal type=" + type + " hex=" + hex);
        logs++;
      }
      i = nalStart;
    }
  }
}
