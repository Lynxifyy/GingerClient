#pragma once

#include <cstdint>
#include <istream>
#include <string>
#include <vector>

namespace ginger::maps {

struct MapEntry {
    uint64_t start = 0;
    uint64_t end = 0;
    uint64_t offset = 0;
    std::string perms;   // e.g. "r-xp"
    std::string path;    // may be empty for anonymous maps
    bool executable() const { return perms.size() >= 3 && perms[2] == 'x'; }
    bool readable() const { return perms.size() >= 1 && perms[0] == 'r'; }
};

// Parse `/proc/<pid>/maps`.
std::vector<MapEntry> parse(std::istream& in);
std::vector<MapEntry> parse_string(const std::string& text);

// Every mapping whose path ends with `name` (e.g. "libroblox.so").
std::vector<MapEntry> find_module(const std::vector<MapEntry>& all, const std::string& name);

// ELF load bias: min(start - offset) across the module's mappings.
bool module_bias(const std::vector<MapEntry>& all, const std::string& name, uint64_t* bias);

// Lowest readable mapping of the module (the base address of the file image).
const MapEntry* base_mapping(const std::vector<MapEntry>& all, const std::string& name);

}  // namespace ginger::maps
