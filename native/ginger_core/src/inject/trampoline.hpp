#pragma once

#include <cstdint>
#include <string>
#include <vector>

namespace ginger::hook {

enum class Arch { Aarch64, ArmThumb, X86_64, Unknown };

Arch host_arch();
const char* arch_name(Arch a);

// ---- AArch64 -------------------------------------------------------------
// Copy `count` instructions from `src` to a trampoline at `dst_addr`, fixing up
// PC-relative instructions. Returns false (with a reason) when a prologue
// contains a PC-relative form we do not rewrite; the caller then falls back to
// a different hook strategy rather than corrupting the target.
bool relocate_aarch64(const uint32_t* src, size_t count, uint64_t src_addr, uint64_t dst_addr,
                      std::vector<uint32_t>& out, std::string* err);

// 16-byte absolute jump: `LDR X16, #8 ; BR X16 ; .quad target`.
void emit_jump_aarch64(uint32_t* dst, uint64_t target);
constexpr size_t kJumpSizeAarch64 = 16;

// ---- x86_64 --------------------------------------------------------------
// Relocate the first `want` bytes of a function prologue. `consumed` receives
// the number of source bytes actually relocated (>= want). Returns false when
// the prologue contains an instruction form we cannot safely move.
bool relocate_x86_64(const uint8_t* src, size_t available, uint64_t src_addr, uint64_t dst_addr,
                     size_t want, std::vector<uint8_t>& out, size_t* consumed, std::string* err);

// 14-byte absolute jump: `JMP qword ptr [rip+0] ; .quad target`. Register-free,
// which matters because the jump replaces a prologue whose registers are live.
void emit_jump_x86_64(uint8_t* dst, uint64_t target);
constexpr size_t kJumpSizeX86_64 = 14;

}  // namespace ginger::hook
