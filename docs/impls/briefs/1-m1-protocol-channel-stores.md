# M1: Offline Companion Protocol v1, SecureChannel, Keystore, Routes & Stores

## 1. Starting point

- **Milestone:** M1 (+ P4 fixture pin refresh) from [`docs/roadmap.md`](../../roadmap.md).
- **Branch / base:** `feat/m1-protocol-channel-stores` from `origin/main` (`caecf5e`).
- **Worktree:** `.worktrees/feat-m1-protocol-channel-stores` (root checkout stays on `main`; no sibling missions).

## 2. Outcome

Implement the offline-verified Kotlin core layer beneath Compose so M2 can wire single-pane UI directly to `StateFlow` stores and `HostClient` without reworking protocol, crypto, persistence, or ownership.

### Deliverables

1. **P4 fixture refresh (`scripts/copy-companion-fixtures.py`):** Advance pinned desktop commit from `85257749` to `67d820c1` (from local `yicheng47/runner`) to import all current companion v1 golden fixtures (including `PairLink`, `closing_paused`, `attach_resume`, `result_attach_resumed`, `unknown_closing_reason`, and newer optional fields) plus `channel.json` and `cpace-b3.json` into `app/src/test/resources/fixtures/companion/`. Verify via `make fixtures`.
2. **Companion protocol v1 (`models/companion/`):** `kotlinx.serialization` wire models matching `runner-core/src/companion/` (`messages.rs`, `actions.rs`, `overview.rs`, `status.rs`, `mod.rs`): all `ClientMessage` and `HostMessage` variants, padded base64 `TerminalBytes`, Android `hello` (`versions: [1]`, `client: "android"`, `build: BuildConfig.VERSION_NAME`), `Welcome` optional `lan`/`tailscale`/`features`, `Closing`/`ClosingReason`, `ClipboardPush`, optional `cellWidth`/`cellHeight`/`resume`/`precedingChar`/`unfinishedLen`, and forward-compatible handling of unknown JSON fields, enums, sidebar kinds, panes, controllers, closed/closing reasons, error codes, and feed kinds.
3. **Pairing link & identity (`models/`):** 20-hex fingerprint derivation (`SHA-256(raw_public_key)[0..9]` as five 4-char lowercase hex groups) and `runner://pair?v=1&fp=<20-hex>&k=<base64url>` parsing (`n`, `lan`, `ts`, `p`, `r`, `o`), rejecting malformed inputs cleanly.
4. **Encrypted channel (`services/channel/`):** Pure-JVM-testable Kotlin crypto and framing matching `runner-core/src/companion/channel/` byte-for-byte via vetted JVM/Android libraries (e.g. `org.bouncycastle:bcprov-jdk18on` + pure-JVM ristretto255; no native JNI `.so` in M1): `Cpace` (`CPACE-RISTR255-SHA512` draft 21), `Noise_XXpsk3_25519_ChaChaPoly_SHA256` (`runner-pair-v1`, `runner-pair-link-v1`), `Noise_IK_25519_ChaChaPoly_SHA256` (`runner-connect-v1`), 8 frame kinds (`1..8`, 65,536-byte max), channel wrap/unwrap, `part`/`end`/`credit` records (65,518-byte max body, 1 MiB max message, 512 KiB initial credit, 768 KiB in-flight cap, 64 KiB batched return), and `SecureChannel` (`PairMode.pin` `0x03`, `PairMode.link` `0x08` checking decrypted host static key matches `fp` before `pairFinish`, `connect`). Plaintext `reject` never wipes saved keys. Redact secrets/payloads in `toString()`.
5. **Keystore & local directory (`services/keystore/`, `models/`):** `SecretStore` interface with non-backupable Android Keystore implementation (updating `AndroidManifest.xml` backup exclusions) plus JVM test fake for Hub credentials, per-fingerprint X25519 keys, and pinned host keys. `LocalComputerStore` persists `paired-computers.json` atomically (temp + rename) keyed by 20-hex fingerprint with optional Relay `hostId`, `lan`/`tailscale` endpoints, per-route enabled flags, and priority order (`LAN → Tailscale → Relay` default), quarantining corrupt JSON to `.bad`.
6. **Routes, `HostClient`, `AccountStore`, `Hosts`, `HostStore` (`services/connection/`, `services/account/`, `stores/`):**
   - `DirectRoute` (`ws://<host>:<port>/runner/v1/channel`, default `41920`) and `RelayRoute` (`wss://<origin>/relay/client?host=<id>`, subprotocol `runner-client.v1`, Bearer token, `Retry-After`, close codes `4401`/`4404`/`4409`/`4426`/`4429`) via `OkHttp` behind an injectable transport interface.
   - `HostClient`: ordered coroutine owner per active host serializing requests/events, `hello`/`welcome`, sequential route dialing for pairing vs. concurrent reconnect race, higher-route probing, `ping`/`pong` RTT, clean close settle, and `closing` (`paused`, `routeDisabled`) handling.
   - `AccountStore` / `AccountService`: Connect-JSON device-code enrollment (`HostEnrollmentService/StartEnrollment`, `kind = ENROLLMENT_KIND_CLIENT`, `client.platform = "android"`), polling, host directory sync, and rollback-safe `pendingSignOuts` (preserving direct-paired computers). Zero hosted-service calls when signed out.
   - `Hosts`, `HostStore`, `PreferencesStore`, and application-scoped `RunnerApp` container: single active host (`openSessionsHost`), 4-slot bounded standby direct probes (0 Relay probes), verified **Test & Save** manual route probe (`Noise_IK` + `hello`/`welcome` before save), and immutable `StateFlow` projections for overview, catalog, mission feeds, and retained `TerminalSession` state (attachment, replay buffer, credit receipts, unsent draft).

### Exclusions

- No M2 UI screens, navigation, camera QR UI, or theme work (keep `MainActivity` compiling as placeholder).
- No Ghostty VT / NDK (M3) or Foreground Service / notifications (M4).
- No demo modes/fixture servers in production code, and no private-repo or local user-path strings in repo files.
- Keep dependencies minimal, FOSS-friendly, and pinned in `gradle/libs.versions.toml`.

## 3. Read first

- `AGENTS.md`, `docs/arch/arch.md`, `docs/roadmap.md`
- `scripts/copy-companion-fixtures.py`, `gradle/libs.versions.toml`, `app/build.gradle.kts`
- Upstream desktop contract in the local `yicheng47/runner` checkout (`crates/runner-core/src/companion/`).

## 4. Checks

Offline JVM verification via `make verify` (`assembleDebug`, `testDebugUnitTest`, `lintDebug`) with zero real network calls:

- **Golden fixtures:** Decode/encode and forward-compatibility tests over all `67d820c1` companion fixtures + Android `hello`.
- **Crypto & channel:** 100% pass on `cpace-b3.json` and `channel.json`, `PairMode.link` (`0x08`) fingerprint match/mismatch, `Noise_IK` reconnect, plaintext `reject` non-wipe, 512 KiB/768 KiB/64 KiB credit flow control, and 1 MiB reassembly cap.
- **Persistence & stores:** Atomic `paired-computers.json` + `.bad` quarantine, per-fingerprint key retention, `pendingSignOuts` retry, sequential pairing vs. concurrent reconnect race, higher-route upgrade, single-active-host enforcement, 4-slot standby cap (0 Relay), verified **Test & Save**, `closing` transitions, `RelayRoute` close codes (`4401`–`4429`), and `HostStore` state continuity.

## 5. Handoffs

- **Crew:** `neon duo` (`coder` implements + runs `make verify`; `reviewer` critiques frozen snapshots; no live QA needed for M1).
- Report branch, worktree path, frozen snapshot identity, changed files, and exact `make verify` results through Runner messages.

## 6. Authorization

- **Authorized:** Edit files in `.worktrees/feat-m1-protocol-channel-stores`, run `make fixtures` and `make verify`, and iterate `coder` ↔ `reviewer` to clean review.
- **Not yet authorized (stop here unless updated via Runner message):** Do **not** `git commit`, `git push`, open a PR, create GitHub issues, or merge yet. Hand off frozen review snapshots as patch files under `/tmp/m1-review-*.patch` and stop at a clean reviewed working tree unless the operator sends updated commit/PR authorization mid-mission.
