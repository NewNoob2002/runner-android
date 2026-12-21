# M2: Single-Pane Compact Shell — Onboarding, Sessions, Computers & Settings

## 1. Starting point

- **Issue:** `#2` (`https://github.com/yicheng47/runner-android/issues/2`) — milestone `v0.1`.
- **Branch / base:** `feat/2-m2-compact-shell` from `origin/main` (`9e42c81`).
- **Worktree:** `.worktrees/feat-2-m2-compact-shell` (root checkout stays on `main`; no sibling missions).

## 2. Outcome

Replace the placeholder screen in `MainActivity` with the full single-pane Compact Jetpack Compose UI wired directly to M1's `RunnerApp` container (`Hosts`, `HostStore`, `AccountStore`, `PreferencesStore`) so a phone (`412 × 915 dp`, safe down to `360 dp`) or foldable cover screen (`412 × 657 dp`) can pair with a live desktop Runner over LAN/Tailscale or Relay, browse sessions/teams, manage hosts/routes, and customize appearance/terminal settings.

### Deliverables

1. **12 paired dark/light themes & design tokens (`ui/theme/`, `PreferencesStore`):**
   - Extend `AppPreferences` with appearance mode (`Auto` / `Light` / `Dark`), selected theme ID (12 paired dark/light app & terminal themes led by Runner Dark `#1C1D23` / `#24262D` / `#DCDCE0` / `#00FF9C` and Runner Light `#E2E4E9` / `#ECE7DF`), font size, line height, and terminal key-bar preferences (`Agent` / `Shell` rows persisted cleanly for M3).
   - Provide Material 3 tonal surfaces, crisp `1 dp` outlines, edge-to-edge adaptive status/navigation bar styling, and unified vector status glyphs (`working`, `needs_you`, `done`, `stopped`, `error`, `unread`).
2. **Onboarding, QR/link pairing, Hub sign-in & deep links (`ui/onboarding/`, `AndroidManifest.xml`):**
   - Frames `1A` (`qkmzI`), `1B` (`n7zfKq`), `1C` (`lOVcI`), `1D` (`R3AGg`), `1E` (`NWJUg`).
   - Account-free First Launch: Scan `runner://pair` QR code (CameraX + ZXing `core`, FOSS, no Play Services ML Kit; `<uses-feature android:name="android.hardware.camera" android:required="false" />`), paste link, or **Skip for now** into Sessions with an inline pairing guide; handle `runner://pair?...` deep links via `launchMode="singleTop"` + `onNewIntent`.
   - Confirm Link & Fingerprint screen displaying parsed computer name, routes, and 20-hex fingerprint before calling `Hosts.pairWithLink`, plus Relay 6-digit PIN pairing (`1D`), optional Runner Hub sign-in via Chrome Custom Tabs (`androidx.browser:browser`), and in-place revoked-access re-pair (`1E`) preserving saved routes.
3. **Sessions root & navigation (`ui/sessions/`, `ui/navigation/`):**
   - Frames `2A`–`2I` (`NWVS6`, `P6zDPG`, `F2IE6`, `Y7Exb`, `zaUJs`, `B8bO2`, `e5qlf`, `mMChE`, `llgXj`) and `5F` (`bEMqz`).
   - Top-left **View Switcher** (`Projects`, `Active`, `Crews`, `Roles`), top-right whole-host **Search** (`zaUJs`) and **`+` New** menu (`B8bO2`: `New chat`, `New mission`, `New terminal`, `New project…`, and always-available `Scan QR code…`) with working Compose sheets (`e5qlf`, New Mission, New Terminal, New Project with host folder picker via `HostStore` catalog/folders actions).
   - Project cards with role PixelAvatars, worktree/branch subtitles, collapsible linked-mission rollup pills, session context actions (rename/pin/archive/stop/resume), and single-pass search/filter projections (`ui/sessions/` + JVM unit tests).
   - Floating bottom Computer pill (active route + ping RTT) and Settings button that hide during search input and on pushed screens; tapping the Computer pill opens an M3 drag-handle **Host Switcher** bottom sheet (`llgXj`) showing active, standby, and offline computers.
   - Tapping a chat/shell/mission pushes a clean M2 stub destination screen showing live session/mission metadata and back navigation (real Ghostty VT terminal lands in M3; real Markdown Mission Feed lands in M4). Preserve selection and state across configuration changes / Activity recreation (`MainActivity` + `RunnerApp`).
4. **Settings, Computers & Route controls (`ui/settings/`, `ui/computers/`):**
   - Frames `5A`–`5E` (`XWIVl`, `ZGWkW`, `EUAKY`, `cI6YQ`, `w2Ijo`).
   - Settings index (`Account`, `Computers`, `Appearance`, `Terminal`, `Background & Notifications` preview row for M4, `About`, `Help & Feedback`).
   - **Computers** screen (`ZGWkW`): Unified Connection Map (active LAN/Tailscale/Relay route edge, standby dotted edges, adaptive offline tray) + Add Computer / Scan QR actions.
   - **Computer Detail · Routes** (`EUAKY`): read-only numbered priority header, drag-by-handle route priority reordering, independent LAN/Tailscale/Relay switches (including **Turned off**), manual endpoint edit with verified **Test & Save** (calling `Hosts` authenticated probe before persisting), re-pair, and Forget Computer confirmation.
   - **Appearance** (`cI6YQ`) and **Terminal** (`w2Ijo`) preference screens wired to `PreferencesStore`.

### Exclusions

- No Ghostty VT / NDK / real terminal rendering (M3).
- No Markdown Mission Feed / Ask cards / Recipient Picker (M4).
- No Foreground Service keep-alive or notification channels beyond a clean settings entry/toggle state in `PreferencesStore` (M4).
- No unfolded Expanded two-pane foldable layout (deferred to M5; render single-pane Compact cleanly on both phone and foldable cover screens).
- No demo modes or fixture servers in production code, and no private-repo or local user-path strings in repo files.

## 3. Read first

- `AGENTS.md`, `docs/product/vision.md`, `docs/arch/arch.md`, `docs/tests/README.md`
- Landed M1 layer: `RunnerApp.kt`, `MainActivity.kt`, `stores/Hosts.kt`, `stores/HostStore.kt`, `stores/AccountStore.kt`, `stores/PreferencesStore.kt`, `models/PairingLink.kt`, `models/companion/Overview.kt`
- Approved Pencil frames in `runner/android/runner_android.pen` (read via Pencil MCP if available, or follow the exact frame specs in `docs/product/vision.md`): `1A`–`1E`, `2A`–`2I`, `5A`–`5F`.

## 4. Checks

1. **Automated (`coder`):** `make verify` (`assembleDebug`, `testDebugUnitTest`, `lintDebug`) passes with 0 errors. Add JVM unit tests for theme/preference persistence, single-pass Sessions filtering/search/grouping projections, route priority drag/toggle state transitions, and onboarding/deep-link navigation state.
2. **Live QA (`qa` — after clean code review):**
   - Installed AVDs on this Mac: `runner_phone` (`pixel_9`, API 37 16 KB `arm64-v8a`) and `runner_fold` (`pixel_10_pro_fold`, API 37 16 KB `arm64-v8a`). Boot via `~/Library/Android/sdk/emulator/emulator -avd <name>`, install via `make emu DEVICE=<emulator-serial>`.
   - **Shared dev Runner:** Ask the mission operator before touching desktop Runner; wait for operator confirmation that `script/qa-lock` is acquired and dev Runner is online with a direct LAN pairing link.
   - Exercise on `runner_phone` (and posture/cover check on `runner_fold`): First Launch → Skip → inline pairing guide; direct LAN `runner://pair` link pairing + fingerprint verification against dev Runner; live Sessions (`Projects`, `Active`, `Crews`, `Roles`, Search, `+ New` menu/sheet, Host Switcher sheet); Computers Connection Map + Route Detail (toggle/reorder routes, verified Test & Save error vs success); Appearance theme switching (Runner Dark ↔ Runner Light) and rotation/configuration continuity without dropping the live connection.
   - Save QA run record at `docs/tests/runs/2-m2-compact-shell-emu.md` and screenshots under `/tmp/runner-android-qa-m2/` (redacting secrets/pairing links).

## 5. Handoffs & Authorization

- **Crew:** `neon trio` (`coder` implements + runs `make verify`; `reviewer` critiques frozen local commit snapshots; `qa` validates on Android emulators against operator-managed dev Runner).
- **Authorized:** Local commits for frozen review snapshots on `feat/2-m2-compact-shell`, plus — ONLY AFTER clean code review AND clean live QA verdict — push `feat/2-m2-compact-shell` and open a GitHub PR referencing `Fixes #2` with `make verify` output, QA verdict, and evidence paths (keep `docs/impls/briefs/2-m2-compact-shell.md` and `docs/tests/runs/2-m2-compact-shell-emu.md` on the branch; fold any brief-only commit cleanly).
- **Do NOT merge** the PR; stop once the PR is open and verified.
