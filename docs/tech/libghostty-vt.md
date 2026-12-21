# Android terminal and libghostty-vt 1.0.2

## Renderer decision

Runner needs to ingest arbitrary remote bytes, keep the last host-confirmed grid during keyboard and rotation animations, and release credit for each encrypted frame once parsing finishes. [expo-libghostty](https://github.com/arcboxlabs/expo-libghostty#readme) has an Android Canvas renderer and accepts PTY bytes. Its documented API is an Expo view that reports local grid changes and exposes no per-write parse receipt. Its [Android release](https://github.com/arcboxlabs/expo-libghostty/releases) also uses a different Ghostty revision. The Android app therefore embeds [Ghostty VT](https://lib.ghostty.org/vt/) directly, with a Kotlin View and a small C JNI layer.

## Reproduce the build

Use JDK 21, the Android SDK with platform 37, Android NDK 29.0.14206865, Zig 0.17.1, a host C compiler, Bash, curl, tar, shasum and cmp. The script supports macOS and Linux hosts with the corresponding NDK toolchain. Set `ANDROID_HOME` to the SDK and `JAVA_HOME` to the JDK. By default the script looks in `$ANDROID_HOME/ndk/29.0.14206865`. Set `ANDROID_NDK_HOME` to override it.

```sh
make verify
```

Gradle's `buildTerminal` task invokes [scripts/build-ghostty.sh](../../scripts/build-ghostty.sh) before packaging either build variant. The first build fetches the two [upstream release archives](https://release.files.ghostty.org/libghostty-vt/1.0.2/) and verifies the SHA-256 pins from [Runner's vendor manifest](https://github.com/yicheng47/runner/blob/main/vendor/libghostty-vt.vendor.json). Source and build products stay in `app/build/ghostty/`. A clean build repeats the download. The build needs no desktop checkout.

| Archive | SHA-256 |
| --- | --- |
| libghostty-vt-1.0.2.tar.gz | `1dcafa8a3357f3a6bbf4f2696e61de611400c5469518716793dfffd35f008b3e` |
| libghostty-vt-1.0.2-deps.tar.gz | `c56156dbea82fdf71f13bf0d704cdf4393b6a04208d7f9691e0d7f60c7f9ca4d` |

Zig builds a PIC static archive in ReleaseFast mode with the supplied dependency directory and SIMD disabled. The release's build metadata uses the Ghostty application version `1.4.1-dev`. The VT release itself is `vt-1.0.2` at `573c4a21e02311ae87844af26b6a7a179f82858e`. NDK Clang links the archive and [JNI bridge](../../app/src/main/terminal/native/ghostty.c) into `jni/<abi>/librunner_vt.so` for `arm64-v8a` and `x86_64` targeting API 31. The linker uses `-z max-page-size=16384`. The script prints every LOAD segment with `llvm-readelf -lW` and fails for alignment below `0x4000`. Gradle packages only the Android libraries. The separate `buildHostTerminal` task links the same bridge for JVM tests on the build machine.

The text renderer consumes no Kitty graphics, so both builds set `-Dvt-features=-kitty-graphics`. Ghostty still consumes those escape sequences. This removes Wuffs, whose hidden allocation stubs in a libc-free Zig archive otherwise intercept JNI's `calloc` and `free` on Android. The script checks the final dynamic symbols with `llvm-nm` and fails unless both calls resolve through Android's libc.

Ghostty's MIT license and dependency notices are under `app/src/main/assets/licenses/`. The four JetBrainsMonoNerdFontMono faces, OFL and Nerd Fonts notice are under `app/src/main/assets/fonts/`.

## Ownership and ordering

The application-scoped HostStore retains a TerminalController and synchronized TerminalEngine per open session. The connection event collector feeds the native parser directly in wire order. Each snapshot chunk can unlock the next read, even when several have the same sequence number. HostStore returns the exact frame receipt after the synchronous write. Output and resize events cannot be lost to Compose state conflation. Android draws the latest available render state on the next animation frame. Ghostty's PTY writer stays unregistered so runnerd alone answers terminal queries.

A fresh snapshot replaces the previous parser, including any incomplete escape. The final chunk seeds the host's preceding codepoint before finishing the supplied continuation bytes. A continuation that starts in an earlier chunk remains unfinished across the boundary. Ghostty 1.0.2 has no public setter for the CSI b repeat register, so the build appends [one snapshot helper](../../app/src/main/terminal/native/preceding.zig) to the extracted terminal C API module. Recheck the helper and the key and style constants on every upgrade.

The host formatter includes its entire desktop palette as OSC 4 sequences. At the snapshot boundary the helper restores the Android theme's first 16 ANSI colors directly in Ghostty without disturbing an unfinished escape. Higher indexed colors, explicit RGB and subsequent live OSC 4 updates remain intact.

Host snapshots and resize notifications determine the VT grid and mouse pixel geometry. The View fits that grid while HostStore debounces requested sizes for 200 ms. When the phone controls the grid and its width changes, HostStore allows an extra 350 ms for the keyboard to return after rotation. If the keyboard leaves room for less than half the grid, the View follows the visible cursor and translates touch coordinates back into host rows. Each dirty row becomes a hardware display list. Cursor blink, selection and link hit testing reuse the row data. Android provides system fallback for missing glyphs. Link activation accepts HTTP and HTTPS targets, including OSC 8 targets.

Live input commits IME text through a private InputConnection. Draft uses a multiline Compose editor backed by the session draft. Sending encodes one paste with the current bracketed-paste mode and appends Return in the same ordered input operation. Mouse tracking and alternate scroll are taken from the active VT. Read-only gestures always use local scrollback.
