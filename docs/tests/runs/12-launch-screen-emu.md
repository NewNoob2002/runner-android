# Issue #12 cold-launch emulator QA

## 2026-12-21, reviewed APK a4705135

**Failed.** On both opposite-theme launches, the status icons kept the launch color for several frames after the app background had settled. During the native light splash, the gesture handle initially stayed white over the opaque light background.

- Candidate branch `fix/12-launch-screen`, base `3ff70af`, with the uncommitted changes in the frozen review patch, SHA-256 `e254d7d2db8703776e6bcbdaa9fa1fdecc3c714b768b642bc93ae297bdced267`. The working tree passed a reverse apply check against that patch.
- Debug APK SHA-256 `a470513559d02e7940e7ccd9d9d8e39d6149d970e1993bc1fa5e18bbd7ed44b9`. The review artifact, local QA copy and installed APK matched. QA installed with `adb install -r`.
- `runner_phone` on Android 17 / API 37, 1080 × 2424 px at 420 dpi, 60 Hz, gesture navigation. Tested in a disposable Android user on a read-only AVD instance, in portrait except for the rotation check. The app had no paired hosts, and the checks used no desktop Runner.
- Evidence files below are under `/tmp/runner-android-qa-12-launch/`. Videos use `adb shell screenrecord --bit-rate 35000000 --time-limit 5` for the four appearance pairings. Frame presentation timestamps came from `ffprobe`. Sampled video colors were used to identify changes across frames. H.264 encoding and YUV-to-RGB conversion can shift the sampled values.

### Findings

| Result | Check | Expected and observed | Evidence |
|---|---|---|---|
| Failed | Status bar handoff with opposing themes | In Settings → Appearance, select Light on system Dark, or Dark on system Light, then force-stop and launch MainActivity. Expected legible app-theme status icons when the cover finishes. In system Dark / Runner Light, the status background was fully light by 2.326 s and the icon was white through 2.393 s, switching by 2.409 s. In system Light / Runner Dark, the status background was fully dark by 2.311 s and the icon was black through 2.409 s, switching by 2.427 s. See `MainActivity.kt:74` and `MainActivity.kt:89` for the style effect and cover completion callback. | `dark-light-low-contrast.png`, `light-dark-low-contrast.png`, each pairing’s `.mp4` and `-bars.csv` |
| Failed | Gesture handle on native light splash | Expected dark system bar indicators over the light splash. The status icons were dark, but the gesture handle was white on the opaque light splash through at least 1.081 s in system Light / Runner Light and 1.081 s in system Light / Runner Dark. It transitioned to dark before the in-app cover appeared. The video captures Android’s gesture indicator during the starting-window transition. No comparison against a baseline themed light splash was made. | `light-native-white-nav.png`, `light-light-bars.csv`, `light-dark-bars.csv` |

### Cold-launch matrix

After setting system appearance with `adb shell cmd uimode night yes` or `no`, the app was force-stopped with `adb shell am force-stop --user current com.wycstudios.runner.android` and started with `adb shell am start -W --user current -n com.wycstudios.runner.android/.MainActivity`. Android reported `LaunchState: COLD` in each run. Runner Light and Runner Dark were explicitly set via Settings → Appearance after skipping First Launch. The first Dark/Dark run used Auto, which resolved to Runner Dark.

The expected system splash and cover backgrounds were `#1C1D23` in Dark and `#E2E4E9` in Light. Both used three tile-less chevrons with the system accent, `#00FF9C` or `#00A66A`. The cover added one line of slogan text centered below the chevrons in the corresponding `#9A9BA5` or `#555863` color. Frame comparisons showed no visible mark jump or tile flash at the splash-to-cover handoff. The animated phases changed opacity only, with the app first appearing once the chevrons and slogan had faded. Lossless ADB screenshots confirmed each exact RGB value in the native splash and in-app cover, including the slogan color on the cover. See `exact-dark-4.png`, `exact-dark-5.png`, `exact-light-3.png`, and `exact-light-4.png`. The bar checks are recorded above.

| Result | System / Runner | First cover frame, first artwork fade frame, first app reveal | Evidence |
|---|---|---|---|
| Passed | Dark / Dark | 1.395 s, 1.761 s, 1.962 s. Dark cover revealed the dark First Launch screen, with light indicators throughout. | `dark-dark-first.mp4`, `dark-dark-first-splash.png`, `dark-dark-first-cover.png`, `dark-dark-first.csv` |
| Passed | Dark / Light | 1.558 s, 1.927 s, 2.144 s. Dark cover hid the light app until the background fade. | `dark-light.mp4`, `dark-light-splash.png`, `dark-light-cover.png`, `dark-light.csv` |
| Passed | Light / Light | 1.446 s, 1.813 s, 2.030 s. Light cover revealed the light app in two stages. | `light-light.mp4`, `light-light-splash.png`, `light-light-cover.png`, `light-light.csv` |
| Passed | Light / Dark | 1.560 s, 1.927 s, 2.143 s. Light cover hid the dark app until the background fade. | `light-dark.mp4`, `light-dark-splash.png`, `light-dark-cover.png`, `light-dark.csv` |

The first visible cover frame to the first visibly dimmed artwork frame spanned 367–369 ms. The artwork fade took approximately 200–217 ms up to the first app reveal. The background fade took approximately another 180–200 ms. These are composited video timings, with about one refresh interval of precision at each end. The measurements describe what was displayed. The animator’s execution thread was outside the live checks.

### Non-replay and regressions

| Result | Check | Expected and observed | Evidence |
|---|---|---|---|
| Passed | Home → resume | Home moved focus to Nexus Launcher. Starting the app again brought the existing task forward as `HOT`, with the same process. No branded overlay or native launch mark appeared. The first attempt had been inconclusive because Home was disabled for the new emulator user. Setting that disposable user’s setup-complete flag enabled a valid retest. | `resume.mp4`, `resume-contact.png`, `resume-final.png`, `resume-launch.txt` |
| Passed | Portrait → landscape | With the app foregrounded, `adb shell wm user-rotation lock 1` changed its layout to landscape. The recording showed the rotation animation and the app without a cover replay. | `rotate.mp4`, `rotate-contact.png`, `rotate-final.png` |
| Passed | Activity recreation | Changing system night mode while the app was open and its appearance was forced Dark replaced the focused MainActivity window in the same process. No launch mark or cover appeared. | `ui-mode.mp4`, `ui-mode-final.png`, `recreation-state.txt` |
| Passed | First Launch branding | The first-launch content retained its rounded tile surrounding the chevrons. | `dark-dark-first-final.png` |
| Passed | Settings → About baseline | About showed the same information rows and links defined by the base source. The base `SettingsAboutScreen` already had no brand tile, despite the original brief’s wording. The candidate left that screen’s source unchanged. | `about-dark.png`, base `3ff70af`, `SecondarySettingsScreens.kt:201` |
| Passed | Animators disabled | Set `animator_duration_scale=0` and force-stopped and relaunched the app. After the native splash, the app reached First Launch without an opaque cover hang. Restored the original unset scale. | `animators-disabled.mp4`, `animators-disabled-final.png`, `animators-disabled-launch.txt` |

The initial emulator setup capture opened pre-existing app state and was discarded. The matrix used a disposable user with no hosts. One supplemental capture stopped when the display slept and yielded no timing evidence. It was repeated with a longer screen timeout for the disposable user. Restored owner night mode to Light, automatic rotation to enabled, portrait rotation to 0 and the animation scale setting to its original unset value. Stopped the QA-owned emulator and confirmed that ADB listed no devices.

## 2026-12-21, targeted retest of reviewed APK 99465be5

**Failed on the animation-disabled status handoff.** Both animated status-bar handoffs passed. Android Settings reproduced the native light-splash gesture handle transition.

- Candidate branch `fix/12-launch-screen`, base `3ff70af`, with uncommitted changes matching frozen delta-review patch SHA-256 `cc3dba1a54ab6442c841c5a300af713e59b1a02287f0682d52d0d05baa47c9dc`. QA verified the review artifact, local copy and installed APK all had SHA-256 `99465be5127b2e86ab44371b8263722e65c78cefd1411443389e661eec2e6926`.
- Same `runner_phone` API 37 AVD, gesture navigation and portrait display as the first run, in a disposable Android user. Evidence below is under `/tmp/runner-android-qa-12-launch/v2/`. The app was force-stopped before each capture and launched from the same Nexus Launcher using a launcher intent. The test explicitly set `animator_duration_scale` to `1` for the animated runs and `0` for the fallback. All selected runs reported `LaunchState: COLD`.
- During setup, the settings tap missed the gear and the resulting captures used Auto appearance. After setting the explicit appearance modes, an initial pair of captures still showed no animation because the effective scale stayed zero after the setting was deleted. The selected animated runs followed an explicit reset to scale `1`. Setup recordings are kept separately from the measured runs.

| Result | Check | Expected and observed | Evidence |
|---|---|---|---|
| Failed | Disabled animations, System Dark / Runner Light | Expected a direct handoff to light app content with dark status icons. The opaque cover cleared, but on the first fully light content frame at 1.458 s the status icons were still white. They switched to dark at 1.508 s, about 50 ms later. The gesture handle switched at 1.576 s. | `dark-light-disabled.mp4`, `dark-light-disabled-bars.csv`, `dark-light-disabled-first-content.png`, `dark-light-disabled-corrected.png` |
| Passed | Animated status handoff, System Dark / Runner Light | Status icons stayed light during the dark hold and artwork fade. They switched to dark at 2.160 s during the background reveal, before the background settled at 2.309 s. The gesture handle was still interpolating at 2.309 s and reached its final dark shade at 2.358 s. | `dark-light.mp4`, `dark-light-bars.csv`, `dark-light-status-after-switch.png` |
| Passed | Animated status handoff, System Light / Runner Dark | Status icons stayed dark during the light hold and artwork fade. They switched to white at 2.126 s during the background reveal, before the background settled at 2.259 s. The gesture handle was already light at 2.259 s and reached its final white shade at 2.310 s. | `light-dark.mp4`, `light-dark-bars.csv`, `light-dark-status-after-switch.png` |
| Passed | Native light splash platform comparison | Runner’s fully opaque light native splash showed an initially white handle and settled to dark by 1.208 s, before the cover. Android Settings, cold-launched from the same launcher in system Light, also showed a white handle on the opaque light native splash at 1.024–1.058 s and reached its final dark shade by 1.224 s. The baseline reproduced the transition independently of Runner’s cover. | `light-dark-native-white-handle.png`, `light-dark-native-dark-handle.png`, `baseline-settings-light.mp4`, `baseline-settings-light-bars.csv`, `baseline-settings-white-handle.png`, `baseline-settings-dark-handle.png` |
| Skipped | Matching themes, non-replay, First Launch and About | Already passed on the previous reviewed candidate. The delta-review handoff scoped this run to bar contrast. | Previous run above |

Restored owner system Light, automatic rotation and portrait rotation value 0. Restored the effective animator scale to 1 and its stored setting to unset, stopped the QA-owned read-only AVD and verified no ADB devices remained.

## 2026-12-21, targeted retest of reviewed APK 92b39e11

**Failed.** Two cold launches with animations disabled reproduced the roughly 50 ms of white status icons on the fully light app screen. All three recordings showed the native dark splash clearing and the app appearing without an intervening dark cover or hang.

- Candidate branch `fix/12-launch-screen`, base `3ff70af`, with uncommitted changes matching review patch SHA-256 `95b363f903b9304738fdf7efad9fc6e140cbc3f531dac3f1fb7f507e49e1e08e`. The review artifact, local QA copy and installed APK matched SHA-256 `92b39e117e5a7dacd610db0370f125948a03801b993320407397b8662015a0d3`.
- Same portrait `runner_phone` API 37 AVD with gesture navigation. Used a disposable Android user. Verified system Dark with `cmd uimode night yes`, selected Runner Light in Settings → Appearance, and set `adb shell settings put global animator_duration_scale 0`. Each capture force-stopped the app and launched it from Home with a MAIN/LAUNCHER intent. Android reported `LaunchState: COLD` in all three captures. Evidence is under `/tmp/runner-android-qa-12-launch/v3/`.

| Result | Check | Expected and observed | Evidence |
|---|---|---|---|
| Failed | Disabled-animation status handoff, system Dark / Runner Light | Expected light status icons throughout the native dark splash, followed by dark status icons from the first light app frame. The first capture showed the expected contrast in the recorded frames, with a 184 ms gap from the last splash frame to the first app frame. In the second capture, the last dark splash frame was at 1.476 s. The first fully light app frame at 1.492 s still showed white status icons, and they switched at 1.542 s. The third capture reproduced the result at 1.440 s, 1.457 s and 1.506 s, respectively. In both failed captures the gesture handle was white on the first light app frame and changed independently after the status icons. | `dark-light-disabled*.mp4`, corresponding `*-bars.csv`, `dark-light-disabled-repeat-first-content.png`, `dark-light-disabled-repeat-corrected.png`, `dark-light-disabled-confirm-first-content.png`, `dark-light-disabled-confirm-corrected.png` |
| Passed | Disabled-animation cover removal | The last dark frame in each transition still showed the tile-less mark from the native splash. The next recorded app frame showed the light content without the mark or slogan. No extra dark cover or hang was observed. | `dark-light-disabled-last-splash.png`, `dark-light-disabled-repeat-last-splash.png`, `dark-light-disabled-confirm-last-splash.png`, corresponding `*-first-content.png` |
| Skipped | Other launch and regression checks | The V3 handoff selected only the remaining animation-disabled opposing-theme case. | Earlier runs above |

Restored owner system Light, automatic rotation and portrait rotation value 0. Restored effective animator scale to 1 and the stored setting to unset. Stopped the QA-owned read-only AVD and verified no ADB devices remained.

### Maintainer disposition

**No remaining must-fix QA issues for APK `92b39e117e5a7dacd610db0370f125948a03801b993320407397b8662015a0d3`.** The maintainer accepted the approximately 50 ms SystemUI status icon handoff with animations disabled as a platform limitation and approved closing #12 (Runner decision `01MAB588AT57X34EKZKG5ZMHV0`). The two recorded contrast failures remain in the V3 run above. Each launch reached the app without a stuck or intervening cover.
