#!/bin/bash
#
# Container entrypoint: creates the admin user from deploy-time
# configuration, then starts Tomcat in the foreground.

set -euo pipefail

/home/carma-cloud/scripts/create_admin.sh

# Keep the password out of Tomcat's environment
unset CC_ADMIN_PASSWORD

exec /opt/tomcat/bin/catalina.sh run "$@"
