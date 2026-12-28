#!/bin/bash
#
# Creates the CARMA Cloud admin user in user.csv at deploy time.
#
# No credentials are built into the image. The password must be supplied
# when the container starts, using one of:
#   CC_ADMIN_PASSWORD_FILE  path to a file holding the password (for example a
#                           Docker secret mounted at /run/secrets/...). Preferred.
#   CC_ADMIN_PASSWORD       the password itself.
#
# Optional:
#   CC_ADMIN_USER           admin username (default: ccadmin)
#   CC_USER_FILE            user.csv location (default matches pwdfile in web.xml)
#
# If no password is given, this script exits with an error so that the
# service never starts with a known or empty login.

set -euo pipefail

JAVA_HOME="${JAVA_HOME:-/opt/jdk}"
TOMCAT_HOME="${TOMCAT_HOME:-/opt/tomcat}"
CC_USER_FILE="${CC_USER_FILE:-${TOMCAT_HOME}/webapps/carmacloud/user.csv}"
ADMIN_USER="${CC_ADMIN_USER:-ccadmin}"
MIN_PASSWORD_LENGTH=12

if [[ -n "${CC_ADMIN_PASSWORD_FILE:-}" ]]; then
    if [[ ! -r "${CC_ADMIN_PASSWORD_FILE}" ]]; then
        echo "ERROR: CC_ADMIN_PASSWORD_FILE is set but ${CC_ADMIN_PASSWORD_FILE} cannot be read." >&2
        exit 1
    fi
    # $(...) strips the trailing newline that secret files usually have
    ADMIN_PASSWORD="$(cat "${CC_ADMIN_PASSWORD_FILE}")"
elif [[ -n "${CC_ADMIN_PASSWORD:-}" ]]; then
    ADMIN_PASSWORD="${CC_ADMIN_PASSWORD}"
else
    echo "ERROR: No CARMA Cloud admin password was provided." >&2
    echo "Set CC_ADMIN_PASSWORD_FILE (recommended, e.g. a Docker secret) or CC_ADMIN_PASSWORD." >&2
    exit 1
fi

if [[ ! "${ADMIN_USER}" =~ ^[A-Za-z0-9._-]+$ ]]; then
    echo "ERROR: CC_ADMIN_USER may only contain letters, digits, '.', '_' and '-'." >&2
    exit 1
fi

if (( ${#ADMIN_PASSWORD} < MIN_PASSWORD_LENGTH )); then
    echo "ERROR: The admin password must be at least ${MIN_PASSWORD_LENGTH} characters." >&2
    exit 1
fi

# Refuse the old public default password
if [[ "${ADMIN_PASSWORD}" == "admin_testpw" ]]; then
    echo "ERROR: The old default admin password is not allowed. Choose a new password." >&2
    exit 1
fi

# Only the owner can read the generated password hashes
umask 077
# The password goes in on stdin so it never appears in the process list
printf '%s\n' "${ADMIN_PASSWORD}" | "${JAVA_HOME}/bin/java" \
    -cp "${TOMCAT_HOME}/webapps/carmacloud/ROOT/WEB-INF/classes/:${TOMCAT_HOME}/lib/servlet-api.jar" \
    cc.ws.UserMgr "${ADMIN_USER}" > "${CC_USER_FILE}"
unset ADMIN_PASSWORD

echo "CARMA Cloud admin user '${ADMIN_USER}' written to ${CC_USER_FILE}"
