# Feature Spec: GitHub Releases App Update Check & In-App Download (#19)

- **Issue:** [yicheng47/runner-android#19](https://github.com/yicheng47/runner-android/issues/19)
- **Target:** `v0.1.1` (users on `v0.1.0` upgrade manually once to receive the updater)
- **Approved Pencil design:** `runner/android/specs/19-github-releases-update-check.pen` in the project's private design repository at commit `82c0e96`

## Goal

Let people who install Runner Android from [GitHub Releases](https://github.com/yicheng47/runner-android/releases/latest) discover, verify, and install newer signed release APKs without leaving the app to hunt through a browser or Downloads folder, while keeping Sessions calm (no banners) and never interrupting live terminals, missions, or background keep-alive.

## Approved Pencil References

| Surface / State | Frame Name | Node ID |
| --- | --- | --- |
| Sessions with quiet Settings dot (Phone `412 × 915`) | `1 · Phone · Sessions · Update Dot` | `CHaOs` |
| Settings Index with `About` row pill (`v0.1.2`) | `2 · Phone · Settings · About Badge` | `Dx38X` |
| `Settings → About` · Update available (`Skip` + `Release notes` buttons) | `3 · Phone · About · Update Available` (hero card `OCtvt`) | `LJ5m9` |
| `Settings → About` · In-app downloading (`45%` progress + `Cancel`) | `4 · Phone · About · Downloading` | `iB7NZ` |
| Fold 8 Cover (`412 × 657`) with Settings dot | `5 · Fold 8 Cover · Sessions · Update Dot` | `i9RaLi` |
| In-app download → Android install handoff notes | `5B · In-App Download & Android Install Flow` | `HLvEW` |
| Sessions after tapping `Skip v0.1.2` (dot cleared) | `6 · Phone · Sessions · After Skip` | `sFOPS` |
| Runner Light · Sessions with Settings dot | `7 · Runner Light · Sessions · Update Dot` | `KVYuT` |
| Runner Light · `Settings → About` · Up to date | `8 · Runner Light · About · Up to Date` | `R0pl58` |
| Complete 8-state `Settings → About` update card matrix | `9 · About Update Card — 8-State Matrix` | `Z8QRT` |
| Behavioral contract & edge cases board | `3A · Behavioral Spec & Edge Cases (#19)` | `a1oPtN` |

## User Experience & Flows

### 1. Quiet discovery on Sessions (zero banners)

Runner Android keeps the Sessions list completely untouched when an update is available—no inline banner, no floating toast, and no extra top-bar icon. When a newer signed stable release is available and has not been skipped, the floating **Settings** gear button inside `FloatingSessionsBottomBar` (`SessionsScreen.kt`) renders a small accent dot (`12 dp` diameter `$v2-accent` circle with a `2.5 dp` `$v2-bg` cutout ring) at its top-right rim (`CHaOs`, `i9RaLi`, `KVYuT`). This costs `0 dp` of vertical height on both standard phones (`412 × 915 dp`) and the Galaxy Z Fold 8 cover (`412 × 657 dp`).

No update indicator ever renders on `Terminal`, `Mission`, `FirstLaunch`, `QrScanner`, `ConfirmPairingLink`, `PairWithPin`, or `HubSignIn` screens. Active sessions and onboarding stay uninterrupted.

### 2. Settings Index badge

In `SettingsIndexScreen.kt`, the existing **About** row keeps its `64 dp` layout and `Runner <versionName> (<versionCode>)` subtitle. When an unskipped newer release is available (or actively downloading / ready to install), a compact `vX.Y.Z` accent pill (`accentTint` background, `accentBorder` outline, monospace `accent` text) appears immediately before the trailing chevron (`Dx38X`). Skipping the release clears both the Sessions gear dot and the Settings Index pill until a strictly newer release arrives.

### 3. `Settings → About` hero card & 8-state machine

`SettingsAboutScreen` (`SecondarySettingsScreens.kt`) gains a top **App & Update Hero Card** above the existing details card (adding `Distribution: GitHub Releases` alongside `Installed version`, `Companion protocol`, and `License`) and repository links card (adding `All GitHub Releases` above `Runner Android on GitHub` and `Runner Desktop on GitHub`). The hero card displays the Runner brand mark, `Runner Android`, a monospace installed-version pill (`v<versionName>`), a live status line, and state-specific controls (`Z8QRT`):

| # | State | Status line | Primary / secondary controls |
| --- | --- | --- | --- |
| 1 | **Up to date** (also used when latest release is prerelease/draft, equal/older, or missing signed APK / `SHA256SUMS.txt`) | `You're up to date` (or `You're up to date · Checked <relative>` once checked) | Secondary full-width `Check for updates` button (`Refresh` icon) |
| 2 | **Checking** | `Checking GitHub Releases…` | Disabled `Checking…` button (`Loader` icon) |
| 3 | **Signed update available** | Accent dot + `Runner <ver> is available · <size>` | Full-width accent `Download update (v<ver>)`; two equal-width secondary bordered buttons below: `Skip v<ver>` (`BellOff` icon) and `Release notes` (`ExternalLink` icon) |
| 4 | **Downloading** | `Downloading Runner <ver>…` | `6 dp` rounded accent progress bar over `raised` track, monospace `<downloaded> of <total>` left and `<pct>%` accent right (indeterminate progress if `Content-Length` is missing), full-width secondary `Cancel download` button |
| 5 | **Verifying SHA-256** | Spinner + `Verifying SHA-256 checksum…` | Full accent bar, `Checking SHA256SUMS.txt` + `100%`, disabled `Verifying…` button |
| 6 | **Verified · Ready to install** | Accent `ShieldCheck` + `Runner <ver> verified · Ready to install` | Full-width accent `Install update (v<ver>)`; two equal-width secondary buttons below: `Discard` (deletes cached APK and returns to Available) and `Release notes` |
| 7 | **Skipped** (user tapped `Skip v<ver>`) | Accent dot + `Runner <ver> is available · <size>` | Full-width accent `Download update (v<ver>)`; footer row with muted non-interactive `Skipped · Dot hidden` on the left and bordered `Release notes` button on the right |
| 8 | **Failed** (manual check error, download error, or checksum mismatch) | `danger`-colored concrete reason (e.g. `Couldn't reach GitHub · Offline or rate-limited`, `Download failed · Checksum mismatch`) | Side-by-side `Try again` secondary button and `Releases` external-link fallback button |

Leaving `Settings → About` while a download is running does **not** cancel it; the download lives in the application-scoped `UpdateStore` in `RunnerContainer` (`RunnerApp.kt`), surviving navigation, configuration changes, and fold/unfold transitions.

## GitHub Releases Contract & Filtering

### Endpoint & headers

Query `GET https://api.github.com/repos/yicheng47/runner-android/releases/latest` with headers `Accept: application/vnd.github+json`, `X-GitHub-Api-Version: 2022-11-28`, and `User-Agent: runner-android/<versionName>`. GitHub's `/releases/latest` endpoint returns only the newest published non-draft, non-prerelease release, and we additionally reject any payload where `draft == true` or `prerelease == true`.

### Semantic version ordering

Parse `<major>.<minor>.<patch>` from the release `tag_name` (stripping a leading `v` if present) and from `BuildConfig.VERSION_NAME`. Reject tags with prerelease suffixes (e.g., `-rc.1`, `-beta.1`) or non-semver formats. Treat the release as newer only when `(major, minor, patch)` is strictly greater than the installed `(major, minor, patch)`.

### Signed APK & `SHA256SUMS.txt` gating

Match release assets produced by `.github/workflows/release.yml`:

- Require an APK asset whose `name` matches `runner-android-v*.apk`, does **not** end with `-unsigned.apk`, and has an `https://` `browser_download_url` on a GitHub host (`github.com` or `objects.githubusercontent.com` / `release-assets.githubusercontent.com`).
- Require a `SHA256SUMS.txt` asset with an `https://` GitHub download URL.
- If either required asset is missing, or if only an unsigned APK exists, ignore the release and report **Up to date** without showing any indicator.

### Check cadence & error handling

- **Automatic check:** Triggered on foreground entry (`RunnerApp` foreground observer) only when `now - lastUpdateCheckEpochMs >= 24 hours` (persisted in `PreferencesStore`) and no check or download is already active. Background checks never block startup, pairing, or host dialing; network errors, timeouts, or HTTP `403`/`429` rate limits fail silently without changing the visible UI or resetting the last-known valid release.
- **Manual check:** Tapping **Check for updates** in `Settings → About` bypasses the 24-hour throttle immediately, shows **Checking**, updates `lastUpdateCheckEpochMs` on success, and surfaces actionable failure text + **Try again** + **Releases** on network or rate-limit errors.

## In-App Download, Verification & Android Install Handoff

### Storage & cancellation

Download the APK into an app-scoped cache directory (`File(context.cacheDir, "updates")`), streaming to a `.part` temp file first and atomically renaming to `runner-android-v<ver>.apk` once complete. Cancel deletes the `.part` file immediately and returns cleanly to **Available** (or **Skipped** if that version was already skipped). On startup, clean any stale `.part` files and any cached APKs whose version is `<=` the currently installed `BuildConfig.VERSION_NAME`.

### SHA-256 verification

Fetch `SHA256SUMS.txt` (bounded small text read, e.g. `<= 64 KiB`), parse the standard `<64-hex>  <filename>` entry matching the selected APK filename, compute the downloaded file's SHA-256 digest while/after streaming, and compare case-insensitively in constant time. On mismatch or missing filename entry, delete the downloaded file immediately and transition to **Failed** (`Download failed · Checksum mismatch`) with **Try again** and **Releases** fallback.

### Native Android install confirmation

- Declare `<uses-permission android:name="android.permission.REQUEST_INSTALL_PACKAGES" />` and a `<provider>` for `androidx.core.content.FileProvider` (`android:authorities="${applicationId}.fileprovider"`, `android:exported="false"`, `android:grantUriPermissions="true"`) backed by `app/src/main/res/xml/update_file_paths.xml` exposing only `<cache-path name="updates" path="updates/" />`.
- When SHA-256 verification succeeds, transition to **Verified · Ready to install** and trigger the install handoff automatically (and whenever the user taps **Install update**):
  - If `!packageManager.canRequestPackageInstalls()`, open `Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES` scoped to `package:${context.packageName}` so the user can grant the one-time Android permission; when the user returns to Runner (`ON_RESUME`) with permission now granted, the verified APK is already cached in **Ready to install** and can launch installation immediately without re-downloading.
  - Launch `Intent(Intent.ACTION_VIEW)` with `setDataAndType(contentUri, "application/vnd.android.package-archive")`, `FLAG_GRANT_READ_URI_PERMISSION`, and `FLAG_ACTIVITY_NEW_TASK`.
- Active `HostClient` WebSockets, `TerminalSession`s, and `ConnectionForegroundService` stay running during download and until Android replaces the package on user confirmation. Because release APKs share the durable release signing key, Android upgrades in place and preserves Keystore keys, `paired-computers.json`, and `preferences.json`.

### Future Google Play compatibility

Keep the GitHub updater behind a clean build-time gate (e.g., `BuildConfig.ENABLE_GITHUB_UPDATER`, defaulting to `true` for standard FOSS/GitHub builds) so a future Google Play flavor (M5+) can disable the updater and strip `REQUEST_INSTALL_PACKAGES` without refactoring `SettingsAboutScreen` or `RunnerContainer`.

## Persistence & Architecture Placement

- **`AppPreferences` / `PreferencesStore.kt`:** Add `lastUpdateCheckEpochMs: Long = 0L` and `skippedUpdateVersion: String? = null` (backward-compatible defaults; `ignoreUnknownKeys = true` is already enabled).
- **`services/update/`:** Pure-Kotlin `ReleaseVersion`, `GitHubReleaseParser`, `Sha256SumsParser`, `UpdateHttpClient` interface + OkHttp implementation (separate client/timeouts so GitHub calls never contend with host WebSockets), and `ApkInstaller` Android helper (`FileProvider` + `canRequestPackageInstalls()`).
- **`stores/UpdateStore.kt`:** Application-scoped `StateFlow<UpdateUiState>` owner wired into `RunnerContainer` (`RunnerApp.kt`), exposing `showSettingsDot`, `settingsBadgeVersion`, `maybeCheckOnForeground()`, `checkNow()`, `downloadUpdate()`, `cancelDownload()`, `skipAvailableVersion()`, `discardDownloadedApk()`, and `consumeInstallRequest()`.
- **UI wiring:** Pass `UpdateStore` state cleanly from `RunnerShell.kt` to `SessionsScreen`, `SettingsIndexScreen`, and `SettingsAboutScreen`. Add `RUNNER_ANDROID_RELEASES_URL` to `ExternalLinks` (`CustomTabHelper.kt`).

## Non-Goals

- No update banner, modal popup, or top-bar icon over `Sessions`.
- No silent / unattended installation (Android always owns install confirmation).
- No Google Play / GMS dependencies or Play In-App Updates API in `v0.1.1`.
- No separate top-level `Updates` screen in Settings, prerelease opt-in toggle, or automatic background APK downloading before user consent.
- No Expanded foldable/tablet layout changes (deferred to M5).

## Verification Matrix

| Behavior | Automated / Live Check |
| --- | --- |
| Semver parsing & ordering (`0.1.1` vs `0.1.2`, `0.10.0`, equal/older, `-rc.1` rejected) | Pure-JVM unit tests (`UpdateVersionAndParserTest`) |
| Signed APK & `SHA256SUMS.txt` gating (skips draft, prerelease, `-unsigned.apk`, missing checksums, non-HTTPS/non-GitHub URLs) | Pure-JVM unit tests (`UpdateVersionAndParserTest`) |
| 24-hour foreground throttle, manual check bypass, silent background failure on offline / HTTP 403 rate-limit, explicit error on manual failure | Pure-JVM unit tests with fake clock & fake HTTP client (`UpdateStoreTest`) |
| Download progress emission, cancellation deleting `.part`, SHA-256 match → `ReadyToInstall`, SHA-256 mismatch deleting file → `Failed`, stale APK cleanup on startup | Pure-JVM unit tests with temp directory (`UpdateStoreTest`) |
| `Skip vX.Y.Z` persistence across store recreation, clearing dot & badge for skipped version, re-showing when `vX.Y.(Z+1)` arrives, still downloadable inside About | Pure-JVM unit tests (`PreferencesStoreTest` & `UpdateStoreTest`) |
| Build, lint, and unit suite (`make verify`) | `./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug` |
| Compact phone (`412 × 915`) & Fold 8 cover (`412 × 657`) visual check: Settings dot, About badge, 8 hero states, Runner Dark & Runner Light, no overflow at `360 dp` | Live emulator QA (`make emu`) |
| Non-interruption & real upgrade continuity: live terminal & Foreground Service remain usable while downloading; `canRequestPackageInstalls()` → return → install launches Android's installer; signed upgrade over an earlier build with the same key preserves pairings and settings | Live emulator QA (mock/local release endpoint) + maintainer physical-device signed upgrade check (`make device`) |
