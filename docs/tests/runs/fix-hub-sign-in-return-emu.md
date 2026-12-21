# Hub sign-in return emulator QA

## 2026-12-21 · reviewed r1 candidate

**Verdict: Incomplete.** The reviewed Android APK was installed and reached onboarding. The built-in computer-use tool could not bind the emulator window, so live enrollment and browser-to-app return remain blocked.

Tested `fix/hub-sign-in-return` at base `6647cb0c258cce7c88cff07536e8b24bef8c0bca` plus the seven-file uncommitted `app/src` patch, SHA-256 `fd18a0fcebaa76fa803a04bb6d9b247b07ae9dded8e9ad6f8db74aa1d3c3d084`. The worktree diff matched the frozen review patch byte for byte before and after `make emu DEVICE=emulator-5562`. The build, installation and launch succeeded. The APK pulled from the emulator matched the build output and reviewed SHA-256 `46c86beb8cc8d22e019d4755e459450e33d1c2211a43dcc0b1cf7fa69872e675`. The coder reported `make verify` and `make release` passed with 148 JVM tests and no lint errors. An initial relay reconnect timeout passed in isolation and on full rerun.

Used macOS 26.6.2 (25G83, arm64), JDK 21.0.13.1, ADB 37.0.3, Android Emulator 37.3.10 and desktop Chrome 159.0.8154.108. The authorized disposable Pixel 9 AVD ran Android 17, API 37, arm64-v8a with 16,384-byte pages and Chrome installed. The initial window-input probe captured onboarding, but both a background and foreground tap left the screen unchanged. The operator specified built-in computer use. Its app inventory showed Chrome and omitted the emulator. Both emulator name lookups failed. Evidence filenames below are relative to the private QA evidence directory shared through the mission.

| Result | Check | Observation and evidence |
| --- | --- | --- |
| Passed | Reviewed candidate install and initial screen | `make emu` succeeded, the installed hash matched, and the welcome screen was visible. `android-make-emu.log`, `emu-ready.png`. |
| Blocked | Hosted compatibility with keep-alive off | Chrome reached the hosted Hub signed in. The emulator control blocker prevented starting enrollment, verifying the code, approving, cancelling, closing the browser, checking onboarding, Settings and pairing destinations, or signing out a test phone. The hosted account was left untouched. `emu-pairing-probe.png`, `emu-pairing-foreground.png`. |
| Blocked | Real Android browser callback component | Requires a controllable Android browser and native app. The test link, foreground return, tab dismissal, fallback, pending and backoff timing, approval just before return, no active enrollment, overlapping wakes, duplicate, stale and malformed links were untested. |
| Blocked | Existing pairing and notification intent regression | The emulator control blocker prevented exercising these routes. |
| Blocked | Same-phone hosted automatic return | Requires a controllable Android target, designated hosted test sign-in in its browser and a hosted Hub serving the callback. Keep this release check open until the phone returns automatically after approving in its initiating tab with keep-alive off, then reaches the correct authenticated destination once. |
| Skipped | Physical devices and fold posture | This mission authorized a phone emulator. |

Closed the QA-only Chrome tab, force-stopped Runner on the disposable emulator and stopped that emulator. Confirmed no emulator or candidate process remained. Preserved the AVD and evidence for a retest. No hosted enrollment or deployment was performed.

### Retry after session restart

**Blocked.** The same disposable AVD booted and created its window. Built-in macOS computer use listed Chrome but offered no emulator target. Selection by the emulator name and by the running QEMU executable path both returned `Invalid app`. The emulator was stopped after the probe. `emulator-reconnect.log`.

### Retry with a disposable macOS app bundle

**Verdict: Incomplete.** The native control blocker was resolved and production Hub manual return passed. The browser callback component and same-phone automatic return are still open.

Launched a disposable `.app` through LaunchServices using a byte-identical copy of the installed QEMU executable as the bundle executable. Built-in computer use bound the window by its bundle ID and operated the Android UI. `make emu` reinstalled the same reviewed APK, and the pulled APK again matched SHA-256 `46c86beb8cc8d22e019d4755e459450e33d1c2211a43dcc0b1cf7fa69872e675`. Android Chrome was 145.0.7632.218. Keep-alive was left at the fresh install's default off, and no Runner foreground service was present during enrollment. The [validation guide](../README.md#built-in-computer-use-on-macos) records the wrapper procedure.

| Result | Check | Observation and evidence |
| --- | --- | --- |
| Passed | Native computer-use input | A tap on onboarding opened Pair a computer and a tap on Back returned. This verifies emulator control, with no pairing intent exercised. `emulator-bundled-stdout.log`, `emulator-wrapper-pairing-input.png`. |
| Passed | Production Hub compatibility and manual return from onboarding | Runner opened a Chrome Custom Tab on the real Hub. The tab showed sign-in and the device-approval prompt. QA matched the phone code in desktop Chrome's designated account, approved the disposable Android phone, then closed the foreground Android Custom Tab. Runner's `MainActivity` resumed and the Computers screen showed the account's relay devices. QA revoked the disposable phone in Hub and verified it disappeared from the phone list. `hosted-onboarding-return.txt`. |
| Blocked | Browser callback component, cancellation, pending timing and Settings or pairing sign-in routes | The keyboard entry for the static callback-link fixture stalled twice in built-in computer use. No callback link was tapped. No cancellation, duplicate or unrelated link, pending-poll timing, or Settings or pairing sign-in case was completed in this attempt. |
| Blocked | Same-phone automatic return through the production Hub | Desktop approval followed by manual close exercises compatibility. Same-phone approval still requires the callback-enabled Hub deployment and a signed-in designated test account in Android Chrome. Retest with keep-alive off and verify one navigation to the correct destination. |
| Blocked | Incoming pairing and notification intent regression | The pairing screen opened through its main entry point. Incoming pairing and notification intents were outside the completed checks. |

Closed the QA-only desktop Chrome tab, stopped Runner and Chrome on the disposable AVD, stopped the emulator and static link fixture, and unregistered the temporary bundle. No local Hub was used for the hosted retry.

### Handoff

The maintainer took over the outstanding live checks before release. Test the official package with the callback-enabled Hub on the same phone, with keep-alive off. Verify the automatic return and a single navigation to the expected screen, then check the explicit return link if the browser blocks automatic launch.
