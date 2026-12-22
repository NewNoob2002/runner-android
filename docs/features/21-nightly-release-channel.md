# Feature Spec: Nightly Release Channel (#21)

- **Issue:** [yicheng47/runner-android#21](https://github.com/yicheng47/runner-android/issues/21)
- **Baseline:** Builds on the GitHub Releases in-app updater shipped in [#19](./19-github-releases-update-check.md) (PR `#20`)
- **UI baseline:** Reuses the approved `#19` Compact UI geometry (Sessions Settings gear dot, Settings Index `About` pill, and `Settings → About` 8-state hero card) with Nightly version/channel copy adapted for `360 dp` and `412 dp` widths

## Goal

Add a rolling `nightly` release channel to Runner Android matching desktop Runner's build-baked two-channel model (`production` + `nightly`), so maintainers and early testers can install signed nightly APKs cut from `main` and self-update in place while keeping stable `vX.Y.Z` installs isolated on `releases/latest`.

## Channel Model & Identity

### Two build-baked channels, one Android package

Both channels ship as the same Android application (`applicationId = com.wycstudios.runner.android`, app label `Runner`), signed with the same durable release keystore. Sharing the package preserves Android Keystore keys, `paired-computers.json`, `preferences.json`, keep-alive notifications, and the fixed `runner://pair` and `runner://hub/sign-in` deep links without duplicate-app collisions.

Channel selection is baked at build time — there is no runtime channel toggle in Settings:

| Channel | `BuildConfig.RELEASE_CHANNEL` | Workflow & source | GitHub release & API endpoint | `versionName` | UI display |
| --- | --- | --- | --- | --- | --- |
| **Stable** | `"production"` (default) | `.github/workflows/release.yml` on `vX.Y.Z` tags | Latest non-prerelease (`releases/latest`) | `X.Y.Z` (e.g. `0.1.1`) | `vX.Y.Z` |
| **Nightly** | `"nightly"` | `.github/workflows/nightly.yml` from `main` | Single rolling public prerelease (`releases/tags/nightly`) | `nightly.<short_sha>.<YYYYMMDD.HHMM>` | `Nightly (<short_sha>)` |

Installing a Nightly APK over Stable upgrades in place and moves that installation onto the nightly feed. Moving from Nightly back to Stable is done by manually downloading and installing a Stable APK from GitHub Releases; because Android's PackageManager rejects `versionCode` downgrades (`INSTALL_FAILED_VERSION_DOWNGRADE`), an in-place switch back to Stable succeeds for any Stable release built *after* the installed Nightly, while rolling back to an *older* Stable release requires uninstalling first.

### Unified monotonic `versionCode`

Android compares only the integer `versionCode` when deciding whether an APK install is an in-place upgrade. To keep Stable and Nightly monotonically comparable across channels without coupling Nightly to official `X.Y.Z` numbers (mirroring macOS desktop's UTC-timestamp `CFBundleVersion` across both channels), **both** `.github/workflows/release.yml` and `.github/workflows/nightly.yml` compute `versionCode` from UTC epoch minutes:

```sh
version_code=$(( $(date -u +%s) / 60 ))
```

In late 2026 this produces `~29,965,xxx` — strictly greater than `v0.1.0`'s `100` (so `v0.1.0` upgrades cleanly), increasing every minute, and well under Android and Google Play's `2,100,000,000` `versionCode` ceiling for millennia. Local Gradle builds keep `RUNNER_VERSION_CODE` defaulting to `1` and `RUNNER_VERSION_NAME` defaulting to `"0.1.0"`. Stable `versionName` stays `X.Y.Z` everywhere (`vX.Y.Z` in GitHub Releases, tags, Android App Info, and the app UI).

### Build configuration (`app/build.gradle.kts`)

Read build-channel inputs from environment variables (with Gradle property fallbacks matching `enableGithubUpdater`), and expose them on `BuildConfig`:

- `RUNNER_RELEASE_CHANNEL` → `BuildConfig.RELEASE_CHANNEL` (`String`, default `"production"`; accept only `"production"` or `"nightly"` and fail Gradle configuration on any other non-empty value).
- `RUNNER_BUILD_STAMP` → `BuildConfig.BUILD_STAMP` (`String`, default `""`, expected format `YYYYMMDD.HHMM`).
- `RUNNER_BUILD_SHA` → `BuildConfig.BUILD_SHA` (`String`, default `""`, normalized to lowercase 7-character hex when present).
- Keep `RUNNER_VERSION_CODE`, `RUNNER_VERSION_NAME`, and `RUNNER_ENABLE_GITHUB_UPDATER` backward-compatible.

## CI & GitHub Releases Workflows

### `.github/workflows/nightly.yml`

Manual `workflow_dispatch` workflow (also invoked by `nightly-on-merge.yml`) mirroring desktop's single-rolling-prerelease contract:

- **Permissions & concurrency:** `permissions: { contents: write }`, concurrency group `nightly` with `cancel-in-progress: true` so a newer dispatch cancels an older in-flight nightly build.
- **Branch guard & single identity:** Refuse any ref other than `refs/heads/main`. Compute one `sha` (`git rev-parse HEAD`), `short_sha` (`${sha:0:7}`), UTC `stamp` (`date -u +%Y%m%d.%H%M`), `version_name="nightly.${short_sha}.${stamp}"`, and `version_code=$(( $(date -u +%s) / 60 ))` once before building.
- **Required signing:** Require `RUNNER_KEYSTORE_BASE64`, `RUNNER_KEYSTORE_PASSWORD`, `RUNNER_KEY_ALIAS`, and `RUNNER_KEY_PASSWORD` secrets and fail fast before building if any are absent (never publish an unsigned nightly APK). Always delete the temporary keystore file (`if: always()`).
- **Build & verification:** Match `ci.yml` / `release.yml` toolchain (`JDK 21`, `ANDROID_COMPILE_SDK=37.0`, `ANDROID_BUILD_TOOLS=37.0.0`, `ANDROID_NDK_VERSION=29.0.14206865`, `Zig 0.17.1`, `setup-gradle`). Run `make test` and `make release` with `RUNNER_RELEASE_CHANNEL=nightly`, `RUNNER_BUILD_STAMP`, `RUNNER_BUILD_SHA`, `RUNNER_VERSION_NAME`, and `RUNNER_VERSION_CODE` exported. Run `bash scripts/verify-16k-apk.sh app/build/outputs/apk/release/app-release.apk`.
- **Asset naming & checksums:** Package the signed APK as `runner-android-nightly.<short_sha>.<stamp>.apk`. Generate `SHA256SUMS.txt` containing the freshly computed SHA-256 line for the new APK (preserving valid checksum lines for any retained prior nightly APK if an existing `SHA256SUMS.txt` is present on the `nightly` release, while dropping lines for pruned APKs).
- **Tag, release notes & publication order:**
  1. Compose release notes listing non-merge commits since the latest reachable `v*` tag (`git log --no-merges --format='- %s (%h)' "$release..$sha"`, capped at 100 commits with an overflow line, or a fallback header if no `v*` tag is reachable) above the fixed install/update notes in `scripts/nightly-release-notes.md`.
  2. Force-move the annotated `nightly` tag to `$sha` and push `refs/tags/nightly`.
  3. Create or edit GitHub release `nightly` with `--title "Runner Android Nightly"`, `--target "$sha"`, `--prerelease`, `--draft=false`, and `--latest=false` so `releases/latest` never points to `nightly`.
  4. Upload the new APK first (`gh release upload nightly "dist/${apk_name}" --clobber`), then upload `dist/SHA256SUMS.txt` (`--clobber`) so the checksum manifest never advertises an APK before it exists.
  5. Verify the published release before pruning: check `isPrerelease == true` and `isDraft == false`, verify anonymous `curl --head` succeeds for the new APK URL, verify anonymous download of `SHA256SUMS.txt` matches `dist/SHA256SUMS.txt`, and confirm `releases/latest` is not `nightly` when a stable release exists.
  6. Only after verification passes, prune older `runner-android-nightly.<sha>.<YYYYMMDD.HHMM>.apk` assets by trailing `YYYYMMDD.HHMM` stamp, keeping the newest 2 builds and refusing to prune the newly uploaded APK. If verification or upload fails, skip pruning and record an incomplete publication summary in `$GITHUB_STEP_SUMMARY`.

### `.github/workflows/nightly-on-merge.yml`

Automatic merge-triggered dispatcher mirroring desktop Runner's quiet-window behavior:

- Trigger on `push` to `main` with `paths-ignore: ['docs/**', '**/*.md']`; permissions `actions: write` and `contents: read`; gate on `github.run_attempt == 1`.
- Inspect commit parent count via the GitHub API and exit early on direct pushes (`parents < 2`); only merge commits schedule a nightly.
- Cancel older `queued` or `in_progress` runs of `nightly-on-merge.yml` whose `run_number < GITHUB_RUN_NUMBER`.
- Sleep 20 quiet minutes (`sleep 1200`), then check out `main` (`fetch-depth: 0`, sparse-checkout `.github/workflows`) and re-verify `git log -1 --format=%H --first-parent --merges -- . ':(exclude)docs/**' ':(exclude,glob)**/*.md'` still equals `$GITHUB_SHA`.
- If still the latest eligible merge, run `gh workflow run nightly.yml --repo "$GITHUB_REPOSITORY" --ref main`.

### `.github/workflows/release.yml`

Update `Determine release version` to compute `RUNNER_VERSION_CODE` using the same UTC epoch-minute formula (`$(($(date -u +%s) / 60))`) and pass `RUNNER_RELEASE_CHANNEL=production`, `RUNNER_BUILD_STAMP=$(date -u +%Y%m%d.%H%M)`, and `RUNNER_BUILD_SHA=$(git rev-parse --short=7 HEAD)`. Keep `vX.Y.Z` tag parsing, `RUNNER_VERSION_NAME=${version}`, asset naming (`runner-android-vX.Y.Z.apk` + `SHA256SUMS.txt`), and GitHub Release publication unchanged.

### `scripts/nightly-release-notes.md`

Add fixed release-note copy explaining Runner Android Nightly: rolling signed APKs built from `main`, shared `com.wycstudios.runner.android` identity preserving pairings and settings, in-app self-update via `Settings → About` with `SHA256SUMS.txt` verification, and how switching back to Stable works (install a newer Stable APK in place, or uninstall first to downgrade to an older Stable APK).

## In-App Updater Behavior

### Channel-aware endpoints & version parsing

- **`ReleaseChannel` (`services/update/`):** `Production` (`"production"`) and `Nightly` (`"nightly"`). Unknown/blank `BuildConfig.RELEASE_CHANNEL` values safely resolve to `Production`.
- **Feed & release page URLs:**
  - `Production`: API `https://api.github.com/repos/yicheng47/runner-android/releases/latest`, page `https://github.com/yicheng47/runner-android/releases/latest`.
  - `Nightly`: API `https://api.github.com/repos/yicheng47/runner-android/releases/tags/nightly`, page `https://github.com/yicheng47/runner-android/releases/tag/nightly`.
- **Version identity & ordering:**
  - **Stable (`ReleaseVersion`):** Unchanged strict `v?X.Y.Z` semver comparison and `runner-android-vX.Y.Z.apk` asset matching (`draft == false && prerelease == false`).
  - **Nightly (`NightlyVersion`):** Identified by `shortSha` (`[0-9a-f]{7}`, normalized lowercase) and UTC `stamp` (`^\d{8}\.\d{4}$`, e.g. `20261222.1355`), with machine key `nightly.<shortSha>.<stamp>` and display label `Nightly (<shortSha>)`. Ordered strictly by `stamp` (`remoteStamp > installedStamp`); equal or older stamps report **Up to date**.
  - **Nightly parser (`GitHubReleaseParser`):** Add `state: String = "uploaded"` on `GitHubAssetWire` and require `asset.state == "uploaded"` (defaulting to `"uploaded"` preserves existing unit-test payloads). For `Nightly`, require `!wire.draft && wire.prerelease` and `wire.tagName == "nightly"`, filter assets to uploaded signed APKs matching `^runner-android-nightly\.([0-9a-fA-F]{7})\.([0-9]{8}\.[0-9]{4})\.apk$` (rejecting `-unsigned.apk` and any non-HTTPS or non-GitHub URL), select the candidate with the highest `stamp`, and require an uploaded `SHA256SUMS.txt` asset on an allowed GitHub HTTPS host. If no eligible signed APK + checksum asset exists, report **Up to date**.
  - **Unstamped nightly local builds:** If `ReleaseChannel.Nightly` runs without a valid `BUILD_STAMP`, foreground auto-check is a no-op and manual check reports **Up to date** without looping on false offers (matching desktop's unstamped build safety). Stamped local debug builds (`RUNNER_RELEASE_CHANNEL=nightly RUNNER_BUILD_STAMP=... RUNNER_BUILD_SHA=...`) exercise the full nightly check/download/verify flow cleanly for QA.

### Cadence, persistence & channel switching safety

- **Auto-check throttle:** Keep `24 hours` on `Production` and use `6 hours` on `Nightly` (matching desktop's 6-hour check cadence so rolling daily builds are discovered promptly without spamming the GitHub API). Manual **Check for updates** bypasses the throttle on both channels.
- **Channel-scoped persistence (`PreferencesStore` / `UpdateStore`):**
  - Add `channel: String = "production"` to `CachedUpdateRelease` (backward-compatible default for existing `preferences.json`).
  - Add `skippedUpdateChannel: String? = null` to `AppPreferences` (`null` defaults to `"production"` for existing saved semver skips) and raise the `skippedUpdateVersion` trim cap from `32` to `64` characters so `nightly.<7hex>.<YYYYMMDD.HHMM>` persists cleanly without truncation.
  - On startup (`UpdateStore.init`), clear `cachedUpdateRelease` if its `channel` does not match the running build's channel, ignore `skippedUpdateVersion` from a different channel, and delete stale `.part` files, APKs belonging to the other channel, and APKs on the running channel whose version/stamp is `<=` the installed version/stamp.
  - Keep all `#19` security and continuity guarantees intact: HTTPS + GitHub host allowlist across redirects, streaming `.part` download, constant-time `SHA256SUMS.txt` verification, unverified-cache refusal across process death, `canRequestPackageInstalls()` → `ON_RESUME` handoff, and `BuildConfig.ENABLE_GITHUB_UPDATER = false` complete no-op.

## Compact UI Copy & Presentation (#19 Layout Reuse)

Keep the exact `#19` visual hierarchy, surfaces, colors, dot geometry, and 8-state machine — no new Settings screens, no channel selector, and no Sessions banners:

| Surface | Stable (`production`) | Nightly (`nightly`) |
| --- | --- | --- |
| **Sessions Settings gear** | Existing `12 dp` accent dot + `2.5 dp` cutout ring (`0 dp` height cost) when unskipped update exists | Identical |
| **Settings Index `About` subtitle** | `Runner v<X.Y.Z>` (drops raw `(versionCode)` so UTC-minute codes don't clutter the main list) | `Runner Nightly (<short_sha>)` (falls back to `Runner Nightly (dev)` if unstamped) |
| **Settings Index `About` trailing pill** | `vX.Y.Z` | `<short_sha>` (7-char monospace, e.g. `def5678`, matching `v0.1.2` width at `360 dp`) |
| **`Settings → About` hero installed pill** | `v<X.Y.Z>` | `Nightly (<short_sha>)` (ensure `Runner Android` + pill fit cleanly at `360 dp` without awkward clipping) |
| **`Settings → About` status lines** | `Runner 0.1.2 is available · 16.0 MB` / `Downloading Runner 0.1.2…` / `Runner 0.1.2 verified · Ready to install` | `Runner Nightly (def5678) is available · 16.0 MB` / `Downloading Runner Nightly (def5678)…` / `Runner Nightly (def5678) verified · Ready to install` |
| **Primary CTA button** | `Download update (v0.1.2)` / `Install update (v0.1.2)` | `Download Nightly (def5678)` / `Install Nightly (def5678)` |
| **Skip / Release notes buttons** | `Skip v0.1.2` + `Release notes` | `Skip def5678` + `Release notes` (opens `releases/tag/nightly`) |
| **Failed fallback `Releases` button** | Opens `ExternalLinks.RUNNER_ANDROID_RELEASES_URL` | Opens `ExternalLinks.RUNNER_ANDROID_NIGHTLY_RELEASE_URL` (`.../releases/tag/nightly`) |
| **`Settings → About` details card** | `Installed version`: `<X.Y.Z> (<versionCode>)`; `Channel`: `Stable`; `Distribution`: `GitHub Releases`; `Companion protocol`; `License` | `Installed version`: `Nightly (<short_sha>)`; `Build`: `<YYYYMMDD.HHMM> (<versionCode>)`; `Channel`: `Nightly`; `Distribution`: `GitHub Releases`; `Companion protocol`; `License` |

Add horizontal spacing and single-line ellipsis protection on `InfoRow` values in `SecondarySettingsScreens.kt` so longer version/build values never collide with labels at `360 dp`.

## Documentation

Update `docs/arch/arch.md` §7 (`APK distribution`) to document the `production` and `nightly` build-baked channels, shared `com.wycstudios.runner.android` identity, UTC-minute `versionCode`, and `nightly.yml` / `nightly-on-merge.yml` workflow contract.

## Non-Goals

- No in-app channel switcher or prerelease opt-in toggle in Settings.
- No separate `com.wycstudios.runner.android.nightly` side-by-side app package.
- No `preview-nightly` channel or `preview` branch workflow.
- No silent / unattended APK installation or automatic background APK downloading before user consent.
- No Google Play / GMS dependencies or Expanded foldable/tablet layout changes (deferred to M5).

## Verification Matrix

| Behavior | Automated / Live Check |
| --- | --- |
| Nightly identity parsing (`nightly.<7hex>.<YYYYMMDD.HHMM>`), stamp ordering, equal/older rejection, unsigned/non-uploaded/wrong-host/wrong-tag rejection, highest-stamp selection among multiple retained APKs | Pure-JVM unit tests (`UpdateVersionAndParserTest`) |
| Stable channel remains strictly isolated from prereleases and `nightly` assets | Pure-JVM unit tests (`UpdateVersionAndParserTest` & `UpdateStoreTest`) |
| Nightly 6-hour auto-check throttle vs. Stable 24-hour throttle, unstamped nightly build safety, channel-scoped cache/skip invalidation and cross-channel stale APK cleanup on startup | Pure-JVM unit tests (`UpdateStoreTest` & `ThemeAndPreferencesTest`) |
| Nightly download streaming, `SHA256SUMS.txt` multi-entry verification, cancel `.part` cleanup, checksum mismatch cleanup, `Skip <short_sha>` clearing dot/badge until newer stamp arrives | Pure-JVM unit tests (`UpdateStoreTest`) |
| `BuildConfig` channel/stamp/sha wiring, invalid `RUNNER_RELEASE_CHANNEL` rejection, `make verify`, and `make release` | Gradle checks (`./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug`, `make release`, and channel env override build) |
| Workflow YAML structure, `nightly-on-merge.yml` merge/quiet-window contract, `nightly.yml` tag/upload/verify/prune-to-2 ordering, `release.yml` UTC-minute `versionCode` | Workflow validation script/tests + `git diff --check` |
| Compact phone (`412 × 915`), Fold 8 cover (`412 × 657`), and `360 dp` visual parity in Runner Dark & Runner Light for both Stable (`Runner v...` subtitle, `Channel: Stable`) and stamped Nightly builds (`Nightly (<sha>)` pill, `<sha>` badge, `Build` & `Channel: Nightly` rows, zero overflow) | Live emulator QA (`make emu`) |
| Live workflow cut (`gh workflow run nightly.yml --ref main`), public `nightly` prerelease asset/checksum/pruning verification, `releases/latest` isolation, and real signed Stable ↔ Nightly in-place upgrade | Post-merge maintainer live cut & physical-device check (`make device`) |
