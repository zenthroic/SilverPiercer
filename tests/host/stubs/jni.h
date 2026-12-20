// Minimal host stub so IO.cpp's path logic can be built off-device. Not the real JNI.
#pragma once
#include <stdint.h>
typedef void *jclass; typedef void *jstring; typedef void *jobject; typedef void *jmethodID;
struct JNIEnv_ {
    jclass FindClass(const char *) { return nullptr; }
    jmethodID GetMethodID(jclass, const char *, const char *) { return nullptr; }
};
typedef JNIEnv_ JNIEnv;
