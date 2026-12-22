# #21: Nightly Release Channel

Implement [issue #21](https://github.com/yicheng47/runner-android/issues/21) on draft [PR #22](https://github.com/yicheng47/runner-android/pull/22) per `docs/features/21-nightly-release-channel.md`.

## 1. Starting point

- **Issue / PR:** `#21` / draft PR `#22` (`feat/21-nightly-release-channel`), base `5beba4c` (`origin/main` @ `751c428`).
- **Worktree:** `.worktrees/feat-21-nightly-release-channel` (keep root `main` untouched; no sibling missions in flight).
- **Authorization:** Working-tree only — do **not** commit, push, modify/undraft PR `#22`, merge, mutate live GitHub Releases/tags, or run `make device`.

## 2. Outcome

Implement all deliverables in `docs/features/21-nightly-release-channel.md`:

1. **Build config (`app/build.gradle.kts`):** Expose `BuildConfig.RELEASE_CHANNEL` (default `"production"`, fail Gradle config on any non-empty value outside `"production"` / `"nightly"`), `BuildConfig.BUILD_STAMP`, and `BuildConfig.BUILD_SHA` (lowercase 7-char hex) from `RUNNER_*` env vars with Gradle property fallbacks (`releaseChannel`, `buildStamp`, `buildSha`). Keep existing `RUNNER_VERSION_CODE`, `RUNNER_VERSION_NAME`, and `RUNNER_ENABLE_GITHUB_UPDATER` backward-compatible.
2. **CI workflows & release notes:** Add `.github/workflows/nightly.yml` (manual `workflow_dispatch` on `refs/heads/main`, fail-fast signing + `if: always()` keystore cleanup, UTC-minute `versionCode`, `make test` + `make release` + `verify-16k-apk.sh`, upload APK before `SHA256SUMS.txt`, verify prerelease/non-draft/anonymous downloads/`releases/latest` isolation before pruning to newest 2 APKs while keeping `SHA256SUMS.txt` aligned with retained assets), `.github/workflows/nightly-on-merge.yml` (merge-only, cancel older runs, 20-minute quiet window, re-verify latest eligible merge, dispatch `nightly.yml`), and `scripts/nightly-release-notes.md`. Update `.github/workflows/release.yml` to UTC-minute `versionCode` and `production` channel/stamp/sha env exports without altering `vX.Y.Z` tag/asset behavior.
3. **Channel-aware updater (`services/update/`, `PreferencesStore.kt`, `UpdateStore.kt`, `RunnerApp.kt`):** Add `ReleaseChannel` and `NightlyVersion`. Require `asset.state == "uploaded"` (default `"uploaded"`) in `GitHubReleaseParser`; keep Stable isolated from prereleases and add Nightly parsing (`releases/tags/nightly`, highest-stamp signed nightly APK + `SHA256SUMS.txt` on allowed GitHub HTTPS hosts). Scope `CachedUpdateRelease` and `skippedUpdateVersion` (cap raised to 64) by channel; enforce 24h Stable vs 6h Nightly auto-check throttle, unstamped Nightly no-op/Up-to-date safety, and startup cleanup of mismatched-channel cache/skips, `.part` files, other-channel APKs, and older/equal APKs. Preserve all `#19` security, continuity, and `ENABLE_GITHUB_UPDATER = false` guarantees.
4. **Compact UI & docs (`SettingsIndexScreen.kt`, `SecondarySettingsScreens.kt`, `CustomTabHelper.kt`, `docs/arch/arch.md`):** Apply the spec's exact Stable vs Nightly copy, pills, details rows (`Channel`, Nightly `Build`), `ExternalLinks.RUNNER_ANDROID_NIGHTLY_RELEASE_URL`, and `InfoRow` spacing/ellipsis protection at `360 dp`. Update `docs/arch/arch.md` §7 (`APK distribution`). Keep demo modes, test-only branches, private repo names, local home paths, and secrets out of code and docs.

**Exclusions:** No in-app channel toggle, separate nightly `applicationId`, `preview-nightly`, silent install/auto-download, GMS deps, or Expanded foldable UI (M5).

## 3. Read first

1. `AGENTS.md`, `docs/features/21-nightly-release-channel.md`, `docs/tests/README.md`, `docs/arch/arch.md`.
2. `app/build.gradle.kts`, `.github/workflows/release.yml`, `.github/workflows/ci.yml`, `scripts/verify-16k-apk.sh`.
3. `RunnerApp.kt`, `PreferencesStore.kt`, `UpdateStore.kt`, `ReleaseVersion.kt`, `GitHubReleaseParser.kt`, `UpdateHttpClient.kt`, `Sha256SumsParser.kt`.
4. `SettingsIndexScreen.kt`, `SecondarySettingsScreens.kt`, `CustomTabHelper.kt`, `RunnerShell.kt`, and the existing update tests (`UpdateVersionAndParserTest`, `UpdateStoreTest`, `ThemeAndPreferencesTest`).

## 4. Checks

1. **Automated (`coder`):** Cover every JVM Verification Matrix item in `UpdateVersionAndParserTest`, `UpdateStoreTest`, and `ThemeAndPreferencesTest`, plus workflow YAML/contract validation for `nightly.yml`, `nightly-on-merge.yml`, and `release.yml`. Verify invalid `RUNNER_RELEASE_CHANNEL` fails Gradle config, stamped Nightly Debug build succeeds, and `make verify`, `make release`, and `git diff --check` pass.
2. **Review (`reviewer`):** Inspect the full uncommitted diff and new files (`git status`, `git diff`) for spec fidelity, workflow publication/pruning safety, updater security/channel isolation, `360 dp` fit and Dark/Light contrast, and public-repo hygiene. Report concrete findings or `NO REMAINING MUST-FIX ISSUES` and note any extra live checks for `qa`.
3. **Live emulator QA (`qa` on `runner_phone` & `runner_fold` API 37):**
   - **Shared-resource gate:** Before launching emulators or using macOS computer use, request `runner_phone` and `runner_fold` from the operator via `runner ask` and wait for confirmation (dev Runner is not required for `#21`). Use the disposable macOS `.app` bundle setup in `docs/tests/README.md`.
   - Test the frozen reviewed candidate in Runner Dark & Light at `412 × 915` (`runner_phone`), `412 × 657` (`runner_fold` cover), and `360 dp` (`945 px` width @ `420 dpi`, restored after), with no production demo modes:
     - **Stable Debug APK (`0.1.0`):** Settings Index subtitle `Runner v0.1.0`; About shows `Installed version: 0.1.0 (1)` and `Channel: Stable`; live check vs `v0.1.0` → `Up to date · Checked …`; offline → `Failed` with `Releases` opening `.../releases`; regression check (`RUNNER_VERSION_NAME=0.0.9`) vs `v0.1.0` confirms dot, pill, and CTAs still work.
     - **Stamped Nightly Debug APK (`RUNNER_RELEASE_CHANNEL=nightly RUNNER_BUILD_STAMP=20261222.1400 RUNNER_BUILD_SHA=abc1234 RUNNER_VERSION_NAME=nightly.abc1234.20261222.1400 RUNNER_VERSION_CODE=29965800`):** Settings Index subtitle `Runner Nightly (abc1234)`; About hero pill `Nightly (abc1234)` fits beside `Runner Android` at `360 dp` and `412 dp` in Dark & Light; details card shows `Installed version: Nightly (abc1234)`, `Build: 20261222.1400 (29965800)`, `Channel: Nightly`, `Distribution: GitHub Releases` with clean `InfoRow` spacing; live check vs `releases/tags/nightly` (404 pre-merge) resolves to `Up to date · Checked …`; offline → `Failed` with `Releases` opening `.../releases/tag/nightly`.
     - **Unstamped Nightly Debug APK (`RUNNER_RELEASE_CHANNEL=nightly`):** Settings Index subtitle `Runner Nightly (dev)` and manual check reports `Up to date`.
   - Record APK SHA-256s, screenshots under `/tmp/runner-android-qa-21-nightly/`, and honest pre-merge limits (live `nightly` prerelease offer/download/pruning and signed Stable ↔ Nightly upgrade stay with the maintainer post-merge via `nightly.yml` and `make device`) in `docs/tests/runs/21-nightly-release-channel-emu.md`. Stop disposable emulators and unregister their `.app` bundles on teardown.

## 5. Handoffs

- **Crew:** `neon trio` (`coder`, `reviewer`, `qa`).
- `coder` implements, runs automated checks, and messages `reviewer` with branch, base `5beba4c`, changed/new files, and check output (uncommitted).
- `reviewer` critiques the frozen candidate; only `coder` edits code. After `NO REMAINING MUST-FIX ISSUES`, `coder` freezes the tree, records diff + Debug APK SHA-256(s), and hands off to `qa`.
- `qa` requests the emulator/screen slot via `runner ask`, runs live QA, writes `docs/tests/runs/21-nightly-release-channel-emu.md`, cleans up disposable emulators/bundles, and reports `NO REMAINING MUST-FIX QA ISSUES` (or defects to `coder` → `reviewer` delta review → `qa` rerun).
- On clean QA pass, `coder` broadcasts the final summary and stops with changes uncommitted.
