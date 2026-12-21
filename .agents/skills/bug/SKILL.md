---
name: bug
description: Report, list, or manage bug reports as GitHub issues
---

# Bug reporting

Use `/bug <action> [args]` in `yicheng47/runner-android`. Follow the [execution rules](../../../AGENTS.md#issues-and-execution-mode) before implementing a fix. Do not commit or push without explicit authorization.

## `new`

1. Capture actual and expected behavior and reproduction steps. Ask only for missing details, including whether a fold, resize or keyboard transition triggers the bug. Inspect the affected code and identify relevant files. Distinguish a suspected cause from a reproduced one.
2. Use a stated priority or propose one and confirm it before filing. P0 covers release blockers, data loss, security issues or a critical regression. P1 breaks a common path, P2 has a workaround or is infrequent, P3 is a minor edge case. Propose readiness at the same time.
3. Use `agent-ready` for a small, understood fix that can be verified in one pass. Use `needs-design` for an unresolved decision or missing UI design. Leave both off for an investigation, a substantial fix or a reproduction that needs another device.
4. Create the issue with `gh issue create --label bug`, exactly one priority, at most one readiness label and either the named milestone or `--label backlog`. Use `bug: <short description>` with Description, Expected behavior, Steps to reproduce, Relevant code and Environment. Include the affected app version and code (check `app/build.gradle.kts` for this checkout), device, Android version, posture and host Runner version where known. Report the URL, priority, readiness and schedule.
5. For a desktop cause, link the corresponding public Runner issue from Android. Only file a public issue when authorized. Describe the client contract there and keep closed hosted service internals and pricing out.

## `list` and `view <number>`

Run `gh issue list --label bug --state open --limit 50 --json number,title,labels,milestone,createdAt,assignees`. Sort by P0 through P3, then unprioritized, oldest first within a group. Show priority, readiness, number, title, milestone or backlog, creation date and assignees. Flag missing priorities or schedules. For closed bugs include state and use `--state all`. Use `gh issue view <number>` for the full report, priority, comment count and state.

## Manage existing issues

Use `gh issue edit <number>` for labels and milestones. Confirm the resulting state.

- `prioritize <number> <P0|P1|P2|P3>` replaces the old priority with exactly one label.
- `ready <number> <agent-ready|needs-design|none>` removes the previous readiness and sets the selected label unless it is `none`.
- `schedule <number> <milestone|backlog>` uses `--milestone <name> --remove-label backlog` or `--remove-milestone --add-label backlog`. Priority is independent of scheduling.
- `close <number>` uses `gh issue close <number>`.
