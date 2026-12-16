#include "perf/thermal.hpp"

#include "test_harness.hpp"

using namespace ginger::perf;

TEST(thermal_temperature_classification) {
    CHECK_EQ(classify_temperature(20.0f), 0);
    CHECK_EQ(classify_temperature(40.0f), 1);
    CHECK_EQ(classify_temperature(45.0f), 2);
    CHECK_EQ(classify_temperature(60.0f), 3);
}

TEST(thermal_android_status_classification) {
    CHECK_EQ(classify_thermal_status(0), 0);
    CHECK_EQ(classify_thermal_status(1), 1);
    CHECK_EQ(classify_thermal_status(2), 2);
    CHECK_EQ(classify_thermal_status(4), 3);
    CHECK_EQ(classify_thermal_status(6), 3);
}

TEST(thermal_read_is_in_range) {
    const int t = read_thermal_status();
    CHECK(t >= 0);
    CHECK(t <= 3);
}

TEST(thermal_monitor_tracks_updates) {
    ThermalMonitor m;
    m.update_temperature(41.0f);
    CHECK_EQ(m.status(), 1);
    m.update_status(4);
    CHECK_EQ(m.status(), 3);
}

TEST(adpf_bridge_noops_without_wiring) {
    AdpfBridge b;
    b.set_target(8.3);
    b.report(9.0);
    CHECK(!b.active);
}
