#include "DiagnosticsHook.h"
#include "Log.h"
#include "xdl.h"
#include "Dobby/dobby.h"
#include <signal.h>
#include <pthread.h>
#include <unistd.h>
#include <errno.h>
#include <string.h>
#include <stdio.h>
#include <stdlib.h>
#include <sys/resource.h>
#include <sys/syscall.h>
#include <sys/prctl.h>
#include <dlfcn.h>

#define DIAG_TAG "BBDiag"
#define DLOGE(...) __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG, __VA_ARGS__)

static bool sInstalled = false;

// ---------------------------------------------------------------- signals
static const int kSignals[] = {SIGSEGV, SIGABRT, SIGBUS, SIGFPE, SIGILL, SIGSYS};
static struct sigaction sOld[NSIG];

static const char *sigName(int s) {
    switch (s) {
        case SIGSEGV: return "SIGSEGV";
        case SIGABRT: return "SIGABRT";
        case SIGBUS:  return "SIGBUS";
        case SIGFPE:  return "SIGFPE";
        case SIGILL:  return "SIGILL";
        case SIGSYS:  return "SIGSYS";
        default:      return "SIG?";
    }
}

static thread_local bool sInHandler = false;

static void diagSignalHandler(int sig, siginfo_t *info, void *ctx) {
    // Never log recursively: a fault inside this handler goes straight to the old handler.
    bool nested = sInHandler;
    sInHandler = true;
    char tname[32] = {0};
    if (!nested) {
        // prctl(PR_GET_NAME) works on every API level (pthread_getname_np needs API 26).
        prctl(PR_GET_NAME, (unsigned long) tname, 0, 0, 0);
    }
    if (!nested) DLOGE("NATIVE SIGNAL %s(%d) code=%d addr=%p pid=%d tid=%d thread=%s",
          sigName(sig), sig, info ? info->si_code : -1, info ? info->si_addr : nullptr,
          getpid(), (int) syscall(SYS_gettid), tname);
    sInHandler = false;

    struct sigaction *o = &sOld[sig];
    if ((o->sa_flags & SA_SIGINFO) && o->sa_sigaction) {
        o->sa_sigaction(sig, info, ctx);
        return;
    }
    if (o->sa_handler == SIG_IGN) return;
    if (o->sa_handler != SIG_DFL && o->sa_handler != nullptr) {
        o->sa_handler(sig);
        return;
    }
    // Default action: restore it and let the signal take effect again.
    signal(sig, SIG_DFL);
    if (info == nullptr || info->si_code <= 0) {
        // Sent by abort()/kill (not a hardware fault): re-deliver explicitly.
        syscall(SYS_tgkill, getpid(), (int) syscall(SYS_gettid), sig);
    }
    // Hardware faults (si_code > 0) re-fault on return and hit the default action.
}

static void installSignalHandlers() {
    for (int s : kSignals) {
        struct sigaction sa;
        memset(&sa, 0, sizeof(sa));
        sa.sa_sigaction = diagSignalHandler;
        sa.sa_flags = SA_SIGINFO | SA_ONSTACK;
        sigemptyset(&sa.sa_mask);
        if (sigaction(s, &sa, &sOld[s]) != 0) {
            DLOGE("sigaction(%s) failed: errno=%d (%s)", sigName(s), errno, strerror(errno));
        }
    }
    DLOGE("native signal diagnostics installed, pid=%d", getpid());
}

// ---------------------------------------------------------------- pthread_create
static int (*orig_pthread_create)(pthread_t *, const pthread_attr_t *, void *(*)(void *), void *) = nullptr;

static int readThreadCount() {
    FILE *f = fopen("/proc/self/status", "r");
    if (!f) return -1;
    char line[128];
    int n = -1;
    while (fgets(line, sizeof(line), f)) {
        if (sscanf(line, "Threads: %d", &n) == 1) break;
    }
    fclose(f);
    return n;
}

static int new_pthread_create(pthread_t *t, const pthread_attr_t *attr, void *(*fn)(void *), void *arg) {
    int ret = orig_pthread_create(t, attr, fn, arg);
    if (ret != 0) {
        size_t stack = 0;
        if (attr) pthread_attr_getstacksize(attr, &stack);
        struct rlimit nproc = {0, 0};
        getrlimit(RLIMIT_NPROC, &nproc);
        DLOGE("pthread_create FAILED ret=%d (%s) stack=%zu threads=%d rlimit_nproc=%lu/%lu pid=%d",
              ret, strerror(ret), stack, readThreadCount(),
              (unsigned long) nproc.rlim_cur, (unsigned long) nproc.rlim_max, getpid());
    }
    return ret;
}

static void installPthreadHook() {
    void *handle = xdl_open("libc.so", XDL_DEFAULT);
    if (!handle) {
        DLOGE("pthread_create hook: cannot open libc.so");
        return;
    }
    void *sym = xdl_sym(handle, "pthread_create", nullptr);
    xdl_close(handle);
    if (!sym) {
        DLOGE("pthread_create hook: symbol not found");
        return;
    }
    int r = DobbyHook(sym, (void *) new_pthread_create, (void **) &orig_pthread_create);
    if (r != 0) {
        DLOGE("pthread_create hook: DobbyHook failed (%d)", r);
        orig_pthread_create = nullptr;
    }
}

// ---------------------------------------------------------------- termination / EGL tracing
// Game SDKs often replace our signal handlers, so also log who ends the process and who
// terminates the EGL display (EGL_BAD_DISPLAY). Logging only; every call is passed through.
static void logCaller(const char *what, void *addr, long arg) {
    const char *lib = "?";
    long off = 0;
    Dl_info di;
    if (addr != nullptr && dladdr(addr, &di) != 0 && di.dli_fname != nullptr) {
        lib = di.dli_fname;
        off = (long) ((char *) addr - (char *) di.dli_fbase);
    }
    char tname[32] = {0};
    prctl(PR_GET_NAME, (unsigned long) tname, 0, 0, 0);
    DLOGE("%s arg=%ld pid=%d tid=%d thread=%s caller=%s+0x%lx", what, arg, getpid(),
          (int) syscall(SYS_gettid), tname, lib, off);
}

static void (*orig_abort)(void) = nullptr;
static void (*orig_exit)(int) = nullptr;
static void (*orig__exit)(int) = nullptr;
static int (*orig_kill)(pid_t, int) = nullptr;
static unsigned int (*orig_eglTerminate)(void *) = nullptr;

static void new_abort(void) {
    logCaller("abort()", __builtin_return_address(0), 0);
    orig_abort();
    __builtin_trap();
}

static void new_exit(int status) {
    logCaller("exit()", __builtin_return_address(0), status);
    orig_exit(status);
    __builtin_trap();
}

static void new__exit(int status) {
    logCaller("_exit()", __builtin_return_address(0), status);
    orig__exit(status);
    __builtin_trap();
}

static int new_kill(pid_t pid, int sig) {
    if (sig != 0 && (pid == getpid() || pid == 0)) {
        logCaller("kill(self)", __builtin_return_address(0), sig);
    }
    return orig_kill(pid, sig);
}

static unsigned int new_eglTerminate(void *display) {
    logCaller("eglTerminate()", __builtin_return_address(0), (long) display);
    return orig_eglTerminate(display);
}

static void hookSymbol(const char *lib, const char *name, void *replacement, void **orig) {
    void *handle = xdl_open(lib, XDL_DEFAULT);
    if (!handle) {
        DLOGE("trace hook %s: cannot open %s", name, lib);
        return;
    }
    void *sym = xdl_sym(handle, name, nullptr);
    xdl_close(handle);
    if (!sym) {
        DLOGE("trace hook %s: symbol not found in %s", name, lib);
        return;
    }
    int r = DobbyHook(sym, replacement, orig);
    if (r != 0) {
        DLOGE("trace hook %s: DobbyHook failed (%d)", name, r);
        *orig = nullptr;
    }
}

static void installTraceHooks() {
    hookSymbol("libc.so", "abort", (void *) new_abort, (void **) &orig_abort);
    hookSymbol("libc.so", "exit", (void *) new_exit, (void **) &orig_exit);
    hookSymbol("libc.so", "_exit", (void *) new__exit, (void **) &orig__exit);
    hookSymbol("libc.so", "kill", (void *) new_kill, (void **) &orig_kill);
    hookSymbol("libEGL.so", "eglTerminate", (void *) new_eglTerminate, (void **) &orig_eglTerminate);
}

void DiagnosticsHook::init() {
    if (sInstalled) return;
    sInstalled = true;
    installSignalHandlers();
    installPthreadHook();
    installTraceHooks();
}
