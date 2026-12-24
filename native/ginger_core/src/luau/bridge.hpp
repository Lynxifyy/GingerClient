#pragma once

#include <cstdint>
#include <string>
#include <vector>

#include "inject/sigscan.hpp"

namespace ginger::luau {

// Luau internals the executor needs, as link-time virtual addresses.
struct Offsets {
    uint64_t load = 0;      // int  luau_load(lua_State*, const char*, const char*, size_t, int)
    uint64_t pcall = 0;     // int  lua_pcall(lua_State*, int, int, int)
    uint64_t d_pcall = 0;   // int  luaD_pcall(lua_State*, Pfunc, void*, ptrdiff_t, ptrdiff_t)
    uint64_t runerror = 0;  // void luaG_runerror(lua_State*, const char*, ...)

    bool callable() const { return load != 0 && pcall != 0; }
    std::string describe() const;
};

struct ScanReport {
    bool ok = false;
    std::string note;
    Offsets offsets;
};

// Locate the Luau core inside a module image. Works on the stripped, hidden
// Luau we ship in tests and on libroblox.so; nothing is symbol-dependent.
ScanReport scan(const sig::Image& image);

// Compile source with Ginger's own Luau so the game only has to undump it.
// Returns an empty string and fills `error` on a compile failure.
std::string compile(const std::string& source, std::string* error);

// Live VM bridge. Scripts run on the thread that owns the VM (the game thread):
// every chunk the host compiles is a scheduling point, which is the only window
// that is safe for Luau and the one a script loader leaves open.
class Bridge {
public:
    static Bridge& instance();

    bool attach(const sig::Image& image, const Offsets& offsets, std::string* err);
    void detach();
    bool attached() const;

    void push(std::string source);
    size_t pending() const;

    // Capture of the VM state, once the host has compiled a chunk.
    bool has_state() const;
    uint64_t state() const;

    std::string status() const;
    std::string output() const;
    void clear_output();

    // Chunks that ran, for the UI and for tests.
    size_t executed() const;

private:
    Bridge() = default;
};

}  // namespace ginger::luau
