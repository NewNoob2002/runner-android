# Runner Android roadmap

Updated 2026-12-22. During the MVP this document sets the build order and tracks upstream prerequisites and foundation decisions. Features and bugs are tracked as GitHub issues via the `feature` and `bug` skills; detailed specs are written in [`features/`](features/README.md) when development starts.

Runner desktop (`yicheng47/runner`, public MIT) owns `runnerd`, direct listener, pairing, encryption, and companion protocol v1. The optional hosted relay service owns account enrollment, the host directory, and cloud relay fallback. This repository (`yicheng47/runner-android`, public AGPLv3) owns the native Kotlin + Jetpack Compose Android client, shipping single-pane Compact phones and foldable cover screens first, followed by unfolded foldable/tablet split layouts.

**Native Android is a project requirement.** Kotlin and Jetpack Compose own the application (no cross-platform app framework), Kotlin owns the companion protocol and encrypted channel, and Ghostty VT drives terminal state with a native Android rendering surface. See [architecture](arch/arch.md) for the agreed boundaries.

## Release status

[Runner Android v0.1.1](https://github.com/yicheng47/runner-android/releases/tag/v0.1.1) is the current signed GitHub release, building on [v0.1.0](https://github.com/yicheng47/runner-android/releases/tag/v0.1.0) with in-app GitHub Releases updates and `SHA256SUMS.txt` verification, Live terminal CJK IME composition, and the rolling signed [Nightly](https://github.com/yicheng47/runner-android/releases/tag/nightly) release channel. The APK requires Android 12 or later and supports `arm64-v8a` and `x86_64`. Users on `v0.1.0` upgrade to `v0.1.1` manually once to receive in-app update checks. The [Hub sign-in record](tests/runs/fix-hub-sign-in-return-emu.md) distinguishes the completed desktop approval check from the outstanding same-phone handoff, and the [updater](tests/runs/19-github-releases-update-check-emu.md) and [Nightly](tests/runs/21-nightly-release-channel-emu.md) records retain signed physical-device upgrade checks with the maintainer.

[Sending pictures](https://github.com/yicheng47/runner-android/issues/17) and the M5 unfolded layout remain follow-up work.

## Goals for v0.1 (single-pane daily driver on Android phones & foldable cover screens)

1. **Account-free direct routes + optional Relay:** Pair directly over LAN or Tailscale with `runner://pair` QR codes or links without creating an account, or sign in to Runner Hub for cloud Relay fallback and 6-digit PIN pairing, using a single active host connection with per-computer route switches and a Unified Connection Map.
2. **Full mobile parity with native Android feel:** Single-pane `Sessions` (`Projects`, `Active`, `Crews`, `Roles`, whole-host Search, `+ New`, role avatars, collapsible linked-mission rollup pills, unified Lucide status glyphs, Host Switcher bottom sheet), real TUI terminals (Live + IME Draft, customizable Agent/Shell key rows, Split-Tab Pane Switcher), Markdown Mission Feeds with docked Ask cards and Agent Terminals, and 12 paired dark/light themes.
3. **Android-native continuity & open distribution:** Opt-in Foreground Service keep-alive across app switches, instant local Android notifications for `needs_you` prompts and finished missions, FOSS QR scanning (CameraX + ZXing, no GMS dependency), and signed release APKs distributed directly via GitHub Releases.
4. **Full protocol and security parity:** End-to-end encrypted CPace + `Noise_XXpsk3` (`pair` and `pairLink`) and `Noise_IK` reconnects over companion protocol v1, verified against pinned upstream golden fixtures and deterministic crypto vectors.

## Prerequisites

| # | Dependency | Repo | Scope | Status |
|---|---|---|---|---|
| P1 | Android enrollment | Runner Hub | Android clients can enroll for relay access. Direct pairing needs no account. | Available |
| P2 | Android device identity | `yicheng47/runner` | `DeviceKind::from_client` recognizes both Android and iOS as phones. | Implemented |
| P3 | Android toolchain | Local Mac and Android device | Build and test with JDK 21, SDK 37, the pinned NDK and Zig. Install via ADB. | Verified on Galaxy Z Fold |
| P4 | Companion fixtures | `runner-android` | [Importer](../scripts/copy-companion-fixtures.py) pins desktop `67d820c1` for the current protocol vectors and compatibility cases. | Updated |

## Milestones

| Milestone | Theme | Deliverables | Exit gate |
|---|---|---|---|
| **M0** | **Open-source baseline, design sign-off & upstream wiring** | Public AGPLv3 `runner-android` skeleton (`LICENSE`, synced docs, `make verify`, single-pane Compact design baseline); P2 (`runner`) and P1 (hosted relay) landed. | `make verify` passes cleanly; upstream P2/P1 ready. |
| **M1** | **Offline protocol v1, SecureChannel, Keystore & routes** | Refreshed companion goldens + `PairMode.link` (`0x08`) and `HostMessage.closing`; Kotlin CPace + `Noise_XXpsk3` + `Noise_IK` + 8-kind credit framing; non-backupable Android Keystore + atomic `paired-computers.json`; `DirectRoute` (LAN/Tailscale), `RelayRoute`, `HostClient` (sequential pairing vs. concurrent reconnect race, higher-route probing), `AccountStore` (Chrome Custom Tabs + rollback-safe sign-out), `Hosts` (single active host, 4-slot bounded probes, verified **Test & Save** route edits), and `HostStore`. | 100% of pinned companion goldens, crypto vectors, and route/recovery state-machine tests pass in `make verify` with zero network calls. |
| **M2** | **Single-pane Compact shell: Onboarding, Sessions, Computers & Settings** | 12 paired dark/light themes (Runner Dark `#1C1D23` + Runner Light `#E2E4E9` / `#ECE7DF`); First Launch / Skip / CameraX+ZXing QR & link confirm / Relay 6-digit PIN / in-place Revoked re-pair; Sessions (`Projects`, `Active`, `Crews`, `Roles`, whole-host Search, `+ New` + New Chat/Mission/Terminal/Project sheets, role PixelAvatars, collapsible linked-mission rollup pills, floating Computer pill + M3 Host Switcher sheet + Settings); Settings, Computers (Unified Connection Map + drag-by-handle Route Switches + Route Detail), Appearance, and Terminal prefs. | Live LAN/Tailscale QR pairing (first integration check), Relay PIN pairing, host switching, and route toggling verified against a dev Runner on phone/foldable AVDs and a physical device. |
| **M3** | **Live terminal engine, split panes & input chrome** | Ghostty VT (`libghostty-vt`, 16 KB page-aligned) + evaluated or custom hardware-accelerated native Android rendering surface (`JetBrains Mono` + Nerd Font + CJK fallback, dirty-row redraw, backpressure parse receipts); local `OverScroller` vs. mouse-capture/alt-scroll wheel split; single-row `50 dp` header + Split-Tab Pane Switcher (`Add pane…`); always-live hidden IME input proxy + multiline IME-safe **Draft** composer + customizable Agent/Shell key bar (floating capsule on keyboard-down, docked `44 dp` strip on keyboard-up) + `needs_you` answer row + `Chat stopped` Resume card; debounced `viewport` resize; inline touch selection/copy/paste; clickable `http(s)` & OSC 8 links. | Claude Code, Codex, and plain shells run smoothly on standard phones and Fold 8 cover (`412 × 657 dp`) with clean Chinese/English IME input and zero resize storms. |
| **M4** | **Missions, Android Keep-Alive & signed GitHub Releases APKs** | Virtualized Mission Feed with sender-aligned Markdown (headings, tables, fenced code + `Copy`, inline code, links), docked Ask cards, Mission View Switcher, in-place mounted Agent Terminals, and Crew/`@agent` Recipient Picker; opt-in `ConnectionForegroundService` keep-alive (silent ongoing notification, idle auto-sleep, battery optimization helper, `ConnectivityManager` Wi-Fi ↔ 5G handoff) + local notification shade channels (`needs_you` approval/ask/done deep-linking); release keystore signing + GitHub Actions workflow publishing signed APKs + SHA-256 checksums on `v*` tags. | Daily-driver feature parity on standard phones and Fold 8 cover, 5+ min background app switching without session loss, and repeatable signed APK releases on GitHub. |
| **M5** | **Unfolded Galaxy Z Fold 8 / tablet split cockpit (deferred)** | Pencil design and adaptive `WindowSizeClass` Medium/Expanded implementation: collapsible Sessions sidebar + main stage, side-by-side Mission Feed + live Agent Terminal, side-by-side 2-pane desktop split tabs, seamless fold/unfold continuity, and optional Google Play AAB enrollment using the same durable release signing key. | Smooth folded ↔ unfolded transitions and two-pane cockpit verified on Galaxy Z Fold 8 and foldable AVDs. |

## Foundation decisions

1. **Native architecture (settled 2026-12-19):** Kotlin + Jetpack Compose for the app, Kotlin + vetted crypto libraries for companion protocol v1 and the secure channel, and Ghostty VT (`libghostty-vt`) for terminal state. Evaluate existing maintained Android Ghostty renderers before writing a custom Canvas renderer in M3. See [native libraries](arch/arch.md#7-native-libraries).
2. **Hardware target (settled 2026-11-21):** Standard **Samsung Galaxy Z Fold 8** — 5.5" 16:10 cover display (`412 × 657 dp`, `1972 × 1248` px) for Compact MVP and 7.6" 4:3 inner display (`840 × 630 dp`, `2448 × 1848` px) for M5 Expanded — plus standard Android phones (`412 × 915 dp` baseline, safe down to `360 dp`).
3. **Single-pane first (settled 2026-12-19):** Ship single-pane Compact phones and foldable cover screens cleanly through M4 before designing and building unfolded foldable split layouts in M5.
4. **Open-source distribution (settled 2026-12-19; relicensed AGPLv3 2026-12-21):** Open-source AGPLv3 repository (`yicheng47/runner-android`) distributing signed release APKs directly via GitHub Releases (with optional mirrors for fast downloads in mainland China) and a durable release keystore compatible with future Google Play App Signing (AAB).
5. **First integration route (settled 2026-12-19):** Prove a direct LAN `runner://pair` session first so live testing works before Hub Android enrollment (P1) lands, while supporting LAN, Tailscale, and Relay under one per-fingerprint route model.

## Non-goals for v0.1

- Structured chat transcript parsing (terminals remain real TUIs; only mission feeds are structured).
- Role or crew editing on Android (desktop owns configuration).
- One-tap approval protocol (`approve`) until desktop hosts advertise it.
- Disconnected remote push notifications via FCM / vendor push gateways (M4 local Foreground Service notifications cover active monitoring first).
- Subscriptions / Google Play Billing.
- Running `runnerd` or local CLI agents on Android itself (strictly a remote companion client).
