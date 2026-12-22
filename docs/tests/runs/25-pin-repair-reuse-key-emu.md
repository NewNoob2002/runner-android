# #25 Relay PIN re-pairing emulator QA

## 2026-12-22 · Reviewed candidate

**Passed. NO REMAINING MUST-FIX QA ISSUES for #25.** The already-trusted phone reused its exact client fingerprint over Relay. Its saved route settings and live shell survived re-pairing. The optional access-revoked recovery also passed.

### Candidate and environment

- Branch `fix/25-pin-repair-reuse-key`, base `01ef5c2450c42a1213968563aeacfc4d2731bc5e`. Frozen uncommitted patch SHA-256 `bea3ffef9b3fbbeb8b5baa8b2caa660401194669eb6e0b5b0567883bc893d410`. Verified the file manifest and reverse-checked the patch.
- Ran `make emu DEVICE=emulator-5560`. The Debug APK on disk and the installed APK matched SHA-256 `908c30eb3198d2716797afc91eb30ede2917b5df1e9abbc1aa02becde6fae046`.
- Used the portrait `runner_phone` API 37 AVD through the disposable macOS emulator bundle with a fresh writable data directory. The first install attempt happened while Android was still booting and failed. The retry succeeded. The default AVD contained an existing Runner profile, so the live checks used a separate clean data directory.
- The operator provided macOS dev Runner 0.22.2 under the shared QA lock. Verified the dev daemon PID and development socket. Approved the disposable enrollment in Chrome against the hosted Hub after matching its one-time code. Set a disposable Relay PIN on the dev host with the operator's authorization. Native desktop control timed out on the first confirmation attempt. Reconnected native control and configured a fresh disposable value before testing Android. The dev host's disposable PIN remains configured as authorized.
- Evidence below is relative to `/tmp/runner-android-qa-25/`. Trust snapshots stayed local. Comparison files record counts and equality without publishing the fingerprint.

### Results

| Result | Check | Observed behavior and evidence |
| --- | --- | --- |
| Failed | Android-initiated terminal setup before PIN | **Projects → + → New terminal → Folder** and **Start** with the default folder reported **The folder on the host is unavailable**. This occurred before PIN re-pairing. No separate baseline comparison established the cause. A desktop-created shell supplied the session continuity fixture. `folder-picker-redacted.png`. |
| Passed | Fresh pairing and original trust entry | Confirmed the host fingerprint from a one-time pairing link, granted local network access, and connected over LAN. Dev Runner listed exactly one new phone trust entry relative to baseline. Android opened the desktop-created shell, displayed its process marker, and ran `pwd` through the on-screen keyboard. `routes-before.png`, `terminal-before.png`. |
| Passed | Existing trusted phone re-pairs over Relay | Opened computer details → **Re-pair with 6-digit PIN** while the phone's original trust entry was active over LAN. Entered the dev PIN and returned to computer details connected over Relay. The dev CLI reported one run-owned phone entry before and after, the exact same fingerprint and public key, and the same trust pairing timestamp. The full trust fingerprint set also matched before and after. `pin-entry.png`, `routes-after-relay.png`, `fingerprint-comparison.json`. |
| Passed | Saved routes and policy survive re-pair | The LAN endpoint and visible Tailscale address matched before and after. Priority stayed LAN → Tailscale → Relay, with the custom Tailscale Off setting preserved. Temporarily disabling Relay on the disposable phone reconnected over the saved LAN route, independently confirmed by the dev CLI. `routes-before.png`, `routes-after-relay.png`, `routes-after-lan.png`. |
| Passed | Same shell responds over Relay | Android reopened the desktop-created shell after PIN re-pairing. The pre-pair process marker and `pwd` response were still visible. A fresh `date` command sent from Android returned output over Relay. `terminal-before.png`, `terminal-after-relay.png`. |
| Passed | Optional access-revoked recovery | Re-enabled Relay, revoked only the QA phone fingerprint, and verified the desktop trust set matched the original baseline. The phone showed **Access revoked**. **Re-pair with PIN** restored one connected Relay entry with the original client fingerprint and public key. `access-revoked.png`, `revoked-recovered.png`, `revoked-fingerprint-comparison.json`. |
| Skipped | Tailscale connection and other form factors | The selected checks covered saved Tailscale settings and live LAN and Relay on the phone AVD. Tailscale was deliberately disabled to exercise a non-default policy. Foldable and physical-device runs are outside the brief. |

### Cleanup

Exited the QA shell from Android and verified that its process ended. Forgot the test pairing on Android and revoked its desktop entry. The dev trust fingerprint set matched baseline. Signed out of the disposable Android enrollment, confirmed **Account-free mode**, and checked that the hosted Hub phone and computer counts returned to baseline. Closed the QA Chrome tab, stopped the disposable emulator, and unregistered its bundle. The operator confirmed that the dev app closed, its bundle was unregistered, and the QA lock was released. `terminal-stopped.png`, `hub-signed-out.png`, `devices-cleanup.json`.
