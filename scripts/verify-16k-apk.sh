#!/usr/bin/env bash
set -euo pipefail

apk="${1:?Usage: verify-16k-apk.sh <path-to-apk>}"
if [[ ! -f "$apk" ]]; then
    echo "APK not found: $apk" >&2
    exit 1
fi

host=$(uname -s | tr '[:upper:]' '[:lower:]')
ndk_home="${ANDROID_NDK_HOME:-${ANDROID_HOME:-}/ndk/29.0.14206865}"
readelf="${LLVM_READELF:-$ndk_home/toolchains/llvm/prebuilt/$host-x86_64/bin/llvm-readelf}"
if [[ ! -x "$readelf" ]]; then
    readelf=$(command -v llvm-readelf || command -v readelf || true)
fi
if [[ -z "$readelf" || ! -x "$readelf" ]]; then
    echo "Could not locate llvm-readelf (checked $ndk_home)." >&2
    exit 1
fi

tmp_dir=$(mktemp -d)
trap 'rm -rf "$tmp_dir"' EXIT

libs=()
while IFS= read -r line; do
    [[ -n "$line" ]] && libs+=("$line")
done < <(unzip -Z1 "$apk" 'lib/*/*.so' 2>/dev/null || true)

if [[ ${#libs[@]} -eq 0 ]]; then
    echo "No native .so libraries packaged in $apk" >&2
    exit 1
fi

for entry in "${libs[@]}"; do
    unzip -qq -o "$apk" "$entry" -d "$tmp_dir"
    so="$tmp_dir/$entry"
    "$readelf" -lW "$so" | awk -v entry="$entry" '
        $1 == "LOAD" {
            print entry, $0
            n++
            align = tolower($NF)
            if (length(align) < 6 || (length(align) == 6 && align < "0x4000")) bad = 1
        }
        END {
            if (!n) { print entry, "missing LOAD segments" > "/dev/stderr"; exit 1 }
            if (bad) { print entry, "has LOAD segment aligned below 16 KB (0x4000)" > "/dev/stderr"; exit 1 }
        }'
done

zipalign_bin=$(command -v zipalign || true)
if [[ -z "$zipalign_bin" && -n "${ANDROID_HOME:-}" ]]; then
    zipalign_bin=$(ls -1 "$ANDROID_HOME"/build-tools/*/zipalign 2>/dev/null | sort | tail -n 1 || true)
fi
if [[ -n "$zipalign_bin" && -x "$zipalign_bin" ]]; then
    echo "Verifying APK 16 KB zip alignment with $zipalign_bin..."
    "$zipalign_bin" -c -P 16 4 "$apk"
else
    echo "zipalign not found on PATH or ANDROID_HOME; ELF LOAD alignment passed."
fi
echo "16 KB alignment check passed for $apk (${#libs[@]} native libraries)."
