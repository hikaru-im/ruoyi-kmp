#!/usr/bin/env bash
set -euo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "${repo_root}"

run_target() {
  printf '\n==> KMP target: %s (%s)\n' "$1" "$2"
  ./kotlin build --module="$1" --platform="$2"
}

run_ios_compile() {
  printf '\n==> iOS compile: %s (%s)\n' "$1" "$2"
  ./kotlin task ":$1:compile${2}Debug"
}

# Keep target coverage explicit so a new module or platform cannot silently
# disappear behind a broad aggregate build.
run_target app jvm
run_target common jvm
run_target framework jvm
run_target infra jvm
run_target member jvm
run_target mp jvm
run_target pay jvm
run_target system jvm
run_target contracts jvm
run_target contracts android
run_target shared jvm
run_target shared android
run_target android-app android
run_target jvm-app jvm

if [[ "$(uname -s)" == "Darwin" ]]; then
  run_target contracts iosArm64
  run_target contracts iosSimulatorArm64
  run_target contracts iosX64
  run_target shared iosArm64
  run_target shared iosSimulatorArm64
  run_target shared iosX64
  run_target ios-app iosArm64
  run_target ios-app iosSimulatorArm64
  run_target ios-app iosX64
else
  run_ios_compile contracts IosArm64
  run_ios_compile contracts IosSimulatorArm64
  run_ios_compile contracts IosX64
  run_ios_compile shared IosArm64
  run_ios_compile shared IosSimulatorArm64
  run_ios_compile shared IosX64
  run_ios_compile ios-app IosArm64
  run_ios_compile ios-app IosSimulatorArm64
  run_ios_compile ios-app IosX64
  echo "WARN iOS sources compiled; framework/test linking requires macOS."
fi
