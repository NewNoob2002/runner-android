# Runner Android Agent Guide

This file is the repo-wide guide for any coding assistant working on Runner Android. `CLAUDE.md` is a symlink to it; keep shared conventions here, never only in a tool-specific file.

## Product Context

Runner Android is the open-source native Android companion to [Runner](https://github.com/yicheng47/runner), the desktop app where terminal agents work together. It ships one adaptive Kotlin app starting with a polished **Compact** single-pane flow for standard Android phones and foldable cover screens (matching Runner's mobile experience), with an **Expanded** two-pane foldable/tablet cockpit (led by Samsung Galaxy Z Fold 8) deferred to a follow-on milestone. Stage 1 is TUI only: direct chats, mission agents, and shells open as real live terminals rather than structured chats, while mission feeds are structured Markdown event streams. The [product direction](docs/product/vision.md) defines the screens, routes, Android-native features, and non-goals.

Vocabulary follows the desktop. A **host** is a computer running `runnerd`. **Role**, **crew**, **mission**, **session**, **tab**, **pane**, and **event** mean what they mean in Runner's [AGENTS.md](https://github.com/yicheng47/runner/blob/main/AGENTS.md).

## Public Client, Closed Hosted Service

Both this repository (`yicheng47/runner-android`, AGPLv3) and Runner desktop (`yicheng47/runner`, MIT, including `runnerd` and `runner-core`) are public open-source repositories. The optional hosted relay service is closed source. Keep hosted service internals and pricing out of public docs and issues: describe only what the client sends and receives over the wire.

Keep end-to-end encryption in `runnerd` and this app so no relay can read session content or test PIN guesses offline. The companion protocol's wire types and golden files live in `runner-core`; when a message changes, start there and refresh fixtures with `scripts/copy-companion-fixtures.py`. [docs/arch/arch.md](docs/arch/arch.md) has the architecture.

## Stack

Build a native Android app. Kotlin and Jetpack Compose own the app, UI, navigation, input, and lifecycle. Do not introduce a cross-platform application framework. Use Runner's mobile UX as the behavioral reference for Compact, and share protocol contracts and fixtures with desktop. Implement the protocol and secure channel in Kotlin and use Ghostty VT with a native Android rendering surface; check for an existing maintained Android Ghostty renderer before building a custom one. See [native libraries](docs/arch/arch.md#7-native-libraries).

- Native Android in Kotlin with Jetpack Compose, Material 3, and Material 3 Adaptive (`WindowSizeClass` / `ListDetailPaneScaffold`) plus `androidx.window` for foldable posture and hinge geometry.
- Android Gradle Plugin 9 (built-in Kotlin), Gradle Kotlin DSL, and `gradle/libs.versions.toml` as the single dependency source of truth.
- `minSdk = 31` (Android 12+), `compileSdk = 37`, `targetSdk = 37`, `applicationId = com.newnoob.runnergt.android` (Kotlin `namespace` remains `com.wycstudios.runner.android`).
- Dark-first UI matching Runner's desktop and mobile palettes (`#1C1D23` canvas/terminal, `#24262D` panels, `#DCDCE0` foreground, `#00FF9C` accent, plus 12 paired dark/light app and terminal themes including Runner Light `#E2E4E9` / `#ECE7DF`).
- Keep runtime dependencies FOSS-friendly (e.g., CameraX + ZXing for QR pairing instead of Google Play Services ML Kit) so open-source builds and non-GMS devices work cleanly.

## Project Map

- `app/src/main/java/com/wycstudios/runner/android/`: application source organized by `models/`, `services/`, `stores/`, `terminal/`, and `ui/` as layers land.
- `app/src/test/` holds JVM tests. The skeleton has a placeholder test; add protocol goldens, channel vectors, state transitions, and continuity cases with the corresponding code.
- `app/src/androidTest/` is the destination for instrumented UI and foldable posture tests as they land.
- Design sources live in Pencil (`runner/android/runner_android.pen` in the project's private design repository), holding the single-pane Compact Android baseline, Android-specific keep-alive/notification screens, and future foldable frames.
- `docs/`: laid out like Runner; see [docs/README.md](docs/README.md).
- `.agents/skills/`: repo skills `feature` and `bug` for filing and managing GitHub issues. `.claude/skills/` symlinks to them.

## Development Commands

- `make build`: assemble the Debug APK (`./gradlew :app:assembleDebug`). Does not install or launch.
- `make release`: assemble the Release APK (`./gradlew :app:assembleRelease`).
- `make test`: run JVM unit tests (`./gradlew :app:testDebugUnitTest`).
- `make lint`: run Android Lint on Debug (`./gradlew :app:lintDebug`).
- `make verify`: run debug build, unit tests, and lint together without installing the app.
- `make fixtures`: refresh pinned test data from a local desktop `runner` checkout. Review the pin and file list before refreshing.
- `make emu`: build Debug, install on a running Android emulator via `adb` (guarded to `emulator-*` serials), and launch the app.
- `make device`: build Debug, install on a connected physical Android device (over USB or Wireless ADB), and launch it. Select a specific serial with `DEVICE=<serial>`; pass `LOGCAT=1` to follow app logs. Only the maintainer runs `make device`.
- `make clean`: run `./gradlew clean`.

Do not download Android SDK packages, NDKs, or system images without authorization.

## Test Scope

List the changed behaviors and the checks that exercise them, including direct regressions. Run `make build` and `make test` after Kotlin or Gradle changes, or `make verify` to include lint. Drive real state machines with injected dependencies. Prefer tests for transitions, ordering, filtering, and continuity. Keep demo modes and test-only branches out of production code.

Require live QA for visible UI and behavior a user can exercise in the app, including changes to state ownership across Activity recreation. Select AVDs using the [emulator selection procedure](docs/tests/README.md#emulator-selection) and run the affected cases with `make emu`. Connect to the dev Runner for real host behavior. Test IME, gestures, and terminal input when those paths change. Only the maintainer runs physical-device checks. A docs-only or build-only change can be verified without live QA.

For macOS QA with built-in computer use, start the Android Emulator through a [disposable macOS app bundle](docs/tests/README.md#built-in-computer-use-on-macos). The standalone QEMU window can be invisible to the app picker. Select the bundle by ID and verify a harmless tap before starting the test.

Follow the [QA procedure](docs/tests/README.md) for the shared desktop lock, candidate identity, isolation, and evidence. A feature passes when every required check passes. Record blocked and skipped checks separately and preserve failures across retries.

## Issues and execution mode

Use the [feature](.agents/skills/feature/SKILL.md) and [bug](.agents/skills/bug/SKILL.md) skills. Investigate first and report the cause or open question, affected surfaces, and checks. A request to investigate authorizes investigation only.

- `needs-design` means a decision, plan, or approved Pencil design is missing. Settle it with the maintainer before implementation.
- Recommend inline work for a fully specified small change (`agent-ready`). A larger change or one that benefits from independent review usually warrants a crew.
- Confirm inline work or the specific Runner crew with the maintainer before implementing, including after design approval. Honor a mode already named for the task. Use only Runner for approved delegation. Confirm commits, pushes, PRs, and merges separately unless already authorized.

## Design

Product and UX come first: UI is designed in Pencil before implementation. Single-pane Compact frames align with Runner's settled mobile IA, palette, and density while using native Material 3 tonal surfaces, crisp `1 dp` outlines, Android navigation icons, modal bottom sheets where appropriate, and docked keyboard bars. Stop after design for sign-off before writing UI code.

## Engineering Conventions

- Follow existing local patterns before adding abstractions; keep changes scoped to the request.
- Preserve fold/unfold and configuration continuity: never destroy WebSockets, `SecureChannel`, `TerminalSession`, or compose drafts across screen-size or orientation changes, and debounce terminal `viewport` resizes across hinge or keyboard animations.
- Do not revert user changes. Inspect dirty working trees first and preserve unrelated edits.
- Keep comments rare; explain non-obvious intent, not mechanics.
- Markdown prose is one paragraph per line, with no hard wraps.

## Commit And PR Conventions

- An authorized crew mission ends in an open pull request by default: the crew works on its own branch in its own worktree, commits, pushes, opens a non-draft PR against `main` after clean review and QA, and drives CI green, then stops for the maintainer to review and merge. Outside a crew mission, commit, push, open a PR, or merge only when explicitly authorized; while a fix is being tested live on a physical device, wait for confirmation before committing.
- Destructive commands (`git reset --hard`, `git checkout .`, `git clean -f`, force pushes, deleting data outside temp paths) need confirmation each time.
- Focused commits with an imperative subject. Common scopes: `ui`, `fold`, `terminal`, `pairing`, `protocol`, `channel`, `route`, `service`, `build`, `docs`.
- A standalone doc-only change is committed straight to `main` with no branch or PR when authorized. A feature's spec, implementation plan, mission brief, and test record stay on its feature branch and land with the code.
- Link the issue in the PR with `Fixes #<n>` for completed work or `Refs #<n>` for partial work. Include validation evidence and any outstanding checks. Keep the description current if scope changes.
- When a branch needs updating, rebase onto `origin/main`. Get confirmation before a force push and use `--force-with-lease`. Authorized mission PRs land as merge commits (`gh pr merge --merge`) after clean review, required checks, and configured CI pass.

## Branches And Checkout

Each branch gets its own linked worktree at `.worktrees/<branch-with-slashes-flattened>`, created from `origin/main`:

```sh
git worktree add .worktrees/<flattened-branch> -b <branch> origin/main
```

The root checkout stays on `main`. Each worktree keeps its own Gradle `build/` outputs. Post-mission cleanup of a merged mission branch is authorized as part of merging it once clean and merged into `origin/main`; removing any other worktree or unmerged branch needs approval each time.

## Crew Missions

Use a trio for work needing live QA. Before launch, create the branch worktree and write the [brief](docs/impls/briefs/README.md) there. Keep the goal under 8 KB.

```sh
runner mission start --crew <crew> --cwd <absolute-worktree> --goal-file <brief>
```

A crew mission ends in an open pull request by default. The crew works on its own branch in its own worktree, commits, pushes, opens a non-draft PR against `main` after clean review and QA, and drives CI green; then it stops. The maintainer reviews the PR and merges it, or explicitly asks to merge after review and CI are clean. Crews do not tag or cut a release without explicit authorization. A brief's authorization states only what is specific to its mission: the approved crew and any exception to these defaults.

Keep the whole crew in that worktree. Use Runner messages for handoffs. A linked chat receives mission reports directly; do not start an extra feed watcher.

1. The coder owns implementation and automated checks, then hands the candidate to the reviewer. Identify the branch, revision, and any uncommitted changes, including new files.
2. The reviewer inspects that candidate, reports concrete findings, and names required live checks or explains why none apply. Only the coder makes fixes.
3. After clean review, QA verifies the same candidate using the [QA procedure](docs/tests/README.md), including the [macOS emulator setup](docs/tests/README.md#built-in-computer-use-on-macos) for built-in computer use, and returns evidence and gaps. If the check requires the dev Runner, QA asks the operator to provide it. The operator owns the desktop lock and app lifecycle.
4. Return failures to the coder, repeat affected review and checks, and report unresolved gaps. After clean review and QA, keep implementation, spec, brief, and test evidence together on the branch, fold any brief-only commit cleanly, push, open a non-draft PR linking the issue, and drive CI green before stopping.

## Release documentation

At a production release or requested cleanup, follow the [docs retention rules](docs/README.md#release-sweep). Preserve validation history and promote durable decisions to the architecture reference.
