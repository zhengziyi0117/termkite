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
trap 'pkill -P "$monitor" 2>/dev/null || true; kill "$monitor" 2>/dev/null || true' EXIT

jvm_args="${GRADLE_JVMARGS:--Xmx3g -XX:MaxMetaspaceSize=768m}"
max_workers="${GRADLE_MAX_WORKERS:-2}"

android/gradlew -p android "$@" \
  --init-script "$GITHUB_WORKSPACE/.github/gradle/android-ci.gradle" \
  -Dorg.gradle.jvmargs="$jvm_args" \
  -Pkotlin.compiler.execution.strategy=in-process \
  -PreactNativeArchitectures=arm64-v8a \
  -Pwhip.previewSigning=true \
  -Pwhip.prebuiltRust=true \
  --max-workers="$max_workers" --no-parallel --no-daemon --build-cache --console=plain --stacktrace | tee "$log"
