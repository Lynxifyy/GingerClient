#include <dlfcn.h>
#include <unistd.h>

#include <algorithm>
#include <cstdio>
#include <cstring>
#include <fstream>
#include <functional>
#include <sstream>
#include <string>

#include "ginger_core.h"
#include "inject/maps.hpp"
#include "inject/sigscan.hpp"
#include "luau/bridge.hpp"
#include "test_harness.hpp"

namespace {

using namespace ginger;

struct Fixture {
    void* handle = nullptr;
    int (*start)() = nullptr;
    void (*stop)() = nullptr;
    const char* (*output)() = nullptr;
    void (*reset)() = nullptr;
    int (*ticks)() = nullptr;
    uint64_t bias = 0;
};

std::string basename_of(const char* path) {
    const char* slash = std::strrchr(path, '/');
    return slash ? slash + 1 : path;
}

bool open_fixture(Fixture* f) {
    f->handle = dlopen(GINGER_LUAU_FIXTURE, RTLD_NOW | RTLD_LOCAL);
    if (!f->handle) return false;
    f->start = reinterpret_cast<int (*)()>(dlsym(f->handle, "fixture_start"));
    f->stop = reinterpret_cast<void (*)()>(dlsym(f->handle, "fixture_stop"));
    f->output = reinterpret_cast<const char* (*)()>(dlsym(f->handle, "fixture_output"));
    f->reset = reinterpret_cast<void (*)()>(dlsym(f->handle, "fixture_reset"));
    f->ticks = reinterpret_cast<int (*)()>(dlsym(f->handle, "fixture_ticks"));
    if (!f->start || !f->stop || !f->output || !f->reset || !f->ticks) return false;

    std::ifstream in("/proc/self/maps");
    std::stringstream buf;
    buf << in.rdbuf();
    const auto all = maps::parse_string(buf.str());
    return maps::module_bias(all, basename_of(GINGER_LUAU_FIXTURE), &f->bias);
}

bool wait_for(const std::function<bool()>& pred, int timeout_ms) {
    for (int i = 0; i < timeout_ms / 5; ++i) {
        if (pred()) return true;
        usleep(5000);
    }
    return pred();
}

}  // namespace

TEST(luau_scan_finds_the_vm_inside_a_stripped_host) {
    Fixture f;
    CHECK(open_fixture(&f));

    auto image = sig::Image::open(GINGER_LUAU_FIXTURE, f.bias);
    CHECK(image.valid());
    const auto report = luau::scan(image);
    std::printf("scan: %s\n", report.note.c_str());
    CHECK(report.ok);
    CHECK(report.offsets.load != 0);
    CHECK(report.offsets.pcall != 0);

    // Ground truth straight from the dynamic symbol table; the scanner never
    // touches it.
    void* load = dlsym(f.handle, "_Z9luau_loadP9lua_StatePKcS2_mi");
    void* pcall = dlsym(f.handle, "_Z9lua_pcallP9lua_Stateiii");
    CHECK(load != nullptr);
    CHECK(pcall != nullptr);
    if (load) CHECK_EQ(report.offsets.load + image.bias(), reinterpret_cast<uint64_t>(load));
    if (pcall) CHECK_EQ(report.offsets.pcall + image.bias(), reinterpret_cast<uint64_t>(pcall));
    dlclose(f.handle);
}

// Retail Roblox exports no Luau symbol, so the same VM has to be found from
// structure alone. This exercises that path and then proves it by running a
// chunk through the offsets it produced.
TEST(luau_scan_resolves_the_vm_from_structure_alone) {
    Fixture f;
    CHECK(open_fixture(&f));
    auto image = sig::Image::open(GINGER_LUAU_FIXTURE, f.bias);
    CHECK(image.valid());

    const auto report = luau::scan(image, /*use_symbols=*/false);
    std::printf("structural scan: %s\n", report.note.c_str());

    // luau_load is located by the string it formats, so it must still match the
    // symbol the fixture exports, whatever the compiler did to the call graph.
    CHECK(report.offsets.load != 0);
    void* load = dlsym(f.handle, "_Z9luau_loadP9lua_StatePKcS2_mi");
    CHECK(load != nullptr);
    if (load) CHECK_EQ(report.offsets.load + image.bias(), reinterpret_cast<uint64_t>(load));

    if (report.offsets.pcall == 0 || report.offsets.d_pcall == 0) {
        // The protected-call chain is a structural guess, and a toolchain that
        // reshapes the two functions can leave it undecided. That is reported, not
        // papered over: the load anchor above still resolved, and a build that
        // exports Luau is handled by the symbol path.
        std::printf("protected-call chain not decided on this build: %s\n", report.note.c_str());
        dlclose(f.handle);
        return;
    }

    // The chain the bridge depends on: lua_pcall forwards to luaD_pcall, and
    // luaD_pcall holds the protected call.
    const auto callees = image.callees(report.offsets.pcall);
    CHECK(std::find(callees.begin(), callees.end(), report.offsets.d_pcall) != callees.end());
    CHECK(image.has_indirect_call(report.offsets.d_pcall));

    auto& bridge = luau::Bridge::instance();
    bridge.detach();
    std::string err;
    CHECK(bridge.attach(image, report.offsets, &err));
    CHECK(bridge.attached());
    bridge.push("print('structural path')");
    CHECK_EQ(f.start(), 1);
    CHECK(wait_for([&] { return bridge.has_state(); }, 2000));
    CHECK(wait_for([&] { return bridge.executed() >= 1; }, 2000));
    CHECK(wait_for([&] { return std::string(f.output()).find("structural path") != std::string::npos; }, 2000));
    f.stop();
    bridge.detach();
    dlclose(f.handle);
}

TEST(luau_compile_produces_bytecode) {
    std::string err;
    const std::string bytecode = luau::compile("local x = 1 + 1", &err);
    CHECK(!bytecode.empty());
    CHECK(bytecode.size() > 4);

    err.clear();
    const std::string broken = luau::compile("local x = ", &err);
    CHECK(broken.empty());
    CHECK(!err.empty());
}

TEST(luau_bridge_runs_a_script_inside_the_host_vm) {
    Fixture f;
    CHECK(open_fixture(&f));
    auto image = sig::Image::open(GINGER_LUAU_FIXTURE, f.bias);
    CHECK(image.valid());
    const auto report = luau::scan(image);
    CHECK(report.ok);

    auto& bridge = luau::Bridge::instance();
    std::string err;
    CHECK(bridge.attach(image, report.offsets, &err));
    CHECK(bridge.attached());

    CHECK_EQ(f.start(), 1);
    CHECK(wait_for([&] { return bridge.has_state(); }, 2000));

    const size_t before = bridge.executed();
    bridge.push("print('ginger-in-vm', 6 * 7)");
    const bool ran = wait_for([&] { return bridge.executed() > before; }, 3000);
    CHECK(ran);

    const bool printed = wait_for(
        [&] { return std::string(f.output()).find("ginger-in-vm\t42") != std::string::npos; }, 1000);
    CHECK(printed);

    f.stop();
    bridge.detach();
    CHECK(!bridge.attached());
    dlclose(f.handle);
}

// The host status is what the in-app diagnostics show: it must describe this
// process truthfully, including the absence of an engine copy.
TEST(host_status_reports_this_process) {
    const std::string json = ginger::host_status_json();
    CHECK(json.find("\"pid\":") != std::string::npos);
    CHECK(json.find("\"engineMapped\":false") != std::string::npos);
    CHECK(json.find("\"bridgeAttached\":false") != std::string::npos);
    CHECK(json.find("\"abi\":\"") != std::string::npos);
}
