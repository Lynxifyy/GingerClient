#include "injector.hpp"

#include <dirent.h>
#include <fcntl.h>
#include <unistd.h>

#include <cerrno>
#include <cstring>
#include <fstream>
#include <vector>

#include "elf.hpp"
#include "maps.hpp"

namespace ginger::inject {
namespace {

std::string read_file(const std::string& path, bool* ok) {
    std::ifstream in(path, std::ios::binary);
    if (!in) {
        if (ok) *ok = false;
        return {};
    }
    std::string data((std::istreambuf_iterator<char>(in)), std::istreambuf_iterator<char>());
    if (ok) *ok = true;
    return data;
}

std::string read_proc_maps(pid_t pid) {
    bool ok = false;
    return read_file("/proc/" + std::to_string(pid) + "/maps", &ok);
}

std::string basename_of(const std::string& path) {
    auto slash = path.find_last_of('/');
    return slash == std::string::npos ? path : path.substr(slash + 1);
}

}  // namespace

pid_t find_pid(const std::string& name) {
    DIR* dir = opendir("/proc");
    if (dir == nullptr) return -1;
    pid_t best = -1;
    struct dirent* ent;
    while ((ent = readdir(dir)) != nullptr) {
        bool numeric = true;
        for (const char* c = ent->d_name; *c; ++c) {
            if (*c < '0' || *c > '9') {
                numeric = false;
                break;
            }
        }
        if (!numeric) continue;
        const std::string base = std::string("/proc/") + ent->d_name;
        bool ok = false;
        std::string comm = read_file(base + "/comm", &ok);
        while (!comm.empty() && (comm.back() == '\n' || comm.back() == '\r')) comm.pop_back();
        if (ok && comm == name) {
            best = static_cast<pid_t>(std::atoi(ent->d_name));
            break;
        }
        std::string cmdline = read_file(base + "/cmdline", &ok);
        if (ok && !cmdline.empty()) {
            std::string first = cmdline.substr(0, cmdline.find('\0'));
            if (basename_of(first) == name) {
                best = static_cast<pid_t>(std::atoi(ent->d_name));
                break;
            }
        }
    }
    closedir(dir);
    return best;
}

bool resolve_remote_symbol(pid_t pid, const std::string& module, const std::string& symbol, uint64_t* addr) {
    if (pid <= 0 || addr == nullptr) return false;
    auto maps = maps::parse_string(read_proc_maps(pid));
    uint64_t bias = 0;
    if (!maps::module_bias(maps, module, &bias)) return false;
    // The on-disk file is readable for system libs and for libs under our uid.
    std::string path;
    for (const auto& e : maps::find_module(maps, module)) {
        if (!e.path.empty() && e.path[0] == '/') {
            path = e.path;
            break;
        }
    }
    if (path.empty()) return false;
    bool ok = false;
    std::string bytes = read_file(path, &ok);
    if (!ok || bytes.size() < 64) return false;
    auto parsed = elf::parse(reinterpret_cast<const uint8_t*>(bytes.data()), bytes.size());
    if (!parsed.valid) return false;
    return elf::resolve(parsed, symbol, bias, addr);
}

#if defined(__ANDROID__)
// ---------------------------------------------------------------------------
// Real ptrace injector (Android). Two paths: aarch64 and x86_64.
// ---------------------------------------------------------------------------
#include <sys/ptrace.h>
#include <sys/uio.h>
#include <sys/wait.h>

namespace {

[[maybe_unused]] bool write_remote(pid_t pid, uint64_t addr, const void* data, size_t len) {
    struct iovec local { const_cast<void*>(data), len };
    struct iovec remote { reinterpret_cast<void*>(addr), len };
    return process_vm_writev(pid, &local, 1, &remote, 1, 0) == static_cast<ssize_t>(len);
}

bool attach(pid_t pid, std::string* err) {
    if (ptrace(PTRACE_ATTACH, pid, nullptr, nullptr) < 0) {
        *err = std::string("PTRACE_ATTACH: ") + strerror(errno);
        return false;
    }
    int status = 0;
    if (waitpid(pid, &status, 0) < 0) {
        *err = std::string("waitpid: ") + strerror(errno);
        return false;
    }
    return true;
}

void detach(pid_t pid) { ptrace(PTRACE_DETACH, pid, nullptr, nullptr); }

#if defined(__aarch64__)
#include <asm/ptrace.h>
#include <elf.h>

bool get_regs(pid_t pid, struct user_pt_regs* regs) {
    struct iovec io { regs, sizeof(*regs) };
    return ptrace(PTRACE_GETREGSET, pid, reinterpret_cast<void*>(NT_PRSTATUS), &io) == 0;
}
bool set_regs(pid_t pid, const struct user_pt_regs* regs) {
    struct iovec io { const_cast<struct user_pt_regs*>(regs), sizeof(*regs) };
    return ptrace(PTRACE_SETREGSET, pid, reinterpret_cast<void*>(NT_PRSTATUS), &io) == 0;
}

bool remote_call(pid_t pid, uint64_t fn, uint64_t a0, uint64_t a1, uint64_t scratch, std::string* err) {
    struct user_pt_regs saved {};
    if (!get_regs(pid, &saved)) {
        *err = "GETREGSET failed";
        return false;
    }
    uint32_t brk = 0xD4200000u;  // brk #0
    if (!write_remote(pid, scratch + 0x100, &brk, sizeof(brk))) {
        *err = "write brk failed";
        return false;
    }
    struct user_pt_regs regs = saved;
    regs.regs[0] = a0;
    regs.regs[1] = a1;
    regs.regs[30] = scratch + 0x100;  // return address = brk
    regs.sp = scratch + 0x800;
    regs.pc = fn;
    if (!set_regs(pid, &regs)) {
        *err = "SETREGSET failed";
        return false;
    }
    if (ptrace(PTRACE_CONT, pid, nullptr, nullptr) < 0) {
        *err = "PTRACE_CONT failed";
        return false;
    }
    int status = 0;
    waitpid(pid, &status, 0);
    set_regs(pid, &saved);  // restore regardless of how the call ended
    return WIFSTOPPED(status);
}
#endif  // __aarch64__

}  // namespace

bool injector_available() { return true; }

bool inject_library(pid_t pid, const std::string& path, std::string* err) {
    if (pid <= 0) {
        *err = "invalid pid";
        return false;
    }
    uint64_t dlopen_addr = 0;
    if (!resolve_remote_symbol(pid, "libdl.so", "dlopen", &dlopen_addr) &&
        !resolve_remote_symbol(pid, "libc.so", "dlopen", &dlopen_addr) &&
        !resolve_remote_symbol(pid, "libdl.so", "__loader_dlopen", &dlopen_addr)) {
        *err = "could not resolve dlopen in target";
        return false;
    }
    (void)path;
    if (!attach(pid, err)) return false;

#if defined(__aarch64__)
    struct user_pt_regs saved {};
    if (!get_regs(pid, &saved)) {
        *err = "GETREGSET failed";
        detach(pid);
        return false;
    }
    uint64_t scratch = (saved.sp - 0x4000) & ~0xFull;
    if (!write_remote(pid, scratch, path.c_str(), path.size() + 1)) {
        *err = "write path failed";
        detach(pid);
        return false;
    }
    bool ok = remote_call(pid, dlopen_addr, scratch, 2 /*RTLD_NOW*/, scratch, err);
    detach(pid);
    return ok;
#elif defined(__x86_64__)
    // Emulator path: hijack RIP with a return to an int3 gadget.
    *err = "x86_64 injector not implemented";
    detach(pid);
    return false;
#else
    *err = "unsupported ABI";
    detach(pid);
    return false;
#endif
}

#else  // !__ANDROID__

bool injector_available() { return false; }

bool inject_library(pid_t, const std::string&, std::string* err) {
    if (err) *err = "ptrace injector is Android-only in this build";
    return false;
}

#endif

}  // namespace ginger::inject
