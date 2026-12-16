#!/bin/bash
#  Copyright (C) 2026 LEIDOS.
#
#  Licensed under the Apache License, Version 2.0 (the "License"); you may not
#  use this file except in compliance with the License. You may obtain a copy of
#  the License at
#
#  http://www.apache.org/licenses/LICENSE-2.0
#
#  Unless required by applicable law or agreed to in writing, software
#  distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
#  WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
#  License for the specific language governing permissions and limitations under
#  the License.

# Builds libasnapplication.so, the C library that j2735-ffm-java uses to convert J2735 messages
# between UPER and XML, with STOL's J2735 2024-carma schema (it has TCR and TCM).
#
# It compiles j2735-ffm-java's convert.c against the stol-j2735-2024-carma-1 package, then runs
# the tests in j2735-ffm/test. If a test fails, the script fails.
#
# Needs: the stol-j2735-2024-carma-1 package (STOL apt repository), gcc, libc6-dev, curl.
# Usage: build_j2735_ffm_lib.sh [output folder]   (default /opt/ffm)
# Output: libasnapplication.so and the stol-j2735 library it needs, in the output folder.

# exit on errors
set -ex

OUT_DIR="${1:-/opt/ffm}"
SRC_DIR="$(cd "$(dirname "$0")/../j2735-ffm" && pwd)"

# The stol-j2735 package installs here.
STOL_INCLUDE="/opt/carma/include/stol-j2735-2024-carma"
STOL_LIB="/opt/carma/lib/libstol-j2735-2024-carma.so.1"

# j2735-ffm-java commit for convert.c and convert.h. Change the SHA-256 values with the commit.
FFM_COMMIT="f6c584735fe07075272006491c16db5166237f73"
CONVERT_C_SHA256="4bec615caba8b2dbd4eb89fe43bfbcfed2ae0be19f2a0bfc9b03ea39e05deace"
CONVERT_H_SHA256="8a2f128666d045158a4092caba96fa0b2ceb3f4845e8be567c67158369d16169"

if [[ ! -f "${STOL_LIB}" ]]; then
    echo "${STOL_LIB} not found. Install stol-j2735-2024-carma-1 from the STOL apt repository first." >&2
    exit 1
fi

BUILD_DIR="$(mktemp -d)"
trap 'rm -rf "${BUILD_DIR}"' EXIT
mkdir -p "${BUILD_DIR}/src" "${BUILD_DIR}/generated-files" "${OUT_DIR}"

# convert.c includes "../generated-files/2024/asn_application.h", so point that folder at the package's headers.
ln -s "${STOL_INCLUDE}" "${BUILD_DIR}/generated-files/2024"

# Download convert.c and convert.h and check they are the expected files.
cd "${BUILD_DIR}/src"
curl -fsSL -o convert.c "https://raw.githubusercontent.com/usdot-jpo-ode/j2735-ffm-java/${FFM_COMMIT}/src/convert.c"
curl -fsSL -o convert.h "https://raw.githubusercontent.com/usdot-jpo-ode/j2735-ffm-java/${FFM_COMMIT}/src/convert.h"
echo "${CONVERT_C_SHA256}  convert.c" | sha256sum -c -
echo "${CONVERT_H_SHA256}  convert.h" | sha256sum -c -

# Build libasnapplication.so. It finds the stol-j2735 library in its own folder ($ORIGIN).
gcc -shared -fPIC -O2 \
    -I"${STOL_INCLUDE}" -I"${BUILD_DIR}/src" \
    "${BUILD_DIR}/src/convert.c" "${SRC_DIR}/pdu_collection.c" \
    -o "${OUT_DIR}/libasnapplication.so" \
    -L"$(dirname "${STOL_LIB}")" -l:"$(basename "${STOL_LIB}")" \
    -Wl,-rpath,'$ORIGIN' -Wl,--no-undefined
cp "${STOL_LIB}" "${OUT_DIR}/"

# Build and run the tests against the library just built.
gcc -O2 -I"${BUILD_DIR}/src" "${SRC_DIR}/test/convert_test.c" \
    -o "${BUILD_DIR}/convert_test" \
    -L"${OUT_DIR}" -lasnapplication -Wl,-rpath,"${OUT_DIR}" -Wl,-rpath-link,"${OUT_DIR}"
"${BUILD_DIR}/convert_test" "${SRC_DIR}/test/samples"
