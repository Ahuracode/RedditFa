#!/bin/sh
# Gradle wrapper stub - downloads and runs actual wrapper
GRADLE_VERSION=8.5
GRADLE_DIST_URL="https://services.gradle.org/distributions/gradle-${GRADLE_VERSION}-bin.zip"

if [ ! -f gradle/wrapper/gradle-wrapper.jar ]; then
    mkdir -p gradle/wrapper
    curl -sL "https://raw.githubusercontent.com/gradle/gradle/v${GRADLE_VERSION}/gradle/wrapper/gradle-wrapper.jar" -o gradle/wrapper/gradle-wrapper.jar 2>/dev/null || {
        echo "Downloading Gradle ${GRADLE_VERSION}..."
        curl -sL "$GRADLE_DIST_URL" -o /tmp/gradle.zip
        unzip -q /tmp/gradle.zip -d /tmp
        exec /tmp/gradle-${GRADLE_VERSION}/bin/gradle "$@"
    }
fi

exec java -jar gradle/wrapper/gradle-wrapper.jar "$@"
