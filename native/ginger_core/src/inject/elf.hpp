#pragma once

#include <cstdint>
#include <string>
#include <vector>

namespace ginger::elf {

struct Symbol {
    std::string name;
    uint64_t value = 0;
    uint64_t size = 0;
    uint8_t bind = 0;
    uint8_t type = 0;
    bool dynamic = false;
};

struct Parsed {
    bool valid = false;
    std::string error;
    uint16_t machine = 0;  // EM_AARCH64 = 183, EM_X86_64 = 62
    std::vector<Symbol> symbols;
};

// Parse an ELF64 image held entirely in memory (e.g. the first LOAD segment of
// a library read out of /proc/pid/maps). Only `.dynsym` and `.symtab` are read.
Parsed parse(const uint8_t* data, size_t size);

const Symbol* find(const Parsed& parsed, const std::string& name);

// Resolve a symbol's runtime address: `load_bias + st_value`.
bool resolve(const Parsed& parsed, const std::string& name, uint64_t load_bias, uint64_t* out);

}  // namespace ginger::elf
