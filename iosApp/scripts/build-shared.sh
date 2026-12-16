#!/bin/sh
# Xcode build phase: builds the shared Kotlin code as Shared.framework for the platform and architecture Xcode is
# building, and puts it where the target's FRAMEWORK_SEARCH_PATHS look.
set -eu


# Gradle needs JDK 21. Xcode passes on the environment it was started from, which may hold another JDK, so take
# the first JDK 21 among JAVA_HOME, macOS's registered JDKs, Homebrew's and Android Studio's.
is_jdk21() {
    [ -n "$1" ] && grep -q '^JAVA_VERSION="21[."]' "$1/release" 2>/dev/null
}
jdk=""
for candidate in "${JAVA_HOME:-}" "$(/usr/libexec/java_home -v 21 2>/dev/null || true)" \
    /opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home \
    "/Applications/Android Studio.app/Contents/jbr/Contents/Home"; do
    if is_jdk21 "$candidate"; then
        jdk="$candidate"
        break
    fi
done
if [ -z "$jdk" ]; then
    echo "error: JDK 21 not found. Install it (brew install openjdk@21) or set JAVA_HOME for Xcode." >&2
    exit 1
fi
export JAVA_HOME="$jdk"

# Configuring the project also configures the Android app, which needs the SDK.
if [ -z "${ANDROID_HOME:-}" ] && [ ! -f "$SRCROOT/../local.properties" ]; then
    for sdk in "$HOME/Library/Android/sdk" /opt/homebrew/share/android-commandlinetools; do
        if [ -d "$sdk" ]; then
            export ANDROID_HOME="$sdk"
            break
        fi
    done
fi

cd "$SRCROOT/.."
./gradlew :shared:embedAndSignAppleFrameworkForXcode
