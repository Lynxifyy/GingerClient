#include "sigscan.hpp"

#include <fcntl.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <unistd.h>

#include <algorithm>
#include <cstring>
#include <elf.h>

namespace ginger::sig {
namespace {

constexpr uint64_t kMaxFuncSpan = 8u << 20;  // FDE gaps are padding, not code

uint64_t sext64(uint64_t v, int bits) {
    uint64_t sign = 1ull << (bits - 1);
    return (v ^ sign) - sign;
}

bool in_seg(const std::vector<uint64_t>& starts, uint64_t addr) {
    return std::binary_search(starts.begin(), starts.end(), addr);
}

// x86_64: is there a RIP-relative LEA/MOV ending at `end` that loads `target`?
bool rip_load_site(const uint8_t* text, size_t size, uint64_t text_vaddr, uint64_t target, uint64_t* site) {
    for (size_t i = 4; i < size; ++i) {
        int32_t disp = 0;
        std::memcpy(&disp, text + i - 4, 4);
        if (text_vaddr + i + static_cast<int64_t>(disp) != target) continue;
        const size_t end = i;
        // [REX] [op] [modrm=mod00 rm101] [disp32]
        if (end >= 7) {
            uint8_t rex = text[end - 7];
            uint8_t op = text[end - 6];
            uint8_t modrm = text[end - 5];
            if (rex >= 0x40 && rex <= 0x4F && (modrm & 0xC7) == 0x05 &&
                (op == 0x8D || op == 0x8B || op == 0x89 || op == 0x03 || op == 0x2B || op == 0x39 || op == 0x3B)) {
                *site = text_vaddr + end - 7;
                return true;
            }
        }
        if (end >= 6) {
            uint8_t op = text[end - 6];
            uint8_t modrm = text[end - 5];
            if ((modrm & 0xC7) == 0x05 &&
                (op == 0x8D || op == 0x8B || op == 0x89 || op == 0x03 || op == 0x2B || op == 0x39 || op == 0x3B)) {
                *site = text_vaddr + end - 6;
                return true;
            }
        }
    }
    return false;
}

}  // namespace

Image::~Image() {
    if (owned_ && data_) munmap(const_cast<uint8_t*>(data_), size_);
}

Image::Image(Image&& other) noexcept { *this = std::move(other); }

Image& Image::operator=(Image&& other) noexcept {
    if (this == &other) return *this;
    if (owned_ && data_) munmap(const_cast<uint8_t*>(data_), size_);
    data_ = other.data_;
    size_ = other.size_;
    owned_ = other.owned_;
    bias_ = other.bias_;
    arch_ = other.arch_;
    error_ = std::move(other.error_);
    segs_ = std::move(other.segs_);
    funcs_ = std::move(other.funcs_);
    other.data_ = nullptr;
    other.size_ = 0;
    other.owned_ = false;
    return *this;
}

Image Image::open(const std::string& path, uint64_t bias) {
    Image img;
    int fd = ::open(path.c_str(), O_RDONLY | O_CLOEXEC);
    if (fd < 0) {
        img.error_ = "open failed: " + path;
        return img;
    }
    struct stat st {};
    if (fstat(fd, &st) != 0 || st.st_size < 64) {
        ::close(fd);
        img.error_ = "stat failed: " + path;
        return img;
    }
    void* map = mmap(nullptr, static_cast<size_t>(st.st_size), PROT_READ, MAP_PRIVATE, fd, 0);
    ::close(fd);
    if (map == MAP_FAILED) {
        img.error_ = "mmap failed: " + path;
        return img;
    }
    img.data_ = static_cast<const uint8_t*>(map);
    img.size_ = static_cast<size_t>(st.st_size);
    img.owned_ = true;
    img.bias_ = bias;
    img.parse();
    return img;
}

Image Image::from_memory(const uint8_t* data, size_t size, uint64_t bias) {
    Image img;
    img.data_ = data;
    img.size_ = size;
    img.bias_ = bias;
    img.parse();
    return img;
}

const uint8_t* Image::ptr(uint64_t vaddr, size_t n) const {
    for (const auto& s : segs_) {
        if (vaddr >= s.vaddr && vaddr + n <= s.vaddr + s.size) return data_ + s.offset + (vaddr - s.vaddr);
    }
    return nullptr;
}

bool Image::read(uint64_t vaddr, void* out, size_t n) const {
    const uint8_t* p = ptr(vaddr, n);
    if (!p) return false;
    std::memcpy(out, p, n);
    return true;
}

void Image::parse() {
    error_.clear();
    segs_.clear();
    funcs_.clear();
    if (!valid() || size_ < sizeof(Elf64_Ehdr)) {
        error_ = "image too small";
        return;
    }
    const auto* eh = reinterpret_cast<const Elf64_Ehdr*>(data_);
    if (std::memcmp(eh->e_ident, ELFMAG, SELFMAG) != 0 || eh->e_ident[EI_CLASS] != ELFCLASS64) {
        error_ = "not an ELF64 image";
        return;
    }
    // ET_EXEC images already carry final addresses; only shared objects need a bias.
    if (eh->e_type == ET_EXEC) bias_ = 0;
    arch_ = eh->e_machine == EM_X86_64 ? Arch::X86_64 : eh->e_machine == EM_AARCH64 ? Arch::Aarch64 : Arch::Unknown;
    if (arch_ == Arch::Unknown) {
        error_ = "unsupported machine";
        return;
    }

    const Elf64_Shdr* eh_frame_hdr = nullptr;
    const Elf64_Shdr* dynsym = nullptr;
    const Elf64_Shdr* dynstr = nullptr;
    if (eh->e_shoff != 0 && eh->e_shnum != 0) {
        const auto* sh = reinterpret_cast<const Elf64_Shdr*>(data_ + eh->e_shoff);
        const char* strtab = eh->e_shstrndx < eh->e_shnum
                                 ? reinterpret_cast<const char*>(data_ + sh[eh->e_shstrndx].sh_offset)
                                 : nullptr;
        for (uint16_t i = 0; i < eh->e_shnum; ++i) {
            const auto& s = sh[i];
            if (s.sh_type == SHT_NOBITS || s.sh_size == 0) continue;
            if (s.sh_offset + s.sh_size > size_) continue;
            Seg seg{s.sh_addr, s.sh_size, s.sh_offset, (s.sh_flags & SHF_EXECINSTR) != 0};
            segs_.push_back(seg);
            if (strtab && std::strcmp(strtab + s.sh_name, ".eh_frame_hdr") == 0) eh_frame_hdr = &s;
            if (strtab && std::strcmp(strtab + s.sh_name, ".dynsym") == 0) dynsym = &s;
            if (strtab && std::strcmp(strtab + s.sh_name, ".dynstr") == 0) dynstr = &s;
        }
    } else {
        const auto* ph = reinterpret_cast<const Elf64_Phdr*>(data_ + eh->e_phoff);
        for (uint16_t i = 0; i < eh->e_phnum; ++i) {
            if (ph[i].p_type != PT_LOAD) continue;
            if (ph[i].p_offset + ph[i].p_filesz > size_) continue;
            segs_.push_back({ph[i].p_vaddr, ph[i].p_filesz, ph[i].p_offset, (ph[i].p_flags & PF_X) != 0});
        }
    }
    if (segs_.empty()) {
        error_ = "no loadable segments";
        return;
    }
    if (dynsym != nullptr && dynstr != nullptr) {
        dynsym_ = dynsym->sh_offset;
        dynsym_count_ = dynsym->sh_size / sizeof(Elf64_Sym);
        dynstr_ = dynstr->sh_offset;
        dynstr_size_ = dynstr->sh_size;
    }

    if (!eh_frame_hdr) return;
    const uint8_t* hdr = data_ + eh_frame_hdr->sh_offset;
    const size_t hsz = eh_frame_hdr->sh_size;
    const uint64_t hbase = eh_frame_hdr->sh_addr;
    if (hsz < 12) return;
    // .eh_frame_hdr: version, eh_frame_ptr_enc, fde_count_enc, table_enc, then
    // the eh_frame pointer, the FDE count and the sorted (start, fde) table.
    const uint8_t count_enc = hdr[2];
    const size_t count_at = 8;
    const size_t table_at = count_at + ((count_enc & 0x7F) == 0x04 ? 8 : 4);
    uint32_t count = 0;
    if ((count_enc & 0x7F) == 0x04) {
        uint64_t wide = 0;
        std::memcpy(&wide, hdr + count_at, 8);
        count = static_cast<uint32_t>(wide);
    } else {
        std::memcpy(&count, hdr + count_at, 4);
    }
    auto decode = [&](uint8_t enc, size_t at, uint64_t* out) -> bool {
        if (at + 4 > hsz) return false;
        int32_t v = 0;
        std::memcpy(&v, hdr + at, 4);
        switch (enc & 0x7F) {
            case 0x03: *out = static_cast<uint32_t>(v); return true;
            case 0x0B: *out = static_cast<uint64_t>(v); return true;
            case 0x1B: *out = hbase + at + static_cast<int64_t>(v); return true;
            case 0x3A: *out = hbase + static_cast<uint32_t>(v); return true;
            case 0x3B: *out = hbase + static_cast<int64_t>(v); return true;
            default: return false;
        }
    };
    const uint8_t enc_table = hdr[3];
    funcs_.reserve(count);
    const size_t table = table_at;
    const size_t ent = 8;  // both fields are 4-byte encoded in practice
    for (uint32_t i = 0; i < count; ++i) {
        const size_t at = table + i * ent;
        uint64_t start = 0;
        if (!decode(enc_table, at, &start)) break;
        funcs_.push_back(start);
    }
    std::sort(funcs_.begin(), funcs_.end());
    funcs_.erase(std::unique(funcs_.begin(), funcs_.end()), funcs_.end());
}

bool Image::symbol_matches(const char* str, size_t max, std::string_view name) {
    const size_t n = std::min(max, name.size());
    if (std::strncmp(str, name.data(), n) == 0 && (n == max || str[n] == '\0')) return true;
    // Itanium C++ mangling: _Z<length><identifier><type...>. Comparing the first
    // identifier is enough to find `lua_pcall` inside `_Z9lua_pcallP9lua_Stateiii`.
    if (max < 4 || str[0] != '_' || str[1] != 'Z') return false;
    size_t at = 2;
    size_t len = 0;
    while (at < max && str[at] >= '0' && str[at] <= '9') {
        len = len * 10 + static_cast<size_t>(str[at] - '0');
        ++at;
    }
    // The length prefix is authoritative, so the type code that follows (for
    // example `P9lua_State`) does not need to be decoded.
    if (len != name.size() || at + len > max) return false;
    return std::strncmp(str + at, name.data(), len) == 0;
}

uint64_t Image::symbol(std::string_view name) const {
    if (!valid() || name.empty() || dynsym_count_ == 0) return 0;
    for (size_t i = 0; i < dynsym_count_; ++i) {
        Elf64_Sym sym{};
        std::memcpy(&sym, data_ + dynsym_ + i * sizeof(Elf64_Sym), sizeof(sym));
        if (sym.st_shndx == SHN_UNDEF || sym.st_value == 0) continue;
        if (sym.st_name >= dynstr_size_) continue;
        const char* str = reinterpret_cast<const char*>(data_ + dynstr_ + sym.st_name);
        if (symbol_matches(str, dynstr_size_ - sym.st_name, name)) return sym.st_value;
    }
    return 0;
}

uint64_t Image::find_string(std::string_view text) const {
    if (!valid() || text.empty()) return 0;
    const uint8_t* needle = reinterpret_cast<const uint8_t*>(text.data());
    const size_t n = text.size();
    for (const auto& s : segs_) {
        if (s.exec) continue;
        const uint8_t* base = data_ + s.offset;
        const uint8_t* hit = std::search(base, base + s.size, needle, needle + n);
        if (hit != base + s.size) return s.vaddr + static_cast<uint64_t>(hit - base);
    }
    return 0;
}

std::vector<uint64_t> Image::string_refs(uint64_t vaddr) const {
    std::vector<uint64_t> out;
    if (!valid() || vaddr == 0) return out;
    for (const auto& s : segs_) {
        if (!s.exec) continue;
        const uint8_t* text = data_ + s.offset;
        if (arch_ == Arch::X86_64) {
            uint64_t site = 0;
            if (rip_load_site(text, s.size, s.vaddr, vaddr, &site)) out.push_back(site);
        } else {
            const uint32_t* code = reinterpret_cast<const uint32_t*>(text);
            const size_t words = s.size / 4;
            for (size_t i = 0; i < words; ++i) {
                const uint32_t insn = code[i];
                if ((insn & 0x9F000000u) != 0x90000000u) continue;  // ADRP
                const uint64_t pc = s.vaddr + i * 4;
                const uint32_t immlo = (insn >> 29) & 0x3;
                const uint32_t immhi = (insn >> 5) & 0x7FFFF;
                const int64_t imm = static_cast<int64_t>((static_cast<uint64_t>(immhi) << 2) | immlo);
                const uint64_t page = (pc & ~0xFFFull) + (static_cast<uint64_t>(imm) << 12);
                const uint32_t rd = insn & 0x1F;
                for (size_t k = 1; k <= 3 && i + k < words; ++k) {
                    const uint32_t next = code[i + k];
                    if ((next & 0x7F000000u) == 0x11000000u && (next & 0x1F) == rd) {  // ADD imm
                        uint64_t add = (next >> 10) & 0xFFF;
                        if (next & (1u << 22)) add <<= 12;
                        const uint32_t rn = (next >> 5) & 0x1F;
                        if (rn == rd && page + add == vaddr) {
                            out.push_back(pc);
                            break;
                        }
                    }
                    if ((next & 0x3B000000u) == 0x39000000u && ((next >> 5) & 0x1F) == rd) {  // LDR (unsigned)
                        const uint64_t imm12 = ((next >> 10) & 0xFFF) * 8;
                        if (page + imm12 == vaddr) {
                            out.push_back(pc);
                            break;
                        }
                    }
                }
            }
        }
    }
    return out;
}

uint64_t Image::func_start(uint64_t addr) const {
    if (funcs_.empty()) return 0;
    auto it = std::upper_bound(funcs_.begin(), funcs_.end(), addr);
    if (it == funcs_.begin()) return 0;
    return *std::prev(it);
}

uint64_t Image::func_size(uint64_t addr) const {
    const uint64_t start = func_start(addr);
    if (start == 0) return 0;
    auto it = std::upper_bound(funcs_.begin(), funcs_.end(), start);
    if (it == funcs_.end()) return 0;
    const uint64_t span = *it - start;
    return std::min<uint64_t>(span, kMaxFuncSpan);
}

std::vector<uint64_t> Image::callees(uint64_t func) const {
    std::vector<uint64_t> out;
    const uint64_t start = func_start(func);
    const uint64_t size = func_size(func);
    if (start == 0 || size == 0) return out;
    std::vector<uint64_t> exec_starts;
    for (const auto& s : segs_) {
        if (!s.exec) continue;
        if (start >= s.vaddr && start < s.vaddr + s.size) {
            const uint64_t limit = std::min(start + size, s.vaddr + s.size);
            if (arch_ == Arch::X86_64) {
                const uint8_t* p = data_ + s.offset + (start - s.vaddr);
                for (uint64_t off = 0; off + 5 <= limit - start; ++off) {
                    if (p[off] != 0xE8) continue;
                    int32_t rel = 0;
                    std::memcpy(&rel, p + off + 1, 4);
                    out.push_back(start + off + 5 + static_cast<int64_t>(rel));
                }
            } else {
                const uint32_t* p = reinterpret_cast<const uint32_t*>(data_ + s.offset + (start - s.vaddr));
                const size_t words = (limit - start) / 4;
                for (size_t k = 0; k < words; ++k) {
                    if ((p[k] & 0xFC000000u) != 0x94000000u) continue;  // BL
                    const int64_t imm = static_cast<int64_t>(sext64(p[k] & 0x03FFFFFFu, 26) << 2);
                    out.push_back(start + k * 4 + imm);
                }
            }
            break;
        }
    }
    std::sort(out.begin(), out.end());
    out.erase(std::unique(out.begin(), out.end()), out.end());
    return out;
}

std::vector<uint64_t> Image::functions() const { return funcs_; }

bool Image::has_indirect_call(uint64_t func) const {
    const uint64_t start = func_start(func);
    const uint64_t size = func_size(func);
    if (start == 0 || size == 0) return false;
    for (const auto& s : segs_) {
        if (!s.exec) continue;
        if (start < s.vaddr || start >= s.vaddr + s.size) continue;
        const uint64_t limit = std::min(start + size, s.vaddr + s.size);
        const uint8_t* p = data_ + s.offset + (start - s.vaddr);
        if (arch_ == Arch::X86_64) {
            // Only a register operand counts: Luau's protected-call primitive calls
            // a function pointer it was handed (`call r64`), while the allocator and
            // the panic hook go through a struct field (`call [r64+disp]`).
            for (uint64_t off = 0; off + 2 <= limit - start; ++off) {
                if (p[off] != 0xFF) continue;
                if ((p[off + 1] & 0xC0) != 0xC0) continue;
                if (((p[off + 1] >> 3) & 7) == 2) return true;
            }
        } else if (arch_ == Arch::Aarch64) {
            const uint32_t* q = reinterpret_cast<const uint32_t*>(p);
            for (uint64_t k = 0; k < (limit - start) / 4; ++k) {
                if ((q[k] & 0xFFFFFC1Fu) == 0xD63F0000u) return true;  // blr
            }
        }
        return false;
    }
    return false;
}

std::vector<uint64_t> Image::callers(uint64_t func) const {
    std::vector<uint64_t> out;
    for (const auto& s : segs_) {
        if (!s.exec) continue;
        if (arch_ == Arch::X86_64) {
            const uint8_t* p = data_ + s.offset;
            for (uint64_t off = 0; off + 5 <= s.size; ++off) {
                if (p[off] != 0xE8) continue;
                int32_t rel = 0;
                std::memcpy(&rel, p + off + 1, 4);
                if (s.vaddr + off + 5 + static_cast<int64_t>(rel) == func) out.push_back(s.vaddr + off);
            }
        } else {
            const uint32_t* p = reinterpret_cast<const uint32_t*>(data_ + s.offset);
            const size_t words = s.size / 4;
            for (size_t k = 0; k < words; ++k) {
                if ((p[k] & 0xFC000000u) != 0x94000000u) continue;
                const uint64_t pc = s.vaddr + k * 4;
                const int64_t imm = static_cast<int64_t>(sext64(p[k] & 0x03FFFFFFu, 26) << 2);
                if (pc + imm == func) out.push_back(pc);
            }
        }
    }
    return out;
}

uint64_t Image::function_using_string(std::string_view text) const {
    const uint64_t str = find_string(text);
    if (str == 0) return 0;
    for (uint64_t site : string_refs(str)) {
        const uint64_t fn = func_start(site);
        if (fn != 0) return fn;
    }
    return 0;
}

}  // namespace ginger::sig
