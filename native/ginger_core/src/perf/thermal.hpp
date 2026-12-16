#pragma once

#include <cstdint>
#include <functional>

namespace ginger::perf {

// Android PowerManager thermal status is already 0..6; battery temperature is
// Celsius. We normalise both into the governor's 0..3 scale.
int classify_temperature(float celsius);
int classify_thermal_status(int android_status);

// Reads the battery or first thermal zone from sysfs and classifies it 0..3.
// Returns 0 when the platform exposes no readable sensor (host builds).
int read_thermal_status();

class ThermalMonitor {
public:
    void update_temperature(float celsius) { status_ = classify_temperature(celsius); }
    void update_status(int android_status) { status_ = classify_thermal_status(android_status); }
    int status() const { return status_; }

private:
    int status_ = 0;
};

// Thin bridge to Android's ADPF (PerformanceHintManager). The JNI layer wires
// the callbacks; on the host they stay empty and every call is a no-op.
struct AdpfBridge {
    std::function<void(int64_t target_ns)> update_target;
    std::function<void(int64_t actual_ns)> report_actual;
    bool active = false;

    void set_target(double frame_ms) {
        if (active && update_target) update_target(static_cast<int64_t>(frame_ms * 1e6));
    }
    void report(double frame_ms) {
        if (active && report_actual) report_actual(static_cast<int64_t>(frame_ms * 1e6));
    }
};

}  // namespace ginger::perf
