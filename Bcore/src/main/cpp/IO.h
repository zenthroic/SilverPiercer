



#ifndef VIRTUALM_IO_H
#define VIRTUALM_IO_H

#include <jni.h>
#include <stddef.h>

#include <list>
#include <iostream>
#include "BoxCore.h"

using namespace std;

class IO {
public:
    static void init(JNIEnv *env);

    struct RelocateInfo {
        const char *targetPath;
        const char *relocatePath;
    };

    static void addRule(const char *targetPath, const char *relocatePath);

    static jstring redirectPath(JNIEnv *env, jstring path);

    static jobject redirectPath(JNIEnv *env, jobject path);

    static const char *redirectPath(const char *__path);

    // Thread-safe native redirect for absolute paths. Writes the relocated path into
    // out and returns true only when a rule applied; returns false (out contents undefined)
    // when the path should be used as-is.
    static bool redirectPathBuf(const char *path, char *out, size_t outLen);
};


#endif 
