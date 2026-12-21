#!/usr/bin/env bash
set -euo pipefail

root=$(cd "$(dirname "$0")/.." && pwd)
native="$root/app/src/main/terminal/native"
build="${2:-$root/app/build/ghostty}"
version=1.0.2
src="libghostty-vt-$version"
mkdir -p "$build"
cd "$build"
fetch() {
    local file="$1.tar.gz"
    if [[ ! -f "$file" ]]; then
        curl --fail --location --retry 3 "https://release.files.ghostty.org/libghostty-vt/$version/$file" -o "$file.part"
        mv "$file.part" "$file"
    fi
    echo "$2  $file" | shasum -a 256 -c -
    if [[ ! -f "$1/.extracted" ]]; then
        tar -xzf "$file"
        touch "$1/.extracted"
    fi
}
fetch "$src" 1dcafa8a3357f3a6bbf4f2696e61de611400c5469518716793dfffd35f008b3e
fetch "$src-deps" c56156dbea82fdf71f13bf0d704cdf4393b6a04208d7f9691e0d7f60c7f9ca4d
if ! cmp -s "$native/preceding.zig" "$src/.preceding"; then
    tar -xzf "$src.tar.gz" "$src/src/terminal/c/terminal.zig"
    cat "$native/preceding.zig" >> "$src/src/terminal/c/terminal.zig"
    cp "$native/preceding.zig" "$src/.preceding"
fi

compile_vt() {
    # Wuffs supplies hidden calloc/free stubs in no-libc builds that shadow Bionic in JNI.
    (cd "$src" && zig build --system "../$src-deps" -Demit-lib-vt -Demit-xcframework=false \
        -Doptimize=ReleaseFast -Dsimd=false -Dvt-features=-kitty-graphics -Dversion-string=1.4.1-dev \
        -Dtarget="$1" --prefix "../$2")
}

host=$(uname -s | tr '[:upper:]' '[:lower:]')
common=(-std=c11 -Wall -Werror -fPIC -O2 -shared -I"$src/include" "$native/ghostty.c")
if [[ "$1" == host ]]; then
    compile_vt native host
    ext=so
    if [[ "$host" == darwin ]]; then ext=dylib; fi
    cc "${common[@]}" -I"$JAVA_HOME/include" -I"$JAVA_HOME/include/$host" \
        host/lib/libghostty-vt.a -lm -o "host/librunner_vt.$ext"
    exit
fi

export ANDROID_NDK_HOME="${ANDROID_NDK_HOME:-$ANDROID_HOME/ndk/29.0.14206865}"
bin="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/$host-x86_64/bin"
for abi in arm64-v8a x86_64; do
    arch=$abi
    if [[ "$abi" == arm64-v8a ]]; then arch=aarch64; fi
    compile_vt "$arch-linux-android.31" "$abi"
    mkdir -p "jni/$abi"
    lib="jni/$abi/librunner_vt.so"
    "$bin/$arch-linux-android31-clang" "${common[@]}" "$abi/lib/libghostty-vt.a" \
        -Wl,-z,max-page-size=16384,-z,defs,--exclude-libs,ALL,-soname,librunner_vt.so -lm -o "$lib"
    "$bin/llvm-strip" --strip-unneeded "$lib"
    "$bin/llvm-nm" -D -u "$lib" | awk -v abi="$abi" '
        $2 == "calloc@LIBC" { alloc=1 }
        $2 == "free@LIBC" { release=1 }
        END { if (!alloc || !release) { print abi, "JNI must import calloc and free from libc"; exit 1 } }'
    "$bin/llvm-readelf" -lW "$lib" | awk -v abi="$abi" '
        $1 == "LOAD" { print abi, $0; n++; if (length($NF) < 6 || (length($NF) == 6 && $NF < "0x4000")) bad=1 }
        END { exit (!n || bad) }'
done
