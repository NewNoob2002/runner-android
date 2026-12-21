# Fix: Runner Hub Client Credential Prefix (`rcc_`) & Android Adaptive App Icon

## 1. Starting point

- **Branch / base:** `fix/client-cred-and-app-icon` from `origin/main` (`b7427cc`), worktree `.worktrees/fix-client-cred-and-app-icon` (root checkout stays on `main`; no sibling missions).
- **Goal:** Fix three issues discovered during live physical-device testing: (1) Hub sign-in approval rejects real `rcc_` client credentials with `"Could not check approval status"`, (2) the Android APK is missing Runner's launcher icon (`android:icon` / `android:roundIcon` and adaptive/legacy mipmaps), and (3) the terminal keyboard bar's default key line-up, key icons, and `...` More icon look poor and misaligned.

## 2. Outcome

### Deliverables

1. **Accept and redact `rcc_` client credentials (`models/Identity.kt`, `services/account/AccountService.kt`, tests):**
   - **Root cause:** Runner Hub issues client enrollment credentials prefixed with `rcc_` (47 chars total: `"rcc_"` + 43 URL-safe base64 characters `[A-Za-z0-9_-]`), while host credentials use `rhc_`. `SecretRedactor.isValidCredential()` only accepts `rhc_`, causing `AccountService.pollEnrollment()` to fail with `HubRpcException("protocol", "Invalid client credential returned.")` upon approval, and `SecretRedactor.redact()` only redacts `rhc_` tokens.
   - Update `SecretRedactor.isValidCredential(value)` to accept both `rcc_` and `rhc_` 47-character credentials (and add `isValidClientCredential(value)` if helpful, ensuring `AccountService.pollEnrollment()` accepts `rcc_` client credentials cleanly while continuing to reject malformed/empty tokens). Also check whether any other client sign-in / host-directory / relay path assumes `rhc_` and ensure `rcc_` works end-to-end across `AccountService`, `AccountStore`, `AndroidKeystoreSecretStore`, `RelayRoute`, and `Hosts`.
   - Update `SecretRedactor.redact(value)` so both `rcc_...` and `rhc_...` tokens are redacted (alongside `runner://pair?...k=...` secrets) and never leak into error messages, logs, or UI strings.
   - Update client enrollment tests (`AccountStoreTest.kt`, `PairingLinkTest.kt`, etc.) to use realistic `rcc_` client credentials and add explicit regression tests verifying `rcc_` approval succeeds, `rcc_` tokens are redacted, and malformed credentials are still rejected.

2. **Add Runner's official Android Adaptive App Icon (`AndroidManifest.xml`, `app/src/main/res/mipmap-*/`, `app/src/main/res/drawable/ic_launcher_*.xml`):**
   - Reference the official public Runner icon artwork in `../../../runner/assets/icon.png` and `BRAND_MARK` geometry in `../../../runner/crates/runner-app/src/assets.rs` (3 trailing `#00FF9C` rounded chevrons at `0.28`, `0.55`, `1.0` opacity on a dark obsidian-emerald canvas).
   - Declare `android:icon="@mipmap/ic_launcher"` and `android:roundIcon="@mipmap/ic_launcher_round"` on `<application>` in `app/src/main/AndroidManifest.xml`.
   - Add API 26+ adaptive icon definitions in `app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml` and `ic_launcher_round.xml` using:
     - `@drawable/ic_launcher_background`: full-bleed dark obsidian-emerald gradient (`#08100C` / subtle `#00FF9C` radial glow matching `../../../runner/assets/icon.png` with zero transparent corners so squircle, circle, and teardrop launcher masks fill cleanly edge-to-edge).
     - `@drawable/ic_launcher_foreground`: official Runner triple-chevron trail vector sized strictly inside Android's `66/108 dp` adaptive icon safe zone so launcher masks never clip the artwork.
     - `<monochrome android:drawable="@drawable/ic_launcher_monochrome" />`: clean monochrome triple-chevron vector for Android 13+ Material You themed icons.
   - Generate legacy/fallback raster PNGs (`mipmap-{mdpi,hdpi,xhdpi,xxhdpi,xxxhdpi}/ic_launcher.png` and `ic_launcher_round.png`, full-bleed square & circular variants matching the adaptive artwork) so Android Lint, package installers, and older previews render Runner's icon cleanly with zero warnings.

3. **Polish terminal keyboard bar defaults, vector icons & optical alignment (`InputChrome.kt`, `RunnerIcons.kt`, `PreferencesStore.kt`, `TerminalScreen.kt`, `TerminalSettingsScreen.kt`):**
   - **Fix `...` More icon & key icon alignment:** Replace Unicode text `"•••"` and fallback Unicode symbols (`⇥`, `↵`, `↑`, `↓`, `←`, `→`) and misused `RunnerIcons.Copy` with uniform, stroke-matched `18.dp` Lucide vector icons in `RunnerIcons.kt`: `MoreHoriz` (3 horizontal dots centered at `y=12`), `Tab` (`ArrowRightToLine`), `ShiftTab` (`ArrowLeftToLine`), `Return` (`CornerDownLeft`), `ArrowUp`/`ArrowDown`/`ArrowLeft`/`ArrowRight`, and `Clipboard` (for `paste`).
   - **Fix optical center alignment across the entire `KeyBar`:** Add `verticalAlignment = Alignment.CenterVertically` on the inner scrollable key `Row`, make every key cell a uniform `38.dp` height (`defaultMinSize(minWidth = 36.dp)`), and render text keys (`esc`, `^C`, `^D`, `ctrl`, `alt`, `|`, `/`, `@`, `^R`, `~`, etc.) with `PlatformTextStyle(includeFontPadding = false)`, `FontWeight.Medium`, `lineHeight = 16.sp`, `maxLines = 1`, `softWrap = false` so icons and labels sit on the exact same horizontal center line in both floating capsule and docked modes.
   - **Fix default key line-up & first-class `ctrl` / `alt` modifier keys:** Update defaults in `PreferencesStore.kt` to `DEFAULT_AGENT_KEY_ROW = listOf("esc", "^C", "ctrl", "tab", "paste", "return")` and `DEFAULT_SHELL_KEY_ROW = listOf("tab", "ctrl", "alt", "^C", "^D", "|")` (replacing obscure `"^I"`). Support `"ctrl"` and `"alt"` directly on `KeyBar` as sticky modifier toggles (`onToggle(CTRL)` / `onToggle(ALT)`) with `colors.accent` + `colors.accentTint` armed pill styling. Support `"|"`, `"/"`, `"@"`, `"^R"`, `"~"`, `"shiftTab"` (`TerminalKey.Tab` with `mods or SHIFT`) in `ALL_KEY_BAR_TOKENS`, `TerminalScreen.press(token)`, `KeyBar` More menu, and `TerminalSettingsScreen` (also remove stale `"(used by the M3 live terminal)"` copy). Preserve backward compatibility in `PreferencesStore.normalizeKeyRow` for legacy saved tokens (mapping `"^I"` to `"tab"` and keeping `up`/`down`/`left`/`right`/`^Z`/`^L` valid).

### Exclusions

- No changes to wire protocol, terminal behavior, or M5 foldable layouts; no new dependencies.
- No private repository names, local `/Users/` paths, or secrets in any file, test, or QA record.

## 3. Read first

- `AGENTS.md`, `docs/tests/README.md`
- `app/src/main/java/com/wycstudios/runner/android/models/Identity.kt`
- `app/src/main/java/com/wycstudios/runner/android/services/account/AccountService.kt`
- `app/src/main/java/com/wycstudios/runner/android/stores/AccountStore.kt`
- `app/src/main/AndroidManifest.xml`
- `../../../runner/assets/icon.png`, `../../../runner/crates/runner-app/src/assets.rs` (`BRAND_MARK`)
- `app/src/main/java/com/wycstudios/runner/android/ui/terminal/InputChrome.kt`, `TerminalScreen.kt`, `ui/components/RunnerIcons.kt`, `stores/PreferencesStore.kt`, `ui/settings/TerminalSettingsScreen.kt`
- `app/src/test/java/com/wycstudios/runner/android/models/PairingLinkTest.kt`, `app/src/test/java/com/wycstudios/runner/android/stores/AccountStoreTest.kt`

## 4. Checks

1. **Automated (`coder`):** `make verify` (`assembleDebug`, `testDebugUnitTest`, `lintDebug`) and `make release` pass with 0 errors and 0 new icon lint warnings. Add JVM unit tests verifying `rcc_` client credential validation & approval in `AccountService`/`AccountStore`, `SecretRedactor.redact` covering both `rcc_` and `rhc_`, malformed token rejection, updated default Agent/Shell key rows + legacy `"^I"` migration, and `shiftTab` / punctuation (`|`, `/`, `@`, `~`) / `^R` key encoding.
2. **Live QA (`qa` — after clean review, on `runner_phone` API 37 AVD via `make emu`):**
   - Verify on `runner_phone`:
     1. **Hub sign-in against default production Hub (`https://runner.yeelinks.com.cn`) via Chrome:** Do NOT use a disposable local stub/relay server. Use the default `https://runner.yeelinks.com.cn` origin in `HubSignInScreen`, tap **Continue in browser** to open Chrome Custom Tab, and if emulator Chrome is not signed in, send `ask_human` with the displayed `userCode` so the maintainer can approve it from their browser (matching the live Hub approval flow). Verify real `rcc_` approval completes cleanly without `"Could not check approval status"`, shows signed-in Account + synced Computers/Sessions, and signs out cleanly (redacting codes, credentials, and account identifiers from docs/screenshots).
     2. **Runner app icon:** Verify `aapt2 dump badging` reports the new adaptive `ic_launcher` resource, and capture visual screenshots of Runner's app icon on the emulator launcher/app drawer, recent apps switcher, and App Info screen confirming the Runner triple-chevron dark icon fills the mask cleanly without clipping or falling back to the generic Android robot icon.
     3. **Terminal keyboard bar defaults, icons & alignment:** Open both an Agent session and a Shell session (or inspect floating capsule + docked IME bar in Runner Dark and Runner Light, plus Terminal Settings → Terminal key rows). Verify default Agent row (`esc`, `^C`, `ctrl`, `tab`, `paste`, `return`) and default Shell row (`tab`, `ctrl`, `alt`, `^C`, `^D`, `|`), crisp vector icons (`tab`, `paste`, `return`, `MoreHoriz` `...`), single horizontal center line across all keys and buttons, and tapping `ctrl` / `alt` arms the pill highlight cleanly. (If testing on a live dev Runner session, ask the operator for `script/qa-lock` and `Runner Smoke Dev.app` first.)
   - Save QA record at `docs/tests/runs/fix-client-cred-and-app-icon-emu.md` and redacted screenshots under `/tmp/runner-android-qa-icon-cred/`.

## 5. Handoffs & Authorization

- **Crew:** `neon trio` (`coder` implements + `make verify` & `make release`; `reviewer` critiques the uncommitted candidate and names required live checks; `qa` validates that exact candidate on `runner_phone`).
- **Authorization:** Work inside `.worktrees/fix-client-cred-and-app-icon` only. **Do NOT commit, push, open a PR, or run `make device`** — keep changes uncommitted after clean review and passing emulator QA so the maintainer can verify on their physical device and authorize merge.
