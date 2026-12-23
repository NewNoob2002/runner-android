# #28 Anonymous install heartbeat emulator QA

## 2026-12-23 · Superseded First Launch and Settings candidate

**Verdict: Incomplete.** The maintainer replaced the First Launch design with a Settings-only scope during this run. Results below describe the original candidate. The replacement requires a fresh run.

### Candidate and method

- Repository `yicheng47/runner-android`, branch `feat/28-install-heartbeat`, base `dd169ab9b13c4314152d7528c19e4f78cd6710aa`, candidate `6702751c06f616e9d466dc394eae834b03de1083`. The worktree was clean at handoff. The empty tracked diff SHA-256 was `e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855`.
- Debug `com.wycstudios.runner.android` 0.1.0 (1), SHA-256 `3afff354c459510926d7af12331cc808a21c620c736ebcbd92b8f8aba4bb66d1`. Installed using `make emu DEVICE=<serial>`. Pulled installed `base.apk` from each emulator and matched it byte-for-byte to the handed-off APK, including after the Fold restart.
- macOS 26.6.2 arm64, Android Emulator 37.3.10.0, ADB 37.0.3, Java 21.0.13.1, Gradle 9.3.1, Runner CLI 0.22.2, Codex CLI 0.179.0. The operator authorized disposable API 37 ARM64 AVDs from the installed image. `runner_phone` used the Pixel 9 profile at 1080 × 2402 px and 420 dpi. `runner_fold` used Pixel 10 Pro Fold in CLOSED posture at 1080 × 1725 px and 420 dpi. No dev Runner host, account sign-in, SDK downloads, or physical device were used.
- Before the first launch in each appearance, cleared only the disposable Runner app data and selected the Android appearance. Drove product controls using native computer use with disposable macOS emulator app bundles. Captured Android screenshots, UI hierarchy, Chrome intent data and Activity events. Evidence prefixes below refer to files under `/tmp/runner-android-qa-28-telemetry/`.

### Results

| Check | Result | Expected and observed |
| --- | --- | --- |
| Phone First Launch in Dark and Light | Passed | The divider and default-checked strip fit on one line. Both touch targets measured 126 px (48 dp) tall. In Light, taps above the visible glyphs still activated the checkbox and Details. Details opened Chrome Custom Tabs at the exact Privacy guide URL and loaded the guide title in both themes. Unchecking and skipping showed the off subtitle, cleared ID and disabled Reset. Evidence: `phone-*-launch`, `phone-*-details`, `phone-*-index-off`, `phone-*-privacy-off`. |
| Phone Settings and Privacy in Dark and Light | Passed | The Shield row came first above About and Help & Feedback. ON showed the dev-build subtitle in Settings, with the bordered notice and enabled Reset in Privacy. The single card and footnote fit. Reset immediately changed one valid lowercase UUID v4 to a distinct UUID v4. OFF cleared the ID and disabled Reset. The Privacy guide row opened the exact URL in Chrome Custom Tabs and loaded the guide title. Evidence: `phone-*-index-on`, `phone-*-privacy-on`, `phone-*-privacy-reset`, `phone-*-final-off`, `phone-*-guide`. |
| Phone rotation, recreation and cold relaunch | Passed | Privacy and the rotated ID stayed visible in landscape. A system appearance change while on Privacy destroyed and recreated MainActivity and retained the route, setting and ID. Force-stop and a reported cold launch preserved the enabled setting and ID after reopening Privacy. Evidence: `phone-dark-landscape`, `phone-day-recreation`, `phone-recreation-events.txt`, `phone-dark-cold-start.txt`, `phone-dark-cold-privacy`. |
| Background & Alerts switch interaction | Passed | Tapping **Agent needs approval** changed its checked state to false. Tapping to re-enable brought up the Android notification permission prompt. Permission was not granted and notification delivery was outside the spot-check. Evidence: `phone-alerts-off`, `phone-alerts-restored`. |
| Fold cover First Launch layout and checkbox, Dark | Passed | The default-checked strip and divider fit on one line in the short cover viewport. A native checkbox tap visibly unchecked it. Evidence: `fold-dark-launch-retry`. |
| Fold cover First Launch Details and opt-out persistence, Dark | Skipped | Details opened Chrome to first-run setup. The scope changed before verifying the loaded guide or exiting onboarding. |
| Fold Light, Fold Settings, fold/unfold continuity, and 360 dp layout | Skipped | The scope change ended the run before these required checks. Recheck the applicable cases on the replacement candidate. |

### Attempts and cleanup

On the first phone input attempt, bringing the window forward resized it and the tap hit Skip. Cleared the disposable app and repeated with fresh window geometry. On Fold, the initial guest display override letterboxed the viewport and native taps did not activate the visible controls. Restarted the disposable AVD with its cover region set to 1080 × 1725 px and repeated from cleared app data. This verified a native checkbox tap in the intended viewport. The APK was unchanged.

At the scope change both test emulators were stopped, the app bundles were unregistered, and ADB and the host process list showed no live QA emulator. Retained the disposable AVDs for the next candidate at the coder's request. No test chats, missions, roles, or crews were created.

## 2026-12-23 · Settings-only candidate

**Verdict: Passed. NO REMAINING MUST-FIX QA ISSUES.** All required checks in the maintainer-approved phone-only matrix passed. Fold coverage was removed from this run by the maintainer.

### Candidate and method

- Repository `yicheng47/runner-android`, branch `feat/28-install-heartbeat`, base `dd169ab9b13c4314152d7528c19e4f78cd6710aa`, candidate `4b8acf0a7d189b5279bb6dc2b7783d539540b899`. Tracked diff was empty at handoff, SHA-256 `e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855`. The superseded QA record was the only untracked file. Documentation edits made during the run did not change the candidate source or APK. Verified HEAD and APK hash again at teardown.
- Debug `com.wycstudios.runner.android` 0.1.0 (1), SHA-256 `03da6092222a7aba4e3c3ca3beee672de734afe97853fd54a8597813e44d0f4d`. Built and installed with `make emu DEVICE=emulator-5566`. Pulled the running emulator's installed `base.apk` and matched it byte-for-byte to the reviewed APK before testing.
- macOS 26.6.2 arm64, Android Emulator 37.3.10.0, ADB 37.0.3, Java 21.0.13.1, Gradle 9.3.1, Runner CLI 0.22.2, Codex CLI 0.179.0. Used the operator-approved disposable Pixel 9 `runner_phone` with Android 17 API 37. The app viewport was 1080 × 2402 px at 420 dpi (about 412 × 915 dp) and was also checked at 480 dpi (360 dp wide).
- Cleared Runner app data before each appearance run and selected Android Dark or Light. Drove product UI through native computer use in the disposable macOS emulator bundle. The first native tap visibly moved the app from First Launch to Sessions. Used Android screenshots and UI hierarchy for checkpoints, Activity Manager for the Custom Tab intent and lifecycle events for recreation and cold start. The run used no paired host, account sign-in, physical device, or SDK download. Evidence names are relative to `/tmp/runner-android-qa-28-telemetry/`.

### Results

| Check | Result | Observed behavior and evidence |
| --- | --- | --- |
| Fresh First Launch, Dark and Light | Passed | The original Pair, Skip and Sign in layout appeared without a telemetry strip, checkbox, or Details link. **Skip for now** opened the unpaired Sessions screen, and its gear opened Settings. See `r2-*-launch` and `r2-*-index-on`. |
| Settings index, Dark and Light | Passed | **Privacy** with Shield was first above **About** and **Help & Feedback**. The default subtitle was **Dev build · Heartbeat off**. After toggling OFF and returning, it showed **Anonymous heartbeat off**. See `r2-*-index-on` and `r2-*-index-off`. |
| Privacy default, Reset, OFF and ON, Dark and Light | Passed | One card contained the enabled switch, inline bordered dev notice, monospace Install ID, curved Reset icon and guide row. The muted footnote was visible and there was no payload viewer. Default ON showed a valid lowercase 36-character UUID v4. Reset changed it immediately to a distinct UUID v4. OFF immediately replaced the UUID with **Cleared while heartbeat is off.** and dimmed and disabled the Reset control. ON enabled Reset and generated a third distinct UUID v4. See `r2-*-default`, `r2-*-reset`, `r2-*-off`, `r2-*-reenabled` and `r2-assertions.txt`. |
| Privacy guide, Dark and Light | Passed | Android started Chrome's `CustomTabActivity` with the exact URL `https://runnersh.dev/docs/guides/privacy/`. The loaded tab showed **Privacy and telemetry · Runner**. See `r2-*-guide` and `r2-*-guide-intent.txt`. |
| Phone rotation and Activity recreation | Passed | Portrait to landscape and back retained Privacy, ON and the same UUID. Changing system appearance while inside Privacy produced MainActivity destroy/create events and retained the route, switch and same UUID. The controls and text fit in landscape. See `r2-dark-landscape`, `r2-activity-recreated` and `r2-recreation-events.txt`. |
| Force-stop and cold relaunch | Passed | Android reported `LaunchState: COLD` on both restarts. Reopening Privacy from Sessions after the ON restart showed the same UUID and enabled Reset. Reopening after the OFF restart showed the cleared state and disabled Reset. See `r2-cold-start-on.txt`, `r2-cold-start-off.txt`, `r2-cold-on` and `r2-cold-off`. |
| 360 dp, Dark and Light | Passed | Settings row titles and dev subtitle did not clip. Privacy in both switch states fit without horizontal overflow. The inline notice wrapped to two lines, the footnote stayed legible and the enabled UUID fit in full. See `r2-360-*-index`, `r2-360-*-privacy` and `r2-360-*-off`. |
| Background & Alerts switch interaction | Passed | Tapping **Agent needs approval** changed the initially lit switch to unchecked. Notification delivery was outside this spot-check. See `r2-alerts`. |
| Fold cover and fold/unfold | Skipped | The replacement handoff initially listed both devices. The maintainer corrected this to phone-only before Fold interaction. Stopped the Fold immediately and did not use it for the verdict. |

### Cleanup

Stopped both QA emulators, verified that none remained in ADB or the host process list, and unregistered the disposable macOS bundles. Moved the approved disposable AVD directory and bundles to Trash, leaving the evidence directory in place. No test chats, missions, roles or crews were created. See `r2-teardown.txt`.
