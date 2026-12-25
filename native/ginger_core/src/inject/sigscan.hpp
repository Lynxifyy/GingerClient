#pragma once

#include <cstdint>
#include <string>
#include <string_view>
#include <vector>

namespace ginger::sig {

enum class Arch { Unknown, X86_64, Aarch64 };

enum class Range { Exec, ReadOnly };

// A module read straight off disk (mmap'd), addressed in link-time virtual
// addresses. `bias` converts them to runtime addresses: runtime = vaddr + bias.
class Image {
public:
    Image() = default;
    ~Image();
    Image(const Image&) = delete;
    Image& operator=(const Image&) = delete;
    Image(Image&&) noexcept;
    Image& operator=(Image&&) noexcept;

    static Image open(const std::string& path, uint64_t bias);
    // Same, but for a buffer the caller keeps alive.
    static Image from_memory(const uint8_t* data, size_t size, uint64_t bias);

    bool valid() const { return data_ != nullptr && size_ > 0; }
    const std::string& error() const { return error_; }
    Arch arch() const { return arch_; }
    uint64_t bias() const { return bias_; }

    bool read(uint64_t vaddr, void* out, size_t n) const;
    const uint8_t* ptr(uint64_t vaddr, size_t n) const;

    // First vaddr of the NUL-terminated string `text`, 0 when absent.
    uint64_t find_string(std::string_view text) const;

    // Value of a defined dynamic symbol, 0 when the image does not export it.
    // A stripped Roblox build exports none of Luau's entry points; a build that
    // keeps them (our fixture, a debuggable client) can be resolved exactly.
    uint64_t symbol(std::string_view name) const;

    // Instruction sites that load the address of `vaddr`. x86_64 matches
    // RIP-relative LEA/MOV with a 32-bit displacement; aarch64 matches the
    // ADRP + ADD/LDR pair. Returns link-time addresses of the instructions.
    std::vector<uint64_t> string_refs(uint64_t vaddr) const;

    // Function boundaries from .eh_frame_hdr (present in every Android .so).
    uint64_t func_start(uint64_t addr) const;
    uint64_t func_size(uint64_t addr) const;

    std::vector<uint64_t> callees(uint64_t func) const;
    std::vector<uint64_t> callers(uint64_t func) const;

    // Every function start the unwinder knows about, ascending.
    std::vector<uint64_t> functions() const;
    // True when the function contains a call through a register operand
    // (`call r64` on x86_64, `blr` on aarch64): a call to a function pointer that
    // arrived as an argument. Luau's protected-call primitive is the only small
    // function that does this; the allocator and panic hook call through memory.
    bool has_indirect_call(uint64_t func) const;

    // Function that references `text`, 0 when the string is absent or unused.
    uint64_t function_using_string(std::string_view text) const;

private:
    void parse();
    static bool symbol_matches(const char* str, size_t max, std::string_view name);
    struct Seg {
        uint64_t vaddr = 0;
        uint64_t size = 0;
        uint64_t offset = 0;
        bool exec = false;
    };
    const uint8_t* data_ = nullptr;
    size_t size_ = 0;
    bool owned_ = false;
    uint64_t bias_ = 0;
    Arch arch_ = Arch::Unknown;
    std::string error_;
    size_t dynsym_ = 0;
    size_t dynsym_count_ = 0;
    size_t dynstr_ = 0;
    size_t dynstr_size_ = 0;
    std::vector<Seg> segs_;
    std::vector<uint64_t> funcs_;  // sorted from .eh_frame_hdr
};

}  // namespace ginger::sig
