#include "test_harness.hpp"

int main() {
    int total = 0;
    for (const auto& c : ::gingertest::registry()) {
        int before = ::gingertest::failures();
        c.fn();
        int after = ::gingertest::failures();
        ++total;
        std::printf("%s %s\n", before == after ? "PASS" : "FAIL", c.name);
    }
    if (::gingertest::failures() == 0) {
        std::printf("\n%d tests passed\n", total);
        return 0;
    }
    std::fprintf(stderr, "\n%d failure(s) across %d tests\n", ::gingertest::failures(), total);
    return 1;
}
