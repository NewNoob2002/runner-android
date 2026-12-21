# #11: Fix local LAN > 100 ms latency reporting

Fix intermittent `> 100 ms` latency readings on direct local LAN connections for [#11](https://github.com/yicheng47/runner-android/issues/11).

## Starting point

- Worktree: `.worktrees/fix-11-lan-latency`, branch `fix/11-lan-latency`, base `origin/main` @ `3ff70af`. Stay in this worktree/branch; keep root `main` untouched.
- **Sibling worktrees in flight (do NOT touch or assume merged):** `.worktrees/fix-12-launch-screen`, `.worktrees/fix-13-sessions-loading` (`#13` also touches `Hosts.kt` — keep our `Hosts.kt` diff minimal and strictly scoped to RTT/probes).
- Authorization: working-tree only — do NOT commit, push, open a PR, or merge.

## Read first

1. `AGENTS.md` and `docs/tests/README.md`
2. `app/src/main/java/com/wycstudios/runner/android/services/connection/HostClient.kt` and `Routes.kt`
3. `app/src/main/java/com/wycstudios/runner/android/RunnerApp.kt`
4. `app/src/main/java/com/wycstudios/runner/android/stores/Hosts.kt` and `HostStore.kt`
5. `app/src/main/java/com/wycstudios/runner/android/ui/sessions/SessionsScreen.kt`, `HostSwitcherSheet.kt`, `ui/computers/ComputerDetailScreen.kt`, `services/keepalive/KeepAlivePolicy.kt`

## Deliverables

Fix every RTT inflation source without changing protocol v1 wire formats or weakening credit-receipt backpressure:

1. **Monotonic wire-send `Ping`/`Pong` measurement (`HostClient.kt`):**
   - Use a monotonic clock (`SystemClock.elapsedRealtime()` / `System.nanoTime()` via injectable `monotonicMs: () -> Long` for JVM tests) instead of wall-clock `System.currentTimeMillis()`.
   - Stamp `sentAtMs` **when the `Ping` frame is actually written to the WebSocket** (`conn.send(frame)`), NOT when `HostClient.ping()` is called before queueing behind `refreshOverview()`/`refreshCatalog()` or large outbound frames.
   - Timestamp `PongMessage` immediately when decoded in the actor — check `pendingReceipt` gating (`if (pendingReceipt == null)`) so terminal consumer `AckReceipt` backpressure does not stall/inflate `PongMessage` RTT while strictly preserving terminal output credit-receipt backpressure!

2. **Do not report TCP + WebSocket + Noise + Hello/Welcome setup as route latency (`HostClient.kt`, `Hosts.kt`):**
   - `dialAndConnectSingle`, `dialAndPairSingle`, and `probeDirectEndpoint` currently set `rttMs = clockMs() - startedAt` across the full connection setup (easily `> 100 ms` on LAN Wi-Fi).
   - On connected sessions (`dialAndConnectSingle` / `dialAndPairSingle` / `UpgradeSession`), leave initial `rttMs = null` (or measure a clean post-`Welcome` `Ping`/`Pong`) so `LAN · <N> ms` only shows genuine wire RTT, never handshake duration.
   - In `probeDirectEndpoint` (used by standby pills and **Test & Save**), measure a post-`Welcome` `Ping`/`Pong` round-trip on the established channel (protocol v1 `runnerd` answers `Ping` after `Welcome`), keeping failure classification and timeouts intact.

3. **Ping cadence & burst avoidance (`RunnerApp.kt`, `HostClient.kt`):**
   - Do not fire initial `store.ping()` concurrently with `store.refreshOverview()` + `store.refreshCatalog()` in `RunnerApp.startAppObservers` (avoid burst queueing).
   - Refresh RTT promptly on foreground return / route upgrade (no duplicate ping loops, low idle battery impact) so a transient Wi-Fi wake spike does not linger for 30 s.
   - Check `OkHttpWebSocketDialer` for any buffering or `pingInterval` contention.

4. **Unit tests (`coder`):**
   - Cover: slow handshake (`> 200 ms`) never leaks into `Connected.rttMs` or standby probe `rttMs` when wire `Ping`/`Pong` is fast (`5 ms`); queued `ping()` stamps at actual wire transmit time; monotonic clock resists wall-clock jumps; terminal `AckReceipt` backpressure stays intact without inflating unrelated pings; foreground resume refreshes RTT without double-loop leaks.
   - Run `make verify` and `git diff --check`.

## Review & Live QA

1. **Review (`reviewer`):** Review full uncommitted diff (`git status`, `git diff`) for protocol v1 & credit-receipt safety, concurrency/cancellation correctness, minimal `Hosts.kt` footprint, and public-repo hygiene (no private repo names, `/Users/` paths, or secrets). Report findings or `NO REMAINING MUST-FIX ISSUES`.
2. **Live emulator QA (`qa` on `runner_phone` API 37 against dev Runner over LAN):**
   - **Shared-resource gate:** Before launching any emulator or live check, use `runner ask` to request `runner_phone` + dev Runner (`script/qa-lock`) from the operator and wait for confirmation. Never touch `script/qa-lock` or start/stop `runner-dev` yourself.
   - Verify exact reviewed Debug APK SHA-256 paired to dev Runner over direct LAN:
     1. Fresh connect: `LAN · <N> ms` never flashes `> 100 ms` handshake duration and settles to low wire LAN RTT.
     2. Active terminal traffic, background → foreground return, and periodic pings: RTT stays accurate and does not linger `> 100 ms`.
     3. **Test & Save** / standby LAN probe reports true wire RTT cleanly.
     4. No regression in terminal output receipts, overview/catalog sync, or reconnect.
   - Write `docs/tests/runs/11-lan-latency-emu.md`; keep evidence in `/tmp/runner-android-qa-11-latency/`. Clean up QA sessions/pairing, stop QA-started AVD, and notify operator via `runner ask` for lock/dev teardown.

## Handoffs

1. `coder` implements, runs `make verify` + `git diff --check`, and messages `reviewer`.
2. `reviewer` reviews and reports must-fix issues or `NO REMAINING MUST-FIX ISSUES`. Only `coder` edits code.
3. After clean review, `coder` freezes diff + Debug APK SHA-256 and hands off to `qa`.
4. `qa` requests `runner_phone` + dev Runner via `runner ask`, runs live QA, writes `docs/tests/runs/11-lan-latency-emu.md`, notifies operator for teardown, and reports `NO REMAINING MUST-FIX QA ISSUES` (or defects to `coder`).
5. On clean QA pass, `coder` broadcasts final summary and stops with changes uncommitted.
