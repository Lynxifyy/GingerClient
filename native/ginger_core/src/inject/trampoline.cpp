#include "trampoline.hpp"

#include <cstring>

namespace ginger::hook {
namespace {

int64_t sext(uint64_t value, int bits) {
    uint64_t sign = 1ull << (bits - 1);
    return static_cast<int64_t>((value ^ sign) - sign);
}

bool fits(int64_t value, int bits) {
    int64_t lo = -(1ll << (bits - 1));
    int64_t hi = (1ll << (bits - 1)) - 1;
    return value >= lo && value <= hi;
}

uint32_t encode_imm19(int64_t byte_offset, uint32_t insn) {
    int64_t imm = byte_offset >> 2;
    return (insn & ~0x00FFFFE0u) | (static_cast<uint32_t>(imm) & 0x7FFFFu) << 5;
}

uint32_t encode_imm26(int64_t byte_offset, uint32_t insn) {
    int64_t imm = byte_offset >> 2;
    return (insn & ~0x03FFFFFFu) | (static_cast<uint32_t>(imm) & 0x03FFFFFFu);
}

uint32_t encode_adr_imm(int64_t imm, uint32_t insn) {
    uint32_t u = static_cast<uint32_t>(imm);
    uint32_t immlo = (u >> 0) & 0x3;
    uint32_t immhi = (u >> 2) & 0x7FFFF;
    return (insn & 0x9F00001Fu) | (immlo << 29) | (immhi << 5);
}

bool relocate_one_aarch64(uint32_t insn, uint64_t insn_addr, uint64_t dst_addr, uint32_t* out, std::string* err) {
    // B / BL
    if ((insn & 0x7C000000u) == 0x14000000u) {
        int64_t off = sext(insn & 0x03FFFFFFu, 26) << 2;
        int64_t target = static_cast<int64_t>(insn_addr) + off;
        int64_t new_off = target - static_cast<int64_t>(dst_addr);
        if (!fits(new_off >> 2, 26)) {
            *err = "B/BL target out of range after relocation";
            return false;
        }
        *out = encode_imm26(new_off, insn);
        return true;
    }
    // B.cond
    if ((insn & 0xFF000010u) == 0x54000000u) {
        int64_t off = sext((insn >> 5) & 0x7FFFFu, 19) << 2;
        int64_t target = static_cast<int64_t>(insn_addr) + off;
        int64_t new_off = target - static_cast<int64_t>(dst_addr);
        if (!fits(new_off >> 2, 19)) {
            *err = "B.cond target out of range after relocation";
            return false;
        }
        *out = encode_imm19(new_off, insn);
        return true;
    }
    // CBZ / CBNZ
    if ((insn & 0x7E000000u) == 0x34000000u) {
        int64_t off = sext((insn >> 5) & 0x7FFFFu, 19) << 2;
        int64_t target = static_cast<int64_t>(insn_addr) + off;
        int64_t new_off = target - static_cast<int64_t>(dst_addr);
        if (!fits(new_off >> 2, 19)) {
            *err = "CBZ/CBNZ target out of range after relocation";
            return false;
        }
        *out = encode_imm19(new_off, insn);
        return true;
    }
    // LDR (literal)
    if ((insn & 0x3B000000u) == 0x18000000u) {
        int64_t off = sext((insn >> 5) & 0x7FFFFu, 19) << 2;
        int64_t target = static_cast<int64_t>(insn_addr) + off;
        int64_t new_off = target - static_cast<int64_t>(dst_addr);
        if (!fits(new_off >> 2, 19)) {
            *err = "LDR literal target out of range after relocation";
            return false;
        }
        *out = encode_imm19(new_off, insn);
        return true;
    }
    // ADR
    if ((insn & 0x9F000000u) == 0x10000000u) {
        int64_t imm = sext((((insn >> 5) & 0x7FFFFu) << 2) | ((insn >> 29) & 0x3), 21);
        int64_t target = static_cast<int64_t>(insn_addr) + imm;
        int64_t new_imm = target - static_cast<int64_t>(dst_addr);
        if (!fits(new_imm, 21)) {
            *err = "ADR target out of range after relocation";
            return false;
        }
        *out = encode_adr_imm(new_imm, insn);
        return true;
    }
    // ADRP
    if ((insn & 0x9F000000u) == 0x90000000u) {
        int64_t imm = sext((((insn >> 5) & 0x7FFFFu) << 2) | ((insn >> 29) & 0x3), 21);
        int64_t target_page = static_cast<int64_t>(insn_addr & ~0xFFFull) + (imm << 12);
        int64_t new_page = static_cast<int64_t>(dst_addr & ~0xFFFull);
        int64_t new_imm = (target_page - new_page) >> 12;
        if (!fits(new_imm, 21)) {
            *err = "ADRP target out of range after relocation";
            return false;
        }
        *out = encode_adr_imm(new_imm, insn);
        return true;
    }
    // Everything else is position-independent for our purposes (data processing,
    // loads/stores with register addressing, etc.). Copy verbatim.
    *out = insn;
    return true;
}

}  // namespace

Arch host_arch() {
#if defined(__aarch64__)
    return Arch::Aarch64;
#elif defined(__arm__)
    return Arch::ArmThumb;
#elif defined(__x86_64__)
    return Arch::X86_64;
#else
    return Arch::Unknown;
#endif
}

const char* arch_name(Arch a) {
    switch (a) {
        case Arch::Aarch64: return "arm64";
        case Arch::ArmThumb: return "armv7";
        case Arch::X86_64: return "x86_64";
        default: return "unknown";
    }
}

bool relocate_aarch64(const uint32_t* src, size_t count, uint64_t src_addr, uint64_t dst_addr,
                      std::vector<uint32_t>& out, std::string* err) {
    out.clear();
    out.reserve(count);
    for (size_t i = 0; i < count; ++i) {
        uint32_t relocated = 0;
        std::string reason;
        if (!relocate_one_aarch64(src[i], src_addr + i * 4, dst_addr + i * 4, &relocated, &reason)) {
            if (err) *err = reason;
            return false;
        }
        out.push_back(relocated);
    }
    return true;
}

void emit_jump_aarch64(uint32_t* dst, uint64_t target) {
    dst[0] = 0x58000050u;  // LDR X16, #8
    dst[1] = 0xD61F0200u;  // BR X16
    uint64_t t = target;
    std::memcpy(&dst[2], &t, sizeof(uint64_t));
}

bool relocate_x86_64(const uint8_t* src, size_t available, uint64_t src_addr, uint64_t dst_addr,
                     size_t want, std::vector<uint8_t>& out, size_t* consumed, std::string* err) {
    out.clear();
    size_t i = 0;
    while (i < want) {
        if (i >= available) {
            if (err) *err = "prologue shorter than requested";
            return false;
        }
        const uint8_t* p = src + i;
        uint64_t addr = src_addr + i;
        uint8_t op = p[0];

        // push/pop reg (1 byte)
        if (op == 0x55 || op == 0x5D || (op >= 0x50 && op <= 0x57) || (op >= 0x58 && op <= 0x5F)) {
            out.push_back(op);
            i += 1;
            continue;
        }
        // REX.W + (mov r/m, r | mov r, r/m | lea | sub | add | and)
        if (op == 0x48 && i + 2 < available) {
            uint8_t op2 = p[1];
            uint8_t modrm = p[2];
            uint8_t mod = modrm >> 6;
            uint8_t rm = modrm & 7;
            if (op2 == 0x89 || op2 == 0x8B || op2 == 0x8D || op2 == 0x83 || op2 == 0x81 || op2 == 0x05) {
                size_t len = 3;
                int64_t disp_off = -1;
                if (mod == 0 && rm == 5) {  // RIP-relative
                    disp_off = 3;
                    len += 4;
                } else if (mod == 1) {
                    len += 1;
                } else if (mod == 2) {
                    len += 4;
                }
                if (op2 == 0x83) len += 1;
                if (op2 == 0x81) len += 4;
                if (i + len > available) {
                    if (err) *err = "truncated instruction";
                    return false;
                }
                std::vector<uint8_t> copy(p, p + len);
                if (disp_off >= 0) {
                    int32_t disp;
                    std::memcpy(&disp, p + disp_off, 4);
                    int64_t target = static_cast<int64_t>(addr + len) + disp;
                    int64_t new_disp = target - static_cast<int64_t>(dst_addr + out.size() + len);
                    if (!fits(new_disp, 32)) {
                        if (err) *err = "rip-relative displacement out of range";
                        return false;
                    }
                    int32_t nd = static_cast<int32_t>(new_disp);
                    std::memcpy(&copy[disp_off], &nd, 4);
                }
                out.insert(out.end(), copy.begin(), copy.end());
                i += len;
                continue;
            }
        }
        // jmp rel32 / call rel32
        if (op == 0xE9 || op == 0xE8) {
            if (i + 5 > available) {
                if (err) *err = "truncated rel32";
                return false;
            }
            int32_t rel;
            std::memcpy(&rel, p + 1, 4);
            int64_t target = static_cast<int64_t>(addr + 5) + rel;
            int64_t new_rel = target - static_cast<int64_t>(dst_addr + out.size() + 5);
            if (!fits(new_rel, 32)) {
                if (err) *err = "rel32 out of range";
                return false;
            }
            out.push_back(op);
            int32_t nr = static_cast<int32_t>(new_rel);
            const uint8_t* b = reinterpret_cast<const uint8_t*>(&nr);
            out.insert(out.end(), b, b + 4);
            i += 5;
            continue;
        }
        // jmp rel8
        if (op == 0xEB) {
            if (i + 2 > available) {
                if (err) *err = "truncated rel8";
                return false;
            }
            int8_t rel = static_cast<int8_t>(p[1]);
            int64_t target = static_cast<int64_t>(addr + 2) + rel;
            int64_t new_rel = target - static_cast<int64_t>(dst_addr + out.size() + 2);
            if (!fits(new_rel, 8)) {
                if (err) *err = "rel8 out of range";
                return false;
            }
            out.push_back(op);
            out.push_back(static_cast<uint8_t>(static_cast<int8_t>(new_rel)));
            i += 2;
            continue;
        }
        if (err) {
            char buf[64];
            std::snprintf(buf, sizeof(buf), "unsupported x86 opcode 0x%02x", op);
            *err = buf;
        }
        return false;
    }
    if (consumed) *consumed = i;
    return true;
}

void emit_jump_x86_64(uint8_t* dst, uint64_t target) {
    dst[0] = 0x48;
    dst[1] = 0xB8;  // MOVABS RAX, imm64
    std::memcpy(dst + 2, &target, 8);
    dst[10] = 0xFF;
    dst[11] = 0xE0;  // JMP RAX
}

}  // namespace ginger::hook
