#include "menu/touch_queue.h"
#include "test_harness.hpp"

#include <atomic>
#include <thread>
#include <vector>

using ginger::TouchEvent;
using ginger::TouchQueue;

TEST(touch_queue_preserves_order) {
    TouchQueue q;
    for (int i = 0; i < 5; ++i) {
        TouchEvent e;
        e.kind = TouchEvent::Move;
        e.x = static_cast<float>(i);
        q.push(e);
    }
    CHECK_EQ(q.size(), std::size_t{5});
    auto drained = q.drain();
    CHECK_EQ(drained.size(), std::size_t{5});
    for (int i = 0; i < 5; ++i) CHECK_NEAR(drained[static_cast<std::size_t>(i)].x, static_cast<float>(i), 1e-6);
    CHECK_EQ(q.size(), std::size_t{0});
    CHECK(q.drain().empty());
}

TEST(touch_queue_full_drops_oldest) {
    TouchQueue q(3);
    for (int i = 0; i < 5; ++i) {
        TouchEvent e;
        e.x = static_cast<float>(i);
        bool kept = q.push(e);
        CHECK_EQ(kept, i < 3);
    }
    auto drained = q.drain();
    CHECK_EQ(drained.size(), std::size_t{3});
    CHECK_NEAR(drained[0].x, 2.0, 1e-6);
    CHECK_NEAR(drained[2].x, 4.0, 1e-6);
}

TEST(touch_queue_concurrent_producers_lose_nothing) {
    TouchQueue q(4096);
    constexpr int kThreads = 4;
    constexpr int kPerThread = 500;
    std::vector<std::thread> threads;
    for (int t = 0; t < kThreads; ++t) {
        threads.emplace_back([&q, t] {
            for (int i = 0; i < kPerThread; ++i) {
                TouchEvent e;
                e.pointer = t;
                e.x = static_cast<float>(i);
                q.push(e);
            }
        });
    }
    for (auto& th : threads) th.join();
    auto drained = q.drain();
    CHECK_EQ(drained.size(), std::size_t{kThreads * kPerThread});
    int perThread[kThreads] = {};
    for (const auto& e : drained) perThread[e.pointer]++;
    for (int t = 0; t < kThreads; ++t) CHECK_EQ(perThread[t], kPerThread);
}

TEST(touch_queue_drain_while_producing) {
    TouchQueue q(1024);
    std::atomic<bool> done{false};
    std::size_t seen = 0;
    std::thread producer([&q, &done] {
        for (int i = 0; i < 2000; ++i) {
            TouchEvent e;
            e.x = static_cast<float>(i);
            q.push(e);
        }
        done.store(true);
    });
    while (!done.load() || q.size() > 0) seen += q.drain().size();
    producer.join();
    CHECK_EQ(seen, std::size_t{2000});
}
