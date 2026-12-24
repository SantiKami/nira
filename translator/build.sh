#!/usr/bin/env bash
# Builds the subtitle translator for phones (arm64, armv7) and the emulator (x86_64). Its source is fetched once, always the same version.
set -e
cd /h/NiraBrowser; . env.sh; T=tools/translate; SLIMT=fdc0f98706b193bf17cb419f2fe08bf1d9913607
[ -d $T/slimt ] || { git clone -q https://github.com/DavidVentura/slimt.git $T/slimt; git -C $T/slimt checkout -q $SLIMT; git -C $T/slimt submodule update --init --recursive -q; }
[ "$(git -C $T/slimt rev-parse HEAD)" = $SLIMT ] || { echo "$T/slimt is another version"; exit 1; }
C="H:/NiraBrowser/$T/cmake/c/bin"; N=H:/NiraBrowser/tools/sdk/ndk/27.2.12479018
one() {
  b=$T/out-$1; "$C/cmake.exe" -S translator -B $b -G Ninja -DCMAKE_MAKE_PROGRAM="$C/ninja.exe" -DCMAKE_TOOLCHAIN_FILE=$N/build/cmake/android.toolchain.cmake -DANDROID_ABI=$1 -DANDROID_PLATFORM=android-34 \
    -DANDROID_STL=c++_static -DCMAKE_BUILD_TYPE=Release -DCMAKE_POLICY_VERSION_MINIMUM=3.5 -DSLIMT_DIR=H:/NiraBrowser/$T/slimt -DCMAKE_CXX_FLAGS="-ffp-contract=off -ffunction-sections -fdata-sections -Wno-error -Wno-unused-command-line-argument" $2 > $b.log 2>&1 \
    && "$C/ninja.exe" -j 6 -C $b niratranslate tryit >> $b.log 2>&1 || { echo "$1 failed"; grep -E "error|FAILED" $b.log | head -8; return 1; }
  mkdir -p app/src/main/jniLibs/$1; cp $b/libniratranslate.so app/src/main/jniLibs/$1/; ls -la app/src/main/jniLibs/$1/libniratranslate.so
}
one arm64-v8a -DUSE_NEON=ON & one x86_64 -DSLIMT_X86_BASELINE=x86-64-v2 & one armeabi-v7a & wait
