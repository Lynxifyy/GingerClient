#include "gfx/post_process.hpp"

#include <cstring>

#include "test_harness.hpp"

using namespace ginger::gfx;

TEST(gfx_tier3_runs_full_stack) {
    auto b = budget_for_tier(3);
    CHECK_EQ(b.passes.size(), static_cast<size_t>(8));
    CHECK(!b.half_res_ssao);
    CHECK_EQ(b.blur_iterations, 2);
}

TEST(gfx_low_tiers_drop_expensive_passes) {
    auto t0 = budget_for_tier(0);
    auto t1 = budget_for_tier(1);
    auto t2 = budget_for_tier(2);
    CHECK(t0.passes.size() < t1.passes.size());
    CHECK(t1.passes.size() < t2.passes.size());
    CHECK(t2.passes.size() < budget_for_tier(3).passes.size());
    // SSAO is the first thing to go.
    bool t1_has_ssao = false;
    for (auto p : t1.passes) t1_has_ssao |= (p == Pass::Ssao);
    CHECK(!t1_has_ssao);
    CHECK(t2.half_res_ssao);
}

TEST(gfx_tier_is_clamped) {
    CHECK_EQ(budget_for_tier(-5).tier, 0);
    CHECK_EQ(budget_for_tier(99).tier, 3);
}

TEST(gfx_shaders_are_gles3) {
    CHECK(std::strstr(vertex_shader(), "#version 300 es") != nullptr);
    for (int i = 0; i <= static_cast<int>(Pass::Vignette); ++i) {
        const char* fs = fragment_shader(static_cast<Pass>(i));
        CHECK(fs != nullptr);
        CHECK(std::strstr(fs, "#version 300 es") != nullptr);
        CHECK(std::strstr(fs, "void main") != nullptr);
    }
}

TEST(gfx_pass_names_are_stable) {
    CHECK_EQ(std::string(pass_name(Pass::Tonemap)), std::string("tonemap"));
    CHECK_EQ(std::string(pass_name(Pass::Ssao)), std::string("ssao"));
}
