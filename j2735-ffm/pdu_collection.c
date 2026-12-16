/*
 * Copyright (C) 2026 LEIDOS.
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
 * WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
 * License for the specific language governing permissions and limitations under
 * the License.
 */

/*
 * The list of message types that j2735-ffm-java's convert.c searches by name.
 *
 * asn1c only writes this list when it is run with -pdu=all. The stol-j2735 package is
 * built with -pdu=MessageFrame, so it doesn't have the list and CARMA Cloud adds it here.
 * j2735-ffm-java's MessageFrameCodec only converts MessageFrame, which holds TCRs and TCMs.
 */
#include "asn_application.h"
#include "MessageFrame.h"

asn_TYPE_descriptor_t *asn_pdu_collection[] = {
    &asn_DEF_MessageFrame,
    0
};
