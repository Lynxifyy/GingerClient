#include "ginger_menu.h"
#include "ginger_blur.h"
#include "imgui.h"
#include "imgui_internal.h"
#include <cmath>
#include <cstdio>
#include <vector>
#include <string>

namespace ginger {
namespace {

// ---------- state ----------
struct Setting {
    enum Type { Toggle, Slider, Color, Combo } type;
    const char* name;
    bool b = false;
    float f = 0, mn = 0, mx = 1; const char* fmt = "%.0f";
    float col[4] = {1.f, 0.54f, 0.24f, 1.f};
    int sel = 0; std::vector<const char*> items;
};
struct Module { const char* name; const char* desc; bool on = false; std::vector<Setting> s; };
struct Tab { const char* name; std::vector<Module> mods; };

static Setting Tog(const char* n, bool v = false) { Setting s{Setting::Toggle, n}; s.b = v; return s; }
static Setting Sld(const char* n, float v, float a, float b, const char* fmt = "%.0f") { Setting s{Setting::Slider, n}; s.f = v; s.mn = a; s.mx = b; s.fmt = fmt; return s; }
static Setting Col(const char* n, float r, float g, float b) { Setting s{Setting::Color, n}; s.col[0] = r; s.col[1] = g; s.col[2] = b; return s; }
static Setting Cmb(const char* n, std::vector<const char*> it) { Setting s{Setting::Combo, n}; s.items = it; return s; }

std::vector<Tab> g_tabs;
int   g_tab = 0;
bool  g_open = true;
float g_accent[4] = {1.f, 0.54f, 0.24f, 1.f};
float g_animSpeed = 1.f, g_tint = 0.55f;
bool  g_blur = true;

void Build() {
    g_tabs = {
      {"Player", {
        {"Speed", "Move faster on the ground", false, {Sld("Walk speed", 32, 16, 120), Tog("Smooth ramp", true)}},
        {"Jump power", "Higher, floatier jumps", false, {Sld("Power", 70, 50, 200)}},
        {"Infinite jump", "Jump again in mid air", false, {Tog("Hold to float")}},
        {"Fly", "Free movement in any direction", false, {Sld("Speed", 50, 10, 200), Cmb("Mode", {"Camera", "Velocity"})}},
        {"Noclip", "Pass through walls", false, {}},
        {"Auto sprint", "Always run", false, {Sld("Multiplier", 1.4f, 1.f, 3.f, "%.1fx")}},
        {"Anti AFK", "Stay connected when idle", true, {}},
        {"Click teleport", "Tap the world to teleport", false, {Tog("Confirm tap")}},
        {"God stance", "Reduces knockback", false, {Sld("Strength", 60, 0, 100, "%.0f%%")}},
      }},
      {"Visuals", {
        {"ESP boxes", "Outline other players", false, {Col("Color", 1.f, 0.54f, 0.24f), Tog("Fill", false)}},
        {"Name tags", "Names and distance", false, {Sld("Size", 14, 8, 28), Tog("Show health", true)}},
        {"Tracers", "Lines to other players", false, {Col("Color", 0.37f, 0.9f, 0.76f), Cmb("Origin", {"Bottom", "Center", "Top"})}},
        {"Chams", "See players through walls", false, {Col("Color", 1.f, 0.35f, 0.4f), Sld("Opacity", 70, 10, 100, "%.0f%%")}},
        {"FOV", "Wider field of view", false, {Sld("Degrees", 90, 50, 120)}},
        {"Fullbright", "Remove darkness", false, {Sld("Brightness", 2, 0, 5, "%.1f")}},
        {"Crosshair", "Custom center marker", false, {Col("Color", 1.f, 1.f, 1.f), Sld("Size", 10, 4, 30)}},
        {"No fog", "Clear distant haze", false, {}},
        {"Hitbox view", "Show collision boxes", false, {Col("Color", 0.7f, 0.5f, 1.f)}},
      }},
      {"World", {
        {"Gravity", "Change world gravity", false, {Sld("Value", 196, 20, 400)}},
        {"Time of day", "Lock the clock", false, {Sld("Hour", 14, 0, 24, "%.0f:00")}},
        {"Low detail", "Cut effects for speed", false, {Tog("Remove textures"), Tog("No shadows", true)}},
        {"Sky color", "Tint the sky", false, {Col("Color", 0.4f, 0.6f, 1.f)}},
        {"Render distance", "Streaming radius", false, {Sld("Studs", 800, 200, 3000)}},
        {"Particles", "Reduce or remove", false, {Sld("Amount", 50, 0, 100, "%.0f%%")}},
        {"Water", "Clear or hide water", false, {Cmb("Style", {"Clear", "Hidden", "Default"})}},
        {"Ambient", "Ambient light color", false, {Col("Color", 0.8f, 0.7f, 0.6f)}},
        {"Anti lag", "Auto-clean far objects", false, {Sld("Interval", 8, 2, 30, "%.0fs")}},
      }},
      {"Config", {}},
    };
}

// ---------- helpers ----------
float Anim(ImGuiID id, float target, float speed = 14.f) {
    ImGuiStorage* st = ImGui::GetStateStorage();
    float v = st->GetFloat(id, target);
    v += (target - v) * (1.f - expf(-speed * g_animSpeed * ImGui::GetIO().DeltaTime));
    if (fabsf(target - v) < 0.0005f) v = target;
    st->SetFloat(id, v); return v;
}
ImU32 A(float a) { return IM_COL32(255, 255, 255, (int)(255 * a)); }
ImU32 Accent(float a = 1.f) { return ImGui::ColorConvertFloat4ToU32(ImVec4(g_accent[0], g_accent[1], g_accent[2], a)); }
ImU32 Accent2(float a = 1.f) { return ImGui::ColorConvertFloat4ToU32(ImVec4(g_accent[0] * 0.5f + 0.5f, g_accent[1] * 0.5f + 0.5f, g_accent[2] * 0.5f + 0.4f, a)); }
ImU32 Mix(ImU32 a, ImU32 b, float t) { return ImGui::ColorConvertFloat4ToU32(ImLerp(ImGui::ColorConvertU32ToFloat4(a), ImGui::ColorConvertU32ToFloat4(b), t)); }

// Real blurred backdrop clipped to a rounded rect, plus tint, sheen and hairline border.
void Glass(ImDrawList* dl, ImVec2 p0, ImVec2 p1, float r, float strength = 1.f, float alpha = 1.f) {
    ImVec2 ds = ImGui::GetIO().DisplaySize;
    // soft shadow
    for (int i = 6; i >= 1; i--) dl->AddRectFilled(ImVec2(p0.x - i * 3, p0.y - i * 2 + 8), ImVec2(p1.x + i * 3, p1.y + i * 3 + 8), IM_COL32(0, 0, 0, (int)(10 * alpha)), r + i * 3);
    unsigned tex = g_blur ? Blur::Texture() : 0;
    if (tex) dl->AddImageRounded((ImTextureID)(intptr_t)tex, p0, p1, ImVec2(p0.x / ds.x, 1.f - p0.y / ds.y), ImVec2(p1.x / ds.x, 1.f - p1.y / ds.y), IM_COL32(255, 255, 255, (int)(255 * alpha)), r);
    float t = g_tint * strength;
    dl->AddRectFilled(p0, p1, IM_COL32(22, 16, 14, (int)(255 * (tex ? t * 0.55f : 0.92f) * alpha)), r);       // dark tint
    dl->AddRectFilled(p0, p1, Accent((tex ? 0.05f : 0.03f) * alpha), r);                                       // accent haze
    dl->AddRectFilledMultiColor(ImVec2(p0.x + r, p0.y + 1), ImVec2(p1.x - r, p0.y + 44), A(0.10f * alpha), A(0.10f * alpha), A(0.f), A(0.f)); // top sheen
    dl->AddRect(p0, p1, A(0.16f * alpha), r, 0, 1.f);                                                          // border
    dl->AddRect(ImVec2(p0.x + 1, p0.y + 1), ImVec2(p1.x - 1, p1.y - 1), IM_COL32(0, 0, 0, (int)(60 * alpha)), r - 1, 0, 1.f);
}

bool Toggle(const char* id, bool* v, ImVec2 pos) {
    ImGui::SetCursorScreenPos(pos);
    ImGui::InvisibleButton(id, ImVec2(40, 22));
    bool hit = ImGui::IsItemClicked(); if (hit) *v = !*v;
    float p = Anim(ImGui::GetID(id), *v ? 1.f : 0.f, 16.f);
    ImDrawList* dl = ImGui::GetWindowDrawList();
    ImVec2 a = ImGui::GetItemRectMin(), b = ImGui::GetItemRectMax();
    dl->AddRectFilled(a, b, Mix(A(0.12f), Accent(), p), 11.f);
    if (p > 0.01f) dl->AddRectFilled(ImVec2(a.x - 2, a.y - 2), ImVec2(b.x + 2, b.y + 2), Accent(0.18f * p), 13.f);
    float cx = a.x + 11 + 18 * p;
    dl->AddCircleFilled(ImVec2(cx, a.y + 11), 8.5f + 0.8f * p, IM_COL32(255, 255, 255, 245));
    return hit;
}

bool SliderRow(const char* label, float* v, float mn, float mx, const char* fmt, float w) {
    ImDrawList* dl = ImGui::GetWindowDrawList();
    ImVec2 p = ImGui::GetCursorScreenPos();
    char buf[32]; snprintf(buf, sizeof buf, fmt, *v);
    dl->AddText(p, A(0.62f), label);
    ImVec2 ts = ImGui::CalcTextSize(buf); dl->AddText(ImVec2(p.x + w - ts.x, p.y), Accent2(), buf);
    ImGui::SetCursorScreenPos(ImVec2(p.x, p.y + 16));
    ImGui::PushID(label);
    ImGui::InvisibleButton("sl", ImVec2(w, 18));
    bool ch = false;
    if (ImGui::IsItemActive()) { float t = ImClamp((ImGui::GetIO().MousePos.x - p.x) / w, 0.f, 1.f); float nv = mn + t * (mx - mn); if (nv != *v) { *v = nv; ch = true; } }
    float frac = (*v - mn) / (mx - mn);
    float af = Anim(ImGui::GetID("a"), frac, ImGui::IsItemActive() ? 40.f : 16.f);
    float act = Anim(ImGui::GetID("act"), ImGui::IsItemActive() ? 1.f : 0.f, 18.f);
    float y = p.y + 16 + 9;
    dl->AddRectFilled(ImVec2(p.x, y - 3), ImVec2(p.x + w, y + 3), A(0.12f), 3.f);
    dl->AddRectFilledMultiColor(ImVec2(p.x, y - 3), ImVec2(p.x + w * af, y + 3), Accent(), Accent2(), Accent2(), Accent());
    dl->AddCircleFilled(ImVec2(p.x + w * af, y), 6.5f + 2.f * act, Accent(0.25f + 0.2f * act), 24);
    dl->AddCircleFilled(ImVec2(p.x + w * af, y), 5.5f + 1.f * act, IM_COL32(255, 255, 255, 255), 24);
    ImGui::PopID();
    ImGui::SetCursorScreenPos(ImVec2(p.x, p.y + 40));
    return ch;
}

float SettingHeight(const Setting& s) { return s.type == Setting::Slider ? 40.f : 30.f; }

void ModuleCard(Module& m, float w) {
    ImDrawList* dl = ImGui::GetWindowDrawList();
    ImGui::PushID(m.name);
    ImGuiID id = ImGui::GetID("card");
    ImVec2 p0 = ImGui::GetCursorScreenPos();
    const float pad = 14.f, headH = 54.f;
    float full = 0; for (auto& s : m.s) full += SettingHeight(s); if (!m.s.empty()) full += 8.f;
    bool open = ImGui::GetStateStorage()->GetBool(id, false);

    dl->ChannelsSplit(2); dl->ChannelsSetCurrent(1);

    // header: tap to expand
    ImGui::SetCursorScreenPos(p0);
    ImGui::InvisibleButton("head", ImVec2(w - 64, headH));
    bool hov = ImGui::IsItemHovered();
    if (ImGui::IsItemClicked() && !m.s.empty()) { open = !open; ImGui::GetStateStorage()->SetBool(id, open); }
    float hv = Anim(ImGui::GetID("hv"), hov ? 1.f : 0.f, 18.f);
    float on = Anim(ImGui::GetID("on"), m.on ? 1.f : 0.f, 14.f);
    float ex = Anim(ImGui::GetID("ex"), open ? 1.f : 0.f, 14.f);

    dl->AddText(ImVec2(p0.x + pad, p0.y + 11), Mix(A(0.85f), IM_COL32(255, 255, 255, 255), on), m.name);
    dl->AddText(ImVec2(p0.x + pad, p0.y + 30), A(0.38f), m.desc);
    if (!m.s.empty()) { // chevron
        ImVec2 c(p0.x + w - 78, p0.y + headH * 0.5f); float s = 4.f;
        float dir = ex * 2.f - 1.f; // -1 right, +1 down (rotates)
        ImVec2 a(c.x - s, c.y - s * 0.5f * dir - s * 0.2f), b(c.x, c.y + s * 0.5f * dir + s * 0.2f), d(c.x + s, c.y - s * 0.5f * dir - s * 0.2f);
        ImVec2 pts[3] = {a, b, d}; dl->AddPolyline(pts, 3, A(0.35f + 0.3f * hv), 0, 1.6f);
    }
    Toggle("tog", &m.on, ImVec2(p0.x + w - 40 - pad + 4, p0.y + (headH - 22) * 0.5f));

    // settings (clipped + faded as they expand)
    if (ex > 0.003f) {
        float h = full * ex;
        ImGui::PushClipRect(ImVec2(p0.x, p0.y + headH), ImVec2(p0.x + w, p0.y + headH + h), true);
        dl->AddLine(ImVec2(p0.x + pad, p0.y + headH), ImVec2(p0.x + w - pad, p0.y + headH), A(0.08f * ex));
        ImGui::PushStyleVar(ImGuiStyleVar_Alpha, ImGui::GetStyle().Alpha * ex);
        float y = p0.y + headH + 8.f;
        for (auto& s : m.s) {
            ImVec2 sp(p0.x + pad, y); float sw = w - pad * 2;
            ImGui::PushID(s.name);
            if (s.type == Setting::Slider) { ImGui::SetCursorScreenPos(sp); SliderRow(s.name, &s.f, s.mn, s.mx, s.fmt, sw); }
            else if (s.type == Setting::Toggle) { dl->AddText(ImVec2(sp.x, sp.y + 4), A(0.62f), s.name); Toggle("t", &s.b, ImVec2(sp.x + sw - 40, sp.y)); }
            else if (s.type == Setting::Color) {
                dl->AddText(ImVec2(sp.x, sp.y + 4), A(0.62f), s.name);
                ImGui::SetCursorScreenPos(ImVec2(sp.x + sw - 34, sp.y + 1));
                ImGui::ColorEdit4("##c", s.col, ImGuiColorEditFlags_NoInputs | ImGuiColorEditFlags_NoLabel | ImGuiColorEditFlags_AlphaBar);
            } else {
                dl->AddText(ImVec2(sp.x, sp.y + 4), A(0.62f), s.name);
                ImGui::SetCursorScreenPos(ImVec2(sp.x + sw - 110, sp.y));
                ImGui::SetNextItemWidth(110);
                if (ImGui::BeginCombo("##cb", s.items[s.sel])) { for (int i = 0; i < (int)s.items.size(); i++) if (ImGui::Selectable(s.items[i], s.sel == i)) s.sel = i; ImGui::EndCombo(); }
            }
            ImGui::PopID();
            y += SettingHeight(s);
        }
        ImGui::PopStyleVar(); ImGui::PopClipRect();
    }

    // card background drawn behind everything
    float totalH = headH + full * ex;
    ImVec2 p1(p0.x + w, p0.y + totalH);
    dl->ChannelsSetCurrent(0);
    float lift = 1.f + 0.0f;
    dl->AddRectFilled(p0, p1, Mix(A(0.045f), Accent(0.16f), on), 14.f);
    dl->AddRect(p0, p1, Mix(A(0.09f + 0.06f * hv), Accent(0.65f), on), 14.f, 0, 1.f);
    if (on > 0.01f) dl->AddRectFilled(ImVec2(p0.x + 1, p0.y + 14), ImVec2(p0.x + 3, p0.y + headH - 14), Accent(on), 2.f); // active rail
    (void)lift;
    dl->ChannelsMerge();
    ImGui::SetCursorScreenPos(ImVec2(p0.x, p1.y + 10));
    ImGui::Dummy(ImVec2(w, 0));
    ImGui::PopID();
}

void ConfigTab(float w) {
    ImGui::BeginGroup();
    ImGui::TextColored(ImVec4(1, 1, 1, 0.5f), "Menu"); ImGui::Spacing();
    ImVec2 p = ImGui::GetCursorScreenPos();
    ImGui::SetNextItemWidth(220); ImGui::ColorEdit4("Accent color", g_accent, ImGuiColorEditFlags_NoInputs | ImGuiColorEditFlags_AlphaBar);
    ImGui::SetCursorScreenPos(ImVec2(p.x, p.y + 34)); SliderRow("Animation speed", &g_animSpeed, 0.4f, 2.f, "%.1fx", 280);
    SliderRow("Glass tint", &g_tint, 0.2f, 1.f, "%.2f", 280);
    bool bl = g_blur; Toggle("blur", &bl, ImGui::GetCursorScreenPos()); g_blur = bl;
    ImGui::SetCursorScreenPos(ImVec2(p.x + 52, ImGui::GetCursorScreenPos().y + 3)); ImGui::TextColored(ImVec4(1, 1, 1, 0.6f), "Backdrop blur");
    ImGui::Dummy(ImVec2(0, 26));
    ImGui::PushStyleColor(ImGuiCol_Button, ImVec4(1, 1, 1, 0.08f));
    if (ImGui::Button("Save config", ImVec2(130, 34))) SaveConfig("/sdcard/Android/data/com.ginger.client/files/ginger.cfg"); ImGui::SameLine();
    if (ImGui::Button("Load config", ImVec2(130, 34))) LoadConfig("/sdcard/Android/data/com.ginger.client/files/ginger.cfg"); ImGui::SameLine();
    if (ImGui::Button("Reset", ImVec2(90, 34))) { Build(); g_tab = 3; }
    ImGui::PopStyleColor();
    ImGui::EndGroup();
}

void ApplyStyle() {
    ImGuiStyle& s = ImGui::GetStyle();
    s.WindowRounding = 22; s.ChildRounding = 14; s.FrameRounding = 10; s.PopupRounding = 12; s.GrabRounding = 8;
    s.WindowPadding = ImVec2(0, 0); s.FramePadding = ImVec2(10, 8); s.ItemSpacing = ImVec2(10, 10);
    s.ScrollbarSize = 4; s.ScrollbarRounding = 4; s.WindowBorderSize = 0; s.PopupBorderSize = 1;
    ImVec4* c = s.Colors;
    c[ImGuiCol_Text] = ImVec4(1, 1, 1, 0.92f); c[ImGuiCol_WindowBg] = ImVec4(0, 0, 0, 0);
    c[ImGuiCol_PopupBg] = ImVec4(0.11f, 0.08f, 0.07f, 0.96f); c[ImGuiCol_Border] = ImVec4(1, 1, 1, 0.12f);
    c[ImGuiCol_FrameBg] = ImVec4(1, 1, 1, 0.07f); c[ImGuiCol_FrameBgHovered] = ImVec4(1, 1, 1, 0.11f);
    c[ImGuiCol_Button] = ImVec4(1, 1, 1, 0.08f); c[ImGuiCol_ButtonHovered] = ImVec4(1, 1, 1, 0.14f); c[ImGuiCol_ButtonActive] = ImVec4(1, 0.54f, 0.24f, 0.45f);
    c[ImGuiCol_Header] = ImVec4(1, 0.54f, 0.24f, 0.25f); c[ImGuiCol_HeaderHovered] = ImVec4(1, 0.54f, 0.24f, 0.35f);
    c[ImGuiCol_ScrollbarBg] = ImVec4(0, 0, 0, 0); c[ImGuiCol_ScrollbarGrab] = ImVec4(1, 1, 1, 0.2f);
}

} // namespace

void Init() { Build(); ApplyStyle(); ImGui::GetIO().IniFilename = nullptr; }
void SetOpen(bool o) { g_open = o; }
bool IsOpen() { return g_open; }

void Render(float dw, float dh) {
    ImGuiIO& io = ImGui::GetIO();
    ImDrawList* fg = ImGui::GetForegroundDrawList();

    // floating launcher orb (always visible), tap to toggle
    {
        static ImVec2 orb(60, 140); static bool drag = false; static ImVec2 down;
        ImVec2 c = orb; float r = 26;
        float d = hypotf(io.MousePos.x - c.x, io.MousePos.y - c.y);
        if (ImGui::IsMouseClicked(0) && d < r + 8) { drag = true; down = io.MousePos; }
        if (drag && ImGui::IsMouseDragging(0, 6.f)) { orb = io.MousePos; }
        if (drag && ImGui::IsMouseReleased(0)) { if (hypotf(io.MousePos.x - down.x, io.MousePos.y - down.y) < 8) g_open = !g_open; drag = false; }
        float pulse = 0.5f + 0.5f * sinf((float)ImGui::GetTime() * 2.f);
        fg->AddCircleFilled(c, r + 8 + 3 * pulse, Accent(0.14f), 40);
        fg->AddCircleFilled(c, r, Accent(), 40);
        fg->AddCircle(c, r, IM_COL32(255, 255, 255, 80), 40, 1.5f);
        ImVec2 ts = ImGui::CalcTextSize("G"); fg->AddText(ImVec2(c.x - ts.x * 0.5f, c.y - ts.y * 0.5f), IM_COL32(30, 16, 8, 255), "G");
    }

    float open = Anim(ImGui::GetID("menu_open"), g_open ? 1.f : 0.f, 12.f);
    if (open < 0.004f) return;

    const ImVec2 size(fminf(dw - 40, 880), fminf(dh - 30, 480));
    ImVec2 pos((dw - size.x) * 0.5f, (dh - size.y) * 0.5f + (1.f - open) * 24.f);
    ImGui::SetNextWindowPos(pos); ImGui::SetNextWindowSize(size);
    ImGui::PushStyleVar(ImGuiStyleVar_Alpha, open);
    ImGui::Begin("##ginger", nullptr, ImGuiWindowFlags_NoDecoration | ImGuiWindowFlags_NoBackground | ImGuiWindowFlags_NoMove | ImGuiWindowFlags_NoSavedSettings);
    ImDrawList* dl = ImGui::GetWindowDrawList();
    ImVec2 w0 = ImGui::GetWindowPos(), w1(w0.x + size.x, w0.y + size.y);
    Glass(dl, w0, w1, 22.f, 1.f, open);

    // ---- top bar ----
    const float barH = 62.f;
    ImVec2 lp(w0.x + 22, w0.y + 15);
    dl->AddRectFilled(lp, ImVec2(lp.x + 32, lp.y + 32), Accent(), 10.f);
    ImVec2 gs = ImGui::CalcTextSize("G"); dl->AddText(ImVec2(lp.x + 16 - gs.x * 0.5f, lp.y + 16 - gs.y * 0.5f), IM_COL32(30, 16, 8, 255), "G");
    dl->AddText(ImVec2(lp.x + 42, lp.y + 8), A(0.95f), "Ginger");

    // tabs with sliding pill
    float tabW = 96.f, tx = w0.x + 200.f, ty = w0.y + 13.f;
    float pillX = Anim(ImGui::GetID("pill"), tx + g_tab * (tabW + 6), 16.f);
    dl->AddRectFilled(ImVec2(pillX, ty), ImVec2(pillX + tabW, ty + 36), Accent(0.20f), 18.f);
    dl->AddRect(ImVec2(pillX, ty), ImVec2(pillX + tabW, ty + 36), Accent(0.6f), 18.f);
    for (int i = 0; i < (int)g_tabs.size(); i++) {
        ImGui::SetCursorScreenPos(ImVec2(tx + i * (tabW + 6), ty));
        ImGui::PushID(i); ImGui::InvisibleButton("tab", ImVec2(tabW, 36)); ImGui::PopID();
        if (ImGui::IsItemClicked()) g_tab = i;
        float sel = Anim(ImGui::GetID(g_tabs[i].name), g_tab == i ? 1.f : 0.f, 16.f);
        ImVec2 ts = ImGui::CalcTextSize(g_tabs[i].name);
        dl->AddText(ImVec2(tx + i * (tabW + 6) + (tabW - ts.x) * 0.5f, ty + 18 - ts.y * 0.5f), Mix(A(0.5f), Accent2(), sel), g_tabs[i].name);
    }
    char fps[24]; snprintf(fps, sizeof fps, "%.0f fps", io.Framerate);
    ImVec2 fs = ImGui::CalcTextSize(fps);
    dl->AddText(ImVec2(w1.x - 64 - fs.x, w0.y + 22), A(0.4f), fps);
    ImGui::SetCursorScreenPos(ImVec2(w1.x - 50, w0.y + 15));
    ImGui::InvisibleButton("close", ImVec2(32, 32));
    float ch = Anim(ImGui::GetID("closeh"), ImGui::IsItemHovered() ? 1.f : 0.f, 18.f);
    if (ImGui::IsItemClicked()) g_open = false;
    ImVec2 cc(w1.x - 34, w0.y + 31);
    dl->AddCircleFilled(cc, 14, Mix(A(0.08f), IM_COL32(255, 90, 100, 90), ch));
    dl->AddLine(ImVec2(cc.x - 4, cc.y - 4), ImVec2(cc.x + 4, cc.y + 4), A(0.8f), 1.6f); dl->AddLine(ImVec2(cc.x + 4, cc.y - 4), ImVec2(cc.x - 4, cc.y + 4), A(0.8f), 1.6f);
    dl->AddLine(ImVec2(w0.x + 20, w0.y + barH), ImVec2(w1.x - 20, w0.y + barH), A(0.08f));

    // ---- body: three columns, tab content cross-fades/slides ----
    static int shown = 0; static float swap = 1.f;
    if (shown != g_tab) { swap = Anim(ImGui::GetID("swapout"), 0.f, 30.f); if (swap < 0.05f) { shown = g_tab; ImGui::GetStateStorage()->SetFloat(ImGui::GetID("swapout"), 0.f); } }
    else swap = Anim(ImGui::GetID("swapout"), 1.f, 14.f);

    ImGui::SetCursorScreenPos(ImVec2(w0.x, w0.y + barH + 1));
    ImGui::PushStyleVar(ImGuiStyleVar_Alpha, ImGui::GetStyle().Alpha * swap);
    ImGui::BeginChild("body", ImVec2(size.x, size.y - barH - 1), false, ImGuiWindowFlags_NoBackground);
    if (ImGui::IsWindowHovered() && !ImGui::IsAnyItemActive() && ImGui::IsMouseDragging(0, 4.f)) ImGui::SetScrollY(ImGui::GetScrollY() - io.MouseDelta.y); // touch scroll
    ImGui::SetCursorPos(ImVec2(0, (1.f - swap) * 14.f));
    ImGui::Dummy(ImVec2(0, 14));

    const float gutter = 14.f, margin = 20.f;
    const float colW = (size.x - margin * 2 - gutter * 2) / 3.f;
    Tab& t = g_tabs[shown];
    if (t.mods.empty()) { ImGui::SetCursorPosX(margin); ConfigTab(size.x - margin * 2); }
    else {
        float startY = ImGui::GetCursorScreenPos().y; float endY = startY;
        for (int col = 0; col < 3; col++) {
            ImGui::SetCursorScreenPos(ImVec2(w0.x + margin + col * (colW + gutter), startY));
            for (int i = col; i < (int)t.mods.size(); i += 3) ModuleCard(t.mods[i], colW);
            endY = fmaxf(endY, ImGui::GetCursorScreenPos().y);
        }
        ImGui::SetCursorScreenPos(ImVec2(w0.x, endY)); ImGui::Dummy(ImVec2(1, 8));
    }
    ImGui::EndChild(); ImGui::PopStyleVar();
    ImGui::End(); ImGui::PopStyleVar();
}

// ---------- config files ----------
bool SaveConfig(const char* path) {
    FILE* f = fopen(path, "w"); if (!f) return false;
    fprintf(f, "accent %f %f %f\n", g_accent[0], g_accent[1], g_accent[2]);
    for (auto& t : g_tabs) for (auto& m : t.mods) {
        fprintf(f, "m %d", (int)m.on);
        for (auto& s : m.s) fprintf(f, " %f", s.type == Setting::Toggle ? (float)s.b : s.type == Setting::Slider ? s.f : s.type == Setting::Combo ? (float)s.sel : s.col[0]);
        fprintf(f, "\n");
    }
    fclose(f); return true;
}
bool LoadConfig(const char* path) {
    FILE* f = fopen(path, "r"); if (!f) return false;
    char tag[8]; if (fscanf(f, "%7s %f %f %f", tag, &g_accent[0], &g_accent[1], &g_accent[2]) != 4) { fclose(f); return false; }
    for (auto& t : g_tabs) for (auto& m : t.mods) {
        int on; if (fscanf(f, "%7s %d", tag, &on) != 2) break; m.on = on;
        for (auto& s : m.s) { float v; if (fscanf(f, "%f", &v) != 1) break;
            if (s.type == Setting::Toggle) s.b = v > 0.5f; else if (s.type == Setting::Slider) s.f = v; else if (s.type == Setting::Combo) s.sel = (int)v; else s.col[0] = v; }
    }
    fclose(f); return true;
}
} // namespace ginger
