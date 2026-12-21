# M3: Live Terminal Engine (`libghostty-vt`), Split Panes & Input Chrome

## 1. Starting point

- **Issue:** `#3` (`https://github.com/yicheng47/runner-android/issues/3`) — milestone `v0.1`.
- **Branch / base:** `feat/3-m3-terminal-engine` from `origin/main` (`544b33c`).
- **Worktree:** `.worktrees/feat-3-m3-terminal-engine` (root checkout stays on `main`; no sibling missions).
- **Local toolchain:** Zig `0.17.1`, Android NDK `29.0.14206865`, local `yicheng47/runner` checkout with vendored `libghostty-vt` `1.0.2` (`vendor/libghostty-vt/`) and OFL `JetBrainsMonoNerdFontMono` fonts (`assets/fonts/`), and API 37 16 KB `arm64-v8a` AVD `runner_phone`.

## 2. Outcome

Replace M2's `SessionStubScreen` with a responsive native Android terminal powered by `libghostty-vt` (`arm64-v8a` + `x86_64`, 16 KB ELF page-aligned) so chats, mission agents, shells, and split tabs run as real live TUIs on phones and foldable cover screens.

### Deliverables

1. **Native `libghostty-vt` + JNI bridge (`terminal/native/`, `scripts/`):**
   - Briefly check whether any maintained Android Ghostty renderer meets remote byte-stream, host-acknowledged grid, and parse-receipt requirements; otherwise integrate `libghostty-vt` `1.0.2` (MIT, matching `yicheng47/runner/vendor/libghostty-vt.vendor.json`) via a reproducible build script/Gradle task producing 16 KB ELF page-aligned (`-z max-page-size=16384`) `arm64-v8a` and `x86_64` `.so` libraries (verified via `llvm-readobj`/`readelf`) plus a thin JNI bridge over `ghostty/vt/terminal.h`, `render.h`, `modes.h`, `key.h`, `mouse.h`, and `paste.h`.
   - Document the renderer decision and reproducible native build in `docs/tech/libghostty-vt.md` (public-safe; no absolute home-directory or private-repo refs).
2. **`TerminalController` & `TerminalEngine` (`terminal/`):**
   - Own per-session VT state above Compose/Activity so rotation and Activity recreation preserve scrollback, cursor, modes, and unsent Compose drafts without reopening the WebSocket or `SecureChannel`.
   - Handle `Snapshot` (`more`, `precedingChar`, `unfinishedLen`, `cellWidth`/`cellHeight`), `Output`, `Resized` (`You`/`Desktop`/`Browser`/`None`), `Closed`, and `ClipboardPush` (OSC 52).
   - Call `HostStore.acknowledgeTerminalParsed(receipt)` **only after** `libghostty-vt` finishes parsing each frame so channel credit tracks real parser completion.
   - **Drop all renderer-generated terminal query replies** so the host remains sole responder.
   - Debounce `viewport` resizes (~200 ms) on grid changes (keyboard/rotation) to prevent resize storms; support `Take control` when read-only.
   - Track terminal modes (`?1`, `?2004`, `?47/?1047/?1049`, `?1007`, mouse `?9/?1000/?1002/?1003` & `?1005/?1006/?1015/?1016`) and encode keys, bracketed paste, and mouse/wheel reports cleanly.
3. **Hardware-accelerated native Android renderer (`terminal/view/`):**
   - Native Android `View`/`SurfaceView` Canvas renderer driven by `libghostty-vt` render state (dirty-row redraw, cursor shapes/blink, bold/italic/underline/strikethrough/inverse/256-color/truecolor, wide CJK/emoji cells, all 12 paired palettes from `RunnerPalette.kt`).
   - Bundle OFL `JetBrainsMonoNerdFontMono` (regular/bold/italic/bold-italic + license/notice) with system CJK fallback, honoring `PreferencesStore` font size and line height live.
   - Gestures & interactions: native `OverScroller` scrollback on primary screen / read-only vs. mouse-capture/alt-scroll wheel reports when interactive and captured; touch selection + copy/paste; clickable `http(s)` and OSC 8 hyperlinks.
4. **Terminal screen, Split-Tab Pane Switcher & Input Chrome (`ui/terminal/`, `RunnerShell.kt`):**
   - Frames `3A` (`jbtP8`), `3B` (`MBez4`), `3C` (`egqlJ`), `3D` (`Xw5zS`), `3E` (`C77RC`), `3F` (`ZuW4c`).
   - Compact `50 dp` header: back, role PixelAvatar/shell icon, title, Split-Tab Pane Switcher pill/sheet (`egqlJ`, switching panes and `Add pane…`), status glyph, and overflow menu (`Take control`, `Rename`, `Stop`/`Resume`, `Close`).
   - Opens **keyboard down**; tapping terminal focuses a hidden IME-safe input proxy for **Live** typing (ASCII/UTF-8, Enter, Backspace, hardware keys).
   - **Draft** mode (`Xw5zS`): multiline IME-safe composer above the soft keyboard (`Pastes as one block, then Return`, bracketed paste when `?2004` active, preserved across rotation) for Chinese/English IME and long prompts.
   - Customizable **Agent / Shell key bar** wired to `PreferencesStore`: floating capsule when keyboard is down (`jbtP8`), docked `44 dp` strip above soft keyboard when raised (`ZuW4c`), sticky `Ctrl`/`Alt`, and `needs_you` quick-answer row (`↑ ↓ ↵ esc`, `MBez4`).
   - **`Chat stopped` / ended overlay (`C77RC`):** `Resume` for stopped chats; truthful ended state (`Back`) for exited shells.
   - Replace `Destination.SessionStub` in `RunnerShell.kt` with `TerminalScreen` (keep `Destination.MissionStub` for M4, allowing mission agents to push into `TerminalScreen`).

### Exclusions

- No Markdown Mission Feed / Ask cards / Recipient Picker (M4), Foreground Service / notifications (M4), or unfolded Fold 8 side-by-side split layout (M5).
- No demo modes/fixture servers in production code, and no private-repo or absolute home-directory strings in repo files.

## 3. Read first

- `AGENTS.md`, `docs/arch/arch.md` (§6–§7), `docs/product/vision.md`, `docs/tests/README.md`
- Landed files: `stores/HostStore.kt`, `stores/PreferencesStore.kt`, `ui/RunnerShell.kt`, `ui/sessions/DestinationStubs.kt`, `ui/theme/RunnerPalette.kt`, `ui/settings/TerminalSettingsScreen.kt`
- Local public `yicheng47/runner`: `vendor/libghostty-vt/`, `crates/runner-terminal/src/vt/`, `assets/fonts/`
- Approved Pencil frames (`runner/android/runner_android.pen`): `3A`–`3F` (`jbtP8`, `MBez4`, `egqlJ`, `Xw5zS`, `C77RC`, `ZuW4c`).

## 4. Checks

1. **Automated (`coder`):** `make verify` passes with 0 errors; confirm 16 KB ELF alignment (`p_align >= 0x4000`) on built `.so` files. Add JVM unit tests for VT mode/input/paste/wheel encoding, debounced resize, parse-receipt credit release ordering, dropped query replies, split-tab pane switching, Draft persistence, and stopped/ended overlays.
2. **Live QA (`qa` — after clean code review, on `runner_phone` API 37 16 KB AVD only; `runner_fold` stays deferred to M5):**
   - Ask the mission operator for `script/qa-lock` and `Runner Smoke Dev.app` per `docs/tests/README.md` before touching dev Runner (`runner_phone` already carries M2 pairing, or re-pair via the smoke wrapper).
   - Verify on `runner_phone` (`emulator-5554`): 16 KB native library load without crash; live `zsh` ANSI colors/scrollback + full-screen TUI (`less`/`vi`) scrollback vs. alt-scroll; Live typing + key bar (`Ctrl+C`, `Tab`, `Esc`, arrows) + multiline **Draft** send (with Chinese UTF-8); split-tab pane switch + `Add pane…`; debounced resize across keyboard & rotation without dropping connection; selection/copy + clickable URL; Stop → ended / Resume flow.
   - Save QA record at `docs/tests/runs/3-m3-terminal-engine-emu.md` and redacted screenshots under `/tmp/runner-android-qa-m3/`.

## 5. Handoffs & Authorization

- **Crew:** `astra-trio` (`coder` implements + runs `make verify`; `reviewer` critiques frozen local commit snapshots; `qa` validates live on `runner_phone`).
- **Authorized:** Local commits for frozen review snapshots on `feat/3-m3-terminal-engine`, plus — ONLY AFTER clean code review AND clean live QA verdict — push `feat/3-m3-terminal-engine` and open a GitHub PR referencing `Fixes #3` with `make verify` output, QA verdict, and evidence paths (keep brief, `docs/tech/libghostty-vt.md`, and QA record on the branch; fold any brief-only commit cleanly).
- **Do NOT merge** the PR; stop once the PR is open and verified.
