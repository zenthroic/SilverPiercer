#include "IO.h"
#include "Log.h"

#include <limits.h>
#include <pthread.h>
#include <stdlib.h>
#include <string.h>
#include <vector>

jmethodID getAbsolutePathMethodId;

static std::vector<IO::RelocateInfo> relocate_rule;
static pthread_rwlock_t relocate_lock = PTHREAD_RWLOCK_INITIALIZER;

// True when `path` is `prefix` itself or lives below it (component boundary respected).
static bool hasPathPrefix(const char *path, const char *prefix, size_t prefixLen) {
    if (prefixLen == 0 || strncmp(path, prefix, prefixLen) != 0) {
        return false;
    }
    return path[prefixLen] == '\0' || path[prefixLen] == '/' || prefix[prefixLen - 1] == '/';
}

bool IO::redirectPathBuf(const char *path, char *out, size_t outLen) {
    if (path == nullptr || path[0] != '/' || out == nullptr || outLen == 0) {
        return false;
    }
    // Already inside the virtual root (same guard the Java side uses).
    if (strstr(path, "/blackbox/")) {
        return false;
    }

    bool redirected = false;
    pthread_rwlock_rdlock(&relocate_lock);
    const RelocateInfo *best = nullptr;
    size_t bestLen = 0;
    for (const RelocateInfo &info : relocate_rule) {
        size_t relocateLen = strlen(info.relocatePath);
        // Path was already relocated by an earlier hook layer: never relocate twice.
        if (hasPathPrefix(path, info.relocatePath, relocateLen)) {
            pthread_rwlock_unlock(&relocate_lock);
            return false;
        }
        size_t targetLen = strlen(info.targetPath);
        if (targetLen > bestLen && hasPathPrefix(path, info.targetPath, targetLen)) {
            best = &info;
            bestLen = targetLen;
        }
    }
    if (best != nullptr) {
        size_t relocateLen = strlen(best->relocatePath);
        size_t restLen = strlen(path + bestLen);
        if (relocateLen + restLen + 1 <= outLen) {
            memcpy(out, best->relocatePath, relocateLen);
            memcpy(out + relocateLen, path + bestLen, restLen + 1);
            redirected = true;
        } else {
            ALOGE("IO: relocated path too long, keeping original: %s", path);
        }
    }
    pthread_rwlock_unlock(&relocate_lock);
    return redirected;
}

const char *IO::redirectPath(const char *__path) {
    if (strstr(__path, "resource-cache")) {
        ALOGD("Blocking resource-cache path: %s", __path);
        return "/dev/null";
    }

    if (strstr(__path, "@idmap")) {
        ALOGD("Blocking idmap path: %s", __path);
        return "/dev/null";
    }

    if (strstr(__path, "systemui") && (strstr(__path, ".frro") || strstr(__path, "-accent-") || strstr(__path, "-dynamic-") || strstr(__path, "-neutral-"))) {
        ALOGD("Blocking systemui problematic path: %s", __path);
        return "/dev/null";
    }

    if (strstr(__path, "data@resource-cache@")) {
        ALOGD("Blocking data@resource-cache@ pattern: %s", __path);
        return "/dev/null";
    }

    if (strstr(__path, ".frro")) {
        ALOGD("Blocking .frro file: %s", __path);
        return "/dev/null";
    }

    if (strstr(__path, "systemui")) {
        ALOGD("Blocking systemui path: %s", __path);
        return "/dev/null";
    }

    // Per-thread buffer: the old code returned a malloc'd string nobody freed.
    static thread_local char buf[PATH_MAX];
    if (redirectPathBuf(__path, buf, sizeof(buf))) {
        return buf;
    }
    return __path;
}

jstring IO::redirectPath(JNIEnv *env, jstring path) {
    return BoxCore::redirectPathString(env, path);
}

jobject IO::redirectPath(JNIEnv *env, jobject path) {
    return BoxCore::redirectPathFile(env, path);
}

void IO::addRule(const char *targetPath, const char *relocatePath) {
    if (targetPath == nullptr || relocatePath == nullptr) {
        return;
    }
    IO::RelocateInfo info{};
    // Own copies: callers pass GetStringUTFChars() buffers that are never released.
    info.targetPath = strdup(targetPath);
    info.relocatePath = strdup(relocatePath);
    if (info.targetPath == nullptr || info.relocatePath == nullptr) {
        return;
    }
    pthread_rwlock_wrlock(&relocate_lock);
    relocate_rule.push_back(info);
    pthread_rwlock_unlock(&relocate_lock);
}

void IO::init(JNIEnv *env) {
    jclass tmpFile = env->FindClass("java/io/File");
    getAbsolutePathMethodId = env->GetMethodID(tmpFile, "getAbsolutePath", "()Ljava/lang/String;");
}
