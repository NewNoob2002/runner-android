# Feature specs

Keep active specs here and priorities in the [roadmap](../roadmap.md). Review completed specs at the [release sweep](../README.md#release-sweep).

A feature is filed as a GitHub issue with the `feature` skill, and its spec is written on the feature's branch when development starts, named after the issue: `{issue}-{slug}.md`. When a feature needs `runnerd` or companion-protocol changes, the public [runner](https://github.com/yicheng47/runner) repo specifies that side under its own issue; link to it from here, never from there to here.

## Active

- [`28-install-heartbeat.md`](./28-install-heartbeat.md) — Anonymous daily active-install heartbeat (`POST https://runnersh.dev/api/heartbeat`) and minimal single-card `Settings → Privacy` screen ([issue #28](https://github.com/yicheng47/runner-android/issues/28)).

Shipped feature decisions live in [`docs/arch/arch.md`](../arch/arch.md), and historical QA evidence stays in [`docs/tests/runs/`](../tests/runs/).
