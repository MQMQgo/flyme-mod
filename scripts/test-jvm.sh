#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
out=$(mktemp -d)
trap 'rm -rf -- "$out"' EXIT
main=app/src/main/java/dev/rikumi/flymemod
tests=app/src/test/java/dev/rikumi/flymemod
cases=(ShadeFrameCallback ShadeSwipeFrame ShaderWarmupCache ShaderWarmupGate SettingsSnapshot)
sources=("$main/SeparateShadeSwipeMotion.java" "$main/AsyncSettingsSnapshot.java")
for name in "${cases[@]}"; do
    sources+=("$main/$name.java" "$tests/${name}Test.java")
done
javac --release 17 -d "$out" "${sources[@]}"
for name in "${cases[@]}"; do
    java -ea -cp "$out" "dev.rikumi.flymemod.${name}Test"
done
