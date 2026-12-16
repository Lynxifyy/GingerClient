#pragma once
// Real backdrop blur for the glass panels (dual-Kawase, OpenGL ES 3).
// Call Blur::Capture() once per frame AFTER the game has drawn and BEFORE ImGui renders.
// The menu then draws Blur::Texture() inside its rounded panels with AddImageRounded.
namespace ginger::Blur {
    bool Init(int width, int height);
    void Capture(int width, int height);   // copies the backbuffer and blurs it
    unsigned int Texture();                // blurred result, 0 if unavailable
    void Shutdown();
}
