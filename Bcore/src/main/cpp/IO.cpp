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

// True when the path has "//", "/./" or "/../" style segments (or ends in "/." or "/..").
static bool needsNormalize(const char *path) {
    for (const char *p = path; *p; ++p) {
        if (p[0] != '/') continue;
        if (p[1] == '/') return true;
        if (p[1] == '.') {
            if (p[2] == '\0' || p[2] == '/') return true;
            if (p[2] == '.' && (p[3] == '\0' || p[3] == '/')) return true;
        }
    }
    return false;
}

// Lexical normalisation of an absolute path into out. Symlinks are not resolved.
static bool normalizePath(const char *in, char *out, size_t outLen) {
    size_t o = 0;
    const char *p = in;
    while (*p) {
        while (*p == '/') ++p;
        if (!*p) break;
        const char *s = p;
        while (*p && *p != '/') ++p;
        size_t l = (size_t) (p - s);
        if (l == 1 && s[0] == '.') continue;
        if (l == 2 && s[0] == '.' && s[1] == '.') {
            while (o > 0 && out[o - 1] != '/') --o;
            if (o > 0) --o;
            continue;
        }
        if (o + 1 + l + 1 > outLen) return false;
        out[o++] = '/';
        memcpy(out + o, s, l);
        o += l;
    }
    if (o == 0) {
        if (outLen < 2) return false;
        out[o++] = '/';
    }
    out[o] = '\0';
    return true;
}

bool IO::redirectPathBuf(const char *path, char *out, size_t outLen) {
    if (path == nullptr || path[0] != '/' || out == nullptr || outLen == 0) {
        return false;
    }
    // "/a/../b" must be matched as "/b": otherwise ".." climbs out of (or into) a rule root.
    const char *src = path;
    if (needsNormalize(path)) {
        if (!normalizePath(path, out, outLen)) {
            ALOGE("IO: path too long to normalize, keeping original: %s", path);
            return false;
        }
        src = out;
    }
    // Already inside the virtual root (same guard the Java side uses).
    if (strstr(src, "/blackbox/")) {
        return false;
    }

    bool redirected = false;
    pthread_rwlock_rdlock(&relocate_lock);
    const RelocateInfo *best = nullptr;
    size_t bestLen = 0;
    for (const RelocateInfo &info : relocate_rule) {
        size_t relocateLen = strlen(info.relocatePath);
        // Path was already relocated by an earlier hook layer: never relocate twice.
        if (hasPathPrefix(src, info.relocatePath, relocateLen)) {
            pthread_rwlock_unlock(&relocate_lock);
            return false;
        }
        size_t targetLen = strlen(info.targetPath);
        if (targetLen > bestLen && hasPathPrefix(src, info.targetPath, targetLen)) {
            best = &info;
            bestLen = targetLen;
        }
    }
    if (best != nullptr) {
        size_t relocateLen = strlen(best->relocatePath);
        size_t restLen = strlen(src + bestLen);
        if (relocateLen + restLen + 1 <= outLen) {
            // src may alias out (normalised path): move the tail first, then the prefix.
            memmove(out + relocateLen, src + bestLen, restLen + 1);
            memcpy(out, best->relocatePath, relocateLen);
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
