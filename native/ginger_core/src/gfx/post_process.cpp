#include "post_process.hpp"

#include <array>

namespace ginger::gfx {
namespace {

const char* kVertex = R"(#version 300 es
precision highp float;
const vec2 kPos[3] = vec2[3](vec2(-1.0, -1.0), vec2(3.0, -1.0), vec2(-1.0, 3.0));
out vec2 vUv;
void main() {
    vec2 p = kPos[gl_VertexID];
    vUv = (p + 1.0) * 0.5;
    gl_Position = vec4(p, 0.0, 1.0);
}
)";

const char* kBloomBright = R"(#version 300 es
precision highp float;
in vec2 vUv;
uniform sampler2D uScene;
uniform float uThreshold;
out vec4 o;
void main() {
    vec3 c = texture(uScene, vUv).rgb;
    float l = dot(c, vec3(0.2126, 0.7152, 0.0722));
    o = vec4(c * smoothstep(uThreshold, uThreshold + 0.25, l), 1.0);
}
)";

const char* kBloomBlur = R"(#version 300 es
precision highp float;
in vec2 vUv;
uniform sampler2D uScene;
uniform vec2 uDir;
out vec4 o;
void main() {
    vec3 s = texture(uScene, vUv).rgb * 0.227027;
    s += texture(uScene, vUv + uDir * 1.384615).rgb * 0.316216;
    s += texture(uScene, vUv - uDir * 1.384615).rgb * 0.316216;
    s += texture(uScene, vUv + uDir * 3.230769).rgb * 0.070270;
    s += texture(uScene, vUv - uDir * 3.230769).rgb * 0.070270;
    o = vec4(s, 1.0);
}
)";

const char* kSsao = R"(#version 300 es
precision highp float;
in vec2 vUv;
uniform sampler2D uScene;
uniform sampler2D uDepth;
uniform vec2 uTexel;
uniform float uRadius;
out vec4 o;
void main() {
    float d = texture(uDepth, vUv).r;
    if (d >= 1.0) { o = vec4(1.0); return; }
    float occ = 0.0;
    for (int i = -2; i <= 2; ++i) {
        for (int j = -2; j <= 2; ++j) {
            vec2 uv = vUv + vec2(float(i), float(j)) * uTexel * uRadius;
            float sd = texture(uDepth, uv).r;
            occ += (sd < d - 0.0005) ? 1.0 : 0.0;
        }
    }
    float ao = 1.0 - occ / 25.0;
    o = vec4(vec3(ao), 1.0);
}
)";

const char* kTonemap = R"(#version 300 es
precision highp float;
in vec2 vUv;
uniform sampler2D uScene;
uniform sampler2D uBloom;
uniform float uBloomMix;
uniform float uExposure;
out vec4 o;
vec3 aces(vec3 x) {
    const float a = 2.51, b = 0.03, c = 2.43, d = 0.59, e = 0.14;
    return clamp((x * (a * x + b)) / (x * (c * x + d) + e), 0.0, 1.0);
}
void main() {
    vec3 c = texture(uScene, vUv).rgb;
    vec3 bloom = texture(uBloom, vUv).rgb;
    c = aces((c + bloom * uBloomMix) * uExposure);
    o = vec4(c, 1.0);
}
)";

const char* kSharpen = R"(#version 300 es
precision highp float;
in vec2 vUv;
uniform sampler2D uScene;
uniform vec2 uTexel;
uniform float uAmount;
out vec4 o;
void main() {
    vec3 c = texture(uScene, vUv).rgb;
    vec3 n = texture(uScene, vUv + vec2(0.0, -uTexel.y)).rgb;
    vec3 s = texture(uScene, vUv + vec2(0.0, uTexel.y)).rgb;
    vec3 e = texture(uScene, vUv + vec2(uTexel.x, 0.0)).rgb;
    vec3 w = texture(uScene, vUv - vec2(uTexel.x, 0.0)).rgb;
    vec3 blur = (n + s + e + w) * 0.25;
    o = vec4(clamp(c + (c - blur) * uAmount, 0.0, 1.0), 1.0);
}
)";

const char* kFxaa = R"(#version 300 es
precision highp float;
in vec2 vUv;
uniform sampler2D uScene;
uniform vec2 uTexel;
out vec4 o;
float luma(vec3 c) { return dot(c, vec3(0.299, 0.587, 0.114)); }
void main() {
    vec3 rgbM = texture(uScene, vUv).rgb;
    vec3 rgbNW = texture(uScene, vUv + vec2(-1.0, -1.0) * uTexel).rgb;
    vec3 rgbNE = texture(uScene, vUv + vec2(1.0, -1.0) * uTexel).rgb;
    vec3 rgbSW = texture(uScene, vUv + vec2(-1.0, 1.0) * uTexel).rgb;
    vec3 rgbSE = texture(uScene, vUv + vec2(1.0, 1.0) * uTexel).rgb;
    float lNW = luma(rgbNW), lNE = luma(rgbNE), lSW = luma(rgbSW), lSE = luma(rgbSE), lM = luma(rgbM);
    float lMin = min(lM, min(min(lNW, lNE), min(lSW, lSE)));
    float lMax = max(lM, max(max(lNW, lNE), max(lSW, lSE)));
    vec2 dir = vec2(-((lNW + lNE) - (lSW + lSE)), ((lNW + lSW) - (lNE + lSE)));
    float dirReduce = max((lNW + lNE + lSW + lSE) * 0.03125, 0.0078125);
    float rcp = 1.0 / (min(abs(dir.x), abs(dir.y)) + dirReduce);
    dir = clamp(dir * rcp, vec2(-8.0), vec2(8.0)) * uTexel;
    vec3 a = 0.5 * (texture(uScene, vUv + dir * (1.0 / 3.0 - 0.5)).rgb + texture(uScene, vUv + dir * (2.0 / 3.0 - 0.5)).rgb);
    vec3 b = a * 0.5 + 0.25 * (texture(uScene, vUv + dir * -0.5).rgb + texture(uScene, vUv + dir * 0.5).rgb);
    float lB = luma(b);
    o = vec4((lB < lMin || lB > lMax) ? a : b, 1.0);
}
)";

const char* kGrade = R"(#version 300 es
precision highp float;
in vec2 vUv;
uniform sampler2D uScene;
uniform vec3 uLift;
uniform vec3 uGain;
uniform float uSaturation;
out vec4 o;
void main() {
    vec3 c = texture(uScene, vUv).rgb;
    c = c * uGain + uLift;
    float l = dot(c, vec3(0.2126, 0.7152, 0.0722));
    c = mix(vec3(l), c, uSaturation);
    o = vec4(clamp(c, 0.0, 1.0), 1.0);
}
)";

const char* kVignette = R"(#version 300 es
precision highp float;
in vec2 vUv;
uniform sampler2D uScene;
uniform float uStrength;
out vec4 o;
void main() {
    vec3 c = texture(uScene, vUv).rgb;
    vec2 d = vUv - 0.5;
    float v = smoothstep(0.8, 0.2, length(d));
    o = vec4(c * mix(1.0, v, uStrength), 1.0);
}
)";

}  // namespace

Budget budget_for_tier(int tier) {
    Budget b;
    b.tier = tier < 0 ? 0 : (tier > 3 ? 3 : tier);
    switch (b.tier) {
        case 3:
            b.passes = {Pass::BloomBright, Pass::BloomBlur, Pass::Ssao, Pass::Tonemap,
                        Pass::Sharpen, Pass::Fxaa, Pass::Grade, Pass::Vignette};
            b.half_res_ssao = false;
            b.blur_iterations = 2;
            break;
        case 2:
            b.passes = {Pass::BloomBright, Pass::BloomBlur, Pass::Ssao, Pass::Tonemap,
                        Pass::Sharpen, Pass::Fxaa, Pass::Grade};
            b.half_res_ssao = true;
            b.blur_iterations = 2;
            break;
        case 1:
            b.passes = {Pass::BloomBright, Pass::BloomBlur, Pass::Tonemap, Pass::Sharpen, Pass::Fxaa};
            b.half_res_ssao = true;
            b.blur_iterations = 1;
            break;
        default:
            b.passes = {Pass::Tonemap, Pass::Sharpen};
            b.half_res_ssao = true;
            b.blur_iterations = 0;
            break;
    }
    return b;
}

const char* pass_name(Pass p) {
    switch (p) {
        case Pass::BloomBright: return "bloom_bright";
        case Pass::BloomBlur: return "bloom_blur";
        case Pass::Ssao: return "ssao";
        case Pass::Tonemap: return "tonemap";
        case Pass::Sharpen: return "sharpen";
        case Pass::Fxaa: return "fxaa";
        case Pass::Grade: return "grade";
        case Pass::Vignette: return "vignette";
    }
    return "?";
}

const char* vertex_shader() { return kVertex; }

const char* fragment_shader(Pass p) {
    switch (p) {
        case Pass::BloomBright: return kBloomBright;
        case Pass::BloomBlur: return kBloomBlur;
        case Pass::Ssao: return kSsao;
        case Pass::Tonemap: return kTonemap;
        case Pass::Sharpen: return kSharpen;
        case Pass::Fxaa: return kFxaa;
        case Pass::Grade: return kGrade;
        case Pass::Vignette: return kVignette;
    }
    return kTonemap;
}

bool post_available() {
#if defined(GINGER_HAVE_GLES)
    return true;
#else
    return false;
#endif
}

// ---------------------------------------------------------------------------
// GL implementation (only when built with a GLES backend).
// ---------------------------------------------------------------------------
struct PostProcess::Impl {
    bool ready = false;
    std::array<unsigned, 8> programs{};
};

PostProcess::PostProcess() : impl_(new Impl()) {}
PostProcess::~PostProcess() {
    shutdown();
    delete impl_;
}

#if defined(GINGER_HAVE_GLES)
#include <GLES3/gl3.h>

namespace {
unsigned compile(GLenum type, const char* src) {
    unsigned s = glCreateShader(type);
    glShaderSource(s, 1, &src, nullptr);
    glCompileShader(s);
    GLint ok = 0;
    glGetShaderiv(s, GL_COMPILE_STATUS, &ok);
    if (!ok) {
        char log[512];
        glGetShaderInfoLog(s, sizeof(log), nullptr, log);
        glDeleteShader(s);
        return 0;
    }
    return s;
}

unsigned link(const char* vs, const char* fs) {
    unsigned v = compile(GL_VERTEX_SHADER, vs);
    unsigned f = compile(GL_FRAGMENT_SHADER, fs);
    if (!v || !f) return 0;
    unsigned p = glCreateProgram();
    glAttachShader(p, v);
    glAttachShader(p, f);
    glLinkProgram(p);
    glDeleteShader(v);
    glDeleteShader(f);
    GLint ok = 0;
    glGetProgramiv(p, GL_LINK_STATUS, &ok);
    return ok ? p : 0;
}
}  // namespace

bool PostProcess::init() {
    if (impl_->ready) return true;
    bool ok = true;
    for (int i = 0; i < static_cast<int>(Pass::Vignette) + 1; ++i) {
        impl_->programs[i] = link(kVertex, fragment_shader(static_cast<Pass>(i)));
        if (!impl_->programs[i]) ok = false;
    }
    impl_->ready = ok;
    return ok;
}

void PostProcess::shutdown() {
    for (auto& p : impl_->programs) {
        if (p) {
            glDeleteProgram(p);
            p = 0;
        }
    }
    impl_->ready = false;
}

void PostProcess::pass(Pass p, unsigned input_tex, unsigned target_fbo, int width, int height, float param) {
    if (!impl_->ready) return;
    unsigned prog = impl_->programs[static_cast<int>(p)];
    if (!prog) return;
    glBindFramebuffer(GL_FRAMEBUFFER, target_fbo);
    glViewport(0, 0, width, height);
    glUseProgram(prog);
    glActiveTexture(GL_TEXTURE0);
    glBindTexture(GL_TEXTURE_2D, input_tex);
    glUniform1i(glGetUniformLocation(prog, "uScene"), 0);
    glUniform1f(glGetUniformLocation(prog, "uThreshold"), 0.75f);
    glUniform1f(glGetUniformLocation(prog, "uAmount"), param);
    glDrawArrays(GL_TRIANGLES, 0, 3);
}

int PostProcess::render(const Budget& budget, unsigned scene_tex, unsigned final_fbo, int width, int height) {
    if (!impl_->ready) return 0;
    int drawn = 0;
    unsigned tex = scene_tex;
    for (Pass p : budget.passes) {
        pass(p, tex, final_fbo, width, height, 1.0f);
        ++drawn;
    }
    return drawn;
}

#else  // no GL

bool PostProcess::init() { return false; }
void PostProcess::shutdown() {}
void PostProcess::pass(Pass, unsigned, unsigned, int, int, float) {}
int PostProcess::render(const Budget&, unsigned, unsigned, int, int) { return 0; }

#endif

}  // namespace ginger::gfx
