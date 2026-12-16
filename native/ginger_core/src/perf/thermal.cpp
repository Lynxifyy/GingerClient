#include "thermal.hpp"

#include <cstdio>

namespace ginger::perf {

namespace {

int read_sysfs_millis(const char* path) {
    FILE* f = std::fopen(path, "r");
    if (f == nullptr) return -1;
    int value = 0;
    const int got = std::fscanf(f, "%d", &value);
    std::fclose(f);
    return got == 1 ? value : -1;
}

}  // namespace

int classify_temperature(float celsius) {
    // Typical phone skin/battery temps: <38 cool, <43 warm, <48 hot, else critical.
    if (celsius < 38.0f) return 0;
    if (celsius < 43.0f) return 1;
    if (celsius < 48.0f) return 2;
    return 3;
}

int classify_thermal_status(int android_status) {
    // PowerManager.THERMAL_STATUS_*: NONE=0, LIGHT=1, MODERATE=2, SEVERE=3,
    // CRITICAL=4, EMERGENCY=5, SHUTDOWN=6.
    if (android_status <= 0) return 0;
    if (android_status == 1) return 1;
    if (android_status == 2) return 2;
    return 3;
}

int read_thermal_status() {
    // Battery temp is tenths of a degree C; thermal zones are millidegrees.
    const int battery = read_sysfs_millis("/sys/class/power_supply/battery/temp");
    if (battery >= 0) return classify_temperature(static_cast<float>(battery) / 10.0f);

    const int zone = read_sysfs_millis("/sys/class/thermal/thermal_zone0/temp");
    if (zone >= 0) return classify_temperature(static_cast<float>(zone) / 1000.0f);

    return 0;
}

}  // namespace ginger::perf
