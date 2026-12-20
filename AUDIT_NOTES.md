# SilverPiercer – audit notes (branch audit/verify-p1-p5, base d11ed56)

Status vocabulary: IMPLEMENTED BUT UNTESTED / PARTIALLY FIXED / UNFIXED / NOT APPLICABLE.
Nothing here is FIXED AND TESTED: no NDK/Gradle build and no device run were done by the author.
CI run for d11ed56 on GitHub Actions: **failed** (log not accessible to the author; paste the failed step to diagnose).

## Fixed in this patch (source-level, uncompiled)
| File | Problem found | Change |
|---|---|---|
| `Hook/DiagnosticsHook.cpp` | `pthread_getname_np` needs API 26, `APP_PLATFORM` is android-24 -> NDK compile error (likely cause of the CI failure) | use `prctl(PR_GET_NAME)` |
| `Hook/DiagnosticsHook.cpp` | signal handler could log recursively | thread-local re-entrancy guard; nested fault goes straight to old handler |
| `IO.cpp` | `..`, `.`, `//` in a path let it climb out of / around a redirect rule | lexical normalisation before prefix match (symlinks not resolved) |
| `tests/host/*` | no test for redirect logic | host test + stubs (`sh tests/host/run.sh`), **not run** |

## Audit findings (P1, FileSystemHook.cpp) – NOT changed, need device/test evidence
- Original pointers: preserved via `DobbyHook(..., &orig)`; failed hook sets `orig=nullptr` and logs `failed to hook <name>`. OK by reading.
- `mkdir` hooked first; parent-dir creation only on write/create/mkdir/rename; reads never create. OK by reading.
- `dirfd`/`AT_FDCWD`: only absolute paths are redirected. Relative paths with a dirfd or cwd are passed through unchanged. Not fully covered; document as limitation.
- Inline hooks on libc internals: hooks patch function bodies, so libc-internal calls (e.g. `fopen` -> `open`) also hit them. Double relocation is prevented by the "already inside relocate root" check; verify on device.
- Stack use: each hooked call keeps a `PATH_MAX` buffer on the stack (4 KB, 8 KB for rename). Fine on normal threads; unknown for the game's small-stack threads.
- `__open_2`/`__openat_2` are called through a variadic pointer type; works on AAPCS64, technically UB. Low risk.
- Symlinks: `readlink`/`lstat` redirect the path itself; symlink targets are not rewritten.
- Java vs native consistency: both use the same rule set only if Java-side `addIORule` is called before `enableIO`; not verified.

## Other phases
- P2 DeviceInfo "Denied": `GetPackagesForUid` fallback is a guess; not proven to be the cause. UNFIXED pending log evidence.
- P3 account: `BAccountManager.svc()` throws `RemoteException` that every caller catches and logs (call sites checked by script: all inside try). `BlackManager` retries after 2 s, so recovery is possible. IMPLEMENTED BUT UNTESTED.
- P3 Gms: no binder code in repo to change; nothing fabricated. NOT APPLICABLE (document limitation).
- P3 Vivo providers: host fallback only for `com.vivo.`, `com.bbk.`, `com.iqoo.`. IMPLEMENTED BUT UNTESTED.
- P4 pthread: diagnostics only, limits untouched on purpose. PARTIALLY FIXED (measure first).
- P4 JNI: null-safe pass-through added; pending-exception state after `GetStringUTFChars` failure not handled. PARTIALLY FIXED.
- P5 HCallbackProxy: try/catch + null checks; classloader behaviour not verified. IMPLEMENTED BUT UNTESTED.
- Voice/audio paths (`GetAndroidVoiceBinPath`, `GCloudVoiceEngine`): source is not in this repo (game SDK). NOT APPLICABLE.
- Diagnostics: signal chaining relies on ART/libsigchain; ARM32 behaviour of Dobby hooks unevaluated.

## Verdict
Ready for further development / CI re-run. Not ready for device testing until the CI build is green. Not release-ready.

---
# Second log (Android 11 / vivo 1906, 15:49–15:57) – analysis and fixes

## What the log proves
- **Game process 29532 died right after** `F OpenGLRenderer: drawRenderNode called on a context with no surface!` (RenderThread tid 29618), preceded by two `libEGL validate_display ... EGL_BAD_DISPLAY (3008)` at 15:57:36.348. `F` = fatal assert -> `abort()`. Its last log line is 15:57:36.697. This is the strongest crash lead, but **who invalidated the EGL display/surface is not yet known**.
- Earlier game process 28378 stops at 15:54:26 with **no** fatal line, no BBDiag signal, no Java diagnostics line: cause unknown (a silent kill such as SIGKILL/LMK/`kill()` is possible). A non-root logcat does not show `ActivityManager` death lines.
- **BBDiag did not log SIGABRT for 29532**: most likely the game's own crash SDK replaced our signal handler after we installed it (not proven). That is why termination tracing hooks were added.
- No Java `BBDiag` line at all was printed (the exit-reason list was probably empty and printed nothing; null context also returned silently). Fixed to always log.

## Per-priority status
| # | Item | Finding | Status |
|---|---|---|---|
| 1 | EGL_BAD_DISPLAY / no surface | fatal abort in HWUI RenderThread; cause of display/surface loss unknown. Added `eglTerminate` caller trace (`BBDiag`) to find who terminates the display. | PARTIALLY FIXED (diagnostics only) |
| 2 | `Saved/Paks/filelist.json`, error 10010 | The failing open is GCloud's own, on a path already under `/blackbox/`, so no VFS redirect is involved and no `VFS ... failed` line exists for it. First run has no old ifs/filelist; GCloud was actively downloading at 15:57:32. Not shown to be a VFS defect. | NOT A VFS DEFECT (by evidence) |
| 3 | `/proc/<pid>/cmdline -> blackbox/proc/0/cmdline` ENOENT | **Real defect.** `IOCore.proc()` redirects to `proc/<bpid>/cmdline`; that file is written by `BProcessManagerService.createProc` only after process init, errors ignored, and `onProcessDie` of a previous process with the same bpid deletes the dir. Fix: process creates the file itself if missing; `createProc` logs errors; `onProcessDie` skips deletion when the bpid is reused. | IMPLEMENTED BUT UNTESTED |
| 4 | `tdm_counter`, `TAPM_CM_AUDIT`, `mpmc.dat`, "audit file NULL" | Read-only opens of files the game creates itself on first run; parent dir state not proven. "audit file NULL" is SDK-internal. Nothing faked or bypassed. | NOT A DEFECT (optional, first run) |
| 5 | DeviceInfo "Denied" | Log has no exception/stack and no permission name; the failing API cannot be identified from this log. | UNFIXED (needs stack: tester must capture the full `DeviceInfoHolder` exception) |
| 6 | account service / GMS binder / Vivo providers | Optional SDK probes; game kept running. Providers `com.vivo.game.idle.predownload`, `com.vivo.vms.IdProvider` still unresolved on device (the host fallback evidently did not provide them or is not reached). Not required for launch. | UNFIXED / optional |
| 7 | GCloudVoice paths null, Resume before Init, 8ch vs 6-bit mask | Source is in the game's native SDK (`av_config.cpp`, libOpenSLES), not in this repo. Channel mismatch is a device audio-mask limit. | NOT APPLICABLE |
| 8 | Crash diagnostics | BBDiag native diag installed in 28378, 29532, 29675. Added: abort/exit/_exit/kill(self) tracing with caller library+offset, `eglTerminate` tracing, Java diagnostics always logs its install line and "previous exits: none". | IMPLEMENTED BUT UNTESTED |

## New things to read in the next log
`adb logcat -d -s BBDiag NativeCore` – look for `abort()`, `exit()`, `_exit()`, `kill(self)`, `eglTerminate()` lines with `caller=<lib>+0x<off>`; they name the library responsible.

## Verdict
Ready for further development / next device capture. Not stable, not release-ready. No build or device test performed by the author.
