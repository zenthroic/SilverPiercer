# Space (personal)
Engine: NewBlackbox (https://github.com/ALEX5402/NewBlackbox), Apache-2.0, see LICENSE.
Changes: new minimal app module; log upload removed from the engine.

## Build
- GitHub: push to a private repo > Actions > Build APK > download Space-apk. Upload the .github folder too.
- Local: JDK 21, Android SDK 35, NDK 29.0.13846066, then `./gradlew :app:assembleDebug`

## Limits
- Not compiled or device-tested yet.
- XAPK / APKS / APKM bundles and split installed apps are supported (untested on device).
- OBB is imported from XAPK files only, not copied from installed apps.
- On 64-bit phones only 64-bit (or pure Java) apps run.
- GMS is taken from the device and is best effort.
