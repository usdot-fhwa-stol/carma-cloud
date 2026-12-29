#!/bin/bash

# Compiles the application with the regression tests in test/ and runs them
# with JUnit 5. Exits with a non-zero status if a test fails.
#
# Uses the JDK in /opt/jdk and the servlet API in /opt/tomcat, as installed by
# install_dependencies.sh. Set JAVA_HOME or SERVLET_API_JAR to use others.
# Run it before build.sh, which moves lib/ into Tomcat.
#
# The JUnit console launcher is downloaded into test-lib/ the first time and
# its SHA-256 is checked on every run. It is kept out of lib/ because build.sh
# copies lib/ into Tomcat.

# exit on errors
set -e
REPO_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
JAVA_HOME="${JAVA_HOME:-/opt/jdk}"
SERVLET_API_JAR="${SERVLET_API_JAR:-/opt/tomcat/lib/servlet-api.jar}"

# JUnit Platform 1.14.5 runs JUnit Jupiter 5.14.5 tests
JUNIT_VERSION="1.14.5"
JUNIT_SHA256="beab16fb1a3e7d474e5831a9d6411f31c2e6f58b3b3330e4fd6dd84a296211fb"
JUNIT_JAR="${REPO_DIR}/test-lib/junit-platform-console-standalone-${JUNIT_VERSION}.jar"
JUNIT_URL="https://repo1.maven.org/maven2/org/junit/platform/junit-platform-console-standalone/${JUNIT_VERSION}/junit-platform-console-standalone-${JUNIT_VERSION}.jar"

BUILD_DIR="$(mktemp -d)"
trap 'rm -rf "${BUILD_DIR}"' EXIT

if [[ ! -f "${JUNIT_JAR}" ]]; then
    # download into the build folder, so an interrupted download leaves nothing behind
    wget -q -O "${BUILD_DIR}/junit.jar" "${JUNIT_URL}"
    mkdir -p "$(dirname "${JUNIT_JAR}")"
    mv "${BUILD_DIR}/junit.jar" "${JUNIT_JAR}"
fi
if ! echo "${JUNIT_SHA256}  ${JUNIT_JAR}" | sha256sum -c --quiet -; then
    echo "ERROR: ${JUNIT_JAR} does not have the expected SHA-256. Delete it and run again." >&2
    exit 1
fi

CLASSPATH="${SERVLET_API_JAR}"
for JAR in "${REPO_DIR}"/lib/*.jar; do
    CLASSPATH="${CLASSPATH}:${JAR}"
done

find "${REPO_DIR}/src" "${REPO_DIR}/test" -name "*.java" > "${BUILD_DIR}/sources.txt"
"${JAVA_HOME}/bin/javac" -nowarn -encoding UTF-8 -cp "${CLASSPATH}:${JUNIT_JAR}" -d "${BUILD_DIR}/classes" @"${BUILD_DIR}/sources.txt"
"${JAVA_HOME}/bin/java" -Dcc.test.units="${REPO_DIR}/osmbin/units.csv" -jar "${JUNIT_JAR}" execute \
    --class-path "${BUILD_DIR}/classes:${CLASSPATH}" --scan-class-path --include-engine=junit-jupiter \
    --disable-banner --disable-ansi-colors --details=tree
