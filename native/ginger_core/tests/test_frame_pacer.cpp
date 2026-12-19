#include "perf/frame_pacer.hpp"

#include "test_harness.hpp"

using ginger::perf::FramePacer;

TEST(pacer_clamps_target) {
    FramePacer p(5, false);
    CHECK_EQ(p.target_fps(), 30u);
    p.set_target(1000);
    CHECK_EQ(p.target_fps(), 240u);
}

TEST(pacer_swap_interval_follows_unlock) {
    FramePacer p(60, true);
    CHECK_EQ(p.swap_interval(), 0);
    p.set_unlock(false);
    CHECK_EQ(p.swap_interval(), 1);
}

TEST(pacer_never_exceeds_display_refresh) {
    FramePacer capped(120, false);
    CHECK_EQ(capped.effective_fps(60), 60u);
    CHECK_EQ(capped.effective_fps(144), 120u);
    FramePacer unlocked(60, true);
    CHECK_EQ(unlocked.effective_fps(90), 90u);
}

TEST(pacer_applies_only_on_change) {
    FramePacer p(60, true);
    CHECK(p.should_apply(60));
    p.mark_applied(60);
    CHECK(!p.should_apply(60));
    p.set_unlock(false);
    CHECK(p.should_apply(60));
    p.mark_applied(60);
    CHECK(!p.should_apply(60));
    // A 60 cap is unchanged by a faster panel; raising the cap is a change.
    CHECK(!p.should_apply(120));
    p.set_target(120);
    CHECK(p.should_apply(120));
}
