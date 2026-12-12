#!/bin/bash
# Builds the release APK from src/ and res/ through the Gradle project beside this script.
set -e
cd "$(dirname "$0")/gradle-project"
GRADLE=${GRADLE:-gradle}
if [ -x /tmp/gradle-8.7/bin/gradle ]; then GRADLE=/tmp/gradle-8.7/bin/gradle; fi
export JAVA_HOME=${JAVA_HOME:-$(ls -d "$HOME"/android/jdk-17* | head -1)}
export ANDROID_HOME=${ANDROID_HOME:-$HOME/android/sdk}
export ANDROID_SDK_ROOT=$ANDROID_HOME
"$GRADLE" assembleRelease --no-daemon "$@"
