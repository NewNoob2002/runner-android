# M4: Mission Feed, Android Keep-Alive & Notifications, and GitHub Releases APKs

## 1. Starting point

- **Issue:** `#4` (`https://github.com/yicheng47/runner-android/issues/4`) — final `v0.1` MVP milestone.
- **Branch / base:** `feat/4-m4-missions-keepalive-release` from `origin/main` (`0fb294b`).
- **Worktree:** `.worktrees/feat-4-m4-missions-keepalive-release` (root checkout stays on `main`; no sibling missions).

## 2. Outcome

Complete the single-pane Compact `v0.1` daily driver: replace `MissionStubScreen` with a rich Markdown Mission Feed + docked Ask cards + in-place mounted Agent Terminals, activate Android Foreground Service keep-alive with network handoff and deep-linking local notifications, and add release keystore signing + GitHub Actions CI & release APK workflows.

### Deliverables

1. **Mission Feed, View Switcher, Mounted Agent Terminals & Recipient Picker (`ui/missions/`, `RunnerShell.kt`):**
   - Frames `4A` (`qTOaB`), `4B` (`GCTai`), `4C` (`jgSF1`), `4D` (`VBNHb`), `4E` (`E8okda`).
   - Replace `Destination.MissionStub` / `MissionStubScreen` (removing `DestinationStubs.kt` once unused) with `Destination.Mission(hostFingerprint, missionId, initialAgentSessionId)` and `MissionScreen`.
   - Compact `50 dp` header: Back, **Mission View Switcher** (`Feed` + each crew member with role PixelAvatar and status glyph, plus `needs_you` dot when another view needs input), and overflow actions (`Stop mission` / `Resume mission`, `Archive`).
   - Virtualized **Mission Feed** (`LazyColumn`) subscribed via `HostStore` (`follow`/`unfollow` + paginated `loadOlderFeed`):
     - Sender-aligned message cards (human vs. agents with PixelAvatar, handle, `@recipients`, timestamp), compact `Signal` rows, attachment-count badges, and graceful `Unknown` entries.
     - Lightweight pure-Kotlin Markdown renderer (no WebView): headings, bold/italic/strikethrough, lists, blockquotes, tables, inline code, clickable `http(s)` links, and fenced code blocks with one-tap `Copy`.
     - **Docked Ask card** (`qTOaB`, `E8okda`): dock unanswered `FeedContent.Ask` above the composer with choice buttons and/or free-text input calling `HostStore.answerMission(...)`.
     - **Composer + Recipient Picker (`4D` `VBNHb`):** multiline composer targeting `Crew` (broadcast) or selected `@agent` handles calling `HostStore.postMissionMessage(...)`, retaining unsent draft per mission across view switches and recreation.
   - **In-place Mounted Agent Terminals (`4C` `jgSF1`):** switching from `Feed` to any mission member mounts M3's live terminal surface (`TerminalView` + `InputChrome` + `TerminalController`) inside `MissionScreen`, retaining Feed and visited agent terminals across switches.
2. **Android Keep-Alive Service, Network Handoff & Local Notifications (`services/keepalive/`, `ui/settings/`, `AndroidManifest.xml`, `MainActivity.kt`):**
   - Frames `5G` (`K22GjQ`) and `5H` (`Q5aZOF`).
   - Replace `SettingsBackgroundPreviewScreen` with live **Background & Alerts** settings wired to `PreferencesStore`: keep-alive toggle, selectable **Idle auto-sleep** (`15`/`30`/`60` min/`Never`), runtime `POST_NOTIFICATIONS` permission helper (API 33+), per-category toggles (`Agent needs approval`, `Mission ask & reply`, `Mission finished`), and **Battery optimization** helper (`ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS` + `PowerManager.isIgnoringBatteryOptimizations` status; do not declare `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`).
   - **`ConnectionForegroundService`** (`foregroundServiceType="remoteMessaging"`, declaring `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_REMOTE_MESSAGING`, `POST_NOTIFICATIONS`): silent low-importance ongoing channel (`runner_keepalive`) showing active computer + route + `Disconnect` action, running when `keepAliveEnabled` and an active host is open, stopping cleanly on idle auto-sleep, explicit disconnect, or toggle off.
   - **`NetworkMonitor` (`ConnectivityManager.NetworkCallback`):** reacts to Wi-Fi ↔ cellular/VPN transitions and network recovery by reconciling/reconnecting `Hosts` automatically without dropping retained drafts.
   - **Local notification dispatcher & channels (`5H` `Q5aZOF`):** high-importance channels (`runner_needs_you`, `runner_mission_done`), deduplicated and suppressed when viewing that exact session/mission in foreground, with `PendingIntent` deep links directly into `Destination.Terminal` or `Destination.Mission` (warm `onNewIntent` and cold start in `MainActivity`).
3. **Release Signing & GitHub Actions Workflows (`app/build.gradle.kts`, `.github/workflows/`):**
   - Optional release signing in `app/build.gradle.kts` from `keystore.properties` or env vars (`RUNNER_KEYSTORE_PATH`, `RUNNER_KEYSTORE_PASSWORD`, `RUNNER_KEY_ALIAS`, `RUNNER_KEY_PASSWORD`), falling back cleanly to unsigned release APK when absent so `make release` and `make verify` work without secrets. Keep `kotlinx.serialization` + JNI safe if enabling R8 (`make release` must succeed cleanly).
   - Add `.github/workflows/ci.yml` (`make verify` + 16 KB alignment check on PRs/`main`) and `.github/workflows/release.yml` (on `v*` tags: build release APK, sign if secrets configured, verify 16 KB alignment, emit `SHA256SUMS.txt`, publish GitHub Release).

### Exclusions

- No unfolded Fold 8 two-pane layout (M5), FCM/remote push gateways, or Play Billing.
- No private-repo references, local `/Users/` paths, or secrets in any committed file.

## 3. Read first

- `AGENTS.md`, `docs/arch/arch.md`, `docs/product/vision.md`, `docs/roadmap.md`, `docs/tests/README.md`, `docs/tech/libghostty-vt.md`
- Landed files: `RunnerApp.kt`, `MainActivity.kt`, `stores/HostStore.kt`, `stores/Hosts.kt`, `stores/PreferencesStore.kt`, `ui/RunnerShell.kt`, `ui/navigation/AppRouter.kt`, `ui/sessions/DestinationStubs.kt`, `ui/terminal/TerminalScreen.kt`, `ui/settings/SecondarySettingsScreens.kt`, `app/build.gradle.kts`
- Approved Pencil frames (`runner/android/runner_android.pen`): `4A`–`4E` (`qTOaB`, `GCTai`, `jgSF1`, `VBNHb`, `E8okda`) and `5G`–`5H` (`K22GjQ`, `Q5aZOF`).

## 4. Checks

1. **Automated (`coder`):** `make verify` AND `make release` pass with 0 errors. Add JVM unit tests for Markdown parsing (headings, tables, fenced code, inline code, links), Mission Feed projection/pagination/ask-docking/recipient addressing, notification deduplication & foreground suppression, keep-alive idle auto-sleep state machine, and notification deep-link routing.
2. **Live QA (`qa` — after clean code review, on `runner_phone` API 37 16 KB AVD only; `runner_fold` stays deferred to M5):**
   - Ask the mission operator for `script/qa-lock` and `Runner Smoke Dev.app` per `docs/tests/README.md` before touching dev Runner.
   - Verify on `runner_phone` (`emulator-5554`): open a live mission in `MissionScreen`; Markdown feed rendering (fenced code + `Copy`, table, headings, links); docked Ask card reply; Recipient Picker (`Crew` vs `@agent`) + post; Mission View Switcher switching `Feed` ↔ in-place live Agent Terminal (preserving scrollback/draft + `needs_you` indicator); Background & Alerts settings + Keep-Alive ongoing notification surviving app backgrounding + `Disconnect` action; background local notification on `needs_you` / mission event + tap deep-linking straight to that destination; `make release` APK verification.
   - Save QA record at `docs/tests/runs/4-m4-missions-keepalive-emu.md` and redacted screenshots under `/tmp/runner-android-qa-m4/`.

## 5. Handoffs & Authorization

- **Crew:** `neon trio` (`coder` implements + runs `make verify` & `make release`; `reviewer` critiques frozen local commit snapshots; `qa` validates live on `runner_phone`).
- **Authorized:** Local commits for frozen review snapshots on `feat/4-m4-missions-keepalive-release`, plus — ONLY AFTER clean code review AND clean live QA verdict — push `feat/4-m4-missions-keepalive-release` and open a GitHub PR referencing `Fixes #4` with `make verify` + `make release` output, QA verdict, and evidence paths (keep brief and QA record on the branch; fold any brief-only commit cleanly).
- **Do NOT merge** the PR; stop once the PR is open and verified.
