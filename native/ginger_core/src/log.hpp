#pragma once

#include <cstdarg>
#include <deque>
#include <mutex>
#include <string>

namespace ginger {

enum class LogLevel : int { Debug = 0, Info = 1, Warn = 2, Error = 3 };

// Thread-safe bounded log. The UI polls `tail`; writers never block on readers.
class Logger {
public:
    explicit Logger(size_t cap = 2048) : cap_(cap) {}

    void log(LogLevel level, const char* fmt, ...);
    void vlog(LogLevel level, const char* fmt, va_list ap);

    std::string snapshot() const;
    std::deque<std::string> tail(size_t n) const;
    size_t size() const;

    static const char* tag(LogLevel level);

private:
    mutable std::mutex mu_;
    std::deque<std::string> lines_;
    size_t cap_;
};

Logger& default_logger();

}  // namespace ginger
