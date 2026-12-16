#include "maps.hpp"

#include <sstream>

namespace ginger::maps {
namespace {

bool parse_hex(const std::string& s, uint64_t* out) {
    if (s.empty()) return false;
    uint64_t v = 0;
    for (char c : s) {
        int d;
        if (c >= '0' && c <= '9') d = c - '0';
        else if (c >= 'a' && c <= 'f') d = c - 'a' + 10;
        else if (c >= 'A' && c <= 'F') d = c - 'A' + 10;
        else return false;
        v = (v << 4) | static_cast<uint64_t>(d);
    }
    *out = v;
    return true;
}

}  // namespace

std::vector<MapEntry> parse(std::istream& in) {
    std::vector<MapEntry> out;
    std::string line;
    while (std::getline(in, line)) {
        if (line.empty()) continue;
        std::istringstream ls(line);
        std::string range, perms, offset, dev, inode;
        if (!(ls >> range >> perms >> offset >> dev >> inode)) continue;
        MapEntry e;
        auto dash = range.find('-');
        if (dash == std::string::npos) continue;
        if (!parse_hex(range.substr(0, dash), &e.start)) continue;
        if (!parse_hex(range.substr(dash + 1), &e.end)) continue;
        if (!parse_hex(offset, &e.offset)) continue;
        e.perms = perms;
        std::getline(ls, e.path);
        // Trim the single leading space getline leaves behind.
        size_t p = e.path.find_first_not_of(' ');
        if (p == std::string::npos) e.path.clear();
        else e.path.erase(0, p);
        out.push_back(std::move(e));
    }
    return out;
}

std::vector<MapEntry> parse_string(const std::string& text) {
    std::istringstream in(text);
    return parse(in);
}

static bool path_matches(const std::string& path, const std::string& name) {
    if (path.empty() || name.empty()) return false;
    if (path.size() < name.size()) return false;
    return path.compare(path.size() - name.size(), name.size(), name) == 0;
}

std::vector<MapEntry> find_module(const std::vector<MapEntry>& all, const std::string& name) {
    std::vector<MapEntry> out;
    for (const auto& e : all) {
        if (path_matches(e.path, name)) out.push_back(e);
    }
    return out;
}

bool module_bias(const std::vector<MapEntry>& all, const std::string& name, uint64_t* bias) {
    bool found = false;
    uint64_t best = UINT64_MAX;
    for (const auto& e : all) {
        if (!path_matches(e.path, name)) continue;
        if (e.start >= e.offset) {
            uint64_t b = e.start - e.offset;
            if (b < best) best = b;
            found = true;
        }
    }
    if (!found) return false;
    if (bias) *bias = best;
    return true;
}

const MapEntry* base_mapping(const std::vector<MapEntry>& all, const std::string& name) {
    const MapEntry* best = nullptr;
    for (const auto& e : all) {
        if (!path_matches(e.path, name)) continue;
        if (e.offset == 0 && e.readable()) {
            if (best == nullptr || e.start < best->start) best = &e;
        }
    }
    return best;
}

}  // namespace ginger::maps
