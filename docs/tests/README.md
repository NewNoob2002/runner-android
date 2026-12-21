# Runner Android validation

Start with [Test Scope](../../AGENTS.md#test-scope). Name each changed behavior, the check that covers it and why. Select affected cases from the table and add feature-specific ones. These are planned checks as the corresponding features land. A passing skeleton build says nothing about pairing, terminal or foldable behavior.

| Change | Checks |
|---|---|
| Build or dependencies | Run `make verify` in the candidate worktree. Check the APK, JVM results and Android Lint report. |
| Protocol, channel, connection or store | Run `make build` and `make test`. Exercise affected golden messages, transitions, ordering and recovery with injected transports. Use a real host for observable app behavior. |
| Layout or navigation | Run `make emu DEVICE=<emulator-serial>` on the affected phone and foldable AVDs. Check Compact, back navigation and posture transitions as applicable. |
| Terminal, input or lifecycle | Exercise affected paths on a real session. Check draft and scrollback continuity, settled viewport size, connection identity, Chinese IME composition, gestures or keyboard focus as applicable. |

Only the maintainer runs `make device` on a physical phone or foldable. Record physical-device observations separately from emulator evidence. Missing prerequisites block a required case. Installing SDK components, NDKs or system images requires approval.

## Shared dev Runner

Desktop and mobile QA share the same development app and screen. Android QA asks the mission operator for the dev Runner and waits for confirmation, even when the computer appears online. Only the operator manages the shared desktop lock and the dev app for Android QA. Use the existing [desktop lock](https://github.com/yicheng47/runner/blob/main/script/qa-lock) from the local desktop checkout.

1. In the local `runner` checkout, the operator runs `script/qa-lock acquire --mission <id> --handle qa --timeout 540` with the actual mission ID. If busy, report the holder and retry bounded acquisition. Leave other missions' apps alone.
2. Under the lock, reuse an already running dev app or build and launch one from the local `runner` checkout (`cargo build -p runner-cli && cargo build -p runner-app`). On macOS, native computer use cannot bind cleanly to a raw `target/debug/Runner` binary and may expose only the installed production bundle, so when QA needs to drive the dev Runner UI (for example, configuring direct LAN/Tailscale routes or opening **Pair a device**), wrap `target/debug/Runner` and `target/debug/runner-agent-cli` into a disposable `.app` bundle under `/private/tmp/<run>/Runner Smoke Dev.app` with `CFBundleIdentifier = com.wycstudios.runner.smoke-dev`, verify byte-identical `cmp`/`shasum -a 256`, register it with `lsregister -f`, and launch it in a clean login environment (without `NO_COLOR` or `RUNNER_*` mission/agent variables). Confirm the dev CLI reports `com.wycstudios.runner-dev/runnerd.sock` and the dev computer is online before handing the bundle ID to QA. When the installed Runner already holds port `41920`, configure the dev Runner direct listener on a non-conflicting port (such as `41921`).
3. QA launches the reviewed Android candidate from its own worktree against the dev host over the route under test. Keep the installed Runner and existing sessions untouched. Use fresh test sessions and archive only those created for the check.
4. After QA wraps up, the operator quits only the dev app or smoke wrapper they started, unregisters any temporary `.app` wrapper from LaunchServices (`/System/Library/Frameworks/CoreServices.framework/Frameworks/LaunchServices.framework/Support/lsregister -u "$smoke_bundle"`), waits for it (and any daemon started solely for the run) to exit, then runs `script/qa-lock release --mission <id> --handle qa`. Leave any pre-existing dev app or daemon with unrelated user sessions running.

## Hosted Hub sign-in QA

Live Hub sign-in and enrollment checks always run against the real hosted Hub (`https://runner.yeelinks.com.cn`, never a local stub or reversed test server), following Runner's [browser approval procedure](https://github.com/yicheng47/runner/blob/main/docs/tests/full-smoke-test.md#browser-approval-for-remote-access-tests). QA approves emulator enrollment codes itself directly in desktop Chrome's already-signed-in test account without asking the maintainer to approve manually, and never switches to a personal account. Prefer Chrome's Hub approval/Add dialog (or paste/set the complete verified Hub URL rather than typing key-by-key, so codes are never submitted to a search engine), verify the enrollment code matches before approving, sign out of disposable enrollments during teardown, and redact enrollment codes, credentials and account details from committed docs and screenshots.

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
