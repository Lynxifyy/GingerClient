#pragma once

#include <cmath>
#include <cstdio>
#include <string>
#include <vector>

namespace gingertest {

struct Case {
    const char* name;
    void (*fn)();
};

inline std::vector<Case>& registry() {
    static std::vector<Case> r;
    return r;
}

inline int& failures() {
    static int f = 0;
    return f;
}

struct Registrar {
    Registrar(const char* name, void (*fn)()) { registry().push_back({name, fn}); }
};

}  // namespace gingertest

#define TEST(name)                                             \
    static void name();                                        \
    static ::gingertest::Registrar reg_##name(#name, name);    \
    static void name()

#define CHECK(cond)                                                          \
    do {                                                                     \
        if (!(cond)) {                                                       \
            std::fprintf(stderr, "  FAIL %s:%d: %s\n", __FILE__, __LINE__, #cond); \
            ::gingertest::failures()++;                                      \
        }                                                                    \
    } while (0)

#define CHECK_EQ(a, b)                                                       \
    do {                                                                     \
        auto _a = (a);                                                       \
        auto _b = (b);                                                       \
        if (!(_a == _b)) {                                                   \
            std::fprintf(stderr, "  FAIL %s:%d: %s != %s\n", __FILE__, __LINE__, #a, #b); \
            ::gingertest::failures()++;                                      \
        }                                                                    \
    } while (0)

#define CHECK_NEAR(a, b, eps)                                                \
    do {                                                                     \
        double _a = (a);                                                     \
        double _b = (b);                                                     \
        if (std::fabs(_a - _b) > (eps)) {                                    \
            std::fprintf(stderr, "  FAIL %s:%d: |%f - %f| > %f\n", __FILE__, __LINE__, _a, _b, (double)(eps)); \
            ::gingertest::failures()++;                                      \
        }                                                                    \
    } while (0)
