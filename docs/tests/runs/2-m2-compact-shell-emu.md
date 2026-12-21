# Issue #2 — M2 Compact shell emulator QA

## 2026-12-20 · candidate a52d946

QA ran on the clean, reviewed `feat/2-m2-compact-shell` worktree at `a52d946a29d83541d6e74b2e52b3c839f95722b7`. Debug APK SHA-256 `9af1eb10d1226c98be6c1582980441ed5a3ff0c57f1c5758511a761be7443d13`. The coder reported `make verify` passed with 73 JVM tests and zero lint errors.

Both AVDs ran Android 17, API 37, with 16 KB pages. `runner_phone` (Pixel 9, emulator-5554) ran at 1080 × 2424 px and 420 dpi. `runner_fold` (Pixel 10 Pro Fold, emulator-5556) ran with the CLOSED posture at 1080 × 2364 px and 390 dpi. A temporary 1004 × 1602 px override exercised the roughly 412 × 657 dp cover target before restoring the AVD settings.

Booted the installed AVDs with `emulator -avd <name> -port <port> -no-snapshot-save`, installed and launched the same Debug APK with `make emu DEVICE=<serial>`, and drove the Android UI with `adb shell input`, `uiautomator dump`, and `adb exec-out screencap -p`. The first phone install attempt was rejected while Android was booting. The retry succeeded once `sys.boot_completed` was set. Evidence paths in the matrix are relative to `/tmp/runner-android-qa-m2/`.

| Result | Check | Expected and observed | Evidence |
|---|---|---|---|
| Failed | Phone QR camera preview and exit | From First Launch, tap **Skip for now**, open **Scan QR code or paste link**, and grant Camera. Expected a live preview and camera release when returning. The preview stayed black, then displayed **Camera preview unavailable** with `Dynamic range profile cannot be converted to a DynamicRange object: 8192`. Reopening reproduced it. Back returned to the guide. No active camera client was observed in the scanner, so release of an active camera could not be verified. | `phone-camera-open.png`, `phone-camera-unavailable.png`, `phone-camera-exit.png`, `phone-camera-error.log` |
| Passed | Phone onboarding skip | **Skip for now** opened the Sessions guide with local pairing instructions and a reachable scan/paste action. The app relaunched directly to Sessions. | `phone-first-launch.png`, `phone-skip-guide.png` |
| Passed | Malformed warm deep link | Dispatching `runner://pair?v=1` to the already running Android app delivered the intent to its current activity. Sessions showed a dismissible invalid-fingerprint message. | `phone-malformed-link.png` |
| Passed | Runner Dark ↔ Runner Light | In Appearance, switching Dark → Light moved **Active now** to the corresponding Runner palette, updated the screen and system-bar colors, and retained Light after an app restart. | `phone-runner-dark.png`, `phone-runner-light.png`, `phone-terminal-relaunch.png` |
| Passed | Terminal preference persistence | Increased text size 13 → 14 sp and line height 1.2 → 1.3, then turned off the Agent row `esc` key. After force-stop and relaunch, both numeric values and the key selection were retained. Restored settings after the check. | `phone-terminal-relaunch.png`, `phone-terminal-keys-before.png`, `phone-terminal-keys-edited.png`, `phone-terminal-keys-relaunch.png` |
| Passed | Fold cover layout before pairing | On CLOSED cover, First Launch, skip guide, Settings and Appearance each used a single pane. Settings and pairing controls stayed visible at the temporary short cover size. | `fold-cover-first-launch.png`, `fold-cover-guide.png`, `fold-cover-settings.png`, `fold-cover-appearance.png`, `fold-cover-short-guide.png`, `fold-cover-short-settings.png` |
| Blocked | API 37 local network denial/retry, fingerprint comparison, and LAN pairing | Awaiting operator confirmation of the shared desktop lock, live dev Runner, and the private pairing handoff. | `phone-skip-guide.png` |
| Blocked | Live Sessions, create sheets, stub navigation, and Host Switcher | Requires an authenticated dev host. | `phone-skip-guide.png` |
| Blocked | Live Computers map, route controls, and Test & Save | Requires an authenticated dev host. | `phone-skip-guide.png` |
| Blocked | Activity recreation with a mission draft and connected host | Requires an authenticated dev host. | `phone-skip-guide.png` |

**Verdict:** Live QA is incomplete. The QR camera preview failed on the prescribed API 37 phone AVD. Host-dependent checks remain blocked pending the operator handoff.

## 2026-12-20 · CameraX fix candidate 08244fc

Rebuilt the reviewed `08244fc3410e52a0c9e838c290714a33f772646b` on `feat/2-m2-compact-shell` and installed with `make emu DEVICE=emulator-5554` on the same API 37 phone. The only working-tree addition was this QA record. Debug APK SHA-256 `6fd93f9f925e9a8e17ab4df9e8e7ab2ad6dcc1b164eb1ff61abd311f2f1d6c96`. The coder reported 73 JVM tests passed and zero lint errors. The previous failure and unaffected checks are recorded above.

| Result | Check | Expected and observed | Evidence |
|---|---|---|---|
| Passed | QR preview, camera release, and reopen | Opened Scan QR with Camera granted and waited for initialization. The emulator's colored camera preview rendered and the camera service identified Runner as the active client. Back returned to the guide and disconnected the client. Reopening rendered the preview and reconnected the client. Profile `8192` was logged as a warning while the preview worked. | `phone-08244fc-camera-settled.png`, `phone-08244fc-camera-exit.png`, `phone-08244fc-camera-reopen.png`, `phone-08244fc-camera-cycle.txt` |
| Skipped | Optional front-only fallback | Neither prescribed AVD has a front camera enabled in its existing configuration. | AVD camera configuration |
| Blocked | Live host matrix | Operator confirmation of the shared desktop lock and LAN pairing handoff are pending. The four host-dependent checks listed above remain open. | `phone-skip-guide.png` |

**Verdict:** The QR camera failure is resolved on the phone AVD. Live QA remains incomplete pending the dev Runner handoff.

### Operator handoff and scope update

The operator confirmed the shared desktop lock and Runner (Dev) on macOS (Runner 0.22.1, `0fddbc1b`). The maintainer deferred additional `runner_fold` checks to M5. The pre-pairing cover result above remains historical evidence. Further Fold verification for M2 is **Skipped** per the maintainer.

**Blocked** · Desktop pairing link generation. The dev app was running as an unbundled development binary. Native computer use rejected the dev window name and verified executable path, and discovered only the installed production app. The operator was asked to configure the dev routes and hand over the private LAN pairing link. No production settings or sessions were touched.

### Live phone run against Runner (Dev)

Resumed on `08244fc3410e52a0c9e838c290714a33f772646b` with the same APK and API 37 phone. The operator supplied an isolated app wrapper for the identical dev binary and retained the desktop lock. Used the native dev window to enable LAN and Tailscale on port 41921, verified the desktop fingerprint against the Android confirmation screen, and delivered the one-time URI to the emulator via the Android VIEW intent. Pairing happened over LAN. The pairing secret was kept out of the retained evidence.

| Result | Check | Expected and observed | Evidence |
|---|---|---|---|
| Failed | Stopping a temporary shell from its destination | **+ → New terminal → Start** opened the correct shell metadata. **Stop session** ended the dev shell and its record disappeared. The pushed stub stayed open with a raw session ID, Kind **unknown**, Status **idle**, and an enabled **Stop session** action. The stub should return to Sessions or communicate that the shell ended. | `phone-live-terminal-stub.png`, `phone-live-terminal-after-stop.png` |
| Passed | Nearby devices permission denial and retry | Denied the first Android prompt. The confirmation screen preserved the link and showed an explicit denial with **Allow local network** and an alternative direct-route action. Tapping Allow opened the Android prompt again. Granting access paired and opened live Sessions. | `phone-live-lan-permission.png`, `phone-live-lan-denied.png`, `phone-live-projects.png` |
| Passed | Fingerprint confirmation and live LAN pairing | The confirmation showed the expected dev computer name, all advertised routes, and the same 20-hex fingerprint shown by the desktop. Sessions loaded and the Computer pill reported LAN plus measured RTT. | `phone-live-confirm-fingerprint.png`, `phone-live-projects.png` |
| Passed | Session views and focus | Projects, Active, Crews and Roles opened with live data. Whole-host search and both team filters responded to the test query. While the search or filter had focus, the Computer and Settings controls were absent and returned after closing or leaving that view. | `phone-live-views.png`, `phone-live-active.png`, `phone-live-crews-filter.png`, `phone-live-roles-filter.png`, `phone-live-search-no-match.png` |
| Passed | New menu, create sheets and long folder selection | The menu opened chat, mission, terminal and project sheets and exposed the QR action. The deepest supplied folder truncated in the picker header while **Use** remained visible and populated the New project form. Used a temporary symlink to reach the supplied fixture from the top of the large temp directory listing. The picker resolved it to the real path. The symlink was removed and the project form was canceled. | `phone-live-new-menu.png`, `phone-live-new-chat.png`, `phone-live-draft-portrait.png`, `phone-live-new-terminal.png`, `phone-live-long-folder.png`, `phone-live-folder-selected.png` |
| Passed | Shell destination and back navigation | Starting the temporary zsh shell pushed the M2 stub with live host, session and branch metadata. Floating root controls were absent. Back returned to Sessions. The stop-state defect is recorded separately. | `phone-live-terminal-stub.png`, `phone-live-projects.png` |
| Passed | Host Switcher and Computers map | The Computer pill opened a drag-handle sheet with the active computer and RTT. Both **Routes & pairing** and **Settings → Computers** showed the active LAN edge and opened its route detail. Tailscale displayed as active after switching. This run used one paired host. | `phone-live-host-switcher.png`, `phone-live-computers-map.png`, `phone-live-map-tailscale.png` |
| Passed | Route switches, Turned off, reorder and reconnection | Disabling Relay and Tailscale independently preserved the live LAN link. Turning the computer off disconnected it. Reenabled the computer, observed **Connecting**, dragged Tailscale above LAN by its handle and left Route Detail. The map recovered with a live route. Reentering showed the saved order and active Tailscale. LAN also switched off independently, and resetting restored LAN priority and connection. The emulator network delay was restored. | `phone-live-route-switches-off.png`, `phone-live-routes-turned-off.png`, `phone-live-reconnect-detail.png`, `phone-live-reconnect-map.png`, `phone-live-route-reordered.png`, `phone-live-route-reset.png` |
| Passed | Verified endpoint rejection and persistence | An unused LAN port was rejected and the old endpoint stayed saved. The dev LAN port was accepted. Replaced Tailscale MagicDNS with the dev daemon's listening Tailscale IP, reopened the detail to verify it persisted, and connected over that route. | `phone-live-endpoint-invalid.png`, `phone-live-endpoint-valid.png`, `phone-live-tailscale-saved.png`, `phone-live-map-tailscale.png` |
| Passed | Rotation and Activity recreation | Typed a test mission title without submitting. Rotated portrait → landscape → portrait, then changed Android Night mode, which produced destroy/create lifecycle events in the same app process. The form and title remained and app colors followed the system update. The daemon PID, file descriptor and socket identity for the LAN connection matched before and after rotation and recreation. Restored Android rotation and Night mode settings, canceled the draft and restored Terminal and Appearance preferences. | `phone-live-draft-before.png`, `phone-live-draft-landscape.png`, `phone-live-draft-portrait.png`, `phone-live-draft-recreated-dark.png`, `phone-live-recreated-events.txt`, `phone-live-rotation-socket-before.txt`, `phone-live-recreated-socket.txt` |
| Skipped | Additional Fold verification | Deferred to M5 by the maintainer. | Earlier preliminary Fold evidence above |

The single temporary shell was stopped and was absent from the dev CLI and Android overview afterward. No test chat, mission or project was submitted. The dev connection remains available for the focused rerun. The operator owns the dev wrapper and lock.

**Verdict on 08244fc:** Live host checks ran. The shell destination's state after Stop remains a must-fix. No PR clearance.

## 2026-12-20 · Shell destination fix candidate d962876

Rebuilt and installed reviewed commit `d96287686c391b588bbb05fcd0ca37f3cecfabbf` on `feat/2-m2-compact-shell` using `make emu DEVICE=emulator-5554`. Debug APK SHA-256 `480a38c632e15f2173c36593ec12f6afa656d45518faa59db65a9dd5ab4d102c`. The QA record was the only worktree addition. The coder reported `make verify` passed with 74 JVM tests and zero lint errors. The phone reconnected to the same dev host over LAN. Prior runs cover unchanged behaviors and preserve both earlier failures.

| Result | Check | Expected and observed | Evidence |
|---|---|---|---|
| Passed | Newly launched terminal metadata | **+ → New terminal → Start** opened the zsh stub with Kind **shell**, Status **idle**, and an enabled Stop action. No ended indicator appeared while the shell was live. | `phone-d962876-live-terminal.png` |
| Passed | Truthful ended state after Stop | Tapping **Stop session** preserved the zsh title and shell kind and showed Status **ended** and a **Session ended** card. Stop, Resume, and the draft editor were absent. | `phone-d962876-terminal-ended.png` |
| Passed | Back and test shell cleanup | The ended card's **Back** returned to Sessions. The shell was absent from the visible Sessions list and `runner-dev session show` returned `session not found` on the verified dev endpoint. Stopped the Android app and confirmed its dev LAN socket disconnected. No QA chat, mission or project was created. | `phone-d962876-sessions-after-stop.png`, `phone-d962876-shell-cleanup.txt` |

**Final verdict:** NO REMAINING MUST-FIX QA ISSUES. All required M2 phone checks passed across the focused reviewed candidates. Additional Fold QA is deferred to M5 by the maintainer. The optional front-only camera fallback and multi-computer variants were outside this run's environment.

The desktop dev wrapper and lock were left for the operator to clean up. When attempting to restore the temporary port and route settings, native computer use reported `cgWindowNotFound` for the still-running wrapper. The operator was asked to restore port 41920 with LAN and Tailscale off, and can revoke the QA phone's test pairing.
