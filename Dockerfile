# ---- Stage 1: get libasnapplication.so, used by j2735-ffm-java to convert TCRs and TCMs ----
# j2735-ffm-java builds and tests a CARMA version of this library (with TCR and TCM) and attaches it to its
# GitHub releases (see carma/README.md in that repo). Docker downloads it and checks its SHA-256.
# To move to a new release, set both values from the release's .sha256 file.
FROM ubuntu:22.04 AS j2735-ffm
ARG J2735_FFM_RELEASE="TODO-j2735-ffm-java-release-tag"
ARG J2735_FFM_SHA256="TODO0000000000000000000000000000000000000000000000000000000000000"
ARG J2735_FFM_URL="https://github.com/usdot-jpo-ode/j2735-ffm-java/releases/download/${J2735_FFM_RELEASE}/j2735-ffm-carma-linux-amd64.tar.gz"
ADD --checksum=sha256:${J2735_FFM_SHA256} ${J2735_FFM_URL} /tmp/j2735-ffm.tar.gz

# libasnapplication.so and the stol-j2735 library it needs, side by side. Fail if a library can't be found.
RUN mkdir -p /opt/ffm && \
    tar -xzf /tmp/j2735-ffm.tar.gz -C /opt/ffm --wildcards '*.so*' && \
    ldd /opt/ffm/libasnapplication.so && \
    ! ldd /opt/ffm/libasnapplication.so | grep -q "not found"

# ---- Stage 2: CARMA Cloud ----
FROM ubuntu:22.04

ARG CC_USER="cc_admin" 
ARG CC_PSWD="admin_testpw"

# Copy optional perimeter certs (safe even if empty)
COPY perimeter-certs/ /tmp/perimeter-certs/

# Conditionally install perimeter certs
RUN if ls /tmp/perimeter-certs/*.crt >/dev/null 2>&1; then \
      echo "Installing perimeter certificates..." && \
      mkdir -p /usr/local/share/ca-certificates/extra && \
      cp /tmp/perimeter-certs/*.crt /usr/local/share/ca-certificates/extra/ 2>/dev/null || true; \
    else \
      echo "Skipping perimeter certificates"; \
    fi

# Install base packages (including cert support)
RUN apt-get update && \
    apt-get install -y ca-certificates && \
    update-ca-certificates

# update package manager and install prerequisites
COPY scripts/install_dependencies.sh /home/carma-cloud/scripts/install_dependencies.sh
RUN /home/carma-cloud/scripts/install_dependencies.sh

# Copy application source
COPY src /home/carma-cloud/src
COPY lib /home/carma-cloud/lib
COPY web /home/carma-cloud/web
COPY osmbin /home/carma-cloud/osmbin
COPY *.sh /home/carma-cloud/
COPY scripts/build.sh /home/carma-cloud/scripts/build.sh

# download carma-cloud source
RUN /home/carma-cloud/scripts/build.sh

# J2735 UPER <-> XML library for j2735-ffm-java (libasnapplication.so and the stol-j2735 library it needs)
COPY --from=j2735-ffm /opt/ffm /opt/ffm
ENTRYPOINT [ "/opt/tomcat/bin/catalina.sh", "run" ]