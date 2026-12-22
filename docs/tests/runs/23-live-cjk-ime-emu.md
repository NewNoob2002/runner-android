# #23 Live terminal CJK IME emulator QA

## 2026-12-22 · Inline fix candidate

**Verdict: Passed.** Gboard Chinese (Simplified) Pinyin and English Live terminal input passed on Android 17 (API 37) against a live `zsh` session over direct LAN.

### Candidate and environment

- Branch `fix/23-live-cjk-ime`, base `751c428` (`origin/main`), Debug APK `0.1.0 (1)`, SHA-256 `a09755e3b34c9539d8e71d0e9318eb32e84cb0285b91bb7783338f00c3d7943b`.
- Automated checks: `make verify` (`assembleDebug`, 169 unit tests including `TerminalInputTest`, `lintDebug`), 16 KB APK ELF/zip alignment check (`8` native libraries), and `git diff --check` all passed.
- Disposable portrait phone AVD on Android 17 (API 37, `google_apis_ps16k`, `arm64-v8a`, `1080 × 2424` at `420 dpi`) with Gboard (`com.google.android.inputmethod.latin`) configured for English (US) and Chinese (Simplified) Pinyin.
- Connected over direct LAN (`41925`) to an isolated disposable macOS `runnerd` (`0.22.0 dev`) running a live `zsh` shell. Evidence screenshots captured under `/tmp/runner-qa-23-evidence/`.

### Results

| Check | Result | Observed behavior and evidence |
| --- | --- | --- |
| Live `EditorInfo` and Gboard Chinese activation | Passed | Raising Gboard in Live terminal mode reported `inputType=0xa0001` (`Normal[NoSuggestion|MultiLine]`, `IncognitoMode=true`, no `VISIBLE_PASSWORD`). Tapping Gboard's Globe key activated `AsyncChineseProcessorBasedIme` (`拼音`) directly in Live mode (`03-live-gboard-open.png`, `06-gboard-zh.png`). |
| Chinese Pinyin composition, Backspace in composition, and UTF-8 commit | Passed | After `echo `, composed `nihaox` and tapped Backspace; Gboard deleted `x` from `ni hao` without altering `echo `. Selecting `你好`, composing `shijie`, selecting `世界`, and pressing Enter executed `echo 你好世界` and printed `你好世界` in `zsh` (`07-zh-composing.png`, `08-zh-committed.png`). |
| Partial Pinyin candidate selection and Chinese punctuation | Passed | Composed `nihaoshijie`, selected partial candidate `你好` (`你好shi jie` remained composing with `世界` candidate), selected `世界`, entered `。`, and Backspace deleted `。` leaving `你好世界` (`12-zh-long-composing.png`, `13-zh-partial-select.png`, `14-zh-partial-done.png`). |
| English Live typing, no autocorrect, and KeyBar `Tab`/`^C` | Passed | Typed `echox` + Backspace + Space (`echo `), `pwd` (appeared before Space and executed `/tmp/runner-qa-23-proj`), `mkdir `, typo `teh ` (unchanged, no autocorrect), `^C`, and `ls |tm` + KeyBar `Tab` (completed `tmdiagnose tmutil`) (`05-en-live.png`, `09-en-no-space.png`, `10-en-pwd-mkdir.png`, `11-en-teh-space.png`, `15-en-tab-complete.png`). |
| Draft mode handoff and crash check | Passed | Opening Draft from the KeyBar switched focus cleanly to `BasicTextField` (`Normal[MultiLine|AutoCorrect]`) with zero exceptions in logcat (`16-draft-open.png`). |
| Physical-device verification (`make device`) | Skipped | Maintainer-only per `AGENTS.md`. |

### Cleanup

Stopped the disposable AVD (`adb emu kill`), stopped the isolated `runnerd`, confirmed zero leftover QA processes, and removed temporary `/tmp` AVD/daemon/project directories.
