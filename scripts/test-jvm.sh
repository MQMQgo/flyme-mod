#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
out=$(mktemp -d)
trap 'rm -rf -- "$out"' EXIT
main=app/src/main/java/dev/rikumi/flymemod
tests=app/src/test/java/dev/rikumi/flymemod
host=app/src/testHost/java
cases=(CombinedShadeMode HeadsUpSignals HeadsUpStatus IconPackShape LiquidGlass NotificationBackgroundOpacity NotificationStackLayout NotificationStackMotion NotificationStackLayers NotificationStackState
       ShadeFrameCallback ShadeSwipeFrame
       ShaderWarmupCache ShaderWarmupGate SettingsSnapshot StatusIcon SystemIconPackCache TileBatchGeometry)
sources=("$main/SeparateShadeSwipeMotion.java" "$main/AsyncSettingsSnapshot.java" "$main/SystemIconPackIndex.java")
for name in "${cases[@]}"; do
    sources+=("$main/$name.java" "$tests/${name}Test.java")
done
# Deterministic frame queue and clock, compiled only by this host-side test runner.
cases+=(RateLimitedSmoother)
sources+=("$main/RateLimitedSmoother.java" "$host/dev/rikumi/flymemod/RateLimitedSmootherTest.java"
          "$host/android/os/SystemClock.java" "$host/android/view/View.java")
javac --release 17 -d "$out" "${sources[@]}"
for name in "${cases[@]}"; do
    java -ea -cp "$out" "dev.rikumi.flymemod.${name}Test"
done
