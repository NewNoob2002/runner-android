# Runner Android validation

Start with [Test Scope](../../AGENTS.md#test-scope). Name each changed behavior, the check that covers it and why. Select affected cases from the table and add feature-specific ones. These are planned checks as the corresponding features land. A passing skeleton build says nothing about pairing, terminal or foldable behavior.

| Change | Checks |
|---|---|
| Build or dependencies | Run `make verify` in the candidate worktree. Check the APK, JVM results and Android Lint report. |
| Protocol, channel, connection or store | Run `make build` and `make test`. Exercise affected golden messages, transitions, ordering and recovery with injected transports. Use a real host for observable app behavior. |
| Layout or navigation | Run `make emu DEVICE=<emulator-serial>` on the affected AVDs. Check Compact and back navigation. Include posture transitions when the change or approved test scope calls for them. |
| Terminal, input or lifecycle | Exercise affected paths on a real session. Check draft and scrollback continuity, settled viewport size, connection identity, Chinese IME composition, gestures or keyboard focus as applicable. |

Only the maintainer runs `make device` on a physical phone or foldable. Record physical-device observations separately from emulator evidence. Missing prerequisites block a required case. Installing SDK components, NDKs or system images requires approval.

## Emulator selection

Before launching an emulator, write down the AVDs needed for the current approved test scope. Recheck that list after a scope change or candidate handoff and apply any newer maintainer direction. Use a phone AVD for Compact Settings checks. Add a foldable only when the change affects fold-specific behavior or the current approved scope calls for a foldable check. Run one AVD at a time unless the check requires simultaneous devices. When a device is removed from scope, stop its emulator and record its checks as Skipped with the scope decision.

## Built-in computer use on macOS

Launch the Android Emulator through a disposable `.app` before selecting it in built-in computer use. A standalone QEMU window can be visible on the desktop but absent from the app picker. Opening the bundle through LaunchServices gives the window a selectable app ID.

On Apple silicon, set `avd_home` to the directory containing the QA AVD's `.ini` file, `avd` to its name and `port` to a free even console port. If the same QA AVD is already running, stop that instance first. Run the following in a shell with those variables set. The installed SDK stays untouched.

```sh
sdk="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
emu="$sdk/emulator"
libs="$emu/lib64"
lsregister=/System/Library/Frameworks/CoreServices.framework/Frameworks/LaunchServices.framework/Support/lsregister
work=$(mktemp -d /tmp/runner-emu.XXXXXXXX)
bundle="$work/Runner QA Emulator.app"
bundle_id="com.wycstudios.runner.qa.emulator-${work##*.}"
exe=qemu-system-aarch64
mkdir -p "$bundle/Contents/MacOS"
cp "$emu/qemu/darwin-aarch64/$exe" "$bundle/Contents/MacOS/$exe"
cmp "$emu/qemu/darwin-aarch64/$exe" "$bundle/Contents/MacOS/$exe"
plist="$bundle/Contents/Info.plist"
plutil -create xml1 "$plist"
plutil -insert CFBundleIdentifier -string "$bundle_id" "$plist"
plutil -insert CFBundleExecutable -string "$exe" "$plist"
plutil -insert CFBundleName -string "Runner QA Emulator" "$plist"
plutil -insert CFBundlePackageType -string APPL "$plist"
plutil -insert CFBundleVersion -string 1 "$plist"
"$lsregister" -f "$bundle"
echo "$bundle_id"
open -n -a "$bundle" \
  --env "ANDROID_HOME=$sdk" \
  --env "ANDROID_AVD_HOME=$avd_home" \
  --env "ANDROID_EMULATOR_LAUNCHER_DIR=$emu" \
  --env "DYLD_LIBRARY_PATH=$libs/qt/lib:$libs/vulkan:$libs/gles_angle:$libs" \
  --env "QT_QPA_PLATFORM_PLUGIN_PATH=$libs/qt/plugins" \
  --env "QT_OPENGL=software" \
  --env "QT_AUTO_SCREEN_SCALE_FACTOR=none" \
  --env "QT_SCALE_FACTOR=none" \
  --env "QT_SCREEN_SCALE_FACTORS=none" \
  --args -avd "$avd" -port "$port" -no-snapshot-save -no-audio
```

Once Android boots, install the reviewed APK with `make emu DEVICE="emulator-$port"`. Select the printed bundle ID in built-in computer use. Confirm a harmless tap changes the visible screen, then return to the starting screen. Take a fresh screenshot after any window resize. At teardown stop only the QA emulator with `"$sdk/platform-tools/adb" -s "emulator-$port" emu kill` and unregister the bundle with `"$lsregister" -u "$bundle"`.

## Shared dev Runner

Desktop and mobile QA share the same development app and screen. Android QA asks the mission operator for the dev Runner and waits for confirmation, even when the computer appears online. Only the operator manages the shared desktop lock and the dev app for Android QA. Use the existing [desktop lock](https://github.com/yicheng47/runner/blob/main/script/qa-lock) from the local desktop checkout.

1. In the local `runner` checkout, the operator runs `script/qa-lock acquire --mission <id> --handle qa --timeout 540` with the actual mission ID. If busy, report the holder and retry bounded acquisition. Leave other missions' apps alone.
2. Under the lock, reuse an already running dev app or build and launch one from the local `runner` checkout (`cargo build -p runner-cli && cargo build -p runner-app`). On macOS, native computer use cannot bind cleanly to a raw `target/debug/Runner` binary and may expose only the installed production bundle, so when QA needs to drive the dev Runner UI (for example, configuring direct LAN/Tailscale routes or opening **Pair a device**), wrap `target/debug/Runner` and `target/debug/runner-agent-cli` into a disposable `.app` bundle under `/private/tmp/<run>/Runner Smoke Dev.app` with `CFBundleIdentifier = com.wycstudios.runner.smoke-dev`, verify byte-identical `cmp`/`shasum -a 256`, register it with `lsregister -f`, and launch it in a clean login environment (without `NO_COLOR` or `RUNNER_*` mission/agent variables). Confirm the dev CLI reports `com.wycstudios.runner-dev/runnerd.sock` and the dev computer is online before handing the bundle ID to QA. When the installed Runner already holds port `41920`, configure the dev Runner direct listener on a non-conflicting port (such as `41921`).
3. QA launches the reviewed Android candidate from its own worktree against the dev host over the route under test. Keep the installed Runner and existing sessions untouched. Use fresh test sessions and archive only those created for the check. When a check needs a 6-digit Relay PIN on the shared dev Runner, QA has standing authorization to set a disposable 6-digit test PIN directly on the dev host via **Settings → Remote → Change PIN** (or `runner-dev remote pin`) without asking the maintainer to enter or hand off a PIN; keep the disposable PIN out of the mission feed, repository, and screenshots, never touch the installed Runner's PIN, and do not block on restoring the prior dev PIN.
4. After QA wraps up, the operator quits only the dev app or smoke wrapper they started, unregisters any temporary `.app` wrapper from LaunchServices (`/System/Library/Frameworks/CoreServices.framework/Frameworks/LaunchServices.framework/Support/lsregister -u "$smoke_bundle"`), waits for it (and any daemon started solely for the run) to exit, then runs `script/qa-lock release --mission <id> --handle qa`. Leave any pre-existing dev app or daemon with unrelated user sessions running.

## Hosted Hub sign-in QA

Live Hub sign-in and enrollment checks always run against the real hosted Hub (`https://runner.yeelinks.com.cn`, never a local stub or reversed test server), following Runner's [browser approval procedure](https://github.com/yicheng47/runner/blob/main/docs/tests/full-smoke-test.md#browser-approval-for-remote-access-tests). QA approves emulator enrollment codes itself directly in desktop Chrome's already-signed-in test account without asking the maintainer to approve manually, and never switches to a personal account. Prefer Chrome's Hub approval/Add dialog (or paste/set the complete verified Hub URL rather than typing key-by-key, so codes are never submitted to a search engine), verify the enrollment code matches before approving, sign out of disposable enrollments during teardown, and redact enrollment codes, credentials and account details from committed docs and screenshots.

For same-phone return, use the official package with keep-alive off. Open the verification link from Runner, sign in and approve on that phone. Check for one return and one completed sign-in. Repeat with automatic opening blocked, then tap **Return to Runner**. Test denial and manual return separately. Record desktop approval separately because it cannot exercise Android's automatic return.

## Compact terminal and lifecycle regressions

- Check cold launch in both system appearances. The launch cover should fade into the app and Sessions should show a skeleton only while awaiting its first snapshot. Refreshing an existing list should preserve its content.
- Open an agent and a shell. In floating and docked layouts, tap **…**, verify the correct extra keys, hold and release each arrow, then restore the customized row. Confirm that **…** and the keyboard button respond independently. Check Shift+Tab and Ctrl+R against a live terminal.
- In Live terminal mode with Gboard Chinese Pinyin active, compose and backspace within a Pinyin sequence, accept partial and full candidates, enter Chinese punctuation, and confirm English typing stays free of autocorrect while Draft handoff still works.
- Compare displayed route latency with ping round trips after connecting. Lock and unlock the device, verify session recovery and check that an explicit disconnect stays disconnected. Test terminal control transfer, drafts, mission replies and notification navigation with an owned host.
- On Stable and stamped Nightly builds in Runner Dark and Runner Light at `360 dp` and `412 dp`, verify Settings gear dot / About version pill discovery, Skip persistence, offline retry and Releases fallback, in-app APK download + `SHA256SUMS.txt` verification surviving navigation and fold transitions without dropping a live session, and Android install-source permission return. Reserve signed same-key in-place Stable ↔ Nightly upgrades for physical hardware (`make device`).

## Evidence

Keep plans in `docs/tests/<issue>-<slug>.md` when needed. For a feature or bug append each attempt to `docs/tests/runs/<issue>-<slug>-<device>.md`. Reserve `runs/YYYY-MM-DD-<device>.md` for broader smoke or release runs. Keep a run separate from the reusable checks.

Record the date, branch, revision and any uncommitted diff, APK identity, device or AVD, Android version, posture, route and host version/platform as applicable. For each check include expected and observed behavior, evidence and one result.

| Result | Meaning |
|---|---|
| Passed | The expected behavior was observed on the named candidate. |
| Failed | The check ran and the observed behavior differed. |
| Blocked | A prerequisite prevented the check. Name it. |
| Skipped | The check was deliberately omitted. State why. |

Preserve failed attempts and record any scope change. A required Failed, Blocked or Skipped check prevents a pass. Remove secrets, pairing links and private session content from evidence.
