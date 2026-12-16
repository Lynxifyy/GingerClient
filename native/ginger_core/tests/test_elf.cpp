#include "inject/elf.hpp"

#include <fstream>
#include <vector>

#include "test_harness.hpp"

extern "C" __attribute__((used, noinline)) void ginger_elf_probe_symbol() {}

static std::vector<uint8_t> read_self() {
    std::ifstream in("/proc/self/exe", std::ios::binary);
    return std::vector<uint8_t>((std::istreambuf_iterator<char>(in)), std::istreambuf_iterator<char>());
}

TEST(elf_parses_the_running_binary) {
    auto bytes = read_self();
    CHECK(!bytes.empty());
    auto p = ginger::elf::parse(bytes.data(), bytes.size());
    CHECK(p.valid);
    CHECK(!p.symbols.empty());
#if defined(__x86_64__)
    CHECK_EQ(p.machine, static_cast<uint16_t>(62));
#elif defined(__aarch64__)
    CHECK_EQ(p.machine, static_cast<uint16_t>(183));
#endif
}

TEST(elf_finds_a_known_symbol) {
    auto bytes = read_self();
    auto p = ginger::elf::parse(bytes.data(), bytes.size());
    const auto* sym = ginger::elf::find(p, "ginger_elf_probe_symbol");
    CHECK(sym != nullptr);
    if (sym) CHECK(sym->value != 0);
}

TEST(elf_resolve_applies_load_bias) {
    auto bytes = read_self();
    auto p = ginger::elf::parse(bytes.data(), bytes.size());
    uint64_t addr = 0;
    bool ok = ginger::elf::resolve(p, "ginger_elf_probe_symbol", 0x10000, &addr);
    CHECK(ok);
    const auto* sym = ginger::elf::find(p, "ginger_elf_probe_symbol");
    if (sym && ok) CHECK_EQ(addr, sym->value + 0x10000);
}

TEST(elf_rejects_garbage) {
    uint8_t junk[64] = {0};
    auto p = ginger::elf::parse(junk, sizeof(junk));
    CHECK(!p.valid);
    CHECK(!p.error.empty());
}

TEST(elf_rejects_truncated) {
    auto bytes = read_self();
    auto p = ginger::elf::parse(bytes.data(), 12);
    CHECK(!p.valid);
}
