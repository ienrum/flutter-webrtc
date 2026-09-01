package org.webrtc.video;

import android.util.Log;

import org.webrtc.EncodedImage;
import org.webrtc.VideoCodecStatus;
import org.webrtc.VideoDecoder;
import org.webrtc.VideoFrame;

import java.util.ArrayDeque;

/**
 * Diagnostics: tells apart "frames arrive in bursts" from "the decoder stalls".
 *
 * Logs one line whenever the in-flight count crosses a threshold, carrying the
 * most recent input gaps and the time since the last output. Smooth input gaps
 * plus a long output silence means the decoder stalled; a run of near-zero
 * input gaps means the frames arrived as a burst.
 */
class DecodePaceProbe implements VideoDecoder {
  private static final String TAG = "KTALK-PACE";
  private static final int REPORT_PENDING = 5;

  private final VideoDecoder inner;
  private final ArrayDeque<Long> recentInputNs = new ArrayDeque<>();
  private long lastInputNs = 0;
  private long lastOutputNs = 0;
  private int inputs = 0;
  private int outputs = 0;
  private int reports = 0;
  private long lastReportNs = 0;

  DecodePaceProbe(VideoDecoder inner) {
    this.inner = inner;
  }

  @Override
  public VideoCodecStatus initDecode(Settings settings, Callback callback) {
    Log.w(TAG, "initDecode inner=" + inner.getImplementationName());
    final Callback outer = callback;
    return inner.initDecode(settings, new Callback() {
      @Override
      public void onDecodedFrame(VideoFrame frame, Integer decodeTimeMs, Integer qp) {
        synchronized (DecodePaceProbe.this) {
          outputs++;
          lastOutputNs = System.nanoTime();
        }
        outer.onDecodedFrame(frame, decodeTimeMs, qp);
      }
    });
  }

  @Override
  public VideoCodecStatus decode(EncodedImage frame, DecodeInfo info) {
    long now = System.nanoTime();
    String report = null;
    synchronized (this) {
      inputs++;
      if (lastInputNs != 0) {
        recentInputNs.addLast((now - lastInputNs) / 1_000_000);
        while (recentInputNs.size() > 6) recentInputNs.removeFirst();
      }
      lastInputNs = now;
      int pending = inputs - outputs;
      boolean quiet = now - lastReportNs > 500_000_000L;
      if (pending >= REPORT_PENDING && quiet && reports < 400) {
        long sinceOut = lastOutputNs == 0 ? -1 : (now - lastOutputNs) / 1_000_000;
        report = "pending=" + pending
            + " msSinceLastOutput=" + sinceOut
            + " inputGapsMs=" + recentInputNs;
        lastReportNs = now;
        reports++;
      }
    }
    if (report != null) Log.w(TAG, report);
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
}
