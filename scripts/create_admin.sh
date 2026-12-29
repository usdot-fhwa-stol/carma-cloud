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

# Build the new user.csv in a temporary file in the same folder, then move it
# into place in one step. If anything fails, the old file is left as it was.
USER_DIR="$(dirname "${CC_USER_FILE}")"
TMP_FILE="$(mktemp "${USER_DIR}/.user.csv.XXXXXX")"
trap 'rm -f "${TMP_FILE}"' EXIT
# Only the owner can read the password hashes. mktemp already creates the file
# this way; set it explicitly so it never depends on the umask.
chmod 600 "${TMP_FILE}"

# Keep the other accounts already in user.csv, for example users added with
# UserMgr. Drop the old entry for the admin user, which is replaced below, and
# the old default account cc_admin.
LEGACY_DEFAULT_USER="cc_admin"
if [[ -f "${CC_USER_FILE}" ]]; then
    awk -F',' -v admin="${ADMIN_USER}" -v legacy="${LEGACY_DEFAULT_USER}" \
        'NF >= 3 && $1 != admin && $1 != legacy' "${CC_USER_FILE}" > "${TMP_FILE}"
    # Log the removal only when cc_admin is not the admin. Otherwise its entry is replaced below, not removed.
    if [[ "${ADMIN_USER}" != "${LEGACY_DEFAULT_USER}" ]] && grep -q "^${LEGACY_DEFAULT_USER}," "${CC_USER_FILE}"; then
        echo "Removed the old default account '${LEGACY_DEFAULT_USER}' from ${CC_USER_FILE}"
    fi
fi
KEPT_USERS="$(wc -l < "${TMP_FILE}")"

# The password goes in on stdin so it never appears in the process list.
# UserMgr exits with an error if it cannot create the entry.
ADMIN_ENTRY="$(printf '%s\n' "${ADMIN_PASSWORD}" | "${JAVA_HOME}/bin/java" \
    -cp "${TOMCAT_HOME}/webapps/carmacloud/ROOT/WEB-INF/classes/:${TOMCAT_HOME}/lib/servlet-api.jar" \
    cc.ws.UserMgr "${ADMIN_USER}")"
unset ADMIN_PASSWORD

# Expected: username,salt,hash,group with a 32-byte salt and a SHA-256 hash in hex
if [[ ! "${ADMIN_ENTRY}" =~ ^${ADMIN_USER},[0-9A-Fa-f]{64},[0-9A-Fa-f]{64},[^,]+$ ]]; then
    echo "ERROR: UserMgr did not produce a valid user entry. ${CC_USER_FILE} was not changed." >&2
    exit 1
fi
printf '%s\n' "${ADMIN_ENTRY}" >> "${TMP_FILE}"
mv -f "${TMP_FILE}" "${CC_USER_FILE}"
trap - EXIT

echo "CARMA Cloud admin user '${ADMIN_USER}' written to ${CC_USER_FILE} (${KEPT_USERS} other account(s) kept)"
