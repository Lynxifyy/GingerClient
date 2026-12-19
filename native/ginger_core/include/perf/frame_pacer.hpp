// Frame pacing: the part of "FPS unlock" that is real.
//
// A cap is only a number until the platform is told about it. This class owns
// the decision (target FPS, swap interval, effective rate for the current
// display) and, on Android, applies it to EGL and the native window.
#pragma once

#include <cstdint>

namespace ginger::perf {

class FramePacer {
public:
    explicit FramePacer(uint32_t target_fps = 60, bool unlock = true);

    void set_target(uint32_t fps);
    uint32_t target_fps() const { return target_; }

    void set_unlock(bool unlock) { unlock_ = unlock; }
    bool unlocked() const { return unlock_; }

    // 0 = present as fast as the GPU finishes (unlocked), 1 = vsync-locked.
    int swap_interval() const { return unlock_ ? 0 : 1; }

    // The rate to request from the display. Never exceeds the panel's refresh;
    // an unlocked pacer asks for the panel maximum.
    uint32_t effective_fps(uint32_t display_hz) const;

    // True when applying the current state would change what the platform sees.
    bool should_apply(uint32_t display_hz) const;
    void mark_applied(uint32_t display_hz);

private:
    uint32_t target_ = 60;
    bool unlock_ = true;
    uint32_t applied_fps_ = 0;
    int applied_interval_ = -1;
};

#if defined(__ANDROID__)
// Apply to a live EGL display and, on API 30+, the native window. Call on the
// render thread with the EGL context current. Returns false if the platform
// rejected a request; the caller should keep the previous pacing.
bool apply_android(void* egl_display, void* native_window, uint32_t display_hz, const FramePacer& pacer);
#endif

}  // namespace ginger::perf
