# Runner Android Docs

Project markdown lives here, laid out like [Runner's docs](https://github.com/yicheng47/runner/tree/main/docs). Keep repo docs close to the code.

## Layout

- [`roadmap.md`](./roadmap.md) — the plan during the MVP: milestones, upstream prerequisites, foundation decisions, and delivery order. Dated; update it when work lands or the order changes.
- [`arch/arch.md`](./arch/arch.md) — architecture reference: native Android boundaries, foldable lifecycle, companion protocol v1, encryption, routes, and Ghostty VT boundary.
- [`arch/runner-gt.md`](./arch/runner-gt.md) — Runner GT fork identity, differences from upstream, local signing keystore generation, required GitHub Actions secrets, and release steps.
- [`product/vision.md`](./product/vision.md) — product direction: single-pane phone and foldable cover MVP, deferred unfolded foldable experience, connection model, and non-goals.
- [`features/README.md`](./features/README.md) — feature specs (`{issue}-{slug}.md`), written when development starts on the feature's branch.
- [`impls/README.md`](./impls/README.md) — tactical implementation plans; mission briefs live in `impls/briefs/`.
- [`tests/README.md`](./tests/README.md) — validation plans, shared dev-host QA rules, and device/emulator run records.
- [`tech/README.md`](./tech/README.md) — deep dives on pinned dependencies and native libraries (Ghostty VT, Noise/CPace, foldable window APIs).

## Release sweep

At a production release or requested cleanup, update the roadmap and move durable decisions into the architecture reference. Keep outstanding work in issues. Review completed specs and plans for lasting architectural, migration or compatibility context. Retain important records in each folder's `archive/` with a reason in its index. Routine completed plans and specs can be pruned after preserving unique information and checking references.

Keep active work in place. Follow [brief retention](impls/briefs/README.md) and preserve test results, implementation history and review evidence separately. Promote useful cases into [validation](tests/README.md) without claiming they have been run again. Check links before removing obsolete docs and protect uncommitted work.
