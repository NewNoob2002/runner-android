---
name: feature
description: File, list, or manage feature issues, and write a feature's spec when its development starts
---

# Feature management

Use `/feature <action> [args]` in `yicheng47/runner-android`. Filing, triage and scheduling touch only GitHub. Follow the [execution rules](../../../AGENTS.md#issues-and-execution-mode) before starting work. Do not commit or push without explicit authorization.

## `new <name>`

1. Use the motivation, scope and decisions already supplied. Ask only for missing details that affect scope. Include Compact phone/cover behavior and deferred Expanded foldable notes when relevant.
2. Use a stated priority or propose one and confirm it before filing. P0 blocks the next release, P1 blocks a current workflow, P2 is useful but can wait, P3 is an idea for later. Propose readiness at the same time.
3. Apply `needs-design` for unresolved UX, scope or a missing design. Use `agent-ready` only for small, fully specified work that can be verified in one pass. Leave both off for substantial specified work or an investigation. Remove `needs-design` once the questions and relevant Pencil frames are settled.
4. Create the issue with `gh issue create --label feature`, exactly one priority, at most one readiness label and either the named milestone or `--label backlog`. Use `feat: <short description>` with Motivation, Scope and any Open questions. Report the URL, priority, readiness and schedule.
5. If desktop changes are required, link the corresponding public Runner issue from Android. Only file a public issue when authorized. Describe the client contract there and keep closed hosted service internals and pricing out.

## `list`

Run `gh issue list --label feature --state open --limit 50 --json number,title,labels,milestone,createdAt,assignees`. Sort by P0 through P3, then unprioritized, with ascending issue number within each group. Include readiness, number, title, milestone or backlog, creation date and matching active spec. Flag missing priorities or schedules. For shipped work include state and use `--state all`.

## `spec <issue-number>`

Read the issue and discussion. When development starts in the [branch worktree](../../../AGENTS.md#branches-and-checkout), create `docs/features/<issue>-<slug>.md` with a lowercase kebab-case slug. Link the issue, describe behavior and non-goals, and map each change to a check. For UI cite the approved Pencil node IDs (`runner/android/runner_android.pen` or `runner/android/specs/<issue>-<slug>.pen`). Add the spec to [the index](../../../docs/features/README.md). Keep the spec, plan, brief and test record with the change.

## Manage existing issues

Use `gh issue edit <number>` for labels and milestones. Confirm the resulting state.

- `prioritize <number> <P0|P1|P2|P3>` replaces the old priority with exactly one label.
- `ready <number> <agent-ready|needs-design|none>` removes the previous readiness and sets the selected label unless it is `none`.
- `schedule <number> <milestone|backlog>` uses `--milestone <name> --remove-label backlog` or `--remove-milestone --add-label backlog`. Priority is independent of scheduling.
- `close <number>` uses `gh issue close <number>`.
