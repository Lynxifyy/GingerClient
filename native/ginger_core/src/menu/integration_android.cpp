// Glue between a GLES3 render loop and the Ginger mod menu.
// Call GingerMenu_Frame() every frame from wherever the swap is hooked (eglSwapBuffers).
//
// Robustness notes:
//  - Touch events arrive on Android's input thread and are queued, never fed to ImGui
//    from that thread.
//  - Every EGL call is checked: no current display/surface means no frame, not a crash.
//  - A new display or surface (app resumed, window recreated) rebuilds the ImGui and blur
//    state instead of drawing into the previous context's objects.
#include <jni.h>
#include <EGL/egl.h>
#include <android/log.h>
#include <atomic>
#include "imgui.h"
#include "imgui_impl_android.h"
#include "imgui_impl_opengl3.h"
#include "ginger_menu.h"
#include "ginger_blur.h"
#include "touch_queue.h"

namespace {

constexpr const char* kTag = "GingerMenu";

bool g_init = false;
EGLDisplay g_display = EGL_NO_DISPLAY;
EGLSurface g_surface = EGL_NO_SURFACE;
// Handles are addresses: after the app is backgrounded Android can free a surface and hand
// the same pointer back for a new one. Matching the context too turns that into a rebuild
// instead of drawing ImGui objects owned by a destroyed context.
EGLContext g_context = EGL_NO_CONTEXT;
ginger::TouchQueue g_touches(64);

void ResetBackend() {
    if (!g_init) return;
    ImGui_ImplOpenGL3_Shutdown();
    ImGui_ImplAndroid_Shutdown();
    ImGui::DestroyContext();
    ginger::Blur::Shutdown();
    g_init = false;
    g_display = EGL_NO_DISPLAY;
    g_surface = EGL_NO_SURFACE;
    g_context = EGL_NO_CONTEXT;
}

bool EnsureContext(EGLDisplay display, EGLSurface surface, EGLContext context) {
    if (g_init && display == g_display && surface == g_surface && context == g_context) return true;
    ResetBackend();
    if (ImGui::CreateContext() == nullptr) {
        __android_log_print(ANDROID_LOG_ERROR, kTag, "ImGui::CreateContext failed");
        return false;
    }
    ImGuiIO& io = ImGui::GetIO();
    io.Fonts->AddFontDefault();
    io.FontGlobalScale = 1.6f; // phone density
    if (!ImGui_ImplAndroid_Init(nullptr)) {
        __android_log_print(ANDROID_LOG_ERROR, kTag, "ImGui_ImplAndroid_Init failed");
        ImGui::DestroyContext();
        return false;
    }
    if (!ImGui_ImplOpenGL3_Init("#version 300 es")) {
        __android_log_print(ANDROID_LOG_ERROR, kTag, "ImGui_ImplOpenGL3_Init failed");
        ImGui_ImplAndroid_Shutdown();
        ImGui::DestroyContext();
        return false;
    }
    ginger::Init();
    g_init = true;
    g_display = display;
    g_surface = surface;
    g_context = context;
    return true;
}

void ApplyTouch(const ginger::TouchEvent& e) {
    ImGuiIO& io = ImGui::GetIO();
    // One pointer drives the menu cursor; a second finger is ignored rather than
    // teleporting the cursor between fingers.
    if (e.pointer != 0) return;
    // Cancel is also synthesised when the menu is closed from the Kotlin side, so it must
    // release the button without dragging the cursor to whatever coordinates it carries.
    if (e.kind != ginger::TouchEvent::Cancel) io.AddMousePosEvent(e.x, e.y);
    switch (e.kind) {
        case ginger::TouchEvent::Down: io.AddMouseButtonEvent(0, true); break;
        case ginger::TouchEvent::Up:
        case ginger::TouchEvent::Cancel: io.AddMouseButtonEvent(0, false); break;
        default: break;
    }
}

} // namespace

extern "C" void GingerMenu_Frame() {
    EGLDisplay display = eglGetCurrentDisplay();
    if (display == EGL_NO_DISPLAY) return;
    EGLSurface surface = eglGetCurrentSurface(EGL_DRAW);
    if (surface == EGL_NO_SURFACE) return;
    EGLContext context = eglGetCurrentContext();
    if (context == EGL_NO_CONTEXT) return;

    EGLint width = 0, height = 0;
    if (eglQuerySurface(display, surface, EGL_WIDTH, &width) != EGL_TRUE) return;
    if (eglQuerySurface(display, surface, EGL_HEIGHT, &height) != EGL_TRUE) return;
    if (width <= 0 || height <= 0) return;

    if (!EnsureContext(display, surface, context)) return;

    const auto touches = g_touches.drain();
    for (const auto& touch : touches) ApplyTouch(touch);

    ImGuiIO& io = ImGui::GetIO();
    io.DisplaySize = ImVec2(static_cast<float>(width), static_cast<float>(height));
    ImGui_ImplAndroid_NewFrame();
    // The blur is read only by the open panel, and it is five full-screen passes plus a
    // backbuffer copy: paying it while the menu is closed (the normal case) costs the
    // frames this client exists to protect.
    if (ginger::MenuVisible()) ginger::Blur::Capture(width, height);
    ImGui_ImplOpenGL3_NewFrame();
    ImGui::NewFrame();
    ginger::Render(static_cast<float>(width), static_cast<float>(height));
    ImGui::Render();
    ImGui_ImplOpenGL3_RenderDrawData(ImGui::GetDrawData());
}

// Any thread. Queued for the next frame.
extern "C" JNIEXPORT void JNICALL
Java_com_ginger_client_NativeMenu_nativeTouch(JNIEnv*, jclass, jint action, jint pointer, jfloat x, jfloat y) {
    ginger::TouchEvent event;
    switch (action & 0xFF) { // MotionEvent.getActionMasked()
        case 0: event.kind = ginger::TouchEvent::Down; break;
        case 1: event.kind = ginger::TouchEvent::Up; break;
        case 2: event.kind = ginger::TouchEvent::Move; break;
        case 3: event.kind = ginger::TouchEvent::Cancel; break;
        default: return; // ACTION_OUTSIDE / hover: nothing ImGui needs
    }
    event.pointer = pointer;
    event.x = x;
    event.y = y;
    g_touches.push(event);
}

extern "C" JNIEXPORT void JNICALL
Java_com_ginger_client_NativeMenu_legacyTouch(JNIEnv* env, jclass clazz, jint action, jfloat x, jfloat y) {
    Java_com_ginger_client_NativeMenu_nativeTouch(env, clazz, action, 0, x, y);
}

extern "C" JNIEXPORT void JNICALL
Java_com_ginger_client_NativeMenu_nativeSetOpen(JNIEnv*, jclass, jboolean open) {
    ginger::SetOpen(open == JNI_TRUE);
    if (open != JNI_TRUE) {
        // Closing from the overlay button can land between a queued Down and its Up, which
        // used to leave ImGui with a button held down for the rest of the process.
        ginger::TouchEvent release;
        release.kind = ginger::TouchEvent::Cancel;
        g_touches.push(release);
    }
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_ginger_client_NativeMenu_nativeIsOpen(JNIEnv*, jclass) {
    return ginger::IsOpen() ? JNI_TRUE : JNI_FALSE;
}
