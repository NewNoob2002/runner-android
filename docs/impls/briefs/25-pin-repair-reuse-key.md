# Brief: #25 — Reuse saved client key during Relay PIN re-pairing

## 1. Starting point

- **Issue:** [#25](https://github.com/yicheng47/runner-android/issues/25) (`bug`, `P2`, `agent-ready`, `backlog`)
- **Branch:** `fix/25-pin-repair-reuse-key` from `origin/main` (`01ef5c2`)
- **Worktree:** `.worktrees/fix-25-pin-repair-reuse-key` (root checkout stays on `main`; no sibling worktrees active)
- **Public repo hygiene:** Keep the brief, code, tests, and QA run record free of private repo names, absolute home-directory paths, hosted service internals, personal handles, live codes, and credentials.

## 2. Outcome

Re-pairing an already-paired computer via 6-digit Relay PIN (`Hosts.pairWithRelayPin`, including **Re-pair with 6-digit PIN** on `ComputerDetailScreen`) currently generates a brand-new `X25519KeyPair` unconditionally and does so after `closeActiveClientLocked()`. Because desktop `Trust::record_paired` keys incoming trusted devices by client public-key fingerprint, completing a Relay PIN re-pair while the previous key is still trusted leaves the old key stranded as a duplicate device row on desktop.

### Desired behavior & acceptance criteria

1. **Reuse saved client keypair in `Hosts.pairWithRelayPin`:** Match `Hosts.pairWithLink` by loading `secretStore.getHostKeys(fingerprint)?.clientKeyPair() ?: X25519KeyPair.generate()` so re-pairing an already-paired or host-revoked computer sends the same X25519 static public key and desktop updates the existing trusted device entry in place.
2. **Load keys before disconnecting:** Read `secretStore.getHostKeys(fingerprint)` before calling `closeActiveClientLocked()`. If `SecretStoreException` is thrown, fail fast without tearing down the currently active host connection and without fabricating a replacement key.
3. **Consistent corrupt-key handling:** Check how `pairWithLink` and `pairWithRelayPin` handle a corrupt stored `PairedHostKeys.clientPrivateKeyBase64` (`IllegalStateException` from `clientKeyPair()`). Either keep behavior cleanly aligned with `pairWithLink` or recover consistently across both paths without ever swallowing `SecretStoreException` (Keystore/IO unavailability must still fail fast).
4. **Fresh pairing, failure, and cancellation preserved:** First-time Relay PIN pairing with no saved keys still generates a fresh `X25519KeyPair`. Failed or cancelled PIN re-pairing zeroizes the in-memory key copy without deleting or mutating the saved `SecretStore` entry and restores the previous active host cleanly. Existing saved LAN/Tailscale endpoints, `pairedAt`, and route policies remain preserved.

### Exclusions

- No UI redesign or copy changes to `ComputerDetailScreen` or `PairWithPinScreen`.
- No desktop (`yicheng47/runner`) or iOS changes.
- No migration or retroactive cleanup of previously stranded desktop trust entries.

## 3. Read first

- `AGENTS.md` and `docs/tests/README.md`
- `app/src/main/java/com/wycstudios/runner/android/stores/Hosts.kt` — compare `pairWithLink` (~line 769) and `pairWithRelayPin` (~line 874)
- `app/src/main/java/com/wycstudios/runner/android/services/keystore/SecretStore.kt` — `PairedHostKeys.clientKeyPair()` and `SecretStoreException`
- `app/src/main/java/com/wycstudios/runner/android/services/keystore/AndroidKeystoreSecretStore.kt` — vault failure semantics
- `app/src/main/java/com/wycstudios/runner/android/ui/computers/ComputerDetailScreen.kt` — **Re-pair with 6-digit PIN** and revoked **Re-pair with PIN** entry points
- `app/src/test/java/com/wycstudios/runner/android/ui/computers/RouteControlStateTest.kt` and `app/src/test/java/com/wycstudios/runner/android/stores/ReviewRegressionTest.kt` — existing pairing/re-pairing regression suites

## 4. Checks

1. **Automated (`coder`):**
   - Add focused JVM regressions testing: (a) `pairWithRelayPin` on an already-paired host reuses the existing static client public key (host sees identical key and `SecretStore` retains it); (b) `pairWithRelayPin` after `HostConnectionState.Revoked` (`unknownDevice`) reuses the preserved key and reconnects cleanly; (c) first-time `pairWithRelayPin` generates a fresh keypair; (d) `SecretStoreException` fails fast before closing the active client; and (e) failed/cancelled PIN re-pair preserves saved keys and restores the previous active host.
   - Run `make verify` in `.worktrees/fix-25-pin-repair-reuse-key` (Debug build, JVM unit tests, Android Lint) and ensure zero failures or warnings.
2. **Code review (`reviewer`):**
   - Inspect the frozen uncommitted diff (exact base revision + patch SHA-256) before QA. Confirm `pairWithRelayPin` and `pairWithLink` parity, key zeroization, `SecretStoreException` ordering, test coverage, and public-doc hygiene, and name the exact live QA checks to run.
3. **Live QA (`qa` — after clean review, on `runner_phone` API 37 AVD):**
   - Launch `runner_phone` through the [emulator app bundle setup](../../tests/README.md#built-in-computer-use-on-macos) and install the exact reviewed Debug APK with `make emu DEVICE=<emulator-serial>` (verifying APK SHA-256).
   - Ask the mission operator to provide the shared dev Runner under `script/qa-lock` per [Shared dev Runner](../../tests/README.md#shared-dev-runner) before launching or touching dev Runner; use the real hosted Hub test account per [Hosted Hub sign-in QA](../../tests/README.md#hosted-hub-sign-in-qa) (never a local Hub stub).
   - Verify end-to-end: (a) pair the Android emulator with the dev Runner host (e.g., via QR/link or PIN) and note the Android device's single entry and fingerprint on dev Runner; (b) open `ComputerDetailScreen` on Android and run **Re-pair with 6-digit PIN** over Relay, confirming dev Runner still has **one** Android device entry with the **exact same** fingerprint (no duplicate row) and live sessions/routes still work; (c) optionally verify revoked → **Re-pair with PIN** reconnects in place without leaving extra entries.
   - Clean up QA test enrollments, pairings, and sessions on teardown; sign out of disposable Hub enrollments; leave installed Runner and pre-existing dev sessions untouched.
   - Record results in `docs/tests/runs/25-pin-repair-reuse-key-emu.md` (redacted, public-safe) and keep screenshots under `/tmp/runner-android-qa-25/`.

## 5. Handoffs & Authorization

- **Crew:** `astra-trio` (`coder` implements and runs `make verify`, `reviewer` reviews the frozen candidate, `qa` executes live emulator checks on the reviewed candidate). Exchange exact base commit, frozen uncommitted patch SHA-256, file manifest, and reviewed Debug APK SHA-256 through Runner messages.
- **Authorization:** Authorized for local edits, automated checks, code review, and live emulator QA inside `.worktrees/fix-25-pin-repair-reuse-key`. **Stop after local validation and clean QA handoff.** No `git commit`, `git push`, PR creation, merges, tags, releases, or physical-device (`make device`) installs until the maintainer authorizes them.
