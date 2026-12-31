#!/bin/sh
export GRADLE_USER_HOME="${GRADLE_USER_HOME:-$HOME/workspace/.gradle-home}"
export JAVA_HOME="${JAVA_HOME:-$HOME/workspace/tools/jdk17}"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/workspace/tools/android-sdk}"
exec "$HOME/workspace/tools/gradle-8.13/bin/gradle" "$@"
