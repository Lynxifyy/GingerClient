#include "log.hpp"

#include <cstdio>
#include <cstring>

namespace ginger {

const char* Logger::tag(LogLevel level) {
    switch (level) {
        case LogLevel::Debug: return "D";
        case LogLevel::Info: return "I";
        case LogLevel::Warn: return "W";
        case LogLevel::Error: return "E";
    }
    return "?";
}

void Logger::vlog(LogLevel level, const char* fmt, va_list ap) {
    char buf[1024];
    vsnprintf(buf, sizeof(buf), fmt, ap);
    std::lock_guard<std::mutex> lock(mu_);
    if (lines_.size() >= cap_) lines_.pop_front();
    std::string line;
    line.reserve(8 + strlen(buf));
    line += '[';
    line += tag(level);
    line += "] ";
    line += buf;
    lines_.push_back(std::move(line));
}

void Logger::log(LogLevel level, const char* fmt, ...) {
    va_list ap;
    va_start(ap, fmt);
    vlog(level, fmt, ap);
    va_end(ap);
}

std::string Logger::snapshot() const {
    std::lock_guard<std::mutex> lock(mu_);
    std::string out;
    for (const auto& l : lines_) {
        out += l;
        out += '\n';
    }
    return out;
}

std::deque<std::string> Logger::tail(size_t n) const {
    std::lock_guard<std::mutex> lock(mu_);
    std::deque<std::string> out;
    size_t start = lines_.size() > n ? lines_.size() - n : 0;
    for (size_t i = start; i < lines_.size(); ++i) out.push_back(lines_[i]);
    return out;
}

size_t Logger::size() const {
    std::lock_guard<std::mutex> lock(mu_);
    return lines_.size();
}

Logger& default_logger() {
    static Logger logger;
    return logger;
}

}  // namespace ginger
