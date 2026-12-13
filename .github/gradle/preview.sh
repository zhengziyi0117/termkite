#!/usr/bin/env bash
set -euo pipefail

# GitHub's high-level job status can stay unchanged during long native builds.
# Print resource usage and the last Gradle task without dumping the environment.
log="$RUNNER_TEMP/termkite-gradle.log"
: > "$log"
(
  while sleep 60; do
    date -u
    df -h .
    free -h
    grep '^> Task ' "$log" | tail -1 || true
    ps -eo comm,pcpu,rss --sort=-pcpu | head -8 || true
  done
) &
monitor=$!
trap 'kill "$monitor" 2>/dev/null || true' EXIT
android/gradlew -p android "$@" \
  --init-script "$GITHUB_WORKSPACE/.github/gradle/android-ci.gradle" \
  -Dorg.gradle.jvmargs="-Xmx5g -XX:MaxMetaspaceSize=1g" \
  -Pkotlin.compiler.execution.strategy=in-process \
  -PreactNativeArchitectures=arm64-v8a -Pwhip.previewSigning=true -Pwhip.skipR8=true \
  --max-workers=3 --no-parallel --build-cache --console=plain --stacktrace | tee "$log"
