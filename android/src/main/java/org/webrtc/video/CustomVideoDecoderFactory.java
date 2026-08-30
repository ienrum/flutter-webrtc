package org.webrtc.video;

import androidx.annotation.Nullable;

import org.webrtc.EglBase;
import org.webrtc.HardwareVideoDecoderFactory;
import org.webrtc.PlatformSoftwareVideoDecoderFactory;
import org.webrtc.SoftwareVideoDecoderFactory;
import org.webrtc.VideoCodecInfo;
import org.webrtc.VideoDecoder;
import org.webrtc.VideoDecoderFactory;
import org.webrtc.VideoDecoderFallback;
import org.webrtc.WrappedVideoDecoderFactory;

import java.util.ArrayList;
import java.util.List;

public class CustomVideoDecoderFactory implements VideoDecoderFactory {
    private SoftwareVideoDecoderFactory softwareVideoDecoderFactory = new SoftwareVideoDecoderFactory();
    private WrappedVideoDecoderFactory wrappedVideoDecoderFactory;
    // Qualcomm Codec2 H.264 decoders starve of output slots in surface mode
    // when the stream SPS declares a large DPB (e.g. max_num_ref_frames=15
    // from Apple VideoToolbox senders), capping decode throughput below the
    // stream frame rate. Byte-buffer output is unaffected, so route c2.qti
    // H.264 through the no-EGL-context factory, matching the OMX.qcom and
    // OMX.hisi workaround in WrappedVideoDecoderFactory.
    private HardwareVideoDecoderFactory hardwareVideoDecoderFactory;
    private HardwareVideoDecoderFactory hardwareVideoDecoderFactoryWithoutEglContext =
            new HardwareVideoDecoderFactory(null);
    private PlatformSoftwareVideoDecoderFactory platformSoftwareVideoDecoderFactory;
    private boolean forceSWCodec  = false;

    private List<String> forceSWCodecs = new ArrayList<>();

    public  CustomVideoDecoderFactory(EglBase.Context sharedContext) {
        this.wrappedVideoDecoderFactory = new WrappedVideoDecoderFactory(sharedContext);
        this.hardwareVideoDecoderFactory = new HardwareVideoDecoderFactory(sharedContext);
        this.platformSoftwareVideoDecoderFactory = new PlatformSoftwareVideoDecoderFactory(sharedContext);
    }

    public void setForceSWCodec(boolean forceSWCodec) {
        this.forceSWCodec = forceSWCodec;
    }

    public void setForceSWCodecList(List<String> forceSWCodecs) {
        this.forceSWCodecs = forceSWCodecs;
    }

    @Nullable
    @Override
    public VideoDecoder createDecoder(VideoCodecInfo videoCodecInfo) {
        if(forceSWCodec) {
            return softwareVideoDecoderFactory.createDecoder(videoCodecInfo);
        }
        if(!forceSWCodecs.isEmpty()) {
            if(forceSWCodecs.contains(videoCodecInfo.name)) {
                return softwareVideoDecoderFactory.createDecoder(videoCodecInfo);
            }
        }
        VideoDecoder qtiByteBufferDecoder = createQtiH264ByteBufferDecoder(videoCodecInfo);
        if (qtiByteBufferDecoder != null) {
            return qtiByteBufferDecoder;
        }
        return wrappedVideoDecoderFactory.createDecoder(videoCodecInfo);
    }

    /**
     * Opens c2.qti H.264 with byte-buffer output. Returns null for everything
     * else so the default path is used.
     */
    @Nullable
    private VideoDecoder createQtiH264ByteBufferDecoder(VideoCodecInfo videoCodecInfo) {
        if (!"H264".equals(videoCodecInfo.name)) {
            return null;
        }
        VideoDecoder probe = hardwareVideoDecoderFactory.createDecoder(videoCodecInfo);
        if (probe == null) {
            return null;
        }
        String implementationName = probe.getImplementationName();
        probe.release();
        if (!implementationName.startsWith("c2.qti.")) {
            return null;
        }
        VideoDecoder hardwareDecoder =
                hardwareVideoDecoderFactoryWithoutEglContext.createDecoder(videoCodecInfo);
        if (hardwareDecoder == null) {
            return null;
        }
        VideoDecoder softwareDecoder =
                platformSoftwareVideoDecoderFactory.createDecoder(videoCodecInfo);
        return softwareDecoder == null
                ? hardwareDecoder
                : new VideoDecoderFallback(softwareDecoder, hardwareDecoder);
    }

    @Override
    public VideoCodecInfo[] getSupportedCodecs() {
        if(forceSWCodec && forceSWCodecs.isEmpty()) {
            return softwareVideoDecoderFactory.getSupportedCodecs();
        }
        return wrappedVideoDecoderFactory.getSupportedCodecs();
    }
}
