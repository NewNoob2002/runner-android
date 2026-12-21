# Mission briefs

Write `docs/impls/briefs/<issue>-<slug>.md` in the authorized branch worktree before launch. Keep the goal under 8 KB and link to detailed material. For examples by size, see [Runner's briefs](https://github.com/yicheng47/runner/blob/main/docs/impls/briefs/README.md). Older examples carry their own historical permissions and commands.

1. **Starting point** — Issue or PR, branch, absolute worktree and base revision.
2. **Outcome** — Reproduction or current behavior, desired behavior, acceptance criteria and exclusions.
3. **Read first** — Relevant source files, spec and any approved Pencil node IDs. The crew reads the design through Pencil.
4. **Checks** — Connect each check to changed behavior. Include the Android commands, AVDs, routes and evidence path that apply. For built-in computer use on macOS, include the [emulator app bundle setup](../../tests/README.md#built-in-computer-use-on-macos) in the QA handoff. For live host QA specify that QA waits for the operator to [provide the dev Runner](../../tests/README.md#shared-dev-runner).
5. **Handoffs** — Name the approved crew and who implements, reviews and tests. Pass the exact candidate identity and outstanding gaps through Runner messages.
6. **Authorization** — State what the maintainer authorized, including any Git actions and where to stop. Follow [Crew Missions](../../../AGENTS.md#crew-missions).

Keep active briefs. At a release, retain up to three useful examples of different sizes and preserve decisions, evidence and references before pruning other completed briefs.

The v0.1.0 examples cover [protocol and storage foundations](1-m1-protocol-channel-stores.md), [a native terminal feature](3-m3-terminal-engine.md) and [a cross-app sign-in fix](fix-hub-sign-in-return.md). Historical QA results remain in [test runs](../../tests/runs/).
