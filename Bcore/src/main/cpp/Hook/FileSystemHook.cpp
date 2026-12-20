#include "FileSystemHook.h"
#include "IO.h"
#include "Log.h"
#include "xdl.h"
#include "Dobby/dobby.h"

#include <atomic>
#include <dirent.h>
#include <errno.h>
#include <fcntl.h>
#include <limits.h>
#include <stdarg.h>
#include <stdio.h>
#include <string.h>
#include <sys/stat.h>
#include <sys/statfs.h>
#include <sys/types.h>
#include <time.h>
#include <unistd.h>

// Native (libc level) path redirection. The Java layer only redirects java.io / libcore
// calls; game engines (UE4 / IFS / SFile) open files from native code, so without these
// hooks they hit the real, inaccessible /sdcard/Android/data/<pkg> and /data/data/<pkg>.

namespace {

constexpr int kMaxFailLogs = 300;
std::atomic<int> g_failLogs{0};
thread_local bool g_inLog = false;

// Original functions that the helpers below also need.
int (*orig_mkdir)(const char *, mode_t) = nullptr;

// Resolves a path once; keeps the resolved copy on the stack (no malloc inside hooks).
struct Resolved {
    char buf[PATH_MAX];
    const char *path;
    bool redirected;

    explicit Resolved(const char *p) : path(p), redirected(false) {
        if (p != nullptr && IO::redirectPathBuf(p, buf, sizeof(buf))) {
            path = buf;
            redirected = true;
        }
    }
};

void logFailure(const char *op, const char *orig, const char *resolved, int err) {
    if (g_inLog || g_failLogs.load(std::memory_order_relaxed) >= kMaxFailLogs) {
        return;
    }
    g_inLog = true;
    g_failLogs.fetch_add(1, std::memory_order_relaxed);
    ALOGE("VFS %s failed: %s -> %s errno=%d (%s)", op, orig ? orig : "(null)",
          resolved ? resolved : "(null)", err, strerror(err));
    g_inLog = false;
}

// Creates every missing parent directory of `path` (virtual storage starts out empty).
void makeParentDirs(const char *path) {
    if (orig_mkdir == nullptr || path == nullptr) {
        return;
    }
    char tmp[PATH_MAX];
    size_t len = strlen(path);
    if (len == 0 || len >= sizeof(tmp)) {
        return;
    }
    memcpy(tmp, path, len + 1);
    for (char *p = tmp + 1; *p; ++p) {
        if (*p == '/') {
            *p = '\0';
            orig_mkdir(tmp, 0771);
            *p = '/';
        }
    }
}

bool openNeedsMode(int flags) {
    return (flags & O_CREAT) != 0 || (flags & O_TMPFILE) == O_TMPFILE;
}

bool fopenWrites(const char *mode) {
    return mode != nullptr && (strchr(mode, 'w') || strchr(mode, 'a') || strchr(mode, '+'));
}

// ---------------------------------------------------------------- open family

int (*orig_open)(const char *, int, ...) = nullptr;
int (*orig_open64)(const char *, int, ...) = nullptr;
int (*orig___open_2)(const char *, int) = nullptr;
int (*orig_openat)(int, const char *, int, ...) = nullptr;
int (*orig_openat64)(int, const char *, int, ...) = nullptr;
int (*orig___openat_2)(int, const char *, int) = nullptr;

int doOpen(const char *op, int (*fn)(const char *, int, ...), const char *path, int flags,
           mode_t mode) {
    Resolved r(path);
    int fd = fn(r.path, flags, mode);
    if (fd < 0 && r.redirected) {
        int err = errno;
        if (err == ENOENT && openNeedsMode(flags)) {
            makeParentDirs(r.path);
            fd = fn(r.path, flags, mode);
            err = errno;
        }
        if (fd < 0) {
            logFailure(op, path, r.path, err);
            errno = err;
        }
    }
    return fd;
}

int doOpenAt(const char *op, int (*fn)(int, const char *, int, ...), int dirfd, const char *path,
             int flags, mode_t mode) {
    Resolved r(path);
    int fd = fn(dirfd, r.path, flags, mode);
    if (fd < 0 && r.redirected) {
        int err = errno;
        if (err == ENOENT && openNeedsMode(flags)) {
            makeParentDirs(r.path);
            fd = fn(dirfd, r.path, flags, mode);
            err = errno;
        }
        if (fd < 0) {
            logFailure(op, path, r.path, err);
            errno = err;
        }
    }
    return fd;
}

#define FETCH_MODE(flags, mode)                 \
    mode_t mode = 0;                            \
    if (openNeedsMode(flags)) {                 \
        va_list ap;                             \
        va_start(ap, flags);                    \
        mode = (mode_t) va_arg(ap, int);        \
        va_end(ap);                             \
    }

int new_open(const char *path, int flags, ...) {
    FETCH_MODE(flags, mode);
    return doOpen("open", orig_open, path, flags, mode);
}

int new_open64(const char *path, int flags, ...) {
    FETCH_MODE(flags, mode);
    return doOpen("open64", orig_open64, path, flags, mode);
}

int new___open_2(const char *path, int flags) {
    return doOpen("__open_2", (int (*)(const char *, int, ...)) orig___open_2, path, flags, 0);
}

int new_openat(int dirfd, const char *path, int flags, ...) {
    FETCH_MODE(flags, mode);
    return doOpenAt("openat", orig_openat, dirfd, path, flags, mode);
}

int new_openat64(int dirfd, const char *path, int flags, ...) {
    FETCH_MODE(flags, mode);
    return doOpenAt("openat64", orig_openat64, dirfd, path, flags, mode);
}

int new___openat_2(int dirfd, const char *path, int flags) {
    return doOpenAt("__openat_2", (int (*)(int, const char *, int, ...)) orig___openat_2, dirfd,
                    path, flags, 0);
}

// ---------------------------------------------------------------- stdio / dir

FILE *(*orig_fopen)(const char *, const char *) = nullptr;
FILE *(*orig_fopen64)(const char *, const char *) = nullptr;
DIR *(*orig_opendir)(const char *) = nullptr;

FILE *doFopen(const char *op, FILE *(*fn)(const char *, const char *), const char *path,
              const char *mode) {
    Resolved r(path);
    FILE *f = fn(r.path, mode);
    if (f == nullptr && r.redirected) {
        int err = errno;
        if (err == ENOENT && fopenWrites(mode)) {
            makeParentDirs(r.path);
            f = fn(r.path, mode);
            err = errno;
        }
        if (f == nullptr) {
            logFailure(op, path, r.path, err);
            errno = err;
        }
    }
    return f;
}

FILE *new_fopen(const char *path, const char *mode) {
    return doFopen("fopen", orig_fopen, path, mode);
}

FILE *new_fopen64(const char *path, const char *mode) {
    return doFopen("fopen64", orig_fopen64, path, mode);
}

DIR *new_opendir(const char *path) {
    Resolved r(path);
    DIR *d = orig_opendir(r.path);
    if (d == nullptr && r.redirected) {
        int err = errno;
        logFailure("opendir", path, r.path, err);
        errno = err;
    }
    return d;
}

// ---------------------------------------------------------------- stat family

int (*orig_stat)(const char *, struct stat *) = nullptr;
int (*orig_stat64)(const char *, struct stat *) = nullptr;
int (*orig_lstat)(const char *, struct stat *) = nullptr;
int (*orig_lstat64)(const char *, struct stat *) = nullptr;
int (*orig_fstatat)(int, const char *, struct stat *, int) = nullptr;
int (*orig_fstatat64)(int, const char *, struct stat *, int) = nullptr;
int (*orig_access)(const char *, int) = nullptr;
int (*orig_faccessat)(int, const char *, int, int) = nullptr;
int (*orig_statfs)(const char *, struct statfs *) = nullptr;
int (*orig_statfs64)(const char *, struct statfs *) = nullptr;

int new_stat(const char *path, struct stat *buf) {
    Resolved r(path);
    return orig_stat(r.path, buf);
}

int new_stat64(const char *path, struct stat *buf) {
    Resolved r(path);
    return orig_stat64(r.path, buf);
}

int new_lstat(const char *path, struct stat *buf) {
    Resolved r(path);
    return orig_lstat(r.path, buf);
}

int new_lstat64(const char *path, struct stat *buf) {
    Resolved r(path);
    return orig_lstat64(r.path, buf);
}

int new_fstatat(int dirfd, const char *path, struct stat *buf, int flags) {
    Resolved r(path);
    return orig_fstatat(dirfd, r.path, buf, flags);
}

int new_fstatat64(int dirfd, const char *path, struct stat *buf, int flags) {
    Resolved r(path);
    return orig_fstatat64(dirfd, r.path, buf, flags);
}

int new_access(const char *path, int mode) {
    Resolved r(path);
    return orig_access(r.path, mode);
}

int new_faccessat(int dirfd, const char *path, int mode, int flags) {
    Resolved r(path);
    return orig_faccessat(dirfd, r.path, mode, flags);
}

int new_statfs(const char *path, struct statfs *buf) {
    Resolved r(path);
    return orig_statfs(r.path, buf);
}

int new_statfs64(const char *path, struct statfs *buf) {
    Resolved r(path);
    return orig_statfs64(r.path, buf);
}

// ---------------------------------------------------------------- create / modify

int (*orig_mkdirat)(int, const char *, mode_t) = nullptr;
int (*orig_rmdir)(const char *) = nullptr;
int (*orig_unlink)(const char *) = nullptr;
int (*orig_unlinkat)(int, const char *, int) = nullptr;
int (*orig_rename)(const char *, const char *) = nullptr;
int (*orig_renameat)(int, const char *, int, const char *) = nullptr;
int (*orig_chmod)(const char *, mode_t) = nullptr;
int (*orig_truncate)(const char *, off_t) = nullptr;
int (*orig_truncate64)(const char *, off64_t) = nullptr;
ssize_t (*orig_readlink)(const char *, char *, size_t) = nullptr;
ssize_t (*orig_readlinkat)(int, const char *, char *, size_t) = nullptr;
int (*orig_utimensat)(int, const char *, const struct timespec *, int) = nullptr;

int new_mkdir(const char *path, mode_t mode) {
    Resolved r(path);
    int ret = orig_mkdir(r.path, mode);
    if (ret < 0 && r.redirected) {
        int err = errno;
        if (err == ENOENT) {
            makeParentDirs(r.path);
            ret = orig_mkdir(r.path, mode);
            err = errno;
        }
        // EEXIST is the normal answer for "make sure it exists" callers.
        if (ret < 0 && err != EEXIST) {
            logFailure("mkdir", path, r.path, err);
        }
        if (ret < 0) {
            errno = err;
        }
    }
    return ret;
}

int new_mkdirat(int dirfd, const char *path, mode_t mode) {
    Resolved r(path);
    int ret = orig_mkdirat(dirfd, r.path, mode);
    if (ret < 0 && r.redirected) {
        int err = errno;
        if (err == ENOENT) {
            makeParentDirs(r.path);
            ret = orig_mkdirat(dirfd, r.path, mode);
            err = errno;
        }
        if (ret < 0 && err != EEXIST) {
            logFailure("mkdirat", path, r.path, err);
        }
        if (ret < 0) {
            errno = err;
        }
    }
    return ret;
}

int new_rmdir(const char *path) {
    Resolved r(path);
    return orig_rmdir(r.path);
}

int new_unlink(const char *path) {
    Resolved r(path);
    return orig_unlink(r.path);
}

int new_unlinkat(int dirfd, const char *path, int flags) {
    Resolved r(path);
    return orig_unlinkat(dirfd, r.path, flags);
}

int new_rename(const char *from, const char *to) {
    Resolved rf(from);
    Resolved rt(to);
    int ret = orig_rename(rf.path, rt.path);
    if (ret < 0 && rt.redirected) {
        int err = errno;
        if (err == ENOENT) {
            makeParentDirs(rt.path);
            ret = orig_rename(rf.path, rt.path);
            err = errno;
        }
        if (ret < 0) {
            logFailure("rename", from, rt.path, err);
            errno = err;
        }
    }
    return ret;
}

int new_renameat(int fromFd, const char *from, int toFd, const char *to) {
    Resolved rf(from);
    Resolved rt(to);
    int ret = orig_renameat(fromFd, rf.path, toFd, rt.path);
    if (ret < 0 && rt.redirected) {
        int err = errno;
        if (err == ENOENT) {
            makeParentDirs(rt.path);
            ret = orig_renameat(fromFd, rf.path, toFd, rt.path);
            err = errno;
        }
        if (ret < 0) {
            logFailure("renameat", from, rt.path, err);
            errno = err;
        }
    }
    return ret;
}

int new_chmod(const char *path, mode_t mode) {
    Resolved r(path);
    return orig_chmod(r.path, mode);
}

int new_truncate(const char *path, off_t length) {
    Resolved r(path);
    return orig_truncate(r.path, length);
}

int new_truncate64(const char *path, off64_t length) {
    Resolved r(path);
    return orig_truncate64(r.path, length);
}

ssize_t new_readlink(const char *path, char *buf, size_t size) {
    Resolved r(path);
    return orig_readlink(r.path, buf, size);
}

ssize_t new_readlinkat(int dirfd, const char *path, char *buf, size_t size) {
    Resolved r(path);
    return orig_readlinkat(dirfd, r.path, buf, size);
}

int new_utimensat(int dirfd, const char *path, const struct timespec *times, int flags) {
    Resolved r(path);
    return orig_utimensat(dirfd, r.path, times, flags);
}

// ---------------------------------------------------------------- installation

void *findSymbol(void *handle, const char *name) {
    void *addr = xdl_sym(handle, name, nullptr);
    if (addr == nullptr) {
        addr = xdl_dsym(handle, name, nullptr);
    }
    return addr;
}

int g_installed = 0;
int g_failed = 0;

void install(void *handle, const char *name, void *replacement, void **orig) {
    void *target = findSymbol(handle, name);
    if (target == nullptr) {
        ALOGD("FileSystemHook: %s not found, skipped", name);
        return;
    }
    if (DobbyHook(target, replacement, orig) == 0) {
        ++g_installed;
    } else {
        ++g_failed;
        *orig = nullptr;
        ALOGE("FileSystemHook: failed to hook %s", name);
    }
}

#define INSTALL(name) install(handle, #name, (void *) new_##name, (void **) &orig_##name)

}  // namespace

void FileSystemHook::init() {
    static std::atomic<bool> done{false};
    if (done.exchange(true)) {
        return;
    }
    ALOGD("FileSystemHook: installing native file system hooks");

    void *handle = xdl_open("libc.so", XDL_DEFAULT);
    if (handle == nullptr) {
        ALOGE("FileSystemHook: failed to open libc.so");
        return;
    }

    // mkdir's original is needed by the parent-directory helper, so hook it first.
    INSTALL(mkdir);

    INSTALL(open);
    INSTALL(open64);
    INSTALL(__open_2);
    INSTALL(openat);
    INSTALL(openat64);
    INSTALL(__openat_2);
    INSTALL(fopen);
    INSTALL(fopen64);
    INSTALL(opendir);

    INSTALL(stat);
    INSTALL(stat64);
    INSTALL(lstat);
    INSTALL(lstat64);
    INSTALL(fstatat);
    INSTALL(fstatat64);
    INSTALL(access);
    INSTALL(faccessat);
    INSTALL(statfs);
    INSTALL(statfs64);

    INSTALL(mkdirat);
    INSTALL(rmdir);
    INSTALL(unlink);
    INSTALL(unlinkat);
    INSTALL(rename);
    INSTALL(renameat);
    INSTALL(chmod);
    INSTALL(truncate);
    INSTALL(truncate64);
    INSTALL(readlink);
    INSTALL(readlinkat);
    INSTALL(utimensat);

    xdl_close(handle);
    ALOGD("FileSystemHook: %d hooks installed, %d failed", g_installed, g_failed);
}
