#include "elf.hpp"

#include <cstring>

namespace ginger::elf {
namespace {

// Minimal ELF64 structures (we only need the 64-bit path; Roblox ships 64-bit
// and 32-bit libs, but the 32-bit payload is handled by the armeabi-v7a build
// of this same code compiled as 32-bit, where these structs differ — see the
// `#if` below).
#if UINTPTR_MAX == 0xffffffffu
struct Ehdr {
    unsigned char e_ident[16];
    uint16_t e_type, e_machine;
    uint32_t e_version, e_entry, e_phoff, e_shoff;
    uint32_t e_flags;
    uint16_t e_ehsize, e_phentsize, e_phnum, e_shentsize, e_shnum, e_shstrndx;
};
struct Shdr {
    uint32_t sh_name, sh_type;
    uint32_t sh_flags, sh_addr, sh_offset, sh_size;
    uint32_t sh_link, sh_info, sh_addralign, sh_entsize;
};
struct Sym {
    uint32_t st_name, st_value, st_size;
    unsigned char st_info, st_other;
    uint16_t st_shndx;
};
#else
struct Ehdr {
    unsigned char e_ident[16];
    uint16_t e_type, e_machine;
    uint32_t e_version;
    uint64_t e_entry, e_phoff, e_shoff;
    uint32_t e_flags;
    uint16_t e_ehsize, e_phentsize, e_phnum, e_shentsize, e_shnum, e_shstrndx;
};
struct Shdr {
    uint32_t sh_name, sh_type;
    uint64_t sh_flags, sh_addr, sh_offset, sh_size;
    uint32_t sh_link, sh_info;
    uint64_t sh_addralign, sh_entsize;
};
struct Sym {
    uint32_t st_name;
    unsigned char st_info, st_other;
    uint16_t st_shndx;
    uint64_t st_value, st_size;
};
#endif

constexpr uint32_t SHT_SYMTAB = 2;
constexpr uint32_t SHT_DYNSYM = 11;

template <typename T>
bool in_bounds(size_t offset, size_t count, size_t size) {
    return offset <= size && count <= (size - offset) / sizeof(T);
}

const char* str_at(const uint8_t* base, size_t strtab_off, size_t strtab_size, uint32_t name_off) {
    if (name_off >= strtab_size) return nullptr;
    const char* s = reinterpret_cast<const char*>(base + strtab_off + name_off);
    // Bounded scan for NUL.
    size_t max = strtab_size - name_off;
    if (memchr(s, 0, max) == nullptr) return nullptr;
    return s;
}

}  // namespace

Parsed parse(const uint8_t* data, size_t size) {
    Parsed out;
    if (data == nullptr || size < sizeof(Ehdr)) {
        out.error = "image too small";
        return out;
    }
    const auto* eh = reinterpret_cast<const Ehdr*>(data);
    if (memcmp(eh->e_ident, "\x7f" "ELF", 4) != 0) {
        out.error = "not an ELF image";
        return out;
    }
    const uint8_t klass = eh->e_ident[4];
    const uint8_t data_enc = eh->e_ident[5];
    if (klass != (sizeof(void*) == 8 ? 2 : 1)) {
        out.error = "ELF class does not match host pointer size";
        return out;
    }
    if (data_enc != 1) {  // little-endian only
        out.error = "big-endian ELF unsupported";
        return out;
    }
    out.machine = eh->e_machine;

    if (!in_bounds<Shdr>(eh->e_shoff, eh->e_shnum, size)) {
        out.error = "section header table out of bounds";
        return out;
    }
    const auto* shdrs = reinterpret_cast<const Shdr*>(data + eh->e_shoff);

    for (uint16_t i = 0; i < eh->e_shnum; ++i) {
        const Shdr& sh = shdrs[i];
        if (sh.sh_type != SHT_DYNSYM && sh.sh_type != SHT_SYMTAB) continue;
        if (sh.sh_entsize != sizeof(Sym) || !in_bounds<Sym>(sh.sh_offset, sh.sh_size / sizeof(Sym), size)) continue;
        if (sh.sh_link >= eh->e_shnum) continue;
        const Shdr& str = shdrs[sh.sh_link];
        if (str.sh_offset > size || str.sh_size > size - str.sh_offset) continue;

        const size_t count = sh.sh_size / sizeof(Sym);
        const auto* syms = reinterpret_cast<const Sym*>(data + sh.sh_offset);
        for (size_t s = 0; s < count; ++s) {
            const Sym& sy = syms[s];
            if (sy.st_name == 0) continue;
            const char* name = str_at(data, str.sh_offset, str.sh_size, sy.st_name);
            if (name == nullptr || name[0] == '\0') continue;
            Symbol sym;
            sym.name = name;
            sym.value = sy.st_value;
            sym.size = sy.st_size;
            sym.bind = sy.st_info >> 4;
            sym.type = sy.st_info & 0xf;
            sym.dynamic = (sh.sh_type == SHT_DYNSYM);
            out.symbols.push_back(std::move(sym));
        }
    }

    out.valid = true;
    return out;
}

const Symbol* find(const Parsed& parsed, const std::string& name) {
    // Prefer the dynamic table (what the linker exposes), then fall back.
    for (const auto& s : parsed.symbols) {
        if (s.dynamic && s.name == name) return &s;
    }
    for (const auto& s : parsed.symbols) {
        if (s.name == name) return &s;
    }
    return nullptr;
}

bool resolve(const Parsed& parsed, const std::string& name, uint64_t load_bias, uint64_t* out) {
    const Symbol* s = find(parsed, name);
    if (s == nullptr || s->value == 0) return false;
    if (out) *out = load_bias + s->value;
    return true;
}

}  // namespace ginger::elf
