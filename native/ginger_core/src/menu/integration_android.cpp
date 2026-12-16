// Minimal glue showing how the menu plugs into a GLES3 Android render loop.
// Call GingerMenu_Frame() every frame from wherever you hook the game's swap (eglSwapBuffers or similar).
#include <jni.h>
#include <EGL/egl.h>
#include "imgui.h"
#include "imgui_impl_android.h"
#include "imgui_impl_opengl3.h"
#include "ginger_menu.h"
#include "ginger_blur.h"

static bool g_init = false;

extern "C" void GingerMenu_Frame() {
    EGLDisplay d = eglGetCurrentDisplay(); EGLSurface s = eglGetCurrentSurface(EGL_DRAW);
    EGLint w = 0, h = 0; eglQuerySurface(d, s, EGL_WIDTH, &w); eglQuerySurface(d, s, EGL_HEIGHT, &h);
    if (w <= 0 || h <= 0) return;

    if (!g_init) {
        ImGui::CreateContext();
        ImGuiIO& io = ImGui::GetIO();
        io.Fonts->AddFontDefault();               // replace with AddFontFromFileTTF for a nicer face
        io.FontGlobalScale = 1.6f;                // phone density
        ImGui_ImplAndroid_Init(nullptr);
        ImGui_ImplOpenGL3_Init("#version 300 es");
        ginger::Init();
        g_init = true;
    }
    ginger::Blur::Capture(w, h);                  // blur the game frame for the glass panels
    ImGui_ImplOpenGL3_NewFrame();
    ImGui::GetIO().DisplaySize = ImVec2((float)w, (float)h);
    ImGui::NewFrame();
    ginger::Render((float)w, (float)h);
    ImGui::Render();
    ImGui_ImplOpenGL3_RenderDrawData(ImGui::GetDrawData());
}

// Forward touches from your Activity / SurfaceView: NativeMenu.onTouch(action, x, y)
extern "C" JNIEXPORT void JNICALL Java_com_ginger_client_NativeMenu_onTouch(JNIEnv*, jclass, jint action, jfloat x, jfloat y) {
    if (!g_init) return;
    ImGuiIO& io = ImGui::GetIO();
    io.AddMousePosEvent(x, y);
    if (action == 0) io.AddMouseButtonEvent(0, true);                 // ACTION_DOWN
    if (action == 1 || action == 3) io.AddMouseButtonEvent(0, false); // UP / CANCEL
}

extern "C" JNIEXPORT void JNICALL Java_com_ginger_client_NativeMenu_setOpen(JNIEnv*, jclass, jboolean open) { ginger::SetOpen(open); }
