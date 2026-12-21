# Runner Android — Product direction

Updated 2026-12-19, aligned with Runner's settled mobile product model (account-free direct LAN/Tailscale pairing + optional Runner Relay, single active open host, View Switcher across Projects/Active/Crews/Roles, role avatars, collapsible linked-mission rollup pills, split-pane tabs, Markdown mission feeds, and 12 paired themes) with native Android ergonomics and deferred unfolded foldable support.

## What it is

Runner Android is the open-source native Android companion to [Runner](https://github.com/yicheng47/runner). It connects directly over your local network or Tailscale (with no account required) or optionally over Runner Relay so you can check on active sessions, answer a crew's ask, message a mission, launch chats/missions/shells/projects, and type directly into any session's real terminal.

Stage 1 is TUI only: direct chats, mission agents, and plain shells open as live terminals rather than parsed chat bubbles. Mission feeds are structured Markdown event streams with docked ask cards, tables, fenced code blocks with one-tap copy, and targeted replies.

## Phased adaptive layout: Compact first, Expanded next

Runner Android ships one adaptive Kotlin + Compose app driven by `WindowSizeClass` and Jetpack `WindowManager` folding posture.

### Compact mode (MVP — standard Android phones + Fold 8 5.5" 16:10 cover screen)

Compact mode targets standard tall Android phones (`412 × 915 dp` baseline, safe down to `360 dp`) and foldable cover displays led by the standard Galaxy Z Fold 8 cover (`412 × 657 dp`, 5.5" 16:10):

- **First launch & pairing:** Account-free direct pairing over LAN or Tailscale by scanning a `runner://pair` QR code or pasting a pairing link, **Skip for now** into Sessions with an inline pairing guide, or optional Runner Hub sign-in for Relay 6-digit PIN pairing. Revoked devices re-pair in place without losing saved routes.
- **Sessions (root):** One active open computer at a time with a top-left **View Switcher** (`Projects`, `Active`, `Crews`, `Roles`), top-right whole-host **Search** and **`+` New** menu (`New chat`, `New mission`, `New terminal`, `New project…`, and always-available `Scan QR code…`), role PixelAvatars, worktree/branch subtitles, collapsible linked-mission rollup pills, and unified Lucide status glyphs.
- **Floating bottom controls:** Computer switcher pill (showing active route + latency) and Settings button at the bottom of Sessions, hiding during search/filter input and on pushed screens. Tapping the computer pill opens an M3 drag-handle bottom sheet showing active, standby, and offline computers.
- **Terminal & split-pane flows:** Pushing a chat, shell, or split tab opens a live terminal with a compact single-row `50 dp` header (role avatar/mark, title, split-tab pane switcher with `Add pane…`, status glyph), keyboard down on open, always-live input + multiline IME-safe **Draft** composer for Chinese/English & long prompts, customizable Agent/Shell key bar (floating capsule when keyboard is down, docked `44 dp` strip above Gboard/Samsung Keyboard when raised), `needs_you` answer keys (`↑ ↓ ↵ esc`), and `Chat stopped` Resume overlay.
- **Mission flows:** Single-row header with Mission View Switcher (`Feed` + each crew agent with avatar and status glyph) and other-view `needs_you` dot, sender-aligned Markdown feed (tables, links, fenced code + `Copy`), docked ask cards, recipient picker (`Crew` or `@agent`), and in-place mounted Agent Terminals.
- **Settings & Computers:** Account, **Computers** with Unified Connection Map (active LAN/Tailscale/Relay route, standby dotted edges, adaptive offline tray) and per-computer **Route Switches** (read-only numbered priority header, drag-by-handle reordering, independent switches including **Turned off**, verified **Test & Save** manual edits), **Appearance** (Auto/Light/Dark + 12 paired dark/light app & terminal themes including Runner Light), **Terminal** preferences, **Background & Notifications** (Android keep-alive & local alerts), About, and Help & Feedback.

### Expanded mode (deferred post-MVP — Galaxy Z Fold 8 7.6" 4:3 inner display + tablets)

Once single-pane Compact is proven as a daily driver, unfolding a Galaxy Z Fold 8 (`840 × 630 dp`, 4:3) or tablet expands the same app into a two-pane cockpit:

- Collapsible Sessions sidebar alongside the live Terminal or Mission stage.
- Side-by-side Mission Feed + live Agent Terminal and 2-pane desktop split tabs.
- Seamless fold/unfold continuity keeping sockets, encrypted channels, terminal scrollback, and unsent compose drafts intact while debouncing host `viewport` resizes.

## Connection & routing model

1. **Direct routes (LAN & Tailscale, account-free):** Pair via `runner://pair` QR code or link (`PairMode.link`), verify the host's 20-hex fingerprint, and connect directly over encrypted WebSockets with zero cloud dependency.
2. **Hosted Relay (optional):** Sign in via Runner Hub device-code approval in Chrome Custom Tabs to list account computers and enable Runner Relay fallback + 6-digit PIN pairing. Signing out preserves paired direct computers.
3. **Single active host:** Only the open computer keeps a persistent `HostClient` channel; standby computers use bounded ephemeral direct reachability checks (4 concurrent slots, 0 Relay channels).

## Android-native advantages

- **Foreground Service keep-alive:** Opt-in silent ongoing notification keeps the active host channel and attached terminals warm while switching apps, avoiding mobile background teardown, with configurable idle auto-sleep and battery-optimization guidance.
- **Instant local notifications:** While connected, post native Android notification channels for `needs_you` approvals, mission asks, and finished missions with tap-to-open deep linking into the exact session or mission.
- **Open-source direct APK distribution:** Signed APKs published directly on GitHub Releases (compatible with Obtainium and optional China mirrors), plus future Google Play AAB support using the same release signing key.

## Non-goals for v0.1

Structured session chat transcripts, local `runnerd`/agent execution on Android, role/crew editing, one-tap host `approve` requests (until hosts advertise them), disconnected remote push gateways, and in-app subscriptions.
