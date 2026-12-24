#pragma once

#include <cstddef>
#include <cstdint>
#include <string>

namespace ginger::hook {

// Patch `target` so that calls land in `replacement`. The bytes that were
// overwritten are relocated into a fresh executable page and `trampoline`
// receives its address, so the hook can call the original.
//
// Returns false (with a reason) when the prologue cannot be relocated; the
// caller must not fall back to a blind patch.
bool install(void* target, void* replacement, void** trampoline, std::string* err);

// Release a trampoline page handed out by install().
void release(void* trampoline);

}  // namespace ginger::hook
