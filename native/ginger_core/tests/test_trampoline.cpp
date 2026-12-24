#include "inject/trampoline.hpp"

#include <cstring>
#include <vector>

#include "test_harness.hpp"

using ginger::hook::Arch;

static int64_t sext26(uint32_t imm) {
    int64_t v = imm & 0x03FFFFFF;
    if (v & (1 << 25)) v -= (1 << 26);
    return v;
}

static int64_t branch_target(uint32_t insn, uint64_t addr) {
    return static_cast<int64_t>(addr) + (sext26(insn) << 2);
}

static int64_t adrp_target_page(uint32_t insn, uint64_t addr) {
    uint32_t immlo = (insn >> 29) & 0x3;
    uint32_t immhi = (insn >> 5) & 0x7FFFF;
    int64_t imm = static_cast<int64_t>((immhi << 2) | immlo);
    if (imm & (1 << 20)) imm -= (1 << 21);
    return static_cast<int64_t>(addr & ~0xFFFull) + (imm << 12);
}

TEST(trampoline_emit_jump_aarch64) {
    uint32_t buf[4] = {0, 0, 0, 0};
    ginger::hook::emit_jump_aarch64(buf, 0xDEADBEEF12345678ull);
    CHECK_EQ(buf[0], 0x58000050u);
    CHECK_EQ(buf[1], 0xD61F0200u);
    uint64_t t = 0;
    std::memcpy(&t, &buf[2], 8);
    CHECK_EQ(t, 0xDEADBEEF12345678ull);
}

TEST(trampoline_relocates_branch) {
    uint32_t src[1] = {0x14000000u | 0x400u};  // B +0x1000
    std::vector<uint32_t> out;
    std::string err;
    CHECK(ginger::hook::relocate_aarch64(src, 1, 0x1000, 0x5000, out, &err));
    CHECK_EQ(out.size(), static_cast<size_t>(1));
    if (!out.empty()) CHECK_EQ(branch_target(out[0], 0x5000), static_cast<int64_t>(0x2000));
}

TEST(trampoline_relocates_adrp) {
    // ADRP X0, +2 pages from 0x1000 -> target page 0x3000
    uint32_t src[1] = {0x90000000u | (2u << 29)};
    std::vector<uint32_t> out;
    std::string err;
    CHECK(ginger::hook::relocate_aarch64(src, 1, 0x1000, 0x5000, out, &err));
    if (!out.empty()) CHECK_EQ(adrp_target_page(out[0], 0x5000), static_cast<int64_t>(0x3000));
}

TEST(trampoline_copies_position_independent_instructions) {
    uint32_t src[1] = {0xD503201Fu};  // NOP
    std::vector<uint32_t> out;
    std::string err;
    CHECK(ginger::hook::relocate_aarch64(src, 1, 0x1000, 0x5000, out, &err));
    CHECK_EQ(out.size(), static_cast<size_t>(1));
    if (!out.empty()) CHECK_EQ(out[0], 0xD503201Fu);
}

TEST(trampoline_rejects_far_branch) {
    uint32_t src[1] = {0x14000000u};  // B +0
    std::vector<uint32_t> out;
    std::string err;
    // Move the trampoline 4 GiB away: the 26-bit offset cannot reach back.
    CHECK(!ginger::hook::relocate_aarch64(src, 1, 0x1000, 0x100000000ull, out, &err));
    CHECK(!err.empty());
}

TEST(trampoline_emit_jump_x86_64) {
    uint8_t buf[14] = {0};
    ginger::hook::emit_jump_x86_64(buf, 0x1122334455667788ull);
    CHECK_EQ(buf[0], 0xFF);
    CHECK_EQ(buf[1], 0x25);
    int32_t disp = 1;
    std::memcpy(&disp, buf + 2, 4);
    CHECK_EQ(disp, 0);
    uint64_t t = 0;
    std::memcpy(&t, buf + 6, 8);
    CHECK_EQ(t, 0x1122334455667788ull);
}

TEST(trampoline_host_arch_is_known) {
    CHECK(ginger::hook::host_arch() != Arch::Unknown);
}
