#include <string>

#include "inject/hook.hpp"
#include "test_harness.hpp"

namespace {

using namespace ginger;

__attribute__((noinline, noclone)) int hooked_add(int x) {
    volatile int a = x;
    volatile int b = 1;
    return a + b;
}

__attribute__((noinline, noclone)) int replacement(int x) {
    volatile int a = x;
    volatile int b = 10;
    return a * b;
}

}  // namespace

TEST(hook_redirects_calls_and_release_restores_the_target) {
    int (*volatile target)(int) = &hooked_add;
    int (*volatile detour)(int) = &replacement;
    CHECK_EQ(target(1), 2);

    void* trampoline = nullptr;
    std::string err;
    CHECK(hook::install(reinterpret_cast<void*>(target), reinterpret_cast<void*>(detour), &trampoline, &err));
    CHECK(trampoline != nullptr);
    CHECK_EQ(target(2), 20);

    auto original = reinterpret_cast<int (*)(int)>(trampoline);
    CHECK_EQ(original(2), 3);

    hook::release(trampoline);
    CHECK_EQ(target(2), 3);
}

TEST(hook_refuses_an_unrelocatable_prologue) {
    // 0x06 is not a valid x86-64 opcode in any supported form; the trampoline
    // must refuse to copy it instead of producing a corrupt jump.
    static unsigned char blob[32] = {0x06, 0x90};
    void* trampoline = nullptr;
    std::string err;
    CHECK(!hook::install(blob, reinterpret_cast<void*>(&replacement), &trampoline, &err));
    CHECK(!err.empty());
}
