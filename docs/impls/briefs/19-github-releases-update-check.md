# #19: GitHub Releases App Update Check & In-App Signed APK Download

Implement [issue #19](https://github.com/yicheng47/runner-android/issues/19) on draft [PR #20](https://github.com/yicheng47/runner-android/pull/20) per `docs/features/19-github-releases-update-check.md` and the approved Pencil design.

## 1. Starting point

- **Issue / PR:** `#19` / draft PR `#20` (`feat/19-github-releases-update-check`), base `6e1bc7e` (`origin/main` @ `17192f3`).
- **Worktree:** `.worktrees/feat-19-github-releases-update-check` (keep root `main` untouched; no sibling missions in flight).
- **Authorization:** Working-tree only — do **not** commit, push, modify/undraft PR `#20`, merge, or run `make device`.

## 2. Outcome

Implement the complete spec in `docs/features/19-github-releases-update-check.md`:

1. **Build gate & manifest (`app/build.gradle.kts`, `AndroidManifest.xml`, `res/xml/update_file_paths.xml`):** Add `BuildConfig.ENABLE_GITHUB_UPDATER` (default `true`; when `false`, `UpdateStore` no-ops and hides update chrome). Declare `REQUEST_INSTALL_PACKAGES` and non-exported `FileProvider` (`${applicationId}.fileprovider`, `grantUriPermissions="true"`) exposing only `<cache-path name="updates" path="updates/" />`.
2. **Persistence (`stores/PreferencesStore.kt`):** Add backward-compatible `lastUpdateCheckEpochMs: Long = 0L` and `skippedUpdateVersion: String? = null` with setters.
3. **Update services (`services/update/`):** Pure-Kotlin `ReleaseVersion`, `GitHubReleaseParser`, `Sha256SumsParser` (`<= 64 KiB`, constant-time hex compare), `UpdateHttpClient` + dedicated OkHttp implementation (separate client/timeouts from host WebSockets; enforce HTTPS + GitHub hosts `github.com`, `objects.githubusercontent.com`, `release-assets.githubusercontent.com` across redirects), and `ApkInstaller` (`FileProvider` + `canRequestPackageInstalls()` → `ACTION_MANAGE_UNKNOWN_APP_SOURCES` scoped to `package:${context.packageName}`).
4. **`UpdateStore` (`stores/UpdateStore.kt`, `RunnerApp.kt`, `MainActivity.kt`):** Wire into `RunnerContainer` so checks, downloads, and verified-APK state survive navigation, config changes, and fold/unfold without disturbing `HostClient`, `TerminalSession`, or `ConnectionForegroundService`. Implement the 8-state machine, `showSettingsDot`, `settingsBadgeVersion`, 24-hour foreground auto-check throttle (silent background failure on offline/timeout/403/429), manual check bypass with explicit failure reason, streaming `.part` download + atomic rename + cancel cleanup in `cacheDir/updates/`, startup cleanup of stale `.part` files and APKs `<=` installed version (never install an unverified cached APK after process death), and `MainActivity.onResume()` handoff after granting unknown-app-sources.
5. **UI & Pencil parity (`RunnerShell.kt`, `SessionsScreen.kt`, `SettingsIndexScreen.kt`, `SecondarySettingsScreens.kt`, `CustomTabHelper.kt`, `RunnerIcons.kt`):** `12 dp` accent dot + `2.5 dp` cutout ring on `FloatingSessionsBottomBar` Settings gear (`0 dp` height cost; never on Terminal/Mission/Onboarding/Pairing); `vX.Y.Z` accent pill before chevron on Settings `About` row; `SettingsAboutScreen` 8-state hero card (`Z8QRT`), `Distribution: GitHub Releases`, and `All GitHub Releases` (`ExternalLinks.RUNNER_ANDROID_RELEASES_URL`). Add any needed Lucide icons to `RunnerIcons.kt`. Verify Dark & Light contrast and zero overflow at `360 dp`.
6. **Hygiene:** Replace the private design org/repo name on line 5 of `docs/features/19-github-releases-update-check.md` with `the project's private design repository` (matching `AGENTS.md`). Keep all docs, briefs, and QA records free of private repo names, local home paths, and secrets, and keep demo modes and test-only branches out of production code.

**Exclusions:** No Sessions banner/toast/top-bar icon, no silent install, no Play/GMS deps, no separate `Updates` Settings screen, no prerelease toggle or auto-downloading, no Expanded foldable layout (M5).

## 3. Read first

1. `AGENTS.md`, `docs/features/19-github-releases-update-check.md`, `docs/tests/README.md`, `.github/workflows/release.yml`.
2. `app/build.gradle.kts`, `AndroidManifest.xml`, `RunnerApp.kt`, `MainActivity.kt`, `PreferencesStore.kt`, `RunnerShell.kt`, `SessionsScreen.kt`, `SettingsIndexScreen.kt`, `SecondarySettingsScreens.kt`, `CustomTabHelper.kt`, `RunnerIcons.kt`.
3. Approved Pencil design `runner/android/specs/19-github-releases-update-check.pen` (commit `82c0e96` in the project's private design repository) — frames `CHaOs`, `Dx38X`, `LJ5m9`, `OCtvt`, `iB7NZ`, `i9RaLi`, `HLvEW`, `sFOPS`, `KVYuT`, `R0pl58`, `Z8QRT`, `a1oPtN`.

## 4. Checks

1. **Automated (`coder`):** Add pure-JVM unit tests (`UpdateVersionAndParserTest`, `UpdateStoreTest`, `PreferencesStoreTest` additions) covering the spec's full Verification Matrix plus redirect allowlist checks, unverified-cache safety, `ENABLE_GITHUB_UPDATER = false` no-op, and `ON_RESUME` permission-return handoff. Run `make verify`, `make release`, and `git diff --check`.
2. **Review (`reviewer`):** Inspect full uncommitted diff + new files (`git status`, `git diff`) for spec/Pencil fidelity, security (HTTPS + GitHub host checks across redirects, constant-time SHA-256, scoped `FileProvider`), continuity, `ENABLE_GITHUB_UPDATER` gate, no demo/test code in production, Dark & Light contrast, and public-repo hygiene. Report concrete findings or `NO REMAINING MUST-FIX ISSUES` and name any extra live checks for `qa`.
3. **Live emulator QA (`qa` on `runner_phone` & `runner_fold` API 37):**
   - **Shared-resource gate:** Before launching emulators or touching dev Runner, request `runner_phone`, `runner_fold`, and dev Runner (`script/qa-lock`) from the operator via `runner ask` and wait for confirmation. Never touch `script/qa-lock` or start/stop `runner-dev` yourself.
   - Verify reviewed candidate across Runner Dark & Runner Light without production demo modes:
     - **Default `0.1.0` Debug APK vs live GitHub `v0.1.0`:** manual `Check for updates` → `Checking` → `Up to date · Checked …`; offline manual check → `Failed` (`Try again` + `Releases`); verify `All GitHub Releases` & repo links; confirm zero dot/pill and zero overflow at `360 dp`.
     - **Newer-release live path via `RUNNER_VERSION_NAME=0.0.9 make build` vs real GitHub `v0.1.0`:** verify Settings gear dot (`0 dp` cost) on `runner_phone` (`412 × 915`) and `runner_fold` cover (`412 × 657`) in Dark & Light; `About` row `v0.1.0` pill; zero chrome on Terminal/Mission/Onboarding/Pairing; `Skip v0.1.0` hides dot/pill across restart while Download stays usable in About; `Release notes`; live progress bar + `Cancel download` cleans `.part`; full download + SHA-256 verify → `Ready to install` + `Discard` while a live dev Runner terminal + Foreground Service stay connected; `canRequestPackageInstalls()` → unknown-app-sources toggle → `ON_RESUME` → native Android `FileProvider` install prompt without re-downloading. Record debug-vs-release signature limit honestly (signed in-place upgrade stays with maintainer via `make device`).
   - Record both APK SHA-256s and results in `docs/tests/runs/19-github-releases-update-check-emu.md` (redacted screenshots in `/tmp/runner-android-qa-19-updates/`). Clean up QA sessions/AVDs and notify operator via `runner ask` for teardown/lock release.

## 5. Handoffs

- **Crew:** `neon trio` (`coder`, `reviewer`, `qa`).
- `coder` implements, runs `make verify`, `make release`, and `git diff --check`, and messages `reviewer` with branch, base `6e1bc7e`, changed/new files, and check output (uncommitted).
- `reviewer` critiques the frozen candidate; only `coder` edits code. After `NO REMAINING MUST-FIX ISSUES`, `coder` freezes the tree, records exact diff + Debug APK SHA-256, and hands off to `qa`.
- `qa` requests shared resources via `runner ask`, runs live QA, writes the run record, notifies operator for teardown, and reports `NO REMAINING MUST-FIX QA ISSUES` (or defects to `coder` → `reviewer` delta review → `qa` rerun).
- On clean QA pass, `coder` broadcasts final summary and stops with changes uncommitted.
