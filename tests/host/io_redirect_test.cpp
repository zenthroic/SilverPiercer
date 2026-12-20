// Host-side checks for IO::redirectPathBuf (Bcore/src/main/cpp/IO.cpp).
// NOT RUN in the authoring environment. Build/run (Linux/Termux with clang or g++):
//   sh tests/host/run.sh
#include "IO.h"
#include <stdio.h>
#include <string.h>

static int fails = 0;
static const char *T = "/storage/emulated/0/Android/data/com.tencent.igfit";
static const char *R = "/data/user/0/app.space.personal/blackbox/data/sdcard/Android/data/com.tencent.igfit";

static void expectRedirect(const char *in, const char *want) {
    char out[4096];
    bool ok = IO::redirectPathBuf(in, out, sizeof(out));
    if (!ok || strcmp(out, want) != 0) {
        ++fails; printf("FAIL redirect: %s -> %s (want %s)\n", in, ok ? out : "(none)", want);
    }
}
static void expectNone(const char *in) {
    char out[4096];
    if (IO::redirectPathBuf(in, out, sizeof(out))) {
        ++fails; printf("FAIL expected no redirect: %s -> %s\n", in, out);
    }
}

int main() {
    IO::addRule(T, R);
    char p[512];

    snprintf(p, sizeof p, "%s/files/UE4Game/Saved/Paks/filelist.json", T);
    char want[512]; snprintf(want, sizeof want, "%s/files/UE4Game/Saved/Paks/filelist.json", R);
    expectRedirect(p, want);                                              // Saved/Paks
    snprintf(p, sizeof p, "%s/files/UE4Game/Saved/UpdateInfo/x.json", T);
    snprintf(want, sizeof want, "%s/files/UE4Game/Saved/UpdateInfo/x.json", R);
    expectRedirect(p, want);                                              // Saved/UpdateInfo
    expectRedirect(T, R);                                                 // exact root

    expectNone("/storage/emulated/0/Android/data/com.tencent.igfitX/a");  // false prefix match
    snprintf(p, sizeof p, "%s/a", R);
    expectNone(p);                                                        // no double relocation
    expectNone("relative/path");                                          // relative paths untouched
    expectNone("/system/lib64/libc.so");

    // ".." handling: lexical normalisation before matching.
    snprintf(p, sizeof p, "%s/../../../escape.txt", T);
    expectNone(p);                                                        // climbs out of the rule root
    snprintf(want, sizeof want, "%s/Saved/Paks", R);
    expectRedirect("/storage/emulated/0/Android/other/../data/com.tencent.igfit/Saved/Paks", want);
    snprintf(p, sizeof p, "%s//./files//a", T);
    snprintf(want, sizeof want, "%s/files/a", R);
    expectRedirect(p, want);                                              // "//" and "/./"

    char tiny[16];
    if (IO::redirectPathBuf(T, tiny, sizeof tiny)) { ++fails; printf("FAIL: tiny buffer accepted\n"); }

    printf(fails ? "%d FAILED\n" : "ALL PASSED\n", fails);
    return fails ? 1 : 0;
}
