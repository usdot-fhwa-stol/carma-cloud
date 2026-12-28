#!/bin/bash

# Compiles the application with the regression tests in test/ and runs them.
# Exits with a non-zero status if a test fails.
#
# Uses the JDK in /opt/jdk and the servlet API in /opt/tomcat, as installed by
# install_dependencies.sh. Set JAVA_HOME or SERVLET_API_JAR to use others.
# Run it before build.sh, which moves lib/ into Tomcat.

# exit on errors
set -e
REPO_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
JAVA_HOME="${JAVA_HOME:-/opt/jdk}"
SERVLET_API_JAR="${SERVLET_API_JAR:-/opt/tomcat/lib/servlet-api.jar}"
BUILD_DIR="$(mktemp -d)"
trap 'rm -rf "${BUILD_DIR}"' EXIT

CLASSPATH="${SERVLET_API_JAR}"
for JAR in "${REPO_DIR}"/lib/*.jar; do
    CLASSPATH="${CLASSPATH}:${JAR}"
done

find "${REPO_DIR}/src" "${REPO_DIR}/test" -name "*.java" > "${BUILD_DIR}/sources.txt"
"${JAVA_HOME}/bin/javac" -nowarn -encoding UTF-8 -cp "${CLASSPATH}" -d "${BUILD_DIR}/classes" @"${BUILD_DIR}/sources.txt"
"${JAVA_HOME}/bin/java" -cp "${BUILD_DIR}/classes:${CLASSPATH}" cc.test.RunTests "${REPO_DIR}/osmbin/units.csv"
