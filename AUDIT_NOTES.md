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
