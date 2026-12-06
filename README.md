# Space (personal)
Engine: NewBlackbox (https://github.com/ALEX5402/NewBlackbox), Apache-2.0, see LICENSE.
Changes: new minimal app module; log upload removed from the engine.

## Build
- GitHub: push to a private repo > Actions > Build APK > download Space-apk. Upload the .github folder too.
- Local: JDK 21, Android SDK 35, NDK 29.0.13846066, then `./gradlew :app:assembleDebug`

## Limits
- Not compiled or device-tested yet.
- Split-APK installed apps and .apks/.xapk files are not supported.
- OBB files of an installed app are not copied; the clone gets its own empty storage.
- GMS is taken from the device and is best effort.
