#pragma once
// Ginger mod menu: flat dark Dear ImGui overlay. 3-column module grid, 4 tabs.
struct ImGuiIO;
namespace ginger {
    void Init();                         // call once after ImGui::CreateContext()
    void Render(float displayW, float displayH);  // call between ImGui::NewFrame() and ImGui::Render()
    void SetOpen(bool open);
    bool IsOpen();
    // True while the menu is open or still animating out: the only time the backdrop
    // blur is read. `GingerMenu_Frame` uses it to skip the five full-screen blur passes.
    bool MenuVisible();
    bool SaveConfig(const char* path);
    bool LoadConfig(const char* path);
}
