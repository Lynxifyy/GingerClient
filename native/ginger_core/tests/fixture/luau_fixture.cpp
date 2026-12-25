// A deliberately opaque Luau host: hidden visibility, stripped, no exported
// symbol beyond the entry points below. The bridge has to find luau_load /
// lua_pcall / luau_execute the same way it has to inside libroblox.so: by
// scanning the image.
#include <lua.h>
#include <lualib.h>
#include <luacode.h>

#include <atomic>
#include <chrono>
#include <cstdlib>
#include <cstring>
#include <mutex>
#include <string>
#include <thread>

#define EXPORT extern "C" __attribute__((visibility("default")))

namespace {

constexpr size_t kOutCap = 4096;
char g_out[kOutCap];
std::atomic<size_t> g_len{0};
std::mutex g_mu;
std::atomic<bool> g_running{false};
std::atomic<int> g_ticks{0};
lua_State* g_state = nullptr;
std::thread g_thread;
std::atomic<bool> g_started{false};

void append(const char* s) {
    std::lock_guard<std::mutex> lock(g_mu);
    size_t len = g_len.load();
    while (*s && len + 1 < kOutCap) g_out[len++] = *s++;
    g_out[len] = '\0';
    g_len.store(len);
}

int host_print(lua_State* L) {
    int n = lua_gettop(L);
    std::string line;
    for (int i = 1; i <= n; ++i) {
        const char* s = lua_tostring(L, i);
        if (i > 1) line += '\t';
        line += s ? s : "nil";
    }
    line += '\n';
    append(line.c_str());
    return 0;
}

// The "game": compile and run a chunk once per tick, exactly like a script
// loader would, so luau_load stays on the hot path for the hook to ride.
void pump() {
    lua_State* L = g_state;
    const char* src = "local t = {} for i = 1, 3 do t[i] = i end print('tick', #t)";
    for (int i = 0; i < 2000 && g_running.load(); ++i) {
        size_t len = 0;
        char* bc = luau_compile(src, std::strlen(src), nullptr, &len);
        if (bc == nullptr) break;
        int status = luau_load(L, "=fixture", bc, len, 0);
        std::free(bc);
        if (status == 0) lua_pcall(L, 0, 0, 0);
        lua_settop(L, 0);
        g_ticks.fetch_add(1);
        std::this_thread::sleep_for(std::chrono::milliseconds(2));
    }
    g_running.store(false);
}

}  // namespace

EXPORT int fixture_start(void) {
    if (g_started.exchange(true)) return 0;
    g_state = luaL_newstate();
    luaL_openlibs(g_state);
    lua_pushcfunction(g_state, host_print, "print");
    lua_setglobal(g_state, "print");
    g_running.store(true);
    g_thread = std::thread(pump);
    return 1;
}

EXPORT void fixture_stop(void) {
    g_running.store(false);
    if (g_thread.joinable()) g_thread.join();
    if (g_state) {
        lua_close(g_state);
        g_state = nullptr;
    }
    g_started.store(false);
}

EXPORT const char* fixture_output(void) {
    std::lock_guard<std::mutex> lock(g_mu);
    return g_out;
}

EXPORT void fixture_reset(void) {
    std::lock_guard<std::mutex> lock(g_mu);
    g_out[0] = '\0';
    g_len.store(0);
}

EXPORT int fixture_ticks(void) { return g_ticks.load(); }

EXPORT void* fixture_state(void) { return g_state; }
