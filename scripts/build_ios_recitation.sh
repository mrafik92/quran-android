#!/usr/bin/env bash
# Builds the recitation recognizer for iOS as Recitation.xcframework: whisper.cpp from the pinned submodule with the
# C interface in app/src/main/cpp/recitation_c.h, as one static library per platform, for Kotlin/Native cinterop
# through shared/src/nativeInterop/cinterop/recitation.def. It runs on the CPU, as on Android, with Accelerate for
# the encoder's large matrix products. Needs Xcode with its iOS SDKs, and CMake.
#
#   scripts/build_ios_recitation.sh [--macos] [output directory]
#
# The output directory defaults to build/recitation-ios. --macos adds a macos-arm64 slice for the macOS app.
# IOS_DEPLOYMENT_TARGET (default 16.4) and MACOS_DEPLOYMENT_TARGET (13.3) set the oldest systems, the first with the
# Accelerate BLAS that ggml calls. RECITATION_ARM_ARCH (default armv8.2-a+dotprod+fp16, as on Android) sets the
# instructions the CPU code may use. That default needs an A13 or later, so the app must check
# the sysctl hw.optional.arm.FEAT_DotProd and hw.optional.arm.FEAT_FP16 are 1 before loading on older iPhones.
set -euo pipefail

repo=$(cd "$(dirname "$0")/.." && pwd)
macos=false
if [[ "${1:-}" == "--macos" ]]; then
  macos=true
  shift
fi
out=$(mkdir -p "${1:-$repo/build/recitation-ios}" && cd "${1:-$repo/build/recitation-ios}" && pwd)
deployment_target=${IOS_DEPLOYMENT_TARGET:-16.4}
macos_deployment_target=${MACOS_DEPLOYMENT_TARGET:-13.3}
arm_arch=${RECITATION_ARM_ARCH:-armv8.2-a+dotprod+fp16}
jobs=$(sysctl -n hw.ncpu)

if [[ ! -f "$repo/third_party/whisper.cpp/CMakeLists.txt" ]]; then
  echo "Run git submodule update --init first." >&2
  exit 2
fi
command -v cmake >/dev/null || { echo "CMake is needed" >&2; exit 2; }
# xcodebuild -create-xcframework and the iOS SDKs come with Xcode, not with the Command Line Tools.
if ! xcrun --sdk iphoneos --show-sdk-path >/dev/null 2>&1 || ! xcrun --sdk iphonesimulator --show-sdk-path >/dev/null 2>&1; then
  echo "The iOS SDKs are missing. Install Xcode and run: sudo xcode-select -s /Applications/Xcode.app" >&2
  exit 2
fi

# Builds one platform's static library and merges whisper.cpp's and ggml's libraries into it, so cinterop links one.
build_slice() {
  local slice=$1 system=$2 sysroot=$3 target=$4
  local dir="$out/build/$slice"
  echo "== $slice"
  cmake -S "$repo/app/src/main/cpp" -B "$dir" -G "Unix Makefiles" -Wno-deprecated \
    -DCMAKE_BUILD_TYPE=Release \
    -DCMAKE_SYSTEM_NAME="$system" \
    -DCMAKE_OSX_SYSROOT="$sysroot" \
    -DCMAKE_OSX_ARCHITECTURES=arm64 \
    -DCMAKE_OSX_DEPLOYMENT_TARGET="$target" \
    -DGGML_CPU_ARM_ARCH="$arm_arch" \
    -DGGML_ACCELERATE=ON \
    -DGGML_BLAS=ON \
    -DGGML_BLAS_VENDOR=Apple \
    >/dev/null
  # Every library left after the build goes into the merged one, so drop those of an earlier configuration, such as
  # a Metal backend, before building.
  find "$dir" -name '*.a' -delete
  cmake --build "$dir" --target recitation -j "$jobs" >/dev/null

  local libraries=()
  while IFS= read -r library; do libraries+=("$library"); done < <(find "$dir" -name '*.a' ! -path "$dir/merged/*" | sort)
  rm -rf "$dir/merged"
  mkdir -p "$dir/merged"
  xcrun libtool -static -no_warning_for_no_symbols -o "$dir/merged/librecitation.a" "${libraries[@]}"
  # Every C function in the header must be in the merged library.
  local symbols function
  symbols=$(nm -gU "$dir/merged/librecitation.a" 2>/dev/null)
  while IFS= read -r function; do
    if ! grep -q " _$function\$" <<<"$symbols"; then
      echo "$function is missing from the $slice library" >&2
      exit 1
    fi
  done < <(sed -n 's/^[a-z_ *]*\(recitation_[a-z_]*\)(.*/\1/p' "$repo/app/src/main/cpp/recitation_c.h")
  echo "   ${#libraries[@]} libraries: $(basename -a "${libraries[@]}" | tr '\n' ' ')"
}

slices=(ios-arm64 ios-arm64-simulator)
build_slice ios-arm64 iOS iphoneos "$deployment_target"
build_slice ios-arm64-simulator iOS iphonesimulator "$deployment_target"
if $macos; then
  build_slice macos-arm64 Darwin macosx "$macos_deployment_target"
  slices+=(macos-arm64)
fi

headers="$out/build/headers"
rm -rf "$headers"
mkdir -p "$headers"
cp "$repo/app/src/main/cpp/recitation_c.h" "$headers/"
cat >"$headers/module.modulemap" <<'EOF'
module Recitation {
    header "recitation_c.h"
    link "c++"
    link framework "Accelerate"
    export *
}
EOF

arguments=()
for slice in "${slices[@]}"; do
  arguments+=(-library "$out/build/$slice/merged/librecitation.a" -headers "$headers")
done
rm -rf "$out/Recitation.xcframework"
xcodebuild -create-xcframework "${arguments[@]}" -output "$out/Recitation.xcframework" >/dev/null
echo "Built $out/Recitation.xcframework"
