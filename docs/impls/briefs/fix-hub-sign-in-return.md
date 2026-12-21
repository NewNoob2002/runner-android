# Return to Runner after Hub approval on Android

## Starting point

Maintainer report before v0.1.0, no issue filed. Android branch `fix/hub-sign-in-return` in `.worktrees/fix-hub-sign-in-return` from `origin/main` at `6647cb0`. Use the absolute paths in the private Runner goal. Keep the public brief and QA record free of private service internals, local paths and account data.

## Outcome

After the user starts Runner Hub sign-in on Android and approves this phone in the same browser tab, the browser currently stays on Hub. The app may be unable to poll while backgrounded. Bring the user back to the initiating app promptly after successful approval, without requiring keep-alive, manual tab dismissal or another sign-in. Preserve manual return and polling when a browser prevents the handoff or approval happens elsewhere.

Use a narrowly scoped Android callback. Treat it only as a wake signal for an active enrollment. No credentials, device or user codes, server choice, arbitrary return targets or identity in callback URLs. Only the existing authenticated enrollment exchange can advance sign-in. Handle warm and newly created activities safely. Ignore unrelated, malformed, stale or duplicate callbacks without new enrollments, double navigation, or context loss. Coalesce resume and callback wakeups and avoid overlapping polls. Preserve cancellation, expiry, denial, retries and an approval that finishes just before return. Keep the existing pairing and notification intents working.

## Read first

Read AGENTS.md, docs/tests/README.md, docs/tests/runs/fix-device-polish-emu.md, AndroidManifest.xml, MainActivity, HubSignInScreen, CustomTabHelper, AccountStore and RunnerShell. Follow the existing signed-in routing for onboarding, Settings and pairing. Keep the fix behavioral and scoped to sign-in. No redesign.

## Checks and handoff

Coder adds focused JVM regressions for callback routing, enrollment state and wake timing. Run `make verify` and `make release`. Reviewer checks both ends of the handoff, URL handling, lifecycle races, fallback and regressions. QA runs the reviewed candidate via `make emu DEVICE=<phone-emulator>` using docs/tests/README.md. Verify foreground return with keep-alive off, correct destination, approval timing, manual close, unrelated links and cancellation. Test a callback arriving during a pending poll and no active enrollment. Test deployed Hub compatibility separately from the new callback. Do not count simulated intents or desktop approval as proof of same-phone automatic return. Record pass, failure, blocked and skipped cases distinctly, including any deployment dependency, in docs/tests/runs/fix-hub-sign-in-return-emu.md.

## Authorization

astra-trio owns implementation, review and QA. Exchange exact revisions, uncommitted changes, APK hash and redacted evidence via Runner. Stop after local validation and handoff. No commits, pushes, PRs, issues, merges, deployments, tags, releases or physical-device use.

After review the maintainer authorized the operator to open and merge the PR, document the emulator bundle setup and archive the mission. The maintainer will complete live verification before release.
