# Tech Notes

Deep dives on the frameworks and native libraries Runner Android builds on, written for someone reading the code for the first time. `arch/` says how the app is designed; these notes walk through how the machinery works with pointers to pinned versions and upstream constraints.

Each note names the version it was written against. When a dependency is bumped, re-read the note against the new source and update what moved.

## Notes

- [Android terminal and libghostty-vt 1.0.2](libghostty-vt.md) covers the renderer choice, native build, snapshot replay and input.
