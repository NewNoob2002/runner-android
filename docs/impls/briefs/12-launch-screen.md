# #12: Cold-launch screen and fade animation

Implement Runner Android's branded cold-launch screen and two-stage fade cover for [#12](https://github.com/yicheng47/runner-android/issues/12).

## Starting point

- Worktree: `.worktrees/fix-12-launch-screen`, branch `fix/12-launch-screen`, base `origin/main` @ `3ff70af`. Stay in this worktree/branch; keep root `main` untouched.
- No sibling worktrees in flight.
- Authorization: working-tree only — do NOT commit, push, open a PR, or merge.

## Read first

1. `AGENTS.md`
2. `app/src/main/AndroidManifest.xml`
3. `app/src/main/res/values/themes.xml` and `app/src/main/res/drawable/ic_launcher_foreground.xml`
4. `app/src/main/java/com/wycstudios/runner/android/MainActivity.kt` and `RunnerApp.kt`
5. `app/src/main/java/com/wycstudios/runner/android/ui/RunnerShell.kt` and `ui/components/RunnerIcons.kt`

## Design and behavior contract

1. **System-appearance palette (always follows OS dark/light, even when in-app theme differs):**
   - System Dark: background `#1C1D23`, chevrons `#00FF9C`, slogan `#9A9BA5`.
   - System Light: background `#E2E4E9`, chevrons `#00A66A`, slogan `#555863`.
   - Applies to both Android's 12+ SplashScreen window and the in-app cover overlay. Match status/navigation bar icon contrast to the launch cover's system appearance while visible, then hand off cleanly to the app's resolved theme once finished.

2. **Artwork & layout:**
   - Three chevrons without an icon tile, exact proportions from `ic_launcher_foreground.xml`: `95 × 67 dp`, opacities `0.28`, `0.55`, `1.00`, rounded caps/joins, stroke widths `16.02 dp`, `16.02 dp`, `17.10 dp` (scaled proportionally to the `95 × 67` viewport).
   - Slogan `"Where terminal agents work together."` centered `22 dp` below the chevrons in `16 dp` non-scaling sans-serif (`TypedValue.COMPLEX_UNIT_DIP`, ignoring system font scale and `uiTextSizeSp`), single line (`276 dp` centered block, English only).
   - Keep tiled `RunnerBrandMark` on `FirstLaunchScreen` and `SettingsAboutScreen` unchanged.

3. **Native Android 12+ (`minSdk = 31`) SplashScreen resources (zero new dependencies):**
   - Split resources across `res/values/` (Light) and `res/values-night/` (Dark): `colors.xml` (`launch_background`, `launch_accent`, `launch_slogan`) and `themes.xml` (`android:windowBackground`, `android:windowSplashScreenBackground`, `android:windowSplashScreenAnimatedIcon`, no `windowSplashScreenIconBackgroundColor` tile).
   - `res/drawable/splash_mark.xml` (referencing `@color/launch_accent` or split `drawable/` + `drawable-night/`): `288 × 288 dp` viewport (inside the `160 dp` safe circle) placing the exact `95 × 67 dp` chevrons at the matching vertical center offset so OS splash → `LaunchCoverView` has zero visible jump or tile flash.
   - In `MainActivity.onCreate()`, set `splashScreen.setOnExitAnimationListener { splashView -> splashView.remove() }` on API 31+ so OS splash dismisses cleanly on frame 1 without fighting our fade.

4. **Hardware-accelerated `LaunchCoverView` overlay (cold launch only):**
   - Mount an edge-to-edge native Android `ViewGroup` overlay (e.g. `ui/launch/LaunchCoverView.kt` + pure Kotlin model `LaunchCoverSpec.kt` for JVM tests) above Compose in `MainActivity` (outside `safeDrawingPadding()` so the opaque background covers behind system bars).
   - Cold-launch only: gate with a process-scoped flag on `RunnerApp`/`RunnerContainer` (`consumeColdLaunchCover()`, once per process start) AND `savedInstanceState == null`. Fold/unfold, rotation, Activity recreation, deep-link `onNewIntent`, and background resume must NEVER replay it.
   - Two-stage RenderThread `View.ALPHA` `ObjectAnimator` timeline (main-thread cold-start work must not stall the fade):
     - `0–400 ms`: hold mark + slogan (`alpha = 1f`) on opaque launch background (`alpha = 1f`).
     - `400–600 ms`: fade mark + slogan (`1f -> 0f`, ease-out) while background remains `1f` opaque so underlying screens/loading rows never bleed through the artwork.
     - `600–800 ms`: fade background (`1f -> 0f`, ease-out), then detach `LaunchCoverView`.
   - Opacity-only (no scale/translation). If `!ValueAnimator.areAnimatorsEnabled()`, still complete and detach cleanly via `Handler`/`postDelayed` or immediate completion so the cover never stalls opaque.
   - Never wait on account/host/network data; non-interactive touch passthrough (`dispatchTouchEvent` returns `false`, `isClickable = false`, `isFocusable = false`); hidden from accessibility (`IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS`); cancel animators/callbacks in `onDetachedFromWindow()`.

## Verification

1. **Automated (`coder`):**
   - JVM unit tests (`ui/launch/LaunchCoverTest.kt`): Dark/Light palette values independent of app theme, timeline offsets (`400 ms` hold, `400–600 ms` artwork fade, `600–800 ms` background fade), process-scoped cold-launch gate (fires once, never on recreation/resume), and animators-disabled completion fallback.
   - Run `make verify` (Debug APK, full JVM test suite, Android Lint) and `git diff --check`. Zero new lint issues or broad suppressions.
2. **Review (`reviewer`):**
   - Review full uncommitted diff (`git status`, `git diff`): palette/geometry/timing accuracy, SplashScreen handoff alignment, system-bar contrast handoff, no config-change replay or animator leak, zero new dependencies, public-repo hygiene (no private repo names, `/Users/` paths, or secrets).
3. **Live emulator QA (`qa` on `runner_phone` API 37):**
   - **No desktop `runner-dev` or `script/qa-lock` required.** Verify the exact reviewed Debug APK SHA-256 on `runner_phone` (`adb shell screenrecord` + `ffmpeg` frame inspection):
     1. **System Dark + Runner Dark:** `#1C1D23` splash + tile-less `#00FF9C` chevrons → hold → mark+slogan vanish before app reveals → background fades cleanly with no jump.
     2. **System Light + Runner Light:** `#E2E4E9` splash + `#00A66A` chevrons + `#555863` slogan → same two-stage fade.
     3. **Opposite appearances (System Light + Runner Dark; System Dark + Runner Light):** toggle in-app Appearance in Settings (via Skip), force-stop, cold-launch, verify splash + cover follow **system** appearance with zero premature bleed-through while mark/slogan is visible.
     4. **Non-replay & regression:** Home → resume (no replay); rotate/config change (no replay); confirm `FirstLaunch` and `Settings → About` keep the tiled `RunnerBrandMark`.
   - Write record to `docs/tests/runs/12-launch-screen-emu.md` and keep evidence under `/tmp/runner-android-qa-12-launch/`. Restore emulator night mode, rotation, and stop any AVD started by QA. Keep repo free of private repo names, `/Users/` paths, and secrets.

## Handoffs

1. `coder` implements, runs `make verify` + `git diff --check`, and messages `reviewer` with branch, base SHA, changed/untracked files, and checks.
2. `reviewer` reviews the diff and reports must-fix issues or `NO REMAINING MUST-FIX ISSUES`. Only `coder` edits code.
3. After clean review, `coder` freezes the diff + Debug APK SHA-256 and hands off to `qa`.
4. `qa` verifies the exact APK on `runner_phone`, writes `docs/tests/runs/12-launch-screen-emu.md`, and reports `NO REMAINING MUST-FIX QA ISSUES` or concrete defects back to `coder`.
5. On clean QA pass, `coder` broadcasts final summary and stops with changes uncommitted.
