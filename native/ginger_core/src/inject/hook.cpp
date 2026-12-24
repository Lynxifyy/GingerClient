#include "hook.hpp"

#include <sys/mman.h>
#include <unistd.h>

#include <cstring>
#include <mutex>
#include <unordered_map>
#include <vector>

#include "trampoline.hpp"

namespace ginger::hook {
namespace {

size_t page_size() {
    static const size_t ps = static_cast<size_t>(sysconf(_SC_PAGESIZE));
    return ps;
}

bool make_writable(void* addr, size_t len) {
    const size_t ps = page_size();
    const uintptr_t start = reinterpret_cast<uintptr_t>(addr) & ~(ps - 1);
    const uintptr_t end = (reinterpret_cast<uintptr_t>(addr) + len + ps - 1) & ~(ps - 1);
    return mprotect(reinterpret_cast<void*>(start), end - start, PROT_READ | PROT_WRITE | PROT_EXEC) == 0;
}

// Everything needed to undo a patch, keyed by the trampoline we handed out:
// release() must put the original bytes back or the target keeps jumping into
// unmapped memory.
struct Patch {
    void* target = nullptr;
    std::vector<uint8_t> original;
};

std::mutex g_patch_mu;
std::unordered_map<void*, Patch> g_patches;

void flush(void* addr, size_t len) {
#if defined(__aarch64__)
    __builtin___clear_cache(static_cast<char*>(addr), static_cast<char*>(addr) + len);
#else
    (void)addr;
    (void)len;
#endif
}

}  // namespace

bool install(void* target, void* replacement, void** trampoline, std::string* err) {
#if !defined(__aarch64__) && !defined(__x86_64__)
    if (err) *err = "unsupported host";
    return false;
#else
    if (target == nullptr || replacement == nullptr || trampoline == nullptr) {
        if (err) *err = "null argument";
        return false;
    }
    const size_t kPage = page_size();
    void* page = mmap(nullptr, kPage, PROT_READ | PROT_WRITE, MAP_PRIVATE | MAP_ANONYMOUS, -1, 0);
    if (page == MAP_FAILED) {
        if (err) *err = "mmap trampoline failed";
        return false;
    }

    const uintptr_t site = reinterpret_cast<uintptr_t>(target);
#if defined(__aarch64__)
    constexpr size_t kWant = kJumpSizeAarch64;
    std::vector<uint32_t> out;
    if (!relocate_aarch64(reinterpret_cast<const uint32_t*>(target), kWant / 4, site,
                          reinterpret_cast<uint64_t>(page), out, err)) {
        munmap(page, kPage);
        return false;
    }
    auto* dst = static_cast<uint32_t*>(page);
    std::memcpy(dst, out.data(), out.size() * 4);
    uint32_t* back = dst + out.size();
    emit_jump_aarch64(back, site + kWant);
    const size_t total = (out.size() + kJumpSizeAarch64 / 4) * 4;
    if (mprotect(page, kPage, PROT_READ | PROT_EXEC) != 0) {
        munmap(page, kPage);
        if (err) *err = "mprotect trampoline failed";
        return false;
    }
    flush(page, total);
#else
    constexpr size_t kWant = kJumpSizeX86_64;
    std::vector<uint8_t> out;
    size_t consumed = 0;
    constexpr size_t kWindow = 32;
    if (!relocate_x86_64(static_cast<const uint8_t*>(target), kWindow, site,
                         reinterpret_cast<uint64_t>(page), kWant, out, &consumed, err)) {
        munmap(page, kPage);
        return false;
    }
    auto* dst = static_cast<uint8_t*>(page);
    std::memcpy(dst, out.data(), out.size());
    emit_jump_x86_64(dst + out.size(), site + consumed);
    const size_t total = out.size() + kJumpSizeX86_64;
    if (mprotect(page, kPage, PROT_READ | PROT_EXEC) != 0) {
        munmap(page, kPage);
        if (err) *err = "mprotect trampoline failed";
        return false;
    }
    flush(page, total);
#endif
    std::vector<uint8_t> original(kWant);
    std::memcpy(original.data(), target, kWant);
    if (!make_writable(target, kWant)) {
        munmap(page, kPage);
        if (err) *err = "mprotect target failed";
        return false;
    }
#if defined(__aarch64__)
    emit_jump_aarch64(reinterpret_cast<uint32_t*>(target), reinterpret_cast<uint64_t>(replacement));
#else
    emit_jump_x86_64(static_cast<uint8_t*>(target), reinterpret_cast<uint64_t>(replacement));
#endif
    flush(target, kWant);
    mprotect(reinterpret_cast<void*>(site & ~(kPage - 1)), kPage, PROT_READ | PROT_EXEC);
    {
        std::lock_guard<std::mutex> lock(g_patch_mu);
        g_patches[page] = Patch{target, std::move(original)};
    }
    *trampoline = page;
    return true;
#endif
}

void release(void* trampoline) {
    if (!trampoline) return;
    Patch patch;
    {
        std::lock_guard<std::mutex> lock(g_patch_mu);
        auto it = g_patches.find(trampoline);
        if (it == g_patches.end()) {
            munmap(trampoline, page_size());
            return;
        }
        patch = std::move(it->second);
        g_patches.erase(it);
    }
    if (patch.target && !patch.original.empty()) {
        const size_t len = patch.original.size();
        if (make_writable(patch.target, len)) {
            std::memcpy(patch.target, patch.original.data(), len);
            flush(patch.target, len);
            const size_t ps = page_size();
            const uintptr_t start = reinterpret_cast<uintptr_t>(patch.target) & ~(ps - 1);
            mprotect(reinterpret_cast<void*>(start), ps, PROT_READ | PROT_EXEC);
        }
    }
    munmap(trampoline, page_size());
}

}  // namespace ginger::hook
