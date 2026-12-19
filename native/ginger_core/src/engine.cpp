#include "ginger_core.h"

#include <cstring>

#include "gfx/post_process.hpp"
#include "inject/injector.hpp"
#include "inject/trampoline.hpp"
#include "log.hpp"
#include "perf/thermal.hpp"

#if defined(__ANDROID__)
#include <dlfcn.h>
#endif

namespace ginger {
namespace {

void safe_apply(Engine::Callbacks* cb, const char* key, double value) {
    if (!cb || !cb->apply_quality) return;
    try {
        cb->apply_quality(key, value);
    } catch (...) {
        // Never let a C++ exception cross the FFI boundary into Rust.
    }
}

void safe_log(Engine::Callbacks* cb, int level, const char* msg) {
    default_logger().log(static_cast<LogLevel>(level), "%s", msg ? msg : "");
    if (!cb || !cb->log) return;
    try {
        cb->log(level, msg);
    } catch (...) {
    }
}

// Every call into the Rust half goes through this table. On Android the Rust
// crate ships as its own libginger_preloader.so and we resolve it with dlopen,
// so the C++ and Rust halves can be built independently (cargo-ndk vs CMake).
struct Api {
    decltype(&ginger_abi_version) abi_version = nullptr;
    decltype(&ginger_queue_new) queue_new = nullptr;
    decltype(&ginger_queue_free) queue_free = nullptr;
    decltype(&ginger_queue_run_script) queue_run_script = nullptr;
    decltype(&ginger_queue_set_module) queue_set_module = nullptr;
    decltype(&ginger_queue_load_module) queue_load_module = nullptr;
    decltype(&ginger_queue_unload_module) queue_unload_module = nullptr;
    decltype(&ginger_queue_reload) queue_reload = nullptr;
    decltype(&ginger_queue_target_fps) queue_target_fps = nullptr;
    decltype(&ginger_queue_setting) queue_setting = nullptr;
    decltype(&ginger_queue_inject) queue_inject = nullptr;
    decltype(&ginger_create) create = nullptr;
    decltype(&ginger_destroy) destroy = nullptr;
    decltype(&ginger_tick) tick = nullptr;
    decltype(&ginger_report_frame) report_frame = nullptr;
    decltype(&ginger_set_thermal) set_thermal = nullptr;
    decltype(&ginger_get_stats) get_stats = nullptr;
    decltype(&ginger_copy_log) copy_log = nullptr;
    decltype(&ginger_copy_modules) copy_modules = nullptr;
    decltype(&ginger_copy_frames) copy_frames = nullptr;

    bool resolve() {
#if defined(__ANDROID__)
        void* h = dlopen("libginger_preloader.so", RTLD_NOW | RTLD_LOCAL);
        if (h == nullptr) return false;
#define GINGER_SYM(field, name)                                \
    field = reinterpret_cast<decltype(field)>(dlsym(h, name)); \
    if (field == nullptr) return false
        GINGER_SYM(abi_version, "ginger_abi_version");
        GINGER_SYM(queue_new, "ginger_queue_new");
        GINGER_SYM(queue_free, "ginger_queue_free");
        GINGER_SYM(queue_run_script, "ginger_queue_run_script");
        GINGER_SYM(queue_set_module, "ginger_queue_set_module");
        GINGER_SYM(queue_load_module, "ginger_queue_load_module");
        GINGER_SYM(queue_unload_module, "ginger_queue_unload_module");
        GINGER_SYM(queue_reload, "ginger_queue_reload");
        GINGER_SYM(queue_target_fps, "ginger_queue_target_fps");
        GINGER_SYM(queue_setting, "ginger_queue_setting");
        GINGER_SYM(queue_inject, "ginger_queue_inject");
        GINGER_SYM(create, "ginger_create");
        GINGER_SYM(destroy, "ginger_destroy");
        GINGER_SYM(tick, "ginger_tick");
        GINGER_SYM(report_frame, "ginger_report_frame");
        GINGER_SYM(set_thermal, "ginger_set_thermal");
        GINGER_SYM(get_stats, "ginger_get_stats");
        GINGER_SYM(copy_log, "ginger_copy_log");
        GINGER_SYM(copy_modules, "ginger_copy_modules");
        GINGER_SYM(copy_frames, "ginger_copy_frames");
#undef GINGER_SYM
        return true;
#else
        abi_version = &ginger_abi_version;
        queue_new = &ginger_queue_new;
        queue_free = &ginger_queue_free;
        queue_run_script = &ginger_queue_run_script;
        queue_set_module = &ginger_queue_set_module;
        queue_load_module = &ginger_queue_load_module;
        queue_unload_module = &ginger_queue_unload_module;
        queue_reload = &ginger_queue_reload;
        queue_target_fps = &ginger_queue_target_fps;
        queue_setting = &ginger_queue_setting;
        queue_inject = &ginger_queue_inject;
        create = &ginger_create;
        destroy = &ginger_destroy;
        tick = &ginger_tick;
        report_frame = &ginger_report_frame;
        set_thermal = &ginger_set_thermal;
        get_stats = &ginger_get_stats;
        copy_log = &ginger_copy_log;
        copy_modules = &ginger_copy_modules;
        copy_frames = &ginger_copy_frames;
        return true;
#endif
    }
};

}  // namespace

struct Engine::Impl {
    Api api;
    ginger_queue* queue = nullptr;
    ginger_ctx* ctx = nullptr;
    Callbacks cb;
    perf::FramePacer pacer{60, true};
    double thermal_accum = 0.0;
    int last_thermal = -1;

    static void on_apply(void* user, const char* key, double value) {
        auto* self = static_cast<Impl*>(user);
        if (key != nullptr) {
            const std::string k(key);
            if (k == "fps_cap" || k == "target_fps") self->pacer.set_target(static_cast<uint32_t>(value));
            else if (k == "unlock_fps") self->pacer.set_unlock(value != 0.0);
        }
        safe_apply(&self->cb, key, value);
    }
    static void on_log(void* user, int level, const char* msg) {
        auto* self = static_cast<Impl*>(user);
        safe_log(&self->cb, level, msg);
    }
    static int on_inject(void* user, const char* path) {
        auto* self = static_cast<Impl*>(user);
        if (self->cb.inject_payload) {
            try {
                if (self->cb.inject_payload(path)) return 1;
            } catch (...) {
            }
        }
#if defined(__ANDROID__)
        const pid_t pid = inject::find_pid("com.roblox.client");
        if (pid <= 0) {
            default_logger().log(LogLevel::Warn, "inject: Roblox process not found");
            return 0;
        }
        std::string err;
        if (inject::inject_library(pid, path ? path : "", &err)) {
            default_logger().log(LogLevel::Info, "inject: loaded %s into pid %d", path, pid);
            return 1;
        }
        default_logger().log(LogLevel::Error, "inject: %s", err.c_str());
#endif
        return 0;
    }
};

Engine::Engine() : impl_(new Impl()) {
    if (!impl_->api.resolve()) {
        default_logger().log(LogLevel::Error, "could not resolve preloader symbols");
        return;
    }
    impl_->queue = impl_->api.queue_new();
    ginger_host_ops ops{};
    ops.user = impl_.get();
    ops.apply_quality = &Impl::on_apply;
    ops.log = &Impl::on_log;
    ops.inject_payload = &Impl::on_inject;
    impl_->ctx = impl_->api.create(impl_->queue, &ops);
    if (impl_->ctx == nullptr) {
        default_logger().log(LogLevel::Error, "preloader VM creation failed");
    } else {
        default_logger().log(LogLevel::Info, "preloader ready (abi %u, %s)", impl_->api.abi_version(),
                             hook::arch_name(hook::host_arch()));
    }
}

Engine::~Engine() {
    if (impl_->ctx) impl_->api.destroy(impl_->ctx);
    if (impl_->queue) impl_->api.queue_free(impl_->queue);
}

bool Engine::ok() const { return impl_->ctx != nullptr; }

void Engine::set_callbacks(Callbacks cb) { impl_->cb = std::move(cb); }

int Engine::tick(double dt_seconds) {
    if (!impl_->ctx) return -1;
    impl_->thermal_accum += dt_seconds;
    if (impl_->thermal_accum >= 1.0) {
        impl_->thermal_accum = 0.0;
        const int thermal = perf::read_thermal_status();
        if (thermal != impl_->last_thermal && impl_->api.set_thermal) {
            impl_->last_thermal = thermal;
            impl_->api.set_thermal(impl_->ctx, thermal);
        }
    }
    return impl_->api.tick(impl_->ctx, dt_seconds);
}

void Engine::report_frame(double frame_ms, int thermal_status) {
    if (impl_->ctx) impl_->api.report_frame(impl_->ctx, frame_ms, thermal_status);
}

void Engine::set_thermal(int thermal_status) {
    if (impl_->ctx && impl_->api.set_thermal) impl_->api.set_thermal(impl_->ctx, thermal_status);
}

void Engine::run_script(const std::string& name, const std::string& source) {
    if (impl_->queue) impl_->api.queue_run_script(impl_->queue, name.c_str(), source.data(), source.size());
}

void Engine::load_module(const std::string& manifest_json, const std::string& source) {
    if (impl_->queue) impl_->api.queue_load_module(impl_->queue, manifest_json.c_str(), source.data(), source.size());
}

void Engine::unload_module(const std::string& id) {
    if (impl_->queue) impl_->api.queue_unload_module(impl_->queue, id.c_str());
}

void Engine::set_module(const std::string& id, bool enabled) {
    if (impl_->queue) impl_->api.queue_set_module(impl_->queue, id.c_str(), enabled ? 1 : 0);
}

void Engine::reload() {
    if (impl_->queue) impl_->api.queue_reload(impl_->queue);
}

void Engine::set_target_fps(uint32_t fps) {
    impl_->pacer.set_target(fps);
    if (impl_->queue) impl_->api.queue_target_fps(impl_->queue, fps);
}

void Engine::set_setting(const std::string& key, double value) {
    if (key == "fps_cap" || key == "target_fps") impl_->pacer.set_target(static_cast<uint32_t>(value));
    else if (key == "unlock_fps") impl_->pacer.set_unlock(value != 0.0);
    if (impl_->queue) impl_->api.queue_setting(impl_->queue, key.c_str(), value);
}

const perf::FramePacer& Engine::frame_pacer() const {
    return impl_->pacer;
}

bool Engine::apply_frame_pacing(void* egl_display, void* native_window, uint32_t display_hz) {
    if (!impl_->pacer.should_apply(display_hz)) return true;
#if defined(__ANDROID__)
    const bool ok = perf::apply_android(egl_display, native_window, display_hz, impl_->pacer);
#else
    (void)egl_display;
    (void)native_window;
    const bool ok = true;
#endif
    if (ok) impl_->pacer.mark_applied(display_hz);
    return ok;
}

void Engine::inject_payload(const std::string& path) {
    if (impl_->queue) impl_->api.queue_inject(impl_->queue, path.c_str());
}

ginger_stats Engine::stats() const {
    if (!impl_->ctx) return ginger_stats{};
    return impl_->api.get_stats(impl_->ctx);
}

static std::string copy_string(size_t (*fn)(const ginger_ctx*, char*, size_t), const ginger_ctx* ctx) {
    if (!ctx || !fn) return {};
    size_t needed = fn(ctx, nullptr, 0);
    if (needed == 0) return {};
    std::string out(needed + 1, '\0');
    fn(ctx, out.data(), out.size());
    out.resize(std::strlen(out.c_str()));
    return out;
}

std::string Engine::log_snapshot() const {
    return copy_string(impl_->api.copy_log, impl_->ctx);
}

std::string Engine::modules_json() const {
    return copy_string(impl_->api.copy_modules, impl_->ctx);
}

size_t Engine::frames(float* out, size_t cap) const {
    if (!impl_->ctx || !impl_->api.copy_frames) return 0;
    return impl_->api.copy_frames(impl_->ctx, out, cap);
}

QualityState Engine::quality() const {
    ginger_stats s = stats();
    QualityState q;
    q.render_scale = s.resolution_scale;
    q.fps_cap = s.fps_cap;
    q.quality_tier = static_cast<uint8_t>(s.quality_tier);
    return q;
}

std::string build_info() {
    return std::string("GingerCore arch=") + hook::arch_name(hook::host_arch()) +
           " gles=" + (gfx::post_available() ? "yes" : "no");
}

}  // namespace ginger
