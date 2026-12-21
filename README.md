# Runner Android

The native open-source Android companion to [Runner](https://github.com/yicheng47/runner): see what the agents on your Runner computers are doing, follow missions, answer or message crews, and control live terminals from standard Android phones and foldables such as the Samsung Galaxy Z Fold 8.

## Current state

The Compact Android app supports pairing, session browsing and live terminal input for chats, mission agents and shells. The [roadmap](docs/roadmap.md) covers the remaining mission feed and unfolded foldable layouts. See [architecture](docs/arch/arch.md) for the Kotlin, Compose and native terminal boundaries.

## Setup

Use JDK 21 and Android SDK platform 37 with Build Tools 36.0.0 and Platform Tools. The Makefile detects a macOS JDK and defaults to `~/Library/Android/sdk`. Set `JAVA_HOME` and `ANDROID_HOME` for other installations. The Gradle wrapper is checked in. The [native terminal build](docs/tech/libghostty-vt.md) also needs Android NDK 29.0.14206865, Zig 0.17.1 and a host C compiler. The first build downloads the pinned Ghostty source and dependencies.

```sh
make verify
```

This builds the debug APK, runs JVM tests and runs Android Lint in one Gradle invocation. Run the steps individually with `make build`, `make test` and `make lint`. The APK is at `app/build/outputs/apk/debug/app-debug.apk`. Test and lint reports are under `app/build/reports/`.

- `make emu` installs and launches on a running emulator. Select one with `DEVICE=emulator-5554`.
- `make device` builds, installs and launches on a connected physical Android device over USB or Wireless ADB (`DEVICE=<serial>`, `LOGCAT=1`).
- `make fixtures` copies the pinned companion fixtures from a local `runner` checkout (`--runner-repo <path>`). It is independent of `make verify`.

## Project map

- `app/`: Android application module (`com.wycstudios.runner.android`, Kotlin + Jetpack Compose + Material 3 Adaptive).
- `gradle/libs.versions.toml`: version catalog for AGP, Kotlin, Compose BOM, Material 3 Adaptive, and WindowManager.
- `scripts/copy-companion-fixtures.py`: refreshes pinned companion v1 golden fixtures and channel/CPace vectors from a local `runner` checkout.
- `docs/`: product direction, architecture, roadmap, specs, implementation plans, tech notes, and validation records; start at [docs/README.md](docs/README.md).
- `AGENTS.md`: contributor and agent conventions (`CLAUDE.md` symlinks here).

## License

GNU Affero General Public License v3.0 (AGPLv3). Copyright (c) 2026 Yicheng Wang (Jason Wang). See [`LICENSE`](LICENSE).
