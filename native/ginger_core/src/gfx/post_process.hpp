#pragma once

#include <cstdint>
#include <string>
#include <vector>

namespace ginger::gfx {

// The "RTX-lite" post stack. Every pass is a full-screen triangle; the governor
// picks a subset by quality tier so a low-end GPU never runs the full chain.
enum class Pass {
    BloomBright,
    BloomBlur,
    Ssao,
    Tonemap,
    Sharpen,
    Fxaa,
    Grade,
    Vignette,
};

struct Budget {
    int tier = 3;
    std::vector<Pass> passes;
    bool half_res_ssao = false;
    int blur_iterations = 2;
};

Budget budget_for_tier(int tier);
const char* pass_name(Pass p);

const char* vertex_shader();
const char* fragment_shader(Pass p);

// True when this translation unit was built with a GLES backend.
bool post_available();

// A minimal GLES3 post-process pipeline. `init` is a no-op returning false on
// hosts without GL; the budget/shader logic above is always testable.
class PostProcess {
public:
    PostProcess();
    ~PostProcess();
    bool init();
    void shutdown();
    // Draw one full-screen pass. `input_tex` 0 means "the game's backbuffer".
    void pass(Pass p, unsigned input_tex, unsigned target_fbo, int width, int height, float param);
    // Run the whole budgeted chain. Returns the number of passes drawn.
    int render(const Budget& budget, unsigned scene_tex, unsigned final_fbo, int width, int height);

private:
    struct Impl;
    Impl* impl_;
};

}  // namespace ginger::gfx
