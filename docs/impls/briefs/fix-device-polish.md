# Fix: Terminal Take-Control, Runtime Icons, Hub Sign-In & Screen-Lock Reconnect

## 1. Starting point

- **Branch / base:** `fix/device-polish` from `origin/main` (`38b94f2`), worktree `.worktrees/fix-device-polish` (root stays on `main`; no sibling missions).
- **Goal:** Fix four live-device regressions and verify all four end-to-end on the Android emulator (`runner_phone`).

## 2. Outcome

1. **Terminal take-control & phone-sized rendering (`TerminalController.kt`, `HostStore.kt`, `TerminalScreen.kt`, `MissionScreen.kt`):**
   - `TerminalController.attach()` (initial open and post-`resume()` across `TerminalScreen` and embedded `MissionScreen` agent terminals) must pass `control = ControlMode.Take` so `runnerd` grants control and resizes the host PTY to the phone's `(cols, rows, cellWidth, cellHeight)` before sending the initial snapshot.
   - Reconnect/route-switch control continuity in `HostStore`: track per-session `heldControl`, `lastAttachControl`, `receivedControl`, and `priorController` (cleared on `detachTerminal`/`releaseTerminal`). In `restoreSubscriptionsIfNeeded`, send `ControlMode.Take` when the phone held control or had an unacknowledged `Take` attach in flight, and `ControlMode.IfFree` only when another controller took control while open. When `AttachResult(resumed = true)` returns without a fresh `Resized`, restore `priorController` (or `Controller.You` if `heldControl`) instead of leaving `Controller.None`.
   - Post-`Resized` viewport convergence: when `applyResized` delivers `Controller.You` and `desiredAttachments[sessionId]` has newer `(cols, rows)` than `resized`, schedule a `Viewport` resize so the grid converges 1:1 to phone size.
   - Keep `"Desktop has control"` + `"Take control"` if desktop reclaims control later.

2. **Official runtime icons (`app/src/main/res/drawable*/`, `RunnerIcons.kt`, `SessionsScreen.kt`, `TerminalScreen.kt`, `CreateSheets.kt`):**
   - Replace placeholder Canvas/Sparkles drawings in `RuntimeMark` with the MIT-licensed Runner brand marks from `../../../runner/crates/runner-app/src/assets.rs` and `../../../runner/assets/{antigravity-icon,opencode-icon}.png`, preserving the MIT attribution block.
   - Support all 10 agent runtimes + shell/unknown fallbacks:
     - Tinted VectorDrawables (`fillType="evenOdd"` where SVG uses `fill-rule="evenodd"`): `claude-code`/`claude`/`claude code` (`#D97757` dark / `#BF5435` light), `codex` (`fg`), `copilot` (`#B48AFF` dark / `#8534F3` light), `trae` (`#32F08C` dark / `#00834B` light), `cursor` (`fg`), `grok` (`fg`), `omp`/`oh-my-pi` (`fg`).
     - Full-color untinted marks (`Color.Unspecified` / `Image`): `pi` (`#F09082`, `#4D9ABF`, `#F1BE58`), `antigravity` (`antigravity-icon.png`), `opencode` (`opencode-icon.png`).
     - `shell` (`RunnerIcons.Terminal`, `accent`), unknown (`RunnerIcons.Terminal`, `fg2`).
   - Dim `RuntimeMark` and `RoleAvatar` (`0.45f` alpha) for stopped sessions in `SessionsScreen` and `TerminalScreen`.

3. **Runner Hub sign-in hardening (`AccountService.kt`, `AccountStore.kt`, `HubSignInScreen.kt`):**
   - Add `Connect-Protocol-Version: 1` to every ConnectRPC JSON POST in `OkHttpJsonHttpClient`.
   - Make `AccountStore.pollUntilFinished()` resilient while Chrome Custom Tab is foreground: on `resource_exhausted` wait `max(interval + 5s, retryAfterSeconds)`; on `network`/`unavailable`/`internal`/`unknown` back off exponentially (`min(60s, interval * 2)`) until `expiresAtMs`; reset after any `Pending` reply. Fail immediately only on terminal errors (`invalid_argument`, `permission_denied`, `protocol`, `SecretStoreException`, `CancellationException`).
   - Wake polling immediately when `HubSignInScreen` resumes from Chrome Custom Tab so approval finishes promptly.

4. **Screen-lock / foreground recovery & bounded auto-reconnect (`KeepAliveController.kt`, `Hosts.kt`, `RunnerApp.kt`, `TerminalScreen.kt`):**
   - On foreground return (`KeepAliveController.onForegroundChanged(true)` when `!userDisconnected`), clear `sleptByIdle` and call `hosts.requestHandleNetworkTransition(forceReconnect = false)` across all screens.
   - When `handleNetworkTransition(forceReconnect = false)` finds a `Connected` socket, ping with short timeout and reconnect if dead; if alive, trigger `refreshOverview` and higher-priority route probe.
   - Add bounded exponential-backoff auto-reconnect in `Hosts` while foregrounded (`!userDisconnected && !turnedOff`) on transient `Disconnected`/`Error` (honoring `retryAfterSeconds`; skipping `Revoked`, `Paused`, `RelaySignedOut`, `RouteDisabled`, `LOCAL_NETWORK_PERMISSION_ERROR`). Cancel on background, disconnect, manual reconnect, host switch, or `Connected`.
   - Remove the one-shot `LifecycleResumeEffect` workaround from `TerminalScreen.kt`.

### Exclusions

- No M5 two-pane layout, no new dependencies, no wire-protocol changes; no private repo names, `/Users/` paths, or secrets in any file, test, or QA record.

## 3. Read first

- `AGENTS.md`, `docs/arch/arch.md`, `docs/tests/README.md`
- `terminal/TerminalController.kt`, `terminal/view/TerminalView.kt`, `stores/HostStore.kt`, `ui/terminal/TerminalScreen.kt`, `ui/missions/MissionScreen.kt`
- `ui/components/RunnerIcons.kt`, `ui/sessions/SessionsScreen.kt`, `ui/sessions/CreateSheets.kt`, `../../../runner/crates/runner-app/src/assets.rs`
- `services/account/AccountService.kt`, `stores/AccountStore.kt`, `ui/onboarding/HubSignInScreen.kt`
- `RunnerApp.kt`, `services/keepalive/KeepAliveController.kt`, `stores/Hosts.kt`, `app/src/test/java/com/wycstudios/runner/android/stores/ReviewRegressionTest.kt`

## 4. Checks

1. **Automated (`coder`):** `make verify` passes with 0 errors. Add/update JVM tests for `ControlMode.Take` attach/resume, reconnect control + `resumed = true` restoration, post-`Resized` viewport convergence, all 10 runtime icons + dark/light/stopped tints, `Connect-Protocol-Version: 1` + poll backoff + foreground wakeup, and foreground recovery + bounded auto-reconnect backoff (plus non-retry on terminal states/background/user-disconnect).
2. **Live QA (`qa` — after clean review, on `runner_phone` API 37 AVD via `make emu`):**
   - Ask the operator for `script/qa-lock`, `Runner Smoke Dev.app` (`docs/tests/README.md`), and live Hub readiness before touching dev Runner or production Hub.
   - Verify on `runner_phone` (`emulator-5554`):
     1. **Terminal control & sizing:** With desktop controlling a session, open it on `runner_phone` → immediately takes control (no banner), renders 1:1 at phone size, accepts Live input, and shows `"Desktop has control [Take control]"` if desktop reclaims control afterward.
     2. **Runtime icons:** Verify official marks for all 10 runtimes across Sessions, New Chat picker, and Terminal header in Runner Dark and Runner Light, plus stopped dimming.
     3. **Hub sign-in:** Run a disposable local ConnectRPC Hub over `adb reverse` (`http://localhost:<port>`), verify `Connect-Protocol-Version: 1` + `platform = "android"`, transient poll-error backoff recovery, approval → signed-in `Sessions`/`ListAccountHosts`/`Settings → Account` → sign-out. Then verify live `StartEnrollment` against `https://runner.yeelinks.com.cn` shows a real `userCode`, opens Chrome Custom Tab, retains code on browser cancel, and cancels cleanly.
     4. **Screen lock & recover:** With Keep-Alive OFF and a live paired host, sleep/lock (`KEYCODE_SLEEP`) and drop/interrupt the background connection, wake/unlock (`KEYCODE_WAKEUP`), and verify automatic reconnect to `Connected` without tapping `Retry`/`Reconnect` on `SessionsScreen` and `TerminalScreen`.
   - Save QA record at `docs/tests/runs/fix-device-polish-emu.md` and redacted screenshots under `/tmp/runner-android-qa-polish/`.

## 5. Handoffs & Authorization

- **Crew:** `neon trio` (`coder` implements + `make verify`; `reviewer` critiques the uncommitted candidate and names required live checks; `qa` validates that exact candidate on `runner_phone`).
- **Authorization:** Work inside `.worktrees/fix-device-polish` only. **Do NOT commit, push, open a PR, or run `make device`** — keep changes uncommitted after clean review and passing emulator QA so the maintainer can live-test on device first.
