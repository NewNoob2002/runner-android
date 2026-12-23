# Feature Spec: Anonymous Active-Install Heartbeat & Privacy Settings (#28)

- **Issue:** [yicheng47/runner-android#28](https://github.com/yicheng47/runner-android/issues/28)
- **Approved Pencil design (Option A — Settings → Privacy only, signed off 2026-12-23):** `runner/android/specs/28-install-heartbeat.pen` in the project's private design repository

## Goal

Give Runner Android the same minimal, transparent, opt-out daily active-install heartbeat as Runner desktop ([yicheng47/runner#1341](https://github.com/yicheng47/runner/issues/1341)) while keeping mobile UI lightweight and confined strictly to **Settings → Privacy** (leaving First Launch untouched).

## Approved Pencil References

| Surface / State | Frame Name | Node ID |
| --- | --- | --- |
| Settings Index with `Privacy` first in system card | `1 · Phone · Settings Index · Privacy Row` | `SmBoL` |
| `Settings → Privacy` · Enabled (`412 × 915`, Dark) | `2 · Phone · Settings → Privacy · Enabled` | `M8ZlFa` |
| `Settings → Privacy` · Disabled (`412 × 915`, Dark) | `3 · Phone · Settings → Privacy · Disabled` | `AOAqr` |
| `Settings → Privacy` · Dev Build notice | `4 · Phone · Settings → Privacy · Dev Build` | `U19VAa` |
| Runner Light · `Settings → Privacy` | `5 · Runner Light · Settings → Privacy` | `dTvat` |
| Wire & behavioral contract summary | `6 · Settled Contract Board (#28)` | `F0WY7` |

## Wire Contract

Stamped release and nightly builds send one HTTPS `POST` request to `https://runnersh.dev/api/heartbeat` with `Content-Type: application/json`:

```json
{
  "install_id": "a4f91c20-7d3e-4b82-9e14-2c6a8d0f31b7",
  "version": "0.1.1",
  "build_stamp": "20261223.1120",
  "channel": "production",
  "os": "android",
  "arch": "aarch64",
  "remote_enabled": true,
  "meta": {
    "remote_routes_enabled": ["lan", "tailscale"],
    "remote_routes_used_7d": ["lan"]
  }
}
```

| Field | Value & validation |
| --- | --- |
| `install_id` | Random lowercase UUID v4 (36 chars) generated locally. Cleared immediately when telemetry is toggled off; rotated immediately on **Reset**. |
| `version` | Base semver (`BuildConfig.TELEMETRY_VERSION`, e.g. `0.1.0` or `0.1.1`) matching `^\d+\.\d+\.\d+([-.][0-9A-Za-z.]+)?$` (`<= 32` chars) on both Stable and Nightly builds. |
| `build_stamp` | Official `YYYYMMDD.HHMM` stamp from `BuildConfig.BUILD_STAMP`. |
| `channel` | `production` or `nightly` from `BuildConfig.RELEASE_CHANNEL`. |
| `os` | Always `"android"`. |
| `arch` | Runtime ABI mapped to `"aarch64"` (`arm64-v8a` / `aarch64`) or `"x86_64"`. |
| `remote_enabled` | `true` if at least one paired computer exists in `LocalComputerStore`, else `false`. |
| `meta.remote_routes_enabled` | Sorted unique subset of `["lan", "relay", "tailscale"]` currently enabled across paired computers (honoring `turnedOff`, per-computer `disabled` overrides, and Hub sign-in state for `relay`). Never includes IPs, hostnames, or fingerprints. |
| `meta.remote_routes_used_7d` | Sorted unique subset of `["lan", "relay", "tailscale"]` that carried an authenticated `HostConnectionState.Connected` session within the past 7 days. |

Prompts, terminal output, file paths, hostnames, paired computer fingerprints, Runner Hub account IDs, and IP addresses are never included.

## Build-Time Metadata & Gating

- `app/build.gradle.kts` exposes `BuildConfig.TELEMETRY_VERSION`: uses `RUNNER_TELEMETRY_VERSION` / Gradle `telemetryVersion` when provided, otherwise uses `versionName` if it matches valid semver (`^\d+\.\d+\.\d+([-.][0-9A-Za-z.]+)?$`, `<= 32` chars), falling back to `"0.1.0"`.
- `.github/workflows/nightly.yml` exports `RUNNER_TELEMETRY_VERSION` derived from the nearest reachable `v*` tag (`git describe --tags --match 'v*' --abbrev=0`, stripped of leading `v`, falling back to `0.1.0`) so nightly builds send valid semver in `version` alongside `BUILD_STAMP`.
- `.github/workflows/release.yml` already sets semver `RUNNER_VERSION_NAME` and `RUNNER_BUILD_STAMP`, so `BuildConfig.TELEMETRY_VERSION` automatically matches the release version.
- **Dev/unstamped build block:** Any build where `BuildConfig.DEBUG == true` or `BuildConfig.BUILD_STAMP` does not match `^[0-9]{8}\.[0-9]{4}$` is treated as a development build (`isDevBuild = true`) and never sends heartbeats.

## Client Lifecycle & Zero-UX-Impact Contract

- **Ownership:** `TelemetryStore` lives in `RunnerContainer` (`RunnerApp.kt`) above `MainActivity`, surviving navigation, configuration changes, and fold/unfold transitions. It uses its own dedicated OkHttp client (never sharing timeouts or redirects with `UpdateStore` or `HostClient`).
- **Persistence (`PreferencesStore`):** Persist backward-compatible `telemetryEnabled: Boolean = true`, `telemetryInstallId: String? = null`, `telemetryLastSentAtIso: String? = null`, and `telemetryRouteLastUsedMs: Map<String, Long> = emptyMap()` in `preferences.json`. Existing `backup_rules.xml` and `data_extraction_rules.xml` already exclude all app files from Android cloud backup and device transfer, preventing Install ID cloning across devices.
- **UTC-day cadence & failure isolation:**
  - Trigger a non-blocking check on foreground entry, when the user re-enables telemetry, and after UTC day rollover while active.
  - At most one successful (`2xx`) ping per UTC calendar day (`LocalDate` in `ZoneOffset.UTC`).
  - Hard 5-second total request timeout (`callTimeout = 5s`, `connectTimeout = 5s`, `readTimeout = 5s`, `writeTimeout = 5s`) with `followRedirects(false)` and `followSslRedirects(false)`.
  - Any DNS, TLS, timeout, redirect, or non-`2xx` HTTP response is dropped silently (debug log only, no toasts, banners, or badges) and sets an in-memory 1-hour failure cooldown (reset on cold app launch).
- **Route usage tracking:** Observe `Hosts.activeConnectionState` transitions into `HostConnectionState.Connected` and record the connected `RouteKind` timestamp (`lan` / `tailscale` / `relay`) in `PreferencesStore` (deduplicated so rapid reconnects do not churn disk writes, and pruned beyond 7 days).
- **Toggle & Reset semantics:**
  - Toggling OFF sets `telemetryEnabled = false` and immediately clears `telemetryInstallId = null` (and route usage history while preserving `telemetryLastSentAtIso` for UTC-day throttling).
  - Toggling ON sets `telemetryEnabled = true`, generates a valid lowercase UUID v4 if missing, and triggers an eligibility check.
  - **Reset** generates a distinct new lowercase UUID v4 while `telemetryEnabled == true` (no-op when disabled).

## Compact UI (Option A — Settings → Privacy Only)

1. **First Launch (`FirstLaunchScreen.kt`):** Untouched — no telemetry checkbox or onboarding opt-out strip.
2. **Settings Index (`SettingsIndexScreen.kt`):** Place **Privacy** (`RunnerIcons.Shield`) first in the bottom system card above **About** and **Help & Feedback** (`SmBoL`). Subtitle shows `Anonymous heartbeat on`, `Anonymous heartbeat off`, or `Dev build · Heartbeat off` (when enabled on a debug/unstamped build).
3. **Settings → Privacy (`PrivacySettingsScreen.kt` + `Destination.SettingsPrivacy`):** Single calm Material 3 card + short muted footnote (`M8ZlFa`, `AOAqr`, `U19VAa`, `dTvat`), with no in-app JSON payload viewer:
   - **Row 1:** `Anonymous daily heartbeat` + `RunnerSwitch` + concise subtitle (`Counts active installs once per UTC day using version, arch, and route types.`). On debug/unstamped builds, show a quiet inline bordered notice inside Row 1 (`info` icon + `Unstamped development builds never send heartbeats.`).
   - **Row 2:** `Install ID` header with compact bordered **Reset** button (`RotateCcw` icon; disabled/dimmed when off), and below it the full-width monospace lowercase UUID v4 (or `Cleared while heartbeat is off.` when off).
   - **Row 3:** `Privacy guide` external-link row opening `https://runnersh.dev/docs/guides/privacy/` in Chrome Custom Tabs.
   - **Footnote:** Plain muted text below the card (`Prompts, terminal output, paths, paired fingerprints, accounts, and IP addresses are never collected. Turning this off clears your Install ID immediately.`).

## Exclusions

- No First Launch telemetry checkbox or onboarding telemetry UI.
- No in-app JSON payload viewer or modal payload sheet (the app is open source and the Privacy guide documents the exact schema).
- No `DO_NOT_TRACK` environment variable override UI (not applicable to Android apps).
- No desktop-only `active_runtimes` or `used_mission_7d` fields.
- No production demo modes or test-only branches.
- No Expanded foldable two-pane layout changes (deferred to M5; M5 reuses `TelemetryStore` and `PrivacySettingsScreen`).

## Verification Matrix

| Behavior | Check |
| --- | --- |
| Base semver & ABI mapping | JVM unit tests for `TelemetryVersionResolver` (stable semver, nightly fallback, explicit override, invalid input) and `TelemetryArch` (`arm64-v8a` → `aarch64`, `x86_64` → `x86_64`). |
| Build gating (debug / unstamped) | JVM unit tests verifying `isDevBuild = true` never calls `TelemetryHttpClient` even when enabled in the foreground. |
| UUID lifecycle & persistence | JVM unit tests for `PreferencesStore` + `TelemetryStore`: UUID v4 format, immediate clearing on toggle OFF, fresh UUID on re-enable, guaranteed distinct rotation on Reset, backward-compatible deserialization of old `preferences.json`. |
| UTC-day throttle & failure isolation | JVM unit tests with fake clock + injected `TelemetryHttpClient`: 1 success per UTC day, rollover next UTC day, silent drop on timeout/IO error/HTTP 500/3xx redirect, 1-hour failure cooldown cleared on new `TelemetryStore` cold start. |
| Route signal computation | JVM unit tests for `remote_enabled`, sorted `remote_routes_enabled` (respecting `turnedOff`, per-computer `disabled`, and `signedIn`), and `remote_routes_used_7d` 7-day window + pruning. |
| Compact UI & continuity | Use only `runner_phone` (API 37) in Runner Dark and Runner Light. At `412 × 915` verify that First Launch is unchanged, the Settings Index shows the live Privacy subtitle, and Settings → Privacy supports toggle, Reset, the dev notice and the guide link. Check for clipping at both `412 dp` and `360 dp`. Verify navigation and state across rotation and Activity recreation, then confirm the toggle and Install ID persist after force-stop and relaunch. |
