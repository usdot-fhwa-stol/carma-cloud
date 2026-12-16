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
 * Tests libasnapplication.so the way j2735-ffm-java calls it: convert_bytes() on a MessageFrame.
 * Usage: convert_test <samples folder>
 * Exits with 0 if every test passes, 1 otherwise.
 */
#include "convert.h"

#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#define BUF_SIZE 262144
#define ERR_SIZE 1024

static int failures = 0;

static void check(int ok, const char *name, const char *detail)
{
    printf("%s: %s%s%s\n", ok ? "PASS" : "FAIL", name, detail && !ok ? " - " : "", detail && !ok ? detail : "");
    if (!ok)
        failures++;
}

/* Reads a whole file into a new buffer ending with '\0'. Sets *len to its length. */
static char *read_file(const char *dir, const char *name, size_t *len)
{
    char path[4096];
    snprintf(path, sizeof(path), "%s/%s", dir, name);
    FILE *f = fopen(path, "rb");
    if (!f)
    {
        fprintf(stderr, "Can't open %s\n", path);
        exit(1);
    }
    fseek(f, 0, SEEK_END);
    long size = ftell(f);
    fseek(f, 0, SEEK_SET);
    char *buf = malloc((size_t)size + 1);
    if (!buf || fread(buf, 1, (size_t)size, f) != (size_t)size)
    {
        fprintf(stderr, "Can't read %s\n", path);
        exit(1);
    }
    fclose(f);
    buf[size] = '\0';
    *len = (size_t)size;
    return buf;
}

/* Turns hex text (spaces and line ends ignored) into bytes. Returns the number of bytes. */
static size_t hex_to_bytes(const char *hex, uint8_t *out, size_t max_out)
{
    size_t n = 0;
    int high = -1;
    for (const char *p = hex; *p && n < max_out; p++)
    {
        int v;
        if (*p >= '0' && *p <= '9') v = *p - '0';
        else if (*p >= 'a' && *p <= 'f') v = *p - 'a' + 10;
        else if (*p >= 'A' && *p <= 'F') v = *p - 'A' + 10;
        else continue;
        if (high < 0)
            high = v;
        else
        {
            out[n++] = (uint8_t)(high << 4 | v);
            high = -1;
        }
    }
    return n;
}

/* Calls convert_bytes() on a MessageFrame. The output is '\0' terminated so XER can be searched. */
static int convert(const char *from, const char *to, const uint8_t *in, size_t in_len, uint8_t *out, char *err)
{
    err[0] = '\0';
    int n = convert_bytes("MessageFrame", from, to, in, in_len, out, BUF_SIZE - 1, err, ERR_SIZE);
    out[n > 0 ? n : 0] = '\0';
    return n;
}

int main(int argc, char **argv)
{
    if (argc != 2)
    {
        fprintf(stderr, "Usage: %s <samples folder>\n", argv[0]);
        return 1;
    }
    const char *samples = argv[1];
    static uint8_t in[BUF_SIZE], out[BUF_SIZE], again[BUF_SIZE];
    static char out_xer[BUF_SIZE];
    char err[ERR_SIZE];
    size_t len;

    /* 1. TCR from a vehicle: UPER to XML. */
    char *tcr_hex = read_file(samples, "tcr_uper.hex", &len);
    size_t tcr_len = hex_to_bytes(tcr_hex, in, sizeof(in));
    int n = convert("uper", "xer", in, tcr_len, out, err);
    check(n > 0, "TCR converts from UPER to XML", err);
    check(n > 0 && strstr((char *)out, "<messageId>244</messageId>") != NULL, "TCR XML has message ID 244", (char *)out);
    check(n > 0 && strstr((char *)out, "<tcrV01>") != NULL, "TCR XML has tcrV01", (char *)out);

    /* 2. The TCR's XML converts back to UPER, and that UPER gives the same XML. */
    memcpy(out_xer, out, (size_t)(n > 0 ? n + 1 : 1));
    int m = n > 0 ? convert("xer", "uper", (uint8_t *)out_xer, (size_t)n, again, err) : -1;
    check(m > 0, "TCR converts from XML back to UPER", err);
    int k = m > 0 ? convert("uper", "xer", again, (size_t)m, out, err) : -1;
    check(k == n && strcmp((char *)out, out_xer) == 0, "TCR XML is the same after UPER and back", err);

    /* 3. TCM from CARMA Cloud: XML to UPER, then back to XML. */
    char *tcm_xml = read_file(samples, "tcm_xer.xml", &len);
    n = convert("xer", "uper", (uint8_t *)tcm_xml, len, out, err);
    check(n > 0, "TCM converts from XML to UPER", err);
    m = n > 0 ? convert("uper", "xer", out, (size_t)n, again, err) : -1;
    check(m > 0, "TCM converts from UPER back to XML", err);
    check(m > 0 && strstr((char *)again, "<messageId>245</messageId>") != NULL, "TCM XML has message ID 245", (char *)again);
    check(m > 0 && strstr((char *)again, "<tcmV01>") != NULL, "TCM XML has tcmV01", (char *)again);

    /* 4. Bad input is refused with an error message, not a crash. */
    const uint8_t junk[] = {0xFF, 0xFF, 0xFF, 0xFF, 0x00, 0x01};
    n = convert("uper", "xer", junk, sizeof(junk), out, err);
    check(n == -1 && err[0] != '\0', "Bad UPER is refused with an error", NULL);
    const char *bad_xml = "<MessageFrame><messageId>245</messageId></MessageFrame>";
    n = convert("xer", "uper", (const uint8_t *)bad_xml, strlen(bad_xml), out, err);
    check(n == -1 && err[0] != '\0', "Bad XML is refused with an error", NULL);
    err[0] = '\0';
    n = convert_bytes("NoSuchType", "uper", "xer", in, tcr_len, out, BUF_SIZE, err, ERR_SIZE);
    check(n == -1 && strstr(err, "Unrecognized PDU") != NULL, "Unknown message type is refused", err);

    free(tcr_hex);
    free(tcm_xml);
    printf("%d test(s) failed\n", failures);
    return failures == 0 ? 0 : 1;
}
