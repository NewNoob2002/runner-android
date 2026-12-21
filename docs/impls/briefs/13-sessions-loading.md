# #13: Unified Sessions skeleton loading state

Replace `EmptySessionsNotice` with Runner's unified Sessions skeleton loading state for [#13](https://github.com/yicheng47/runner-android/issues/13).

## Starting point

- Worktree: `.worktrees/fix-13-sessions-loading`, branch `fix/13-sessions-loading`, base `origin/main` @ `3ff70af`. Stay in this worktree/branch; keep root `main` untouched.
- **Sibling worktrees in flight (do NOT touch or assume merged):** `.worktrees/fix-12-launch-screen`, `.worktrees/fix-11-lan-latency` (`#11` also touches `Hosts.kt` — keep our `Hosts.kt` edits cleanly localized and do not touch `HostClient.kt`).
- Authorization: working-tree only — do NOT commit, push, open a PR, or merge.

## Read first

1. `AGENTS.md` and `docs/tests/README.md`
2. `app/src/main/java/com/wycstudios/runner/android/ui/sessions/SessionsScreen.kt` (`loading_projects`, `loading_active`, `EmptySessionsNotice`, top bar, bottom pill)
3. `app/src/main/java/com/wycstudios/runner/android/stores/Hosts.kt`, `HostStore.kt`, `AccountStore.kt`, `PreferencesStore.kt`
4. `app/src/main/java/com/wycstudios/runner/android/ui/theme/Theme.kt`

## Deliverables

1. **Unified loading state model (`Hosts.kt`, `HostStore.kt`):**
   - Track initial directory loading (signed in and first `ListAccountHosts` sync has not settled yet, with no ready paired computer loaded) and initial host overview loading (`HostStore.isLoadingOverview`: true from initial `Connecting` through pending first `overview` while `overview == null`).
   - Expose `isLoadingSessions` and `sessionsComputerName` (remembered computer display name when known, or `"Finding computers…"` while initial signed-in directory sync is pending with no selected computer).
   - **Never re-flash skeleton after rows load:** once `overview != null`, subsequent reconnects, route switches, or offline blips keep loaded rows visible behind the existing reconnecting/offline banner.
   - **End loading cleanly:** initial connect failure (`Error`/`Disconnected`/`Paused`/retry backoff), all routes turned off, directory sync failure, or settled empty/unpaired directory exits `isLoadingSessions` and displays the settled state (`PairingGuide`, turned-off notice, directory-unavailable state, offline/retry notice, or `EmptyOverviewCard`).
   - Remember the selected computer's display name locally (`LocalComputerStore` / `PreferencesStore`) so cold launch into a known computer displays its name in the bottom pill while loading.

2. **Skeleton UI (`SessionsScreen.kt`):**
   - Replace `EmptySessionsNotice`'s `"Connecting to …"` / `"Loading sessions from …"` / `"Refresh"` card during initial loading (preserve settled offline/error recovery controls when a connection fails with `overview == null`).
   - **Anchored chrome (zero jump when rows arrive):** keep the Sessions top bar at the exact loaded height/position (muted/placeholder state matching loading opacity) and keep the bottom computer pill + Settings button anchored (`"Finding computers…"` in muted/secondary weight without subtitle when discovering, or remembered name when known; disable switcher menu while no computers are available).
   - **Pulsing skeleton list (`SessionsLoadingList`):**
     - Smoothly pulse opacity `1.0f ↔ 0.55f` over `1200 ms` ease-in-out repeating (`rememberInfiniteTransition` + `RepeatMode.Reverse`); render static `1.0f` when `!ValueAnimator.areAnimatorsEnabled()`.
     - Hide individual skeleton shapes from accessibility and set a single semantic description `"Loading sessions"` on the list container.
     - Exact layout (`16.dp` horizontal padding, `10.dp` inner row padding):
       - Section 1 bar: `52.dp × 8.dp` (`4.dp` radius, `colors.borderStrong`) inside `44.dp` height with `18.dp` top inset, then 2 rows (`150.dp`, `212.dp`).
       - Section 2 bar: `70.dp × 8.dp` (same `44.dp` slot), then 6 rows (`184, 122, 240, 168, 204, 136 dp`).
       - Each row (`52.dp` height, `12.dp` gap): `16.dp × 16.dp` icon rect (`5.dp` radius, `colors.surface2`) in a `20.dp × 20.dp` box + `width × 10.dp` title bar (`5.dp` radius, `colors.surface2`).
     - Verify Runner Dark and Runner Light contrast across `Projects` and `Active` views.

3. **Unit tests (`coder`):**
   - Cover: fresh signed-in directory loading (`"Finding computers…"` → settled unpaired/empty or directory error); paired host initial connect through first `overview` arrival; initial failure/backoff/turned-off routes ending loading and staying ended; post-load disconnect/reconnect keeping `isLoadingSessions == false` and retaining rows; remembered computer name persistence.
   - Run `make verify` and `git diff --check`.

## Review & Live QA

1. **Review (`reviewer`):** Review full uncommitted diff (`git status`, `git diff`) for state transitions, no stuck-skeleton edge cases, anchored toolbar/pill alignment, Dark & Light contrast, minimal `Hosts.kt` footprint, and public-repo hygiene (no private repo names, `/Users/` paths, or secrets). Report findings or `NO REMAINING MUST-FIX ISSUES`.
2. **Live emulator QA (`qa` on `runner_phone` API 37):**
   - **Shared-resource gate:** Before launching any emulator or live check, use `runner ask` to request `runner_phone` + dev Runner (`script/qa-lock`) from the operator and wait for confirmation. Never touch `script/qa-lock` or start/stop `runner-dev` yourself.
   - Verify exact reviewed Debug APK SHA-256 on `runner_phone` in Runner Dark and Runner Light:
     1. Cold launch with paired dev Runner: capture loading frames (`screenrecord` + frame extract if fast) confirming pulsing skeleton rows appear with zero `"Loading sessions from …"` card and zero top-bar vertical jump when rows land.
     2. Confirm bottom pill shows remembered computer name while loading; interrupt/reconnect after rows load and confirm loaded rows stay visible (no skeleton re-flash).
     3. Verify offline/turned-off host and signed-out post-Skip `PairingGuide` settle cleanly (never stuck on skeleton).
   - Write `docs/tests/runs/13-sessions-loading-emu.md`; keep evidence in `/tmp/runner-android-qa-13-loading/`. Clean up QA sessions/pairing, stop QA-started AVD, and notify operator via `runner ask` for teardown/lock release.

## Handoffs

1. `coder` implements, runs `make verify` + `git diff --check`, and messages `reviewer`.
2. `reviewer` reviews and reports must-fix issues or `NO REMAINING MUST-FIX ISSUES`. Only `coder` edits code.
3. After clean review, `coder` freezes diff + Debug APK SHA-256 and hands off to `qa`.
4. `qa` requests `runner_phone` + dev Runner via `runner ask`, runs live QA, writes `docs/tests/runs/13-sessions-loading-emu.md`, notifies operator for teardown, and reports `NO REMAINING MUST-FIX QA ISSUES` (or defects to `coder`).
5. On clean QA pass, `coder` broadcasts final summary and stops with changes uncommitted.
