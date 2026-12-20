#pragma once
#include <jni.h>
struct BoxCore {
    static jstring redirectPathString(JNIEnv *, jstring p) { return p; }
    static jobject redirectPathFile(JNIEnv *, jobject p) { return p; }
};
