## About Runner GT Android Nightly

This prerelease holds rolling signed APKs built from `main`, identified by commit SHA and UTC build stamp (`runner-gt-android-nightly.<short_sha>.<YYYYMMDD.HHMM>.apk`). Download the newest APK below to install Nightly manually, and optionally verify its digest against `SHA256SUMS.txt`.

Nightly shares the `com.newnoob.runnergt.android` package and release signing key with Stable, and installs side by side with official Runner Android (`com.wycstudios.runner.android`). Installing a Nightly APK over Stable upgrades in place while preserving paired computers, Android Keystore credentials, settings, notifications, and deep links.

Nightly installs check this `nightly` prerelease every 6 hours and on demand in **Settings → About**, download the newest signed APK in-app, and verify `SHA256SUMS.txt` plus matching package name and signing certificates before handing off to Android's package installer. Stable installs remain isolated on official releases and never update to Nightly automatically.

## Switching back to Stable

To return to Stable, download and install a Stable APK manually from [GitHub Releases](https://github.com/NewNoob2002/runner-android/releases). Because Android's package manager does not allow in-place `versionCode` downgrades, any Stable release built after your installed Nightly upgrades in place; rolling back to an older Stable release requires uninstalling Runner GT first.
