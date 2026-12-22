// JNI shim: the entire Kotlin <-> native surface. Everything real lives in
// ginger::Engine (C++) and the Rust preloader behind it.
//
// Kotlin contract: com.ginger.client.core.NativeBridge (see NativeBridge.kt).
#if defined(__ANDROID__)

#include <jni.h>
#include <dlfcn.h>

#include <cstring>
#include <string>

#include "ginger_core.h"

namespace {

ginger::Engine* engine(jlong handle) {
    return reinterpret_cast<ginger::Engine*>(handle);
}

jstring to_jstring(JNIEnv* env, const std::string& s) {
    return env->NewStringUTF(s.c_str());
}

}  // namespace

extern "C" {

JNIEXPORT jlong JNICALL Java_com_ginger_client_core_NativeBridge_nativeCreate(JNIEnv*, jclass) {
    auto* e = new ginger::Engine();
    if (!e->ok()) {
        delete e;
        return 0;
    }
    return reinterpret_cast<jlong>(e);
}

JNIEXPORT void JNICALL Java_com_ginger_client_core_NativeBridge_nativeDestroy(JNIEnv*, jclass, jlong h) {
    delete engine(h);
}

JNIEXPORT jint JNICALL Java_com_ginger_client_core_NativeBridge_nativeTick(JNIEnv*, jclass, jlong h, jdouble dt) {
    if (h == 0) return -1;
    return engine(h)->tick(dt);
}

JNIEXPORT void JNICALL Java_com_ginger_client_core_NativeBridge_nativeReportFrame(JNIEnv*, jclass, jlong h, jdouble ms,
                                                                                 jint thermal) {
    if (h != 0) engine(h)->report_frame(ms, thermal);
}

JNIEXPORT void JNICALL Java_com_ginger_client_core_NativeBridge_nativeRunScript(JNIEnv* env, jclass, jlong h, jstring name,
                                                                                jstring src) {
    if (h == 0) return;
    const char* n = env->GetStringUTFChars(name, nullptr);
    const char* s = env->GetStringUTFChars(src, nullptr);
    engine(h)->run_script(n ? n : "script", s ? s : "");
    if (n) env->ReleaseStringUTFChars(name, n);
    if (s) env->ReleaseStringUTFChars(src, s);
}

JNIEXPORT void JNICALL Java_com_ginger_client_core_NativeBridge_nativeLoadModule(JNIEnv* env, jclass, jlong h,
                                                                                 jstring manifest, jstring src) {
    if (h == 0) return;
    const char* m = env->GetStringUTFChars(manifest, nullptr);
    const char* s = env->GetStringUTFChars(src, nullptr);
    engine(h)->load_module(m ? m : "{}", s ? s : "");
    if (m) env->ReleaseStringUTFChars(manifest, m);
    if (s) env->ReleaseStringUTFChars(src, s);
}

JNIEXPORT void JNICALL Java_com_ginger_client_core_NativeBridge_nativeSetModule(JNIEnv* env, jclass, jlong h,
                                                                                jstring id, jboolean enabled) {
    if (h == 0) return;
    const char* i = env->GetStringUTFChars(id, nullptr);
    engine(h)->set_module(i ? i : "", enabled == JNI_TRUE);
    if (i) env->ReleaseStringUTFChars(id, i);
}

JNIEXPORT void JNICALL Java_com_ginger_client_core_NativeBridge_nativeUnloadModule(JNIEnv* env, jclass, jlong h,
                                                                                   jstring id) {
    if (h == 0) return;
    const char* i = env->GetStringUTFChars(id, nullptr);
    engine(h)->unload_module(i ? i : "");
    if (i) env->ReleaseStringUTFChars(id, i);
}

JNIEXPORT void JNICALL Java_com_ginger_client_core_NativeBridge_nativeReload(JNIEnv*, jclass, jlong h) {
    if (h != 0) engine(h)->reload();
}

JNIEXPORT void JNICALL Java_com_ginger_client_core_NativeBridge_nativeSetTargetFps(JNIEnv*, jclass, jlong h, jint fps) {
    if (h != 0) engine(h)->set_target_fps(static_cast<uint32_t>(fps));
}

JNIEXPORT void JNICALL Java_com_ginger_client_core_NativeBridge_nativeSetSetting(JNIEnv* env, jclass, jlong h,
                                                                                 jstring key, jdouble value) {
    if (h == 0) return;
    const char* k = env->GetStringUTFChars(key, nullptr);
    engine(h)->set_setting(k ? k : "", value);
    if (k) env->ReleaseStringUTFChars(key, k);
}

JNIEXPORT void JNICALL Java_com_ginger_client_core_NativeBridge_nativeInject(JNIEnv* env, jclass, jlong h, jstring path) {
    if (h == 0) return;
    const char* p = env->GetStringUTFChars(path, nullptr);
    engine(h)->inject_payload(p ? p : "");
    if (p) env->ReleaseStringUTFChars(path, p);
}

JNIEXPORT jdoubleArray JNICALL Java_com_ginger_client_core_NativeBridge_nativeStats(JNIEnv* env, jclass, jlong h) {
    // 17 doubles: tasks, ticks, frame_ms, p95_ms, fps, scale, cap, tier,
    // thermal, modules, errors, budget, frames, jitter_ms, smoothness, shaders,
    // sharpen.
    double values[17] = {0};
    if (h != 0) {
        ginger_stats s = engine(h)->stats();
        values[0] = s.tasks;
        values[1] = static_cast<double>(s.ticks);
        values[2] = s.frame_ms;
        values[3] = s.p95_ms;
        values[4] = s.fps;
        values[5] = s.resolution_scale;
        values[6] = s.fps_cap;
        values[7] = s.quality_tier;
        values[8] = s.thermal;
        values[9] = s.modules_enabled;
        values[10] = static_cast<double>(s.errors);
        values[11] = s.budget_ms;
        values[12] = static_cast<double>(s.frames);
        values[13] = s.jitter_ms;
        values[14] = s.smoothness;
        values[15] = s.shaders;
        values[16] = s.sharpen;
    }
    jdoubleArray arr = env->NewDoubleArray(17);
    if (arr) env->SetDoubleArrayRegion(arr, 0, 17, values);
    return arr;
}

JNIEXPORT jdoubleArray JNICALL Java_com_ginger_client_core_NativeBridge_nativeFrames(JNIEnv* env, jclass, jlong h) {
    float buf[180];
    size_t n = h ? engine(h)->frames(buf, 180) : 0;
    jdoubleArray arr = env->NewDoubleArray(static_cast<jsize>(n));
    if (arr && n > 0) {
        double tmp[180];
        for (size_t i = 0; i < n; ++i) tmp[i] = buf[i];
        env->SetDoubleArrayRegion(arr, 0, static_cast<jsize>(n), tmp);
    }
    return arr;
}

JNIEXPORT jstring JNICALL Java_com_ginger_client_core_NativeBridge_nativeLog(JNIEnv* env, jclass, jlong h) {
    return to_jstring(env, h ? engine(h)->log_snapshot() : std::string());
}

JNIEXPORT jstring JNICALL Java_com_ginger_client_core_NativeBridge_nativeModules(JNIEnv* env, jclass, jlong h) {
    return to_jstring(env, h ? engine(h)->modules_json() : std::string("[]"));
}

JNIEXPORT jstring JNICALL Java_com_ginger_client_core_NativeBridge_nativeBuildInfo(JNIEnv* env, jclass) {
    return to_jstring(env, ginger::build_info());
}

// Maps a foreign library into this process without running its JNI_OnLoad.
// Used by the in-process Roblox host to satisfy DT_NEEDED entries before
// System.load opens the main library.
JNIEXPORT jstring JNICALL Java_com_ginger_client_core_NativeBridge_nativeDlopenGlobal(JNIEnv* env, jclass, jstring path) {
    if (path == nullptr) return nullptr;
    const char* p = env->GetStringUTFChars(path, nullptr);
    if (p == nullptr) return nullptr;
    dlerror();
    void* handle = dlopen(p, RTLD_NOW | RTLD_GLOBAL);
    env->ReleaseStringUTFChars(path, p);
    if (handle != nullptr) return nullptr;
    const char* err = dlerror();
    return to_jstring(env, err ? err : "dlopen failed");
}

}  // extern "C"

#endif  // __ANDROID__
