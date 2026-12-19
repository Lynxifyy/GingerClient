#include "perf/frame_pacer.hpp"

#include <algorithm>

#if defined(__ANDROID__)
#include <EGL/egl.h>
#include <android/native_window.h>
#endif

namespace ginger::perf {
namespace {
constexpr uint32_t kMinFps = 30;
constexpr uint32_t kMaxFps = 240;
}

FramePacer::FramePacer(uint32_t target_fps, bool unlock) : unlock_(unlock) {
    set_target(target_fps);
}

void FramePacer::set_target(uint32_t fps) {
    target_ = std::clamp(fps, kMinFps, kMaxFps);
}

uint32_t FramePacer::effective_fps(uint32_t display_hz) const {
    if (display_hz == 0) return target_;
    if (unlock_) return display_hz;
    return std::min(target_, display_hz);
}

bool FramePacer::should_apply(uint32_t display_hz) const {
    return effective_fps(display_hz) != applied_fps_ || swap_interval() != applied_interval_;
}

void FramePacer::mark_applied(uint32_t display_hz) {
    applied_fps_ = effective_fps(display_hz);
    applied_interval_ = swap_interval();
}

#if defined(__ANDROID__)
bool apply_android(void* egl_display, void* native_window, uint32_t display_hz, const FramePacer& pacer) {
    bool ok = true;
    if (egl_display != nullptr) {
        ok = eglSwapInterval(static_cast<EGLDisplay>(egl_display), pacer.swap_interval()) == EGL_TRUE;
    }
#if __ANDROID_API__ >= 30
    if (native_window != nullptr) {
        const auto rate = static_cast<float>(pacer.effective_fps(display_hz));
        ok = ANativeWindow_setFrameRate(static_cast<ANativeWindow*>(native_window), rate,
                                        ANATIVEWINDOW_FRAME_RATE_COMPATIBILITY_DEFAULT) == 0 &&
             ok;
    }
#else
    (void)native_window;
    (void)display_hz;
#endif
    return ok;
}
#endif

}  // namespace ginger::perf
