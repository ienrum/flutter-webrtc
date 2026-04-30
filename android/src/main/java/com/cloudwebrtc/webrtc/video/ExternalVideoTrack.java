package com.cloudwebrtc.webrtc.video;

import org.webrtc.CapturerObserver;
import org.webrtc.VideoFrame;
import org.webrtc.VideoSource;
import org.webrtc.VideoTrack;

import java.util.HashMap;
import java.util.Map;

public class ExternalVideoTrack {
    private final String label;
    private final int width;
    private final int height;
    private final int fps;

    public final String streamId;
    public final String trackId;
    public final VideoSource videoSource;
    public final VideoTrack videoTrack;
    public final CapturerObserver capturerObserver;

    public ExternalVideoTrack(
            String streamId,
            String trackId,
            String label,
            int width,
            int height,
            int fps,
            VideoSource videoSource,
            VideoTrack videoTrack
    ) {
        this.streamId = streamId;
        this.trackId = trackId;
        this.label = label;
        this.width = width;
        this.height = height;
        this.fps = fps;
        this.videoSource = videoSource;
        this.videoTrack = videoTrack;
        this.capturerObserver = videoSource.getCapturerObserver();
    }

    public void start() {
        capturerObserver.onCapturerStarted(true);
    }

    public void pushFrame(VideoFrame frame) {
        capturerObserver.onFrameCaptured(frame);
    }

    public void stop() {
        capturerObserver.onCapturerStopped();
        videoTrack.setEnabled(false);
    }

    public void dispose() {
        stop();
        videoTrack.dispose();
        videoSource.dispose();
    }

    public Map<String, Object> toTrackMap() {
        Map<String, Object> trackMap = new HashMap<>();
        trackMap.put("enabled", videoTrack.enabled());
        trackMap.put("id", trackId);
        trackMap.put("kind", videoTrack.kind());
        trackMap.put("label", label);
        trackMap.put("readyState", "live");
        trackMap.put("remote", false);

        Map<String, Object> settings = new HashMap<>();
        settings.put("width", width);
        settings.put("height", height);
        settings.put("frameRate", fps);
        trackMap.put("settings", settings);
        return trackMap;
    }

    public Map<String, Object> toMap() {
        Map<String, Object> map = new HashMap<>();
        map.put("streamId", streamId);
        map.put("trackId", trackId);
        map.put("track", toTrackMap());
        return map;
    }
}
