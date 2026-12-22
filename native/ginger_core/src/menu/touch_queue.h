#pragma once
// Thread boundary between Android's input thread and the GL thread that renders ImGui.
// ImGui's event API is not thread safe, so touches are queued here and drained at the
// start of a frame.
#include <cstddef>
#include <mutex>
#include <vector>

namespace ginger {

struct TouchEvent {
    enum Kind : int { Down = 0, Up = 1, Move = 2, Cancel = 3 };
    int kind = Move;
    int pointer = 0;
    float x = 0.f;
    float y = 0.f;
};

/** Fixed-capacity, mutex-protected queue. A full queue drops its oldest event. */
class TouchQueue {
public:
    explicit TouchQueue(std::size_t capacity = 64) : cap_(capacity == 0 ? 1 : capacity) {}

    /** Returns false when an older event had to be dropped to make room. */
    bool push(const TouchEvent& event) {
        std::lock_guard<std::mutex> lock(mutex_);
        bool dropped = false;
        if (queue_.size() >= cap_) {
            queue_.erase(queue_.begin());
            dropped = true;
        }
        queue_.push_back(event);
        return !dropped;
    }

    std::vector<TouchEvent> drain() {
        std::lock_guard<std::mutex> lock(mutex_);
        std::vector<TouchEvent> out;
        out.swap(queue_);
        return out;
    }

    std::size_t size() const {
        std::lock_guard<std::mutex> lock(mutex_);
        return queue_.size();
    }

    void clear() {
        std::lock_guard<std::mutex> lock(mutex_);
        queue_.clear();
    }

private:
    mutable std::mutex mutex_;
    std::vector<TouchEvent> queue_;
    std::size_t cap_;
};

} // namespace ginger
