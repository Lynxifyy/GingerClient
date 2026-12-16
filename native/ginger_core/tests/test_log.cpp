#include "log.hpp"

#include "test_harness.hpp"

using namespace ginger;

TEST(logger_caps_and_keeps_newest) {
    Logger log(8);
    for (int i = 0; i < 100; ++i) log.log(LogLevel::Info, "line %d", i);
    CHECK_EQ(log.size(), static_cast<size_t>(8));
    auto snap = log.snapshot();
    CHECK(snap.find("line 99") != std::string::npos);
    CHECK(snap.find("line 0\n") == std::string::npos);
}

TEST(logger_tail_returns_requested_count) {
    Logger log(16);
    for (int i = 0; i < 5; ++i) log.log(LogLevel::Warn, "w%d", i);
    auto t = log.tail(2);
    CHECK_EQ(t.size(), static_cast<size_t>(2));
    CHECK(t.back().find("w4") != std::string::npos);
}

TEST(logger_tags_levels) {
    Logger log;
    log.log(LogLevel::Error, "boom");
    CHECK(log.snapshot().find("[E]") != std::string::npos);
}
