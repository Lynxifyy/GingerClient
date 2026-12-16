// Minimal JNI surface used only for host-side syntax checking of bridge.cpp.
// The real build uses the NDK's jni.h.
#pragma once

#include <cstdint>

typedef int8_t jboolean;
typedef int32_t jint;
typedef int32_t jsize;
typedef int64_t jlong;
typedef double jdouble;

struct _jobject;
typedef _jobject* jobject;
typedef _jobject* jclass;
typedef _jobject* jstring;
typedef _jobject* jdoubleArray;

#define JNIEXPORT
#define JNICALL
#define JNI_TRUE 1

struct JNIEnv {
    jstring NewStringUTF(const char*);
    const char* GetStringUTFChars(jstring, jboolean*);
    void ReleaseStringUTFChars(jstring, const char*);
    jdoubleArray NewDoubleArray(jint);
    void SetDoubleArrayRegion(jdoubleArray, jint, jint, const jdouble*);
};
