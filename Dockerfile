# ---- Stage 1: build libasnapplication.so, used by j2735-ffm-java to convert TCRs and TCMs ----
FROM ubuntu:22.04 AS j2735-ffm

# Optional perimeter certs, so downloads work behind a TLS-inspecting proxy (same as the main stage)
COPY perimeter-certs/ /tmp/perimeter-certs/
RUN apt-get update && \
    apt-get install -y --no-install-recommends ca-certificates curl gcc libc6-dev && \
    if ls /tmp/perimeter-certs/*.crt >/dev/null 2>&1; then \
      mkdir -p /usr/local/share/ca-certificates/extra && \
      cp /tmp/perimeter-certs/*.crt /usr/local/share/ca-certificates/extra/ && \
      update-ca-certificates; \
    fi

# STOL's J2735 2024 library with TCR and TCM, from the release (main) channel of the STOL apt repository.
# Every build of this package is version 0.0.1, so the SHA-256 is what pins it. If STOL publishes a new
# build, the check fails here: review the new package, then update the SHA-256.
ARG STOL_J2735_URL="https://s3.amazonaws.com/stol-apt-repository/pool/main/s/st/stol-j2735-2024-carma-1_0.0.1_jammy_amd64.deb"
ARG STOL_J2735_SHA256="f8d27b1b12a4db994ac09e4a9f7c8a366b133e7ab9d1e048bab251a7202370ea"
RUN curl -fsSL --retry 5 -o /tmp/stol-j2735.deb "${STOL_J2735_URL}" && \
    echo "${STOL_J2735_SHA256}  /tmp/stol-j2735.deb" | sha256sum -c - && \
    apt-get install -y --no-install-recommends /tmp/stol-j2735.deb && \
    rm /tmp/stol-j2735.deb

# Build the library and run its tests (the build fails if a test fails)
COPY j2735-ffm /home/carma-cloud/j2735-ffm
COPY scripts/build_j2735_ffm_lib.sh /home/carma-cloud/scripts/build_j2735_ffm_lib.sh
RUN /home/carma-cloud/scripts/build_j2735_ffm_lib.sh /opt/ffm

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