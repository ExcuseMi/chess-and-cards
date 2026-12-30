#!/bin/bash
# Stockfish 11 and 19 (GPL-3.0, github.com/official-stockfish/Stockfish, tags sf_11 and sf_19, unchanged) for Android, as the judge of Review.
# 11 needs nothing else; 19 is built without its network (100 MB), which the app fetches when somebody asks (BigFish.kt).
# Android only starts programs that came with the app, and only when they are named lib*.so. Needs the NDK in $NDK.
set -e
NDK=${NDK:-$HOME/Android/Sdk/ndk/28.2.13676358}; SRC=${SRC:-$HOME/.cache/evo-sf11/sf}; NEW=${NEW:-$HOME/.cache/evo-sf19/sf}; OUT=$(cd "$(dirname "$0")/.." && pwd)/src/main/jniLibs
[ -d "$SRC" ] || git clone -q --depth 1 -b sf_11 https://github.com/official-stockfish/Stockfish.git "$SRC"
[ "$(git -C "$SRC" rev-parse HEAD)" = c3483fa9a7d7c0ffa9fcc32b467ca844cfb63790 ]
[ -d "$NEW" ] || git clone -q --depth 1 -b sf_19 https://github.com/official-stockfish/Stockfish.git "$NEW"
[ "$(git -C "$NEW" rev-parse HEAD)" = edb0d9db6731067ec50ce619ff372b463bc4dd5d ]
B=$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin
one() { # abi, compiler, flags
  mkdir -p "$OUT/$1"; "$B/$2" -std=c++11 -O3 -flto -DNDEBUG -fno-exceptions -fPIE -pie -static-libstdc++ $3 -Wl,-z,max-page-size=16384 -Wl,-s "$SRC"/src/*.cpp "$SRC"/src/syzygy/*.cpp -o "$OUT/$1/libstockfish.so" -lm 2>/dev/null
}
new() { # abi, compiler, flags
  mkdir -p "$OUT/$1"; (cd "$NEW/src"; "$B/$2" -std=c++20 -O3 -flto -DNDEBUG -DNNUE_EMBEDDING_OFF -DIS_64BIT -DUSE_POPCNT -fno-exceptions -fPIE -pie -static-libstdc++ $3 -Wl,-z,max-page-size=16384 -Wl,-s *.cpp nnue/*.cpp nnue/features/*.cpp syzygy/*.cpp -o "$OUT/$1/libstockfish19.so" -lm)
}
new arm64-v8a aarch64-linux-android29-clang++ "-DUSE_NEON=8 -march=armv8-a" &
new x86_64 x86_64-linux-android29-clang++ "-DUSE_SSE41 -DUSE_SSSE3 -DUSE_SSE2 -msse4.1 -mpopcnt" &
one arm64-v8a aarch64-linux-android26-clang++ "-DIS_64BIT -DUSE_POPCNT" &
one armeabi-v7a armv7a-linux-androideabi26-clang++ "-mthumb -mfpu=neon" &
one x86_64 x86_64-linux-android26-clang++ "-DIS_64BIT -msse3 -mpopcnt -DUSE_POPCNT" &
wait; ls -la "$OUT"/*/libstockfish*.so
