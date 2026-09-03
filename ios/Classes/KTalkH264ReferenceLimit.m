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
 * private to RTCVideoEncoderH264 — so the property is applied right after the
 * encoder (re)creates the session in resetCompressionSessionWithPixelFormat:.
 *
 * Why not "once per session pointer" on encode:? The encoder frees the old
 * session (VTCompressionSessionInvalidate + CFRelease) and immediately creates
 * the next one, so a recreated session often lands on the same address. A
 * pointer comparison then thinks the cap is already applied and skips it, and
 * the new session goes out with the default refs=15 — the 4-second stall comes
 * back after any resolution change (sender scale, camera restart, rotation).
 * The encode: hook is kept only as a fallback for builds without that selector.
 */

// 0 leaves WebRTC untouched, for measuring the same build without the cap.
static const int32_t kKTalkReferenceBufferCount = 2;

static IMP gOriginalEncode = NULL;
static IMP gOriginalReset = NULL;
static const void *kAppliedSessionKey = &kAppliedSessionKey;

static VTCompressionSessionRef KTalkCompressionSession(id encoder) {
  Ivar ivar = class_getInstanceVariable([encoder class], "_compressionSession");
  if (ivar == NULL) return NULL;
  void *base = (__bridge void *)encoder;
  return *(VTCompressionSessionRef *)((uint8_t *)base + ivar_getOffset(ivar));
}

// Applies the cap to the encoder's current session. The caller guarantees the
// session was just created, so no de-duplication is needed here.
static void KTalkApplyReferenceLimit(id encoder) {
  if (kKTalkReferenceBufferCount <= 0) return;
  VTCompressionSessionRef session = KTalkCompressionSession(encoder);
  if (session == NULL) return;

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

// Preferred hook: runs right after destroy -> VTCompressionSessionCreate ->
// configureCompressionSession, i.e. once per session and before its first frame.
static int KTalkReset(id self, SEL _cmd, OSType pixelFormat) {
  int status = ((int (*)(id, SEL, OSType))gOriginalReset)(self, _cmd, pixelFormat);
  if (status == 0) KTalkApplyReferenceLimit(self);
  return status;
}

// Fallback hook for builds without resetCompressionSessionWithPixelFormat:.
// Pointer de-duplication misses a session recreated at the same address.
static NSInteger KTalkEncode(id self, SEL _cmd, id frame, id info, id frameTypes) {
  VTCompressionSessionRef session = KTalkCompressionSession(self);
  NSValue *applied = objc_getAssociatedObject(self, kAppliedSessionKey);
  if (session != NULL &&
      (applied == nil || [applied pointerValue] != (void *)session)) {
    objc_setAssociatedObject(self, kAppliedSessionKey,
                             [NSValue valueWithPointer:(void *)session],
                             OBJC_ASSOCIATION_RETAIN_NONATOMIC);
    KTalkApplyReferenceLimit(self);
  }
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
  SEL resetSelector =
      NSSelectorFromString(@"resetCompressionSessionWithPixelFormat:");
  Method resetMethod = class_getInstanceMethod(encoderClass, resetSelector);
  if (resetMethod != NULL) {
    gOriginalReset = method_setImplementation(resetMethod, (IMP)KTalkReset);
    NSLog(@"[KTALK-REFS] armed cap=%d hook=reset", kKTalkReferenceBufferCount);
    return;
  }
  SEL selector = NSSelectorFromString(@"encode:codecSpecificInfo:frameTypes:");
  Method method = class_getInstanceMethod(encoderClass, selector);
  if (method == NULL) {
    NSLog(@"[KTALK-REFS] encode: selector not found; reference cap skipped");
    return;
  }
  gOriginalEncode = method_setImplementation(method, (IMP)KTalkEncode);
  NSLog(@"[KTALK-REFS] armed cap=%d hook=encode", kKTalkReferenceBufferCount);
}

@end
