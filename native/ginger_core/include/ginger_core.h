// GingerCore — the C++ "hands" of the client.
//
// Owns the preloader handle (Rust), the injection engine, the GLES post-process
// pipeline, the frame-time/thermal bridge, and the ImGui overlay. Everything is
// reachable through one `ginger::Engine` so the JNI layer stays a thin shim.
#pragma once

#include <cstdint>
#include <functional>
#include <memory>
#include <string>
#include <vector>

#include "ginger_preloader.h"
#include "perf/frame_pacer.hpp"

namespace ginger {

struct QualityState {
    float render_scale = 1.0f;
    uint32_t fps_cap = 60;
    uint8_t quality_tier = 3;
};

class Engine {
public:
    struct Callbacks {
        std::function<void(const char* key, double value)> apply_quality;
        std::function<void(int level, const char* msg)> log;
        std::function<bool(const char* path)> inject_payload;
    };

    Engine();
    ~Engine();
    Engine(const Engine&) = delete;
    Engine& operator=(const Engine&) = delete;

    bool ok() const;

    // Game loop (tick thread).
    int tick(double dt_seconds);
    void report_frame(double frame_ms, int thermal_status);
    void set_thermal(int thermal_status);

    // Thread-safe producers (UI thread).
    void run_script(const std::string& name, const std::string& source);
    void load_module(const std::string& manifest_json, const std::string& source);
    void unload_module(const std::string& id);
    void set_module(const std::string& id, bool enabled);
    void reload();
    void set_target_fps(uint32_t fps);
    void set_setting(const std::string& key, double value);
    void inject_payload(const std::string& path);

    // Readers (tick thread).
    ginger_stats stats() const;
    std::string log_snapshot() const;
    std::string modules_json() const;
    size_t frames(float* out, size_t cap) const;

    // The C++ side of quality: what the post-process pipeline should draw.
    QualityState quality() const;

    // Frame pacing state (target FPS, unlock, swap interval).
    const perf::FramePacer& frame_pacer() const;
    // Apply to a live EGL display / native window on the render thread.
    // No-op on non-Android hosts; returns true when the platform accepted it.
    bool apply_frame_pacing(void* egl_display, void* native_window, uint32_t display_hz);

    void set_callbacks(Callbacks cb);

private:
    struct Impl;
    std::unique_ptr<Impl> impl_;
};

// ABI/build introspection for the About panel.
std::string build_info();

// Facts about this process for the in-app diagnostics: pid, ABI, the mapped
// engine copy, whether its Luau anchors resolve, and whether the bridge is
// attached. JSON, so the Kotlin side can show it without parsing prose.
std::string host_status_json();

}  // namespace ginger
