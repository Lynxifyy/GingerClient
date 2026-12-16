#include "inject/maps.hpp"

#include "test_harness.hpp"

static const char* kMaps =
    "00400000-00452000 r-xp 00000000 fd:00 1234 /system/lib64/libroblox.so\n"
    "00651000-00652000 r--p 00051000 fd:00 1234 /system/lib64/libroblox.so\n"
    "7f0000000000-7f0000100000 rw-p 00000000 00:00 0\n"
    "7f0000100000-7f0000200000 r-xp 00000000 fd:00 99 /system/lib64/libc.so\n";

TEST(maps_parses_entries) {
    auto m = ginger::maps::parse_string(kMaps);
    CHECK_EQ(m.size(), static_cast<size_t>(4));
    CHECK_EQ(m[0].start, 0x00400000ull);
    CHECK_EQ(m[0].end, 0x00452000ull);
    CHECK(m[0].executable());
    CHECK_EQ(m[2].path, std::string());
}

TEST(maps_finds_module_and_bias) {
    auto m = ginger::maps::parse_string(kMaps);
    auto segs = ginger::maps::find_module(m, "libroblox.so");
    CHECK_EQ(segs.size(), static_cast<size_t>(2));
    uint64_t bias = 0;
    CHECK(ginger::maps::module_bias(m, "libroblox.so", &bias));
    CHECK_EQ(bias, 0x00400000ull);
}

TEST(maps_base_mapping_is_offset_zero) {
    auto m = ginger::maps::parse_string(kMaps);
    const auto* base = ginger::maps::base_mapping(m, "libroblox.so");
    CHECK(base != nullptr);
    if (base) CHECK_EQ(base->offset, 0ull);
}

TEST(maps_missing_module) {
    auto m = ginger::maps::parse_string(kMaps);
    uint64_t bias = 0;
    CHECK(!ginger::maps::module_bias(m, "libnope.so", &bias));
    CHECK(ginger::maps::find_module(m, "libnope.so").empty());
}

TEST(maps_handles_malformed_lines) {
    auto m = ginger::maps::parse_string("garbage line\n\n00400000-00452000 r-xp 00000000\n");
    CHECK(m.empty());
}
