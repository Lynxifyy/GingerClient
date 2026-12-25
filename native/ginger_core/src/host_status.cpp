// What the module host can see from inside its own process: which libraries are
// mapped, whether Roblox's engine copy is one of them, and whether its Luau
// anchors resolve. This is the answer to "is our .so running next to the
// engine", asked from the process itself instead of from a PC.

#include "ginger_core.h"

#include <dlfcn.h>
#include <unistd.h>

#include <cstdio>
#include <fstream>
#include <sstream>
#include <string>

#include "inject/trampoline.hpp"
#include "inject/maps.hpp"
#include "inject/sigscan.hpp"
#include "luau/bridge.hpp"
#include "gfx/post_process.hpp"

namespace ginger {
namespace {

std::string escape(const std::string& s) {
    std::string out;
    out.reserve(s.size() + 8);
    for (char c : s) {
        switch (c) {
            case '"': out += "\\\""; break;
            case '\\': out += "\\\\"; break;
            case '\n': out += "\\n"; break;
            case '\r': out += "\\r"; break;
            case '\t': out += "\\t"; break;
            default:
                if (static_cast<unsigned char>(c) < 0x20) {
                    char buf[8];
                    std::snprintf(buf, sizeof(buf), "\\u%04x", c);
                    out += buf;
                } else {
                    out += c;
                }
        }
    }
    return out;
}

const char* abi_name() {
#if defined(__aarch64__)
    return "arm64-v8a";
#elif defined(__arm__)
    return "armeabi-v7a";
#elif defined(__x86_64__)
    return "x86_64";
#elif defined(__i386__)
    return "x86";
#else
    return "unknown";
#endif
}

}  // namespace

std::string host_status_json() {
    std::string out = "{";
    out += "\"pid\":" + std::to_string(::getpid());
    out += ",\"abi\":\"" + std::string(abi_name()) + "\"";

    Dl_info info{};
    if (dladdr(reinterpret_cast<void*>(&host_status_json), &info) != 0 && info.dli_fname != nullptr) {
        out += ",\"self\":\"" + escape(info.dli_fname) + "\"";
    }

    std::ifstream in("/proc/self/maps");
    std::stringstream buf;
    buf << in.rdbuf();
    const auto all = maps::parse_string(buf.str());
    const auto mapped = maps::find_module(all, "libroblox.so");

    out += ",\"engineMapped\":";
    out += mapped.empty() ? "false" : "true";

    uint64_t bias = 0;
    if (maps::module_bias(all, "libroblox.so", &bias)) {
        out += ",\"engineBias\":" + std::to_string(bias);
        const maps::MapEntry* base = maps::base_mapping(all, "libroblox.so");
        if (base != nullptr && !base->path.empty()) {
            out += ",\"enginePath\":\"" + escape(base->path) + "\"";
            auto image = sig::Image::open(base->path, bias);
            if (!image.valid()) {
                out += ",\"anchors\":\"image: " + escape(image.error()) + "\"";
            } else {
                const auto report = luau::scan(image);
                out += ",\"anchors\":\"" + escape(report.note) + "\"";
                out += ",\"anchorOk\":";
                out += report.ok ? "true" : "false";
                if (report.ok) {
                    out += ",\"offsets\":\"" + escape(report.offsets.describe()) + "\"";
                }
            }
        }
    }

    out += ",\"bridgeAttached\":";
    out += luau::Bridge::instance().attached() ? "true" : "false";
    out += ",\"build\":\"" +
           escape(std::string("arch=") + hook::arch_name(hook::host_arch()) +
                  " gles=" + (gfx::post_available() ? "yes" : "no")) +
           "\"";
    out += "}";
    return out;
}

}  // namespace ginger
