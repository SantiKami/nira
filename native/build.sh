#!/usr/bin/env bash
# Builds the engine for phones (arm64, armv7) and the emulator (x86_64), plus the precompiled filter data.
set -e
cd /h/NiraBrowser; . env.sh; cd native
NDK="H:/NiraBrowser/tools/sdk/ndk/27.2.12479018/toolchains/llvm/prebuilt/windows-x86_64/bin"
export RUSTFLAGS="-C link-arg=-Wl,-z,max-page-size=16384"
for t in "aarch64-linux-android arm64-v8a aarch64-linux-android29" "armv7-linux-androideabi armeabi-v7a armv7a-linux-androideabi29" "x86_64-linux-android x86_64 x86_64-linux-android29"; do
  set -- $t; U=$(echo "$1" | tr 'a-z-' 'A-Z_')
  export "CARGO_TARGET_${U}_LINKER=$NDK/$3-clang.cmd"
  cargo build --release --lib --target "$1" 2>&1 | tail -1
  mkdir -p "../app/src/main/jniLibs/$2"
  cp "target/$1/release/libnirashields.so" "../app/src/main/jniLibs/$2/"
done
unset RUSTFLAGS
A=../app/src/main/assets/shields
cargo run --release --bin compile-lists -- $A/engine.dat ../filters/*.txt $A/nira.txt
