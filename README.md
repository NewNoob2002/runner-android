# Runner GT Android

Runner GT Android is an independent open-source fork of [yicheng47/runner-android](https://github.com/yicheng47/runner-android) (AGPLv3), published from [NewNoob2002/runner-android](https://github.com/NewNoob2002/runner-android). It installs side by side with official Runner Android (`applicationId = com.newnoob.runnergt.android`, preserving the `com.wycstudios.runner.android` Kotlin namespace for clean upstream merges) and connects to both official [Runner](https://github.com/yicheng47/runner) and Runner GT desktop hosts over the unchanged Companion v1 protocol. See [`docs/arch/runner-gt.md`](docs/arch/runner-gt.md) for the full fork differences, signing keystore setup, and release workflow.

![Runner Android: Computers Connection Map, Sessions, Mission Feed, and live Ghostty VT terminal](assets/android-showcase-0.1.1.png)

## Current state

[Download Runner GT Android](https://github.com/NewNoob2002/runner-android/releases/latest) for Android 12 or later on a 64-bit ARM or x86 device (or install rolling signed [Nightly](https://github.com/NewNoob2002/runner-android/releases/tag/nightly) builds from `main`). Each release includes a signed APK (`runner-gt-android-*.apk`) and `SHA256SUMS.txt`. Installed builds check GitHub Releases from **Settings → About**, verify `SHA256SUMS.txt` as well as matching package name and signing certificates before handing off to Android's installer; a development build signed with a different key cannot be updated in place with a release APK. Upstream daily heartbeats to `runnersh.dev` are disabled at compile time.

Pair directly over LAN or Tailscale, or sign in to Runner Hub for relay access. Browse sessions, type in live terminals, follow mission feeds and answer requests. Phones and foldable covers use a single pane. See the [roadmap](docs/roadmap.md) for unfolded layouts, [architecture](docs/arch/arch.md) for the app and terminal design, and [Runner GT fork notes](docs/arch/runner-gt.md) for fork identity and release operations.

## Setup

Use JDK 21 and Android SDK platform 37 with Build Tools 37.0.0 and Platform Tools. The Makefile detects a macOS JDK and defaults to `~/Library/Android/sdk`. Set `JAVA_HOME` and `ANDROID_HOME` for other installations. The Gradle wrapper is checked in. The [native terminal build](docs/tech/libghostty-vt.md) also needs Android NDK 29.0.14206865, Zig 0.17.1 and a host C compiler. The first build downloads the pinned Ghostty source and dependencies.

```sh
make verify
```

This builds the debug APK, runs JVM tests and runs Android Lint in one Gradle invocation. Run the steps individually with `make build`, `make test` and `make lint`. The APK is at `app/build/outputs/apk/debug/app-debug.apk`. Test and lint reports are under `app/build/reports/`.

- `make emu` installs and launches on a running emulator. Select one with `DEVICE=emulator-5554`.
- `make device` builds, installs and launches on a connected physical Android device over USB or Wireless ADB (`DEVICE=<serial>`, `LOGCAT=1`).
- `make fixtures` copies the pinned companion fixtures from a local `runner` checkout (`--runner-repo <path>`). It is independent of `make verify`.

## Project map

- `app/`: Android application module (`applicationId = com.newnoob.runnergt.android`, Kotlin `namespace = com.wycstudios.runner.android`, Jetpack Compose + Material 3 Adaptive).
- `gradle/libs.versions.toml`: version catalog for AGP, Kotlin, Compose BOM, Material 3 Adaptive, and WindowManager.
- `scripts/copy-companion-fixtures.py`: refreshes pinned companion v1 golden fixtures and channel/CPace vectors from a local `runner` checkout.
- `docs/`: product direction, architecture, roadmap, specs, implementation plans, tech notes, and validation records; start at [docs/README.md](docs/README.md).
- `AGENTS.md`: contributor and agent conventions (`CLAUDE.md` symlinks here).

## License

GNU Affero General Public License v3.0 (AGPLv3). Upstream work Copyright (c) 2026 Yicheng Wang (Jason Wang); Runner GT fork maintained at [NewNoob2002/runner-android](https://github.com/NewNoob2002/runner-android). See [`LICENSE`](LICENSE).
