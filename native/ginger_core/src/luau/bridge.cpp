#include "bridge.hpp"

#include <sys/uio.h>
#include <unistd.h>

#include <algorithm>
#include <cinttypes>
#include <atomic>
#include <cstdio>
#include <cstring>
#include <deque>
#include <mutex>
#include <string>
#include <vector>

#include "Luau/Compiler.h"
#include "inject/hook.hpp"

namespace ginger::luau {
namespace {

using LoadFn = int (*)(void* L, const char* chunkname, const char* data, size_t size, int env);
using CallFn = void (*)(void* L, void* func, int nresults);
using PcallFn = int (*)(void* L, int nargs, int nresults, int errfunc);
using PcallXFn = int (*)(void* L, void* func, void* ud, long old_top, long error_jmp);

constexpr const char* kMethodError = "attempt to call missing method '%s' of %s";
constexpr const char* kVersionError = "%s: bytecode version mismatch (expected [%d..%d], got %d)";
constexpr const char* kTypesError = "%s: bytecode type version mismatch (expected [%d..%d], got %d)";

struct Layout {
    size_t top_off = 0;
    size_t tag_off = 0;
    size_t tv_size = 16;
    bool ok = false;
};

bool readable(const void* addr, size_t len) {
    char probe[8];
    struct iovec local{probe, len < sizeof(probe) ? len : sizeof(probe)};
    struct iovec remote{const_cast<void*>(addr), local.iov_len};
    return process_vm_readv(getpid(), &local, 1, &remote, 1, 0) == static_cast<ssize_t>(local.iov_len);
}

// Luau's lua_State layout moved around over the years (top after the 4 status
// bytes, before/after padding) and TValue carries either an 8- or 12-byte tag
// offset depending on LUA_EXTRA_SIZE. Probe both with the closure luau_load just
// pushed: its tag must be LUA_TFUNCTION.
Layout probe_layout(void* L) {
    Layout out;
    static const size_t kTopOffsets[] = {8, 16, 24, 32, 40, 48};
    static const size_t kTagOffsets[] = {12, 8};
    for (size_t top_off : kTopOffsets) {
        const auto* base = static_cast<const uint8_t*>(L) + top_off;
        if (!readable(base, sizeof(void*))) continue;
        void* top = nullptr;
        std::memcpy(&top, base, sizeof(top));
        for (size_t tag_off : kTagOffsets) {
            const auto* tv = static_cast<const uint8_t*>(top) - 16;
            if (!readable(tv, 16)) continue;
            int32_t tag = 0;
            std::memcpy(&tag, tv + tag_off, sizeof(tag));
            if (tag != 7) continue;  // LUA_TFUNCTION
            void* closure = nullptr;
            std::memcpy(&closure, tv, sizeof(closure));
            if (closure == nullptr || !readable(closure, 16)) continue;
            out.top_off = top_off;
            out.tag_off = tag_off;
            out.ok = true;
            return out;
        }
    }
    return out;
}

std::string wrap(const std::string& source) {
    return "local __ok, __err = pcall(function(...)\n" + source +
           "\nend)\nif not __ok then print('[ginger] ' .. tostring(__err)) end\nreturn __ok, __err\n";
}

}  // namespace

std::string Offsets::describe() const {
    char buf[256];
    std::snprintf(buf, sizeof(buf), "load=%llx pcall=%llx d_pcall=%llx runerror=%llx",
                  static_cast<unsigned long long>(load), static_cast<unsigned long long>(pcall),
                  static_cast<unsigned long long>(d_pcall), static_cast<unsigned long long>(runerror));
    return buf;
}

// ---------------------------------------------------------------------------
// Anchor resolution
// ---------------------------------------------------------------------------

ScanReport scan(const sig::Image& img) {
    ScanReport r;
    if (!img.valid()) {
        r.note = "image not loaded: " + img.error();
        return r;
    }

    // luau_load is the only function that formats the bytecode header errors.
    r.offsets.load = img.function_using_string(kVersionError);
    if (r.offsets.load == 0) r.offsets.load = img.function_using_string(kTypesError);
    if (r.offsets.load != 0 && img.func_size(r.offsets.load) < 0x200) r.offsets.load = 0;

    // luaG_runerror: the most-called small callee of the method-error formatter.
    const uint64_t method = img.function_using_string(kMethodError);
    if (method != 0) {
        uint64_t best = 0;
        size_t best_callers = 0;
        for (uint64_t callee : img.callees(method)) {
            if (img.func_start(callee) != callee) continue;
            const uint64_t size = img.func_size(callee);
            if (size == 0 || size > 0x1000 || size < 0x20) continue;
            const size_t callers = img.callers(callee).size();
            if (callers > best_callers) {
                best_callers = callers;
                best = callee;
            }
        }
        r.offsets.runerror = best;
    }

    // luaD_pcall / lua_pcall: luau_load resolves imports through luaD_pcall, and
    // lua_pcall is the small wrapper that only forwards to it.
    if (r.offsets.load != 0) {
        uint64_t best_d = 0, best_p = 0;
        size_t best_callees = SIZE_MAX;
        uint64_t best_span = UINT64_MAX;
        for (uint64_t cand : img.callees(r.offsets.load)) {
            if (img.func_start(cand) != cand) continue;
            const uint64_t cspan = img.func_size(cand);
            if (cspan < 0x40 || cspan > 0x300) continue;
            const size_t cand_callees = img.callees(cand).size();
            if (cand_callees == 0 || cand_callees > 3) continue;
            // luau_load resolves require() through luaD_pcall, so the real
            // candidate is one the undump loop itself calls.
            bool called_by_loader = false;
            for (uint64_t s2 : img.callers(cand)) {
                if (img.func_size(img.func_start(s2)) > 0x800) {
                    called_by_loader = true;
                    break;
                }
            }
            if (!called_by_loader) continue;
            for (uint64_t site : img.callers(cand)) {
                const uint64_t fn = img.func_start(site);
                if (fn == 0 || fn == cand || fn == r.offsets.load) continue;
                const uint64_t span = img.func_size(fn);
                if (span < 0x80 || span > 0x200) continue;
                const size_t callees = img.callees(fn).size();
                if (callees < 2 || callees > 3) continue;
                if (callees < best_callees || (callees == best_callees && span < best_span)) {
                    best_callees = callees;
                    best_span = span;
                    best_d = cand;
                    best_p = fn;
                }
            }
        }
        r.offsets.d_pcall = best_d;
        r.offsets.pcall = best_p;
    }

    r.ok = r.offsets.callable();
    char note[512];
    std::snprintf(note, sizeof(note), "load=%s pcall=%s d_pcall=%s runerror=%s method=%s",
                  r.offsets.load ? "yes" : "no", r.offsets.pcall ? "yes" : "no",
                  r.offsets.d_pcall ? "yes" : "no", r.offsets.runerror ? "yes" : "no",
                  method ? "yes" : "no");
    r.note = note;
    return r;
}

std::string compile(const std::string& source, std::string* error) {
    Luau::CompileOptions options;
    options.optimizationLevel = 1;
    options.debugLevel = 1;
    std::string bytecode = Luau::compile(source, options);
    if (bytecode.empty() || bytecode[0] == 0) {
        if (error) *error = "compiler rejected the chunk";
        return {};
    }
    return bytecode;
}

// ---------------------------------------------------------------------------
// Bridge
// ---------------------------------------------------------------------------

namespace {

struct State {
    std::mutex mu;
    std::deque<std::string> queue;
    std::atomic<uint64_t> vm{0};
    std::atomic<size_t> ran{0};
    std::atomic<size_t> failed{0};
    std::atomic<bool> attached{false};
    void* trampoline = nullptr;
    LoadFn orig_load = nullptr;
    void* pcall_trampoline = nullptr;
    PcallXFn orig_d_pcall = nullptr;
    uint64_t call_addr = 0;
    Layout layout;
    std::string status = "idle";
    std::string output;
    bool busy = false;
    std::mutex drain_mu;
    uint64_t processed_at_top = 0;
};

State& g_state() {
    static State s;
    return s;
}

thread_local bool t_in_hook = false;

void drain(void* L);

int on_d_pcall(void* L, void* func, void* ud, long old_top, long error_jmp) {
    State& s = g_state();
    const int rc = s.orig_d_pcall ? s.orig_d_pcall(L, func, ud, old_top, error_jmp) : -1;
    if (s.layout.ok && !t_in_hook) {
        {
            std::lock_guard<std::mutex> lock(s.mu);
            if (s.queue.empty()) return rc;
        }
        drain(L);
    }
    return rc;
}

int on_load(void* L, const char* chunkname, const char* data, size_t size, int env) {
    State& s = g_state();
    s.vm.store(reinterpret_cast<uint64_t>(L));
    const int rc = s.orig_load ? s.orig_load(L, chunkname, data, size, env) : -1;
    if (rc != 0 || t_in_hook) return rc;
    // The host just pushed its own closure, so top-1 is a function value: that
    // is the cheapest moment to learn this build's lua_State layout.
    if (!s.layout.ok) s.layout = probe_layout(L);
    drain(L);
    return rc;
}

void drain(void* L) {
    State& s = g_state();
    std::lock_guard<std::mutex> drain_lock(s.drain_mu);
    if (!s.layout.ok) {
        std::lock_guard<std::mutex> lock(s.mu);
        s.queue.clear();
        s.status = "VM located but lua_State layout not recognised";
        return;
    }
    t_in_hook = true;
    auto* top_slot = static_cast<uint8_t*>(L) + s.layout.top_off;
    void* saved_top = nullptr;
    std::memcpy(&saved_top, top_slot, sizeof(saved_top));

    for (;;) {
        std::string source;
        {
            std::lock_guard<std::mutex> lock(s.mu);
            if (s.queue.empty()) break;
            source = std::move(s.queue.front());
            s.queue.pop_front();
        }
        std::string err;
        const std::string bytecode = compile(wrap(source), &err);
        if (bytecode.empty()) {
            std::lock_guard<std::mutex> lock(s.mu);
            s.status = "compile error: " + err;
            s.failed.fetch_add(1);
            continue;
        }
        const int status = s.orig_load(L, "=ginger", bytecode.data(), bytecode.size(), 0);
        if (status != 0) {
            std::lock_guard<std::mutex> lock(s.mu);
            s.status = "undump rejected the chunk (bytecode version)";
            s.failed.fetch_add(1);
            std::memcpy(top_slot, &saved_top, sizeof(saved_top));
            continue;
        }
        const int rc = reinterpret_cast<PcallFn>(s.call_addr)(L, 0, 0, 0);
        // lua_pcall leaves the error object behind; the host expects its own
        // closure right where it left it, so restore the stack pointer.
        std::memcpy(top_slot, &saved_top, sizeof(saved_top));
        if (rc != 0) {
            std::lock_guard<std::mutex> lock(s.mu);
            s.status = "chunk raised a Luau error";
            s.failed.fetch_add(1);
            continue;
        }
        s.ran.fetch_add(1);
        {
            std::lock_guard<std::mutex> lock(s.mu);
            s.status = "ran a chunk";
        }
    }
    t_in_hook = false;
}

}  // namespace

Bridge& Bridge::instance() {
    static Bridge b;
    return b;
}

bool Bridge::attach(const sig::Image& image, const Offsets& offsets, std::string* err) {
    State& s = g_state();
    if (s.attached.load()) return true;
    if (!offsets.callable()) {
        if (err) *err = "luau_load / lua_pcall not resolved";
        return false;
    }
    s.call_addr = offsets.pcall + image.bias();
    void* target = reinterpret_cast<void*>(offsets.load + image.bias());
    void* trampoline = nullptr;
    if (!ginger::hook::install(target, reinterpret_cast<void*>(&on_load), &trampoline, err)) return false;
    s.trampoline = trampoline;
    s.orig_load = reinterpret_cast<LoadFn>(trampoline);

    // luaD_pcall fires far more often than luau_load (pcall, require, waits), so
    // it also dispatches queued chunks. Not fatal if it cannot be hooked: the
    // load hook alone still works.
    if (offsets.d_pcall != 0) {
        void* ptramp = nullptr;
        void* ptarget = reinterpret_cast<void*>(offsets.d_pcall + image.bias());
        std::string perr;
        if (ginger::hook::install(ptarget, reinterpret_cast<void*>(&on_d_pcall), &ptramp, &perr)) {
            s.pcall_trampoline = ptramp;
            s.orig_d_pcall = reinterpret_cast<PcallXFn>(ptramp);
        }
    }
    s.attached.store(true);
    std::lock_guard<std::mutex> lock(s.mu);
    s.status = s.orig_d_pcall ? "hooked luau_load + luaD_pcall" : "hooked luau_load";
    return true;
}

void Bridge::detach() {
    State& s = g_state();
    if (s.trampoline) ginger::hook::release(s.trampoline);
    s.trampoline = nullptr;
    s.orig_load = nullptr;
    s.attached.store(false);
    std::lock_guard<std::mutex> lock(s.mu);
    s.status = "detached";
}

bool Bridge::attached() const { return g_state().attached.load(); }

void Bridge::push(std::string source) {
    State& s = g_state();
    std::lock_guard<std::mutex> lock(s.mu);
    s.queue.push_back(std::move(source));
}

size_t Bridge::pending() const {
    State& s = g_state();
    std::lock_guard<std::mutex> lock(s.mu);
    return s.queue.size();
}

bool Bridge::has_state() const { return g_state().vm.load() != 0; }
uint64_t Bridge::state() const { return g_state().vm.load(); }

std::string Bridge::status() const {
    State& s = g_state();
    std::lock_guard<std::mutex> lock(s.mu);
    return s.status;
}

std::string Bridge::output() const {
    State& s = g_state();
    std::lock_guard<std::mutex> lock(s.mu);
    return s.output;
}

void Bridge::clear_output() {
    State& s = g_state();
    std::lock_guard<std::mutex> lock(s.mu);
    s.output.clear();
}

size_t Bridge::executed() const { return g_state().ran.load(); }

}  // namespace ginger::luau
