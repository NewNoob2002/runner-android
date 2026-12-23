# #28: Anonymous Active-Install Heartbeat & Minimal Privacy Settings

Implement [issue #28](https://github.com/yicheng47/runner-android/issues/28) per `docs/features/28-install-heartbeat.md` and the signed-off Pencil spec (Option A — Settings → Privacy only; First Launch untouched).

## 1. Starting point

- **Issue / Branch:** `#28` / `feat/28-install-heartbeat` from `origin/main` @ `dd169ab`.
- **Worktree:** `.worktrees/feat-28-install-heartbeat` (keep root `main` untouched; no sibling missions in `runner-android`).
- **Authorized crew:** `astra-trio` (`coder`, `reviewer`, `qa`).
- **Authorization:** Default crew-mission PR workflow per `AGENTS.md`: after clean review and QA, commit implementation, spec, brief, and QA run record on `feat/28-install-heartbeat`, push, open a non-draft PR against `main` (`Fixes #28`), and drive CI green, then stop for maintainer review and merge. Do **not** merge, tag, cut a release, or run `make device`.

## 2. Outcome

Implement `docs/features/28-install-heartbeat.md`:

1. **Build config & CI (`app/build.gradle.kts`, `.github/workflows/nightly.yml`):** Expose `BuildConfig.TELEMETRY_VERSION` (base semver on both Stable and Nightly builds: `RUNNER_TELEMETRY_VERSION` / `telemetryVersion`, else valid semver `versionName`, else `"0.1.0"`). Export `RUNNER_TELEMETRY_VERSION` from the nearest `v*` tag (fallback `0.1.0`) in `nightly.yml`.
2. **Persistence (`stores/PreferencesStore.kt`):** Backward-compatible `telemetryEnabled: Boolean = true`, `telemetryInstallId: String? = null`, `telemetryLastSentAtIso: String? = null`, and `telemetryRouteLastUsedMs: Map<String, Long> = emptyMap()` with atomic updates (lowercase UUID v4 + allowlisted route keys `"lan"`, `"relay"`, `"tailscale"`).
3. **Telemetry service (`services/telemetry/`, `stores/TelemetryStore.kt`, `RunnerApp.kt`):**
   - Pure-Kotlin payload models (`HeartbeatPayload`, `HeartbeatMeta`), ABI mapping (`arm64-v8a` → `aarch64`, `x86_64` → `x86_64`), stamp validation (`^[0-9]{8}\.[0-9]{4}$`), and `TelemetryHttpClient` + dedicated `OkHttpTelemetryHttpClient` (`5 s` timeouts, `followRedirects(false)`, `followSslRedirects(false)`, `POST https://runnersh.dev/api/heartbeat`).
   - Application-scoped `TelemetryStore` in `RunnerContainer`, independent of `UpdateStore` and `HostClient`.
   - Gating: block on `BuildConfig.DEBUG` or invalid/blank `BUILD_STAMP`; max one `2xx` per UTC day; 1-hour in-memory failure cooldown (reset on cold launch); silent drop on all errors.
   - Observe `Hosts.activeConnectionState` transitions into `HostConnectionState.Connected` to record 7-day route usage without disk churn; compute `remote_enabled`, sorted `meta.remote_routes_enabled`, and sorted `meta.remote_routes_used_7d`.
   - Toggling OFF clears `telemetryInstallId` immediately; **Reset** rotates to a distinct lowercase UUID v4.
4. **Compact UI (`SettingsIndexScreen.kt`, `PrivacySettingsScreen.kt`, `AppRouter.kt`, `RunnerShell.kt`, `CustomTabHelper.kt`, `RunnerIcons.kt`):**
   - **First Launch (`FirstLaunchScreen.kt`):** Untouched (zero telemetry UI or onboarding opt-out strip).
   - Add `ExternalLinks.PRIVACY_GUIDE_URL = "https://runnersh.dev/docs/guides/privacy/"` and missing Lucide icons (`Shield`, `RotateCcw`).
   - **Settings Index:** Add `Privacy` (`RunnerIcons.Shield`) first in the bottom system card above `About` and `Help & Feedback`, with live subtitle (`Anonymous heartbeat on` / `Anonymous heartbeat off` / `Dev build · Heartbeat off`).
   - **Settings → Privacy (`Destination.SettingsPrivacy`):** Single calm card matching Option A (switch + subtitle + inline dev-build notice on debug/unstamped builds; `Install ID` + compact `Reset` + monospace UUID or cleared copy; `Privacy guide` external-link row) + short muted footnote. No in-app JSON payload viewer.
5. **Hygiene:** Keep all docs, tests, briefs, and QA records free of private repo names, local home paths, and secrets; no production demo modes or test-only branches.

## 3. Read first

1. `AGENTS.md`, `docs/features/28-install-heartbeat.md`, `docs/tests/README.md`.
2. `app/build.gradle.kts`, `.github/workflows/nightly.yml`, `.github/workflows/release.yml`.
3. `RunnerApp.kt`, `PreferencesStore.kt`, `Hosts.kt`, `LocalComputerStore.kt`, `AppRouter.kt`, `RunnerShell.kt`, `SettingsIndexScreen.kt`, `SecondarySettingsScreens.kt`, `BackgroundAlertsScreen.kt`, `CustomTabHelper.kt`, `RunnerIcons.kt`.
4. Signed-off Pencil spec `runner/android/specs/28-install-heartbeat.pen` (frames `SmBoL`, `M8ZlFa`, `AOAqr`, `U19VAa`, `dTvat`, `F0WY7`).

## 4. Checks

1. **Automated (`coder`):** Pure-JVM tests covering the full Verification Matrix in `docs/features/28-install-heartbeat.md` (loopback HTTP `204`/`500`/`302`/timeout, UTC-day throttle, 1h cooldown, dev-build block, UUID clear/rotate, route usage 7d window/pruning, `remote_routes_enabled`, semver/ABI mapping, `PreferencesStore` compatibility). Run `make verify`, `make release`, and `git diff --check`.
2. **Review (`reviewer`):** Audit full diff + new files for Option A fidelity, confirming `FirstLaunchScreen.kt` is untouched, privacy/security guarantees (redirects disabled, 5s timeout, dev guard, no leaked secrets/accounts/fingerprints), fold/recreation continuity, Dark & Light contrast, zero overflow at `360 dp`, and public-repo hygiene. Report concrete findings or `NO REMAINING MUST-FIX ISSUES` and list live checks for `qa`.
3. **Live emulator QA** uses only `runner_phone` on API 37 for this Compact Settings change. No dev Runner host is needed.
   - Start the phone using the [disposable macOS app bundle procedure](../../tests/README.md#built-in-computer-use-on-macos) and install with `make emu DEVICE=emulator-<port>`.
   - Verify on fresh app data (`adb shell pm clear com.wycstudios.runner.android`) in **Runner Dark & Runner Light**:
     - **First Launch:** Confirm zero telemetry UI appears on First Launch; tap `Skip for now` to enter Sessions → Settings.
     - At `412 × 915`, check that **Privacy** appears first in the bottom Settings card with the Shield icon. Verify the Debug subtitle changes from `Dev build · Heartbeat off` to `Anonymous heartbeat off` when disabled.
     - In **Settings → Privacy**, verify the default ON state, lowercase UUID v4, enabled Reset and inline dev notice. Reset must rotate the UUID. Turning the switch OFF must immediately clear the ID and disable Reset. Turning it back ON must generate a fresh UUID. Confirm the guide opens `https://runnersh.dev/docs/guides/privacy/`.
     - Check for clipping at `412 dp` and `360 dp`. Verify continuity across phone rotation and Activity recreation, then force-stop and relaunch to check persistence in both states. Spot-check the Background & Alerts switches.
   - Record APK SHA-256 and per-check results in `docs/tests/runs/28-install-heartbeat-emu.md` (screenshots in `/tmp/runner-android-qa-28-telemetry/`). Stop the QA emulator, unregister its `.app` bundle, and clean `/tmp/runner-android-qa-28-avd` before finishing.

## 5. Handoffs

- `coder` implements, runs `make verify`, `make release`, and `git diff --check`, and hands off branch, base `dd169ab`, files, and outputs to `reviewer`.
- `reviewer` reviews; only `coder` fixes. After `NO REMAINING MUST-FIX ISSUES`, `coder` freezes candidate + Debug APK SHA-256 for `qa`.
- `qa` runs live emulator QA, writes `docs/tests/runs/28-install-heartbeat-emu.md`, cleans up the emulator, and reports `NO REMAINING MUST-FIX QA ISSUES` (or defects → `coder` → `reviewer` → `qa`).
- On clean QA, `coder` commits implementation + spec + brief + QA record cleanly on `feat/28-install-heartbeat`, pushes, opens a non-draft PR (`Fixes #28`), drives CI green, and reports the PR URL before stopping.
