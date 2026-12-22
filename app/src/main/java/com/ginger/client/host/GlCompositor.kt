package com.ginger.client.host

import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES30
import android.view.Surface
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Real GLES3 compositor for the virtual display.
 *
 * The VirtualDisplay renders into a SurfaceTexture instead of the view. A render
 * thread samples that external texture into an RGBA FBO, applies the shader
 * (ACES tonemap, sharpen, saturation, vignette), and presents it on the
 * SurfaceView's EGL window surface. If EGL or shader compilation fails, [start]
 * returns null and RobloxHost falls back to the direct surface path.
 */
internal class GlCompositor {
    private var displaySizeW = 0
    private var displaySizeH = 0

    @Volatile private var running = false
    @Volatile private var viewSurface: Surface? = null
    @Volatile private var texture: SurfaceTexture? = null
    private var thread: Thread? = null

    private var eglDisplay: EGLDisplay? = null
    private var eglConfig: EGLConfig? = null
    private var eglContext: EGLContext? = null
    private var eglPbuffer: EGLSurface? = null
    private var eglWindow: EGLSurface? = null
    private var windowTarget: Surface? = null
    private var externalProgram = 0
    private var postProgram = 0
    private var fbo = 0
    private var fboTexture = 0
    private var vao = 0
    private var externalTex = 0
    private var uExternal = -1
    private var uScene = -1
    private var uTexel = -1
    private var uSharpen = -1
    private var uSat = -1
    private var uVignette = -1
    private var uExposure = -1
    private var uFxaa = -1

    @Volatile private var sharpen = 0.35f
    @Volatile private var saturation = 1.12f
    @Volatile private var vignette = 1f
    @Volatile private var exposure = 1.05f
    @Volatile private var fxaa = 0f

    /** Real GPU grade applied to every composited frame. */
    fun setGrade(sharp: Float, sat: Float, vig: Float, exp: Float, aa: Boolean) {
        sharpen = sharp.coerceIn(0f, 1.5f)
        saturation = sat.coerceIn(0.5f, 2f)
        vignette = vig.coerceIn(0f, 1f)
        exposure = exp.coerceIn(0.5f, 2f)
        fxaa = if (aa) 1f else 0f
    }

    fun start(w: Int, h: Int): Surface? {
        if (running) return null
        displaySizeW = w; displaySizeH = h
        running = true
        val ready = CountDownLatch(1)
        thread = Thread({ loop(ready) }, "ginger-gl").apply { isDaemon = true; start() }
        if (!ready.await(6, TimeUnit.SECONDS)) {
            running = false
            thread?.interrupt()
            return null
        }
        return texture?.let { Surface(it) }
    }

    fun attach(surface: Surface?) { viewSurface = surface }

    fun stop() {
        running = false
        thread?.join(2000)
        thread = null
        texture?.release()
        texture = null
        viewSurface = null
    }

    private fun loop(ready: CountDownLatch) {
        try {
            initEgl()
            externalTex = createExternalTexture()
            val st = SurfaceTexture(externalTex)
            st.setDefaultBufferSize(displaySizeW, displaySizeH)
            texture = st
            externalProgram = program(VERTEX, EXTERNAL_FRAGMENT)
            postProgram = program(VERTEX, POST_FRAGMENT)
            if (externalProgram == 0 || postProgram == 0) throw IllegalStateException("shader link failed")
            uExternal = GLES30.glGetUniformLocation(externalProgram, "uTex")
            uScene = GLES30.glGetUniformLocation(postProgram, "uScene")
            uTexel = GLES30.glGetUniformLocation(postProgram, "uTexel")
            uSharpen = GLES30.glGetUniformLocation(postProgram, "uSharpen")
            uSat = GLES30.glGetUniformLocation(postProgram, "uSat")
            uVignette = GLES30.glGetUniformLocation(postProgram, "uVignette")
            uExposure = GLES30.glGetUniformLocation(postProgram, "uExposure")
            uFxaa = GLES30.glGetUniformLocation(postProgram, "uFxaa")
            val vaoHandle = IntArray(1)
            GLES30.glGenVertexArrays(1, vaoHandle, 0)
            vao = vaoHandle[0]
            createFbo(displaySizeW, displaySizeH)
            ready.countDown()
            while (running) {
                val target = viewSurface
                if (target != null && target != windowTarget) {
                    destroyWindow()
                    eglWindow = EGL14.eglCreateWindowSurface(
                        eglDisplay, eglConfig, target,
                        intArrayOf(EGL14.EGL_NONE), 0,
                    )
                    windowTarget = target
                }
                if (eglWindow == null && eglPbuffer == null) break
                makeCurrent(eglWindow ?: eglPbuffer)
                draw()
                val win = eglWindow
                if (win != null && win != EGL14.EGL_NO_SURFACE) EGL14.eglSwapBuffers(eglDisplay, win)
                Thread.sleep(8)
            }
        } catch (_: Throwable) {
            ready.countDown()
            running = false
        } finally {
            running = false
            texture?.release()
            texture = null
            destroyWindow()
            if (fbo != 0) GLES30.glDeleteFramebuffers(1, intArrayOf(fbo), 0)
            if (fboTexture != 0) GLES30.glDeleteTextures(1, intArrayOf(fboTexture), 0)
            if (externalTex != 0) GLES30.glDeleteTextures(1, intArrayOf(externalTex), 0)
            if (externalProgram != 0) GLES30.glDeleteProgram(externalProgram)
            if (postProgram != 0) GLES30.glDeleteProgram(postProgram)
            if (vao != 0) GLES30.glDeleteVertexArrays(1, intArrayOf(vao), 0)
            releaseEgl()
        }
    }

    private fun initEgl() {
        val d = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        if (d == EGL14.EGL_NO_DISPLAY) throw IllegalStateException("no EGL display")
        val version = IntArray(2)
        if (!EGL14.eglInitialize(d, version, 0, version, 1)) throw IllegalStateException("eglInitialize")
        eglDisplay = d
        val configs = arrayOfNulls<EGLConfig>(1)
        val n = IntArray(1)
        val attrs = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, 0x40, // EGL_OPENGL_ES3_BIT
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_NONE,
        )
        if (!EGL14.eglChooseConfig(d, attrs, 0, configs, 0, 1, n, 0) || n[0] == 0) throw IllegalStateException("no EGL config")
        eglConfig = configs[0]
        eglContext = EGL14.eglCreateContext(
            d, eglConfig, EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0,
        )
        if (eglContext == null || eglContext == EGL14.EGL_NO_CONTEXT) throw IllegalStateException("no EGL context")
        eglPbuffer = EGL14.eglCreatePbufferSurface(
            d, eglConfig,
            intArrayOf(EGL14.EGL_WIDTH, 16, EGL14.EGL_HEIGHT, 16, EGL14.EGL_NONE), 0,
        )
        makeCurrent(eglPbuffer)
    }

    private fun makeCurrent(surface: EGLSurface?) {
        if (surface == null) return
        EGL14.eglMakeCurrent(eglDisplay, surface, surface, eglContext)
    }

    private fun destroyWindow() {
        val win = eglWindow ?: return
        if (win != EGL14.EGL_NO_SURFACE) {
            EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(eglDisplay, win)
        }
        eglWindow = null
        windowTarget = null
    }

    private fun releaseEgl() {
        val d = eglDisplay ?: return
        EGL14.eglMakeCurrent(d, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        eglPbuffer?.let { EGL14.eglDestroySurface(d, it) }
        eglContext?.let { EGL14.eglDestroyContext(d, it) }
        EGL14.eglTerminate(d)
        eglDisplay = null
    }

    private fun createExternalTexture(): Int {
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, ids[0])
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        return ids[0]
    }

    private fun createFbo(w: Int, h: Int) {
        if (fbo != 0) GLES30.glDeleteFramebuffers(1, intArrayOf(fbo), 0)
        if (fboTexture != 0) GLES30.glDeleteTextures(1, intArrayOf(fboTexture), 0)
        val tex = IntArray(1)
        GLES30.glGenTextures(1, tex, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex[0])
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA, w, h, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        val f = IntArray(1)
        GLES30.glGenFramebuffers(1, f, 0)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, f[0])
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, tex[0], 0)
        if (GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) != GLES30.GL_FRAMEBUFFER_COMPLETE) {
            throw IllegalStateException("FBO incomplete")
        }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        fbo = f[0]; fboTexture = tex[0]
    }

    private fun draw() {
        val st = texture ?: return
        try { st.updateTexImage() } catch (_: Throwable) { return }
        GLES30.glBindVertexArray(vao)

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
        GLES30.glViewport(0, 0, displaySizeW, displaySizeH)
        GLES30.glUseProgram(externalProgram)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, externalTex)
        GLES30.glUniform1i(uExternal, 0)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        val win = eglWindow
        val vw = if (win != null) query(win, EGL14.EGL_WIDTH).coerceAtLeast(1) else displaySizeW
        val vh = if (win != null) query(win, EGL14.EGL_HEIGHT).coerceAtLeast(1) else displaySizeH
        GLES30.glViewport(0, 0, vw, vh)
        GLES30.glUseProgram(postProgram)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, fboTexture)
        GLES30.glUniform1i(uScene, 0)
        GLES30.glUniform2f(uTexel, 1f / displaySizeW, 1f / displaySizeH)
        GLES30.glUniform1f(uSharpen, sharpen)
        GLES30.glUniform1f(uSat, saturation)
        GLES30.glUniform1f(uVignette, vignette)
        GLES30.glUniform1f(uExposure, exposure)
        GLES30.glUniform1f(uFxaa, fxaa)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
    }

    private fun query(surface: EGLSurface, what: Int): Int {
        val out = IntArray(1)
        EGL14.eglQuerySurface(eglDisplay, surface, what, out, 0)
        return out[0]
    }

    private fun program(vertex: String, fragment: String): Int {
        val v = shader(GLES30.GL_VERTEX_SHADER, vertex)
        val f = shader(GLES30.GL_FRAGMENT_SHADER, fragment)
        if (v == 0 || f == 0) return 0
        val p = GLES30.glCreateProgram()
        GLES30.glAttachShader(p, v)
        GLES30.glAttachShader(p, f)
        GLES30.glLinkProgram(p)
        GLES30.glDeleteShader(v); GLES30.glDeleteShader(f)
        val ok = IntArray(1)
        GLES30.glGetProgramiv(p, GLES30.GL_LINK_STATUS, ok, 0)
        return if (ok[0] == GLES30.GL_TRUE) p else 0
    }

    private fun shader(type: Int, src: String): Int {
        val s = GLES30.glCreateShader(type)
        GLES30.glShaderSource(s, src)
        GLES30.glCompileShader(s)
        val ok = IntArray(1)
        GLES30.glGetShaderiv(s, GLES30.GL_COMPILE_STATUS, ok, 0)
        if (ok[0] != GLES30.GL_TRUE) { GLES30.glDeleteShader(s); return 0 }
        return s
    }

    private companion object {
        const val VERTEX = """#version 300 es
out vec2 vUv;
void main() {
    vec2 p = vec2((gl_VertexID << 1) & 2, gl_VertexID & 2);
    vUv = p;
    gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0);
}"""

        const val EXTERNAL_FRAGMENT = """#version 300 es
#extension GL_OES_EGL_image_external_essl3 : require
precision mediump float;
uniform samplerExternalOES uTex;
in vec2 vUv;
out vec4 o;
void main() { o = texture(uTex, vUv); }"""

        const val POST_FRAGMENT = """#version 300 es
precision highp float;
uniform sampler2D uScene;
uniform vec2 uTexel;
uniform float uSharpen;
uniform float uSat;
uniform float uVignette;
uniform float uExposure;
uniform float uFxaa;
in vec2 vUv;
out vec4 o;
vec3 aces(vec3 x) {
    const float a = 2.51, b = 0.03, c = 2.43, d = 0.59, e = 0.14;
    return clamp((x * (a * x + b)) / (x * (c * x + d) + e), 0.0, 1.0);
}
void main() {
    vec3 c = texture(uScene, vUv).rgb;
    vec3 n = texture(uScene, vUv + vec2(0.0, -uTexel.y)).rgb;
    vec3 s = texture(uScene, vUv + vec2(0.0,  uTexel.y)).rgb;
    vec3 e = texture(uScene, vUv + vec2( uTexel.x, 0.0)).rgb;
    vec3 w = texture(uScene, vUv - vec2( uTexel.x, 0.0)).rgb;
    if (uFxaa > 0.5) {
        c = mix(c, (n + s + e + w + c * 2.0) / 6.0, 0.45);
    }
    c = clamp(c + (c - (n + s + e + w) * 0.25) * uSharpen, 0.0, 1.0);
    c = aces(c * uExposure);
    float l = dot(c, vec3(0.299, 0.587, 0.114));
    c = mix(vec3(l), c, uSat);
    float v = smoothstep(0.92, 0.32, length(vUv - 0.5));
    c *= mix(1.0 - 0.18 * uVignette, 1.0, v);
    o = vec4(c, 1.0);
}"""
    }
}
