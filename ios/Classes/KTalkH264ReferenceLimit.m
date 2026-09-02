#import <Foundation/Foundation.h>
#import <VideoToolbox/VideoToolbox.h>
#import <objc/runtime.h>

/**
 * Caps the H.264 reference buffer count of the VideoToolbox encoder.
 *
 * An iPhone sender declares max_num_ref_frames=15 and max_dec_frame_buffering=15
 * in its SPS. A Qualcomm Codec2 decoder that keeps that many buffers alive
 * stalls for 250~450ms every 4 seconds, which the receiver logs as dropped
 * frames. Apple exposes kVTCompressionPropertyKey_ReferenceBufferCount (iOS 16+)
 * to lower the cap, but WebRTC never sets it, and the compression session is
 * private to RTCVideoEncoderH264 — so the property is applied right before the
 * encoder touches each frame, which also covers sessions recreated on a
 * resolution change.
 */

// 0 leaves WebRTC untouched, for measuring the same build without the cap.
static const int32_t kKTalkReferenceBufferCount = 2;

static IMP gOriginalEncode = NULL;
static const void *kAppliedSessionKey = &kAppliedSessionKey;

static VTCompressionSessionRef KTalkCompressionSession(id encoder) {
  Ivar ivar = class_getInstanceVariable([encoder class], "_compressionSession");
  if (ivar == NULL) return NULL;
  void *base = (__bridge void *)encoder;
  return *(VTCompressionSessionRef *)((uint8_t *)base + ivar_getOffset(ivar));
}

static void KTalkApplyReferenceLimit(id encoder) {
  if (kKTalkReferenceBufferCount <= 0) return;
  VTCompressionSessionRef session = KTalkCompressionSession(encoder);
  if (session == NULL) return;
  NSValue *applied = objc_getAssociatedObject(encoder, kAppliedSessionKey);
  if (applied != nil && [applied pointerValue] == (void *)session) return;
  objc_setAssociatedObject(encoder, kAppliedSessionKey,
                           [NSValue valueWithPointer:(void *)session],
                           OBJC_ASSOCIATION_RETAIN_NONATOMIC);

  if (@available(iOS 16.0, *)) {
    int32_t count = kKTalkReferenceBufferCount;
    CFNumberRef value = CFNumberCreate(NULL, kCFNumberSInt32Type, &count);
    OSStatus status = VTSessionSetProperty(
        session, kVTCompressionPropertyKey_ReferenceBufferCount, value);
    CFRelease(value);
    NSLog(@"[KTALK-REFS] ReferenceBufferCount=%d status=%d session=%p", count,
          (int)status, session);
  } else {
    NSLog(@"[KTALK-REFS] ReferenceBufferCount needs iOS 16+");
  }
}

static NSInteger KTalkEncode(id self, SEL _cmd, id frame, id info, id frameTypes) {
  KTalkApplyReferenceLimit(self);
  return ((NSInteger (*)(id, SEL, id, id, id))gOriginalEncode)(self, _cmd, frame,
                                                              info, frameTypes);
}

@interface KTalkH264ReferenceLimit : NSObject
@end

@implementation KTalkH264ReferenceLimit

+ (void)load {
  Class encoderClass = NSClassFromString(@"RTCVideoEncoderH264");
  if (encoderClass == Nil) {
    // webrtc-sdk may build the ObjC SDK with a class prefix; find it by suffix.
    unsigned int count = 0;
    Class *classes = objc_copyClassList(&count);
    for (unsigned int i = 0; i < count && encoderClass == Nil; i++) {
      const char *name = class_getName(classes[i]);
      if (name != NULL && strstr(name, "VideoEncoderH264") != NULL) {
        encoderClass = classes[i];
        NSLog(@"[KTALK-REFS] matched encoder class %s", name);
      }
    }
    free(classes);
  }
  if (encoderClass == Nil) {
    NSLog(@"[KTALK-REFS] RTCVideoEncoderH264 not found; reference cap skipped");
    return;
  }
  SEL selector = NSSelectorFromString(@"encode:codecSpecificInfo:frameTypes:");
  Method method = class_getInstanceMethod(encoderClass, selector);
  if (method == NULL) {
    NSLog(@"[KTALK-REFS] encode: selector not found; reference cap skipped");
    return;
  }
  gOriginalEncode = method_setImplementation(method, (IMP)KTalkEncode);
  NSLog(@"[KTALK-REFS] armed cap=%d", kKTalkReferenceBufferCount);
}

@end
