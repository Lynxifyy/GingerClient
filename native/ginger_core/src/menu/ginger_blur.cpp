#include "ginger_blur.h"
#include <GLES3/gl3.h>

namespace ginger::Blur {
namespace {
constexpr int kLevels = 3;
GLuint src = 0, tex[kLevels] = {}, fbo[kLevels] = {}, progDown = 0, progUp = 0, vao = 0;
int W = 0, H = 0, lw[kLevels], lh[kLevels];

const char* kVS = R"(#version 300 es
out vec2 uv;
void main(){ vec2 p = vec2((gl_VertexID<<1)&2, gl_VertexID&2); uv = p; gl_Position = vec4(p*2.0-1.0, 0.0, 1.0); })";
const char* kDown = R"(#version 300 es
precision mediump float; in vec2 uv; out vec4 o; uniform sampler2D t; uniform vec2 hp;
void main(){ vec4 s = texture(t,uv)*4.0;
 s += texture(t,uv+vec2(-hp.x,-hp.y)); s += texture(t,uv+vec2(hp.x,-hp.y));
 s += texture(t,uv+vec2(-hp.x,hp.y));  s += texture(t,uv+vec2(hp.x,hp.y)); o = s/8.0; })";
const char* kUp = R"(#version 300 es
precision mediump float; in vec2 uv; out vec4 o; uniform sampler2D t; uniform vec2 hp;
void main(){ vec4 s = texture(t,uv+vec2(-hp.x*2.0,0.0)); s += texture(t,uv+vec2(-hp.x,hp.y))*2.0;
 s += texture(t,uv+vec2(0.0,hp.y*2.0)); s += texture(t,uv+vec2(hp.x,hp.y))*2.0;
 s += texture(t,uv+vec2(hp.x*2.0,0.0)); s += texture(t,uv+vec2(hp.x,-hp.y))*2.0;
 s += texture(t,uv+vec2(0.0,-hp.y*2.0)); s += texture(t,uv+vec2(-hp.x,-hp.y))*2.0; o = vec4((s/12.0).rgb,1.0); })";

GLuint Compile(const char* fs) {
    auto mk = [](GLenum t, const char* s) { GLuint h = glCreateShader(t); glShaderSource(h, 1, &s, nullptr); glCompileShader(h); return h; };
    GLuint v = mk(GL_VERTEX_SHADER, kVS), f = mk(GL_FRAGMENT_SHADER, fs), p = glCreateProgram();
    glAttachShader(p, v); glAttachShader(p, f); glLinkProgram(p); glDeleteShader(v); glDeleteShader(f); return p;
}
GLuint MakeTex(int w, int h) {
    GLuint t; glGenTextures(1, &t); glBindTexture(GL_TEXTURE_2D, t);
    glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, w, h, 0, GL_RGBA, GL_UNSIGNED_BYTE, nullptr);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
    return t;
}
void Pass(GLuint prog, GLuint from, int fw, int fh, int target, float offset) {
    glBindFramebuffer(GL_FRAMEBUFFER, fbo[target]); glViewport(0, 0, lw[target], lh[target]);
    glUseProgram(prog); glBindTexture(GL_TEXTURE_2D, from);
    glUniform1i(glGetUniformLocation(prog, "t"), 0);
    glUniform2f(glGetUniformLocation(prog, "hp"), 0.5f / fw * offset, 0.5f / fh * offset);
    glDrawArrays(GL_TRIANGLES, 0, 3);
}
} // namespace

bool Init(int w, int h) {
    Shutdown(); W = w; H = h; if (w < 16 || h < 16) return false;
    progDown = Compile(kDown); progUp = Compile(kUp); glGenVertexArrays(1, &vao);
    src = MakeTex(w, h);
    for (int i = 0; i < kLevels; i++) {
        lw[i] = w >> (i + 1); lh[i] = h >> (i + 1); if (lw[i] < 1) lw[i] = 1; if (lh[i] < 1) lh[i] = 1;
        tex[i] = MakeTex(lw[i], lh[i]); glGenFramebuffers(1, &fbo[i]);
        glBindFramebuffer(GL_FRAMEBUFFER, fbo[i]); glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, tex[i], 0);
    }
    return true;
}

void Capture(int w, int h) {
    if (w != W || h != H) { if (!Init(w, h)) return; }
    // save the game's GL state we touch
    GLint fb0, vp[4], prog, tex0, vao0, active; GLboolean blend, depth, scissor, cull;
    glGetIntegerv(GL_FRAMEBUFFER_BINDING, &fb0); glGetIntegerv(GL_VIEWPORT, vp); glGetIntegerv(GL_CURRENT_PROGRAM, &prog);
    glGetIntegerv(GL_ACTIVE_TEXTURE, &active); glActiveTexture(GL_TEXTURE0); glGetIntegerv(GL_TEXTURE_BINDING_2D, &tex0);
    glGetIntegerv(GL_VERTEX_ARRAY_BINDING, &vao0);
    blend = glIsEnabled(GL_BLEND); depth = glIsEnabled(GL_DEPTH_TEST); scissor = glIsEnabled(GL_SCISSOR_TEST); cull = glIsEnabled(GL_CULL_FACE);
    glDisable(GL_BLEND); glDisable(GL_DEPTH_TEST); glDisable(GL_SCISSOR_TEST); glDisable(GL_CULL_FACE);

    glBindFramebuffer(GL_FRAMEBUFFER, fb0 == 0 ? 0 : fb0);
    glBindTexture(GL_TEXTURE_2D, src); glCopyTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, 0, 0, w, h);
    glBindVertexArray(vao);
    Pass(progDown, src, W, H, 0, 1.0f);
    Pass(progDown, tex[0], lw[0], lh[0], 1, 1.0f);
    Pass(progDown, tex[1], lw[1], lh[1], 2, 1.0f);
    Pass(progUp, tex[2], lw[2], lh[2], 1, 1.0f);
    Pass(progUp, tex[1], lw[1], lh[1], 0, 1.0f);

    // restore
    glBindFramebuffer(GL_FRAMEBUFFER, fb0); glViewport(vp[0], vp[1], vp[2], vp[3]); glUseProgram(prog);
    glBindTexture(GL_TEXTURE_2D, tex0); glActiveTexture(active); glBindVertexArray(vao0);
    if (blend) glEnable(GL_BLEND); if (depth) glEnable(GL_DEPTH_TEST); if (scissor) glEnable(GL_SCISSOR_TEST); if (cull) glEnable(GL_CULL_FACE);
}

unsigned int Texture() { return tex[0]; }

void Shutdown() {
    for (int i = 0; i < kLevels; i++) { if (tex[i]) glDeleteTextures(1, &tex[i]); if (fbo[i]) glDeleteFramebuffers(1, &fbo[i]); tex[i] = fbo[i] = 0; }
    if (src) glDeleteTextures(1, &src); if (progDown) glDeleteProgram(progDown); if (progUp) glDeleteProgram(progUp);
    if (vao) glDeleteVertexArrays(1, &vao); src = progDown = progUp = vao = 0; W = H = 0;
}
} // namespace ginger::Blur
