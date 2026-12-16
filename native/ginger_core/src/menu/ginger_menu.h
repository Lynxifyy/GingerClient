#pragma once
// Ginger mod menu: glassmorphic Dear ImGui overlay. 3-column module grid, 4 tabs.
struct ImGuiIO;
namespace ginger {
    void Init();                         // call once after ImGui::CreateContext()
    void Render(float displayW, float displayH);  // call between ImGui::NewFrame() and ImGui::Render()
    void SetOpen(bool open);
    bool IsOpen();
    bool SaveConfig(const char* path);
    bool LoadConfig(const char* path);
}
