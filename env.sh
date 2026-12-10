#!/usr/bin/env bash
# Source this file before invoking Gradle in the ARM64 sandbox.
export JAVA_HOME="/usr/lib/jvm/java-17-openjdk-arm64"
export ANDROID_SDK_ROOT="${ANDROID_SDK_ROOT:-$HOME/android-sdk}"
export ANDROID_HOME="$ANDROID_SDK_ROOT"
export PATH="$JAVA_HOME/bin:$ANDROID_SDK_ROOT/cmdline-tools/latest/bin:$ANDROID_SDK_ROOT/platform-tools:$PATH"
