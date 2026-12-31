// Only for the test on virtual Macs without a graphics card, never part of the mod.
// GLFW always asks macOS for a hardware accelerated window. This drops that one demand, so Apple's software graphics are used.
// clang -dynamiclib -framework AppKit -framework OpenGL -o soft.dylib software-graphics-mac.m; then java -agentpath:/full/path/soft.dylib
#define GL_SILENCE_DEPRECATION
#import <AppKit/AppKit.h>
#import <objc/runtime.h>

static IMP original;

static id withoutAcceleration(id self, SEL cmd, const NSOpenGLPixelFormatAttribute *in) {
    NSOpenGLPixelFormatAttribute out[64];
    int n = 0;
    for (int i = 0; in[i] && n < 60; i++) {
        NSOpenGLPixelFormatAttribute a = in[i];
        if (a == NSOpenGLPFAAccelerated) continue;
        out[n++] = a;
        // these are followed by a value
        if (a == NSOpenGLPFAOpenGLProfile || a == NSOpenGLPFAColorSize || a == NSOpenGLPFAAlphaSize || a == NSOpenGLPFADepthSize || a == NSOpenGLPFAStencilSize
            || a == NSOpenGLPFAAccumSize || a == NSOpenGLPFASampleBuffers || a == NSOpenGLPFASamples || a == NSOpenGLPFAAuxBuffers) out[n++] = in[++i];
    }
    out[n] = 0;
    return ((id (*)(id, SEL, const NSOpenGLPixelFormatAttribute *)) original)(self, cmd, out);
}

__attribute__((visibility("default"))) int Agent_OnLoad(void *vm, char *options, void *reserved) {
    Method m = class_getInstanceMethod([NSOpenGLPixelFormat class], @selector(initWithAttributes:));
    original = method_setImplementation(m, (IMP) withoutAcceleration);
    return 0;
}
