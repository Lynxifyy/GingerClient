#include <unistd.h>

#include <cstring>
#include <fstream>
#include <sstream>
#include <string>

#include "inject/maps.hpp"
#include "inject/sigscan.hpp"
#include "test_harness.hpp"

namespace {

using namespace ginger;

const char kProbeString[] = "ginger-sigscan-probe-9f3a1c";

__attribute__((noinline, noclone)) int probe_callee(int x) {
    volatile int y = x * 3;
    return y + 1;
}

__attribute__((noinline, noclone)) int probe_caller(int x) {
    volatile const char* s = kProbeString;
    return probe_callee(x) + static_cast<int>(s[0]);
}

std::string self_path() {
    char buf[4096] = {0};
    const ssize_t n = readlink("/proc/self/exe", buf, sizeof(buf) - 1);
    return n > 0 ? std::string(buf, static_cast<size_t>(n)) : std::string();
}

uint64_t self_bias() {
    std::ifstream in("/proc/self/maps");
    std::stringstream buf;
    buf << in.rdbuf();
    const auto all = maps::parse_string(buf.str());
    const std::string path = self_path();
    const std::string name = path.substr(path.find_last_of('/') + 1);
    uint64_t bias = 0;
    return maps::module_bias(all, name, &bias) ? bias : 0;
}

}  // namespace

TEST(sigscan_resolves_string_xrefs_to_their_function) {
    const std::string path = self_path();
    CHECK(!path.empty());
    auto image = sig::Image::open(path, self_bias());
    CHECK(image.valid());

    const uint64_t str = image.find_string(kProbeString);
    CHECK(str != 0);
    const auto refs = image.string_refs(str);
    CHECK(!refs.empty());

    // Every hit has to sit inside a function the unwind tables describe.
    for (uint64_t site : refs) {
        const uint64_t start = image.func_start(site);
        CHECK(start != 0);
        CHECK(site >= start);
        CHECK(site < start + image.func_size(start));
    }
}

TEST(sigscan_walks_calls_between_functions) {
    const std::string path = self_path();
    auto image = sig::Image::open(path, self_bias());
    CHECK(image.valid());

    const uint64_t caller = reinterpret_cast<uint64_t>(&probe_caller) - image.bias();
    const uint64_t callee = reinterpret_cast<uint64_t>(&probe_callee) - image.bias();
    const auto callees = image.callees(caller);
    CHECK(!callees.empty());
    bool found = false;
    for (uint64_t c : callees) found = found || c == callee;
    CHECK(found);

    const auto callers = image.callers(callee);
    bool back = false;
    for (uint64_t site : callers) back = back || image.func_start(site) == caller;
    CHECK(back);
}
