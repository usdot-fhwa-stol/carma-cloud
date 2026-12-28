#!/bin/bash
#
# Creates the CARMA Cloud admin user in user.csv at deploy time.
#
# No credentials are built into the image. The admin password must be
# supplied in a file when the container starts:
#   CC_ADMIN_PASSWORD_FILE  Required. Path to a file holding the admin
#                           password, for example a Docker secret mounted
#                           at /run/secrets/cc_admin_password.
#
# These settings can be left unset; the default is used when they are:
#   CC_ADMIN_USER           Admin username. Default: ccadmin
#   CC_USER_FILE            Where user.csv is written. Default:
#                           /opt/tomcat/webapps/carmacloud/user.csv, which is
#                           the pwdfile path in web.xml. Change both together.
#
# The script exits with an error, and the service does not start, if the
# password is missing or does not meet the rules below.

set -euo pipefail

JAVA_HOME="${JAVA_HOME:-/opt/jdk}"
TOMCAT_HOME="${TOMCAT_HOME:-/opt/tomcat}"
CC_USER_FILE="${CC_USER_FILE:-${TOMCAT_HOME}/webapps/carmacloud/user.csv}"
ADMIN_USER="${CC_ADMIN_USER:-ccadmin}"
MIN_PASSWORD_LENGTH=12

# Passing the password itself in an environment variable is not supported,
# because environment variables can be read with docker inspect.
if [[ -n "${CC_ADMIN_PASSWORD:-}" ]]; then
    echo "ERROR: CC_ADMIN_PASSWORD is not supported. Put the password in a file and set CC_ADMIN_PASSWORD_FILE." >&2
    exit 1
fi

if [[ -z "${CC_ADMIN_PASSWORD_FILE:-}" ]]; then
    echo "ERROR: No CARMA Cloud admin password was provided." >&2
    echo "Set CC_ADMIN_PASSWORD_FILE to a file containing the password, for example a Docker secret." >&2
    exit 1
fi

if [[ ! -r "${CC_ADMIN_PASSWORD_FILE}" ]]; then
    echo "ERROR: CC_ADMIN_PASSWORD_FILE is set but ${CC_ADMIN_PASSWORD_FILE} cannot be read." >&2
    exit 1
fi

# Drop line endings, including Windows \r\n, that editors add to the file
ADMIN_PASSWORD="$(tr -d '\r\n' < "${CC_ADMIN_PASSWORD_FILE}")"

if [[ ! "${ADMIN_USER}" =~ ^[A-Za-z0-9._-]+$ ]]; then
    echo "ERROR: CC_ADMIN_USER may only contain letters, digits, '.', '_' and '-'." >&2
    exit 1
fi

if (( ${#ADMIN_PASSWORD} < MIN_PASSWORD_LENGTH )); then
    echo "ERROR: The admin password must be at least ${MIN_PASSWORD_LENGTH} characters." >&2
    exit 1
fi

if [[ "${ADMIN_PASSWORD,,}" == "${ADMIN_USER,,}" ]]; then
    echo "ERROR: The admin password must not be the same as the username." >&2
    exit 1
fi

# Refuse the old public default password, compared by its SHA-256 hash so the
# password itself does not appear in the source
OLD_DEFAULT_PASSWORD_SHA256="cc038bbebd537f6adb617e4b91ba7dbc0caf668c02fecce3807771b38889e7da"
if [[ "$(printf '%s' "${ADMIN_PASSWORD}" | sha256sum | cut -d' ' -f1)" == "${OLD_DEFAULT_PASSWORD_SHA256}" ]]; then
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
