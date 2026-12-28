#!/bin/bash
#
# Container entrypoint: creates the admin user from deploy-time
# configuration, then starts Tomcat in the foreground.

set -euo pipefail

/home/carma-cloud/scripts/create_admin.sh

exec /opt/tomcat/bin/catalina.sh run "$@"
