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

namespace {

// Length of the ModRM/SIB/displacement tail, plus the offset of a RIP-relative
// displacement (-1 when the operand is not PC-relative).
bool decode_modrm(const uint8_t* p, size_t available, size_t pos, size_t* end, int* disp_off) {
    if (pos >= available) return false;
    const uint8_t modrm = p[pos];
    const uint8_t mod = modrm >> 6;
    const uint8_t rm = modrm & 7;
    size_t n = pos + 1;
    bool rip = false;
    if (mod != 3 && rm == 4) {
        if (n >= available) return false;
        const uint8_t sib = p[n++];
        if (mod == 0 && (sib & 7) == 5) {
            rip = true;
            n += 4;
        }
    }
    if (mod == 0 && rm == 5) {
        rip = true;
        n += 4;
    } else if (mod == 1) {
        n += 1;
    } else if (mod == 2) {
        n += 4;
    }
    if (n > available) return false;
    *end = n;
    *disp_off = rip ? static_cast<int>(n - 4) : -1;
    return true;
}

bool has_modrm(uint8_t op) {
    switch (op) {
        case 0x89: case 0x8B: case 0x8D: case 0x01: case 0x03: case 0x09: case 0x0B:
        case 0x21: case 0x29: case 0x2B: case 0x31: case 0x33: case 0x39: case 0x3B:
        case 0x85: case 0x63: case 0xFF: case 0x8F: case 0x87:
            return true;
        default:
            return false;
    }
}

}  // namespace

bool relocate_x86_64(const uint8_t* src, size_t available, uint64_t src_addr, uint64_t dst_addr,
                     size_t want, std::vector<uint8_t>& out, size_t* consumed, std::string* err) {
    out.clear();
    size_t i = 0;
    while (i < want) {
        if (i >= available) {
            if (err) *err = "prologue shorter than requested";
            return false;
        }
        const size_t insn_start = i;
        bool rex_w = false;
        while (i < available) {
            const uint8_t b = src[i];
            if (b == 0x66 || b == 0xF2 || b == 0xF3 || b == 0x64 || b == 0x65 || b == 0x2E || b == 0x3E || b == 0x67) {
                ++i;
                continue;
            }
            if (b >= 0x40 && b <= 0x4F) {
                rex_w = (b & 0x08) != 0;
                ++i;
                continue;
            }
            break;
        }
        if (i >= available) {
            if (err) *err = "truncated prefixes";
            return false;
        }
        const uint8_t op = src[i++];
        int disp_off = -1;
        size_t end = i;

        if (op == 0x0F) {
            if (i >= available) {
                if (err) *err = "truncated 0f opcode";
                return false;
            }
            const uint8_t op2 = src[i++];
            if (op2 == 0x1E) {  // endbr64 / hint
                if (i < available) ++i;
            } else {
                if (!decode_modrm(src, available, i, &end, &disp_off)) {
                    if (err) *err = "truncated 0f operand";
                    return false;
                }
                i = end;
            }
        } else if ((op >= 0x50 && op <= 0x5F) || op == 0x90 || op == 0x98 || op == 0x99 || op == 0xCC) {
            // push/pop/nop/cdq
        } else if (op >= 0xB8 && op <= 0xBF && rex_w) {
            i += 8;  // movabs r64, imm64
            if (i > available) {
                if (err) *err = "truncated movabs";
                return false;
            }
        } else if (op == 0x83) {
            if (!decode_modrm(src, available, i, &end, &disp_off)) {
                if (err) *err = "truncated 83";
                return false;
            }
            i = end + 1;
        } else if (op == 0x81 || op == 0xC7) {
            if (!decode_modrm(src, available, i, &end, &disp_off)) {
                if (err) *err = "truncated 81";
                return false;
            }
            i = end + 4;
        } else if (has_modrm(op)) {
            if (!decode_modrm(src, available, i, &end, &disp_off)) {
                if (err) *err = "truncated modrm operand";
                return false;
            }
            i = end;
        } else if (op == 0xE8 || op == 0xE9) {
            if (i + 4 > available) {
                if (err) *err = "truncated rel32";
                return false;
            }
            int32_t rel = 0;
            std::memcpy(&rel, src + i, 4);
            const int64_t target = static_cast<int64_t>(src_addr + i + 4) + rel;
            const int64_t new_rel = target - static_cast<int64_t>(dst_addr + out.size() + (i - insn_start) + 4);
            if (!fits(new_rel, 32)) {
                if (err) *err = "rel32 out of range";
                return false;
            }
            std::vector<uint8_t> copy(src + insn_start, src + i + 4);
            const int32_t nr = static_cast<int32_t>(new_rel);
            std::memcpy(copy.data() + (i - insn_start), &nr, 4);
            out.insert(out.end(), copy.begin(), copy.end());
            i += 4;
            continue;
        } else {
            if (err) {
                char buf[64];
                std::snprintf(buf, sizeof(buf), "unsupported x86 opcode 0x%02x", op);
                *err = buf;
            }
            return false;
        }

        if (i > available) {
            if (err) *err = "truncated instruction";
            return false;
        }
        std::vector<uint8_t> copy(src + insn_start, src + i);
        if (disp_off >= 0) {
            const size_t rel = static_cast<size_t>(disp_off) - (i - insn_start);
            const size_t at = copy.size() + rel - 4;
            int32_t disp = 0;
            std::memcpy(&disp, copy.data() + at, 4);
            const int64_t target = static_cast<int64_t>(src_addr + i) + disp;
            const int64_t nd = target - static_cast<int64_t>(dst_addr + out.size() + copy.size());
            if (!fits(nd, 32)) {
                if (err) *err = "rip-relative displacement out of range";
                return false;
            }
            const int32_t v = static_cast<int32_t>(nd);
            std::memcpy(copy.data() + at, &v, 4);
        }
        out.insert(out.end(), copy.begin(), copy.end());
    }
    if (consumed) *consumed = i;
    return true;
}

void emit_jump_x86_64(uint8_t* dst, uint64_t target) {
    dst[0] = 0xFF;  // JMP qword ptr [rip+disp32]
    dst[1] = 0x25;
    const int32_t zero = 0;
    std::memcpy(dst + 2, &zero, sizeof(zero));
    std::memcpy(dst + 6, &target, sizeof(uint64_t));
}

}  // namespace ginger::hook
