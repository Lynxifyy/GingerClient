#include "ginger_core.h"

#include <string>
#include <thread>

#include "test_harness.hpp"

TEST(engine_creates_a_live_vm) {
    ginger::Engine e;
    CHECK(e.ok());
    CHECK(ginger_abi_version() >= 1);
    CHECK(!ginger::build_info().empty());
}

TEST(engine_runs_a_script_and_ticks) {
    ginger::Engine e;
    CHECK(e.ok());
    e.run_script("probe", "ginger.perf.set('probe', 42)");
    for (int i = 0; i < 3; ++i) e.tick(0.016);
    auto s = e.stats();
    CHECK(s.ticks >= 3);
    CHECK(s.fps_cap >= 30);
    CHECK(s.resolution_scale > 0.0f && s.resolution_scale <= 1.0f);
}

TEST(engine_forwards_quality_to_host) {
    ginger::Engine e;
    CHECK(e.ok());
    int applied = 0;
    ginger::Engine::Callbacks cb;
    cb.apply_quality = [&](const char*, double) { ++applied; };
    e.set_callbacks(cb);
    e.tick(0.016);
    CHECK(applied > 0);
}

TEST(engine_frame_pacer_tracks_settings) {
    ginger::Engine e;
    CHECK(e.ok());
    e.set_setting("fps_cap", 90);
    e.set_setting("unlock_fps", 0);
    CHECK_EQ(e.frame_pacer().target_fps(), 90u);
    CHECK(!e.frame_pacer().unlocked());
    e.set_setting("unlock_fps", 1);
    CHECK(e.frame_pacer().unlocked());
    CHECK_EQ(e.frame_pacer().swap_interval(), 0);
}

TEST(engine_loads_and_reports_modules) {
    ginger::Engine e;
    CHECK(e.ok());
    e.load_module(R"({"id":"unit","name":"Unit","default_enabled":true})",
                  "task.spawn(function() task.wait(0.001) end)");
    for (int i = 0; i < 3; ++i) e.tick(0.016);
    std::string mods = e.modules_json();
    CHECK(mods.find("\"id\":\"unit\"") != std::string::npos);
    CHECK(mods.find("\"enabled\":true") != std::string::npos);
    e.set_module("unit", false);
    e.tick(0.016);
    CHECK(e.modules_json().find("\"enabled\":false") != std::string::npos);
}

TEST(engine_target_fps_reaches_governor) {
    ginger::Engine e;
    CHECK(e.ok());
    e.set_target_fps(144);
    e.tick(0.016);
    CHECK_EQ(e.stats().fps_cap, 144u);
    CHECK_EQ(e.quality().fps_cap, 144u);
}

TEST(engine_counts_frames_and_keeps_a_history) {
    ginger::Engine e;
    CHECK(e.ok());
    for (int i = 0; i < 5; ++i) e.report_frame(16.0 + i, 0);
    e.tick(0.016);
    auto s = e.stats();
    CHECK_EQ(s.frames, 5u);
    CHECK(s.frame_ms > 0.0);

    float buf[8] = {0};
    size_t n = e.frames(buf, 8);
    CHECK(n >= 1);
    CHECK(buf[0] > 15.0f && buf[0] < 25.0f);
}

TEST(engine_frame_reports_are_thread_safe) {
    ginger::Engine e;
    CHECK(e.ok());
    std::thread producer([&] {
        for (int i = 0; i < 100; ++i) e.report_frame(16.0, 0);
    });
    producer.join();
    e.tick(0.016);
    CHECK_EQ(e.stats().frames, 100u);
}

TEST(engine_log_snapshot_is_readable) {
    ginger::Engine e;
    CHECK(e.ok());
    e.run_script("logger", "ginger.log(1, 'hello from luau')");
    e.tick(0.016);
    std::string log = e.log_snapshot();
    CHECK(log.find("hello from luau") != std::string::npos);
}
