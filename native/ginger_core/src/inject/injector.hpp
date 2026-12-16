#pragma once

#include <sys/types.h>

#include <cstdint>
#include <string>

namespace ginger::inject {

// Find a running process by name. Matches /proc/<pid>/comm exactly, or the
// basename of argv[0]. Returns -1 when not found.
pid_t find_pid(const std::string& name);

// Resolve `symbol` in `module` (e.g. "libroblox.so") for a live process using
// /proc/<pid>/maps for the load bias and the on-disk ELF for the symbol table.
bool resolve_remote_symbol(pid_t pid, const std::string& module, const std::string& symbol, uint64_t* addr);

// Load `path` (a .so) into a live process. Root/ptrace-capable devices only.
// Returns false with a reason when ptrace is unavailable or the target denies it.
bool inject_library(pid_t pid, const std::string& path, std::string* err);

// True when this build has a real ptrace injector compiled in.
bool injector_available();

}  // namespace ginger::inject
