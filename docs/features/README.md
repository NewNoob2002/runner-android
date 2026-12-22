# Feature specs

Keep active specs here and priorities in the [roadmap](../roadmap.md). Review completed specs at the [release sweep](../README.md#release-sweep).

A feature is filed as a GitHub issue with the `feature` skill, and its spec is written on the feature's branch when development starts, named after the issue: `{issue}-{slug}.md`. When a feature needs `runnerd` or companion-protocol changes, the public [runner](https://github.com/yicheng47/runner) repo specifies that side under its own issue; link to it from here, never from there to here.

## Active

- [`19-github-releases-update-check.md`](./19-github-releases-update-check.md) — GitHub Releases app update checker, quiet Settings gear dot, `Settings → About` 8-state update card, in-app APK download with `SHA256SUMS.txt` verification, and native Android install confirmation ([issue #19](https://github.com/yicheng47/runner-android/issues/19)).
- [`21-nightly-release-channel.md`](./21-nightly-release-channel.md) — Build-baked `nightly` release channel matching desktop's two-channel style: unified UTC-minute `versionCode`, `nightly.yml` + `nightly-on-merge.yml` rolling prerelease workflows, channel-aware updater, and Nightly labels in Compact Settings/About ([issue #21](https://github.com/yicheng47/runner-android/issues/21)).
