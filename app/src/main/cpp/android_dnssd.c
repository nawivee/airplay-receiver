/**
 * Android stub for UxPlay's dnssd layer.
 *
 * UxPlay's lib/dnssd.c calls DNSServiceRegister() from dns_sd.h (Bonjour/avahi),
 * which is not available on Android.  Here we implement the same dnssd_t interface
 * but:
 *  - store name / hw_addr / ports internally
 *  - build the TXT records using the same constants UxPlay defines in dnssdint.h
 *  - dnssd_register_* do nothing: the JNI bridge reads the ports + TXT records
 *    back out and hands them to Kotlin / NsdManager for actual mDNS registration.
 */

#include <stdlib.h>
#include <string.h>
#include <stdio.h>
#include <stdint.h>

#include "UxPlay/lib/dnssd.h"
#include "UxPlay/lib/dnssdint.h"
#include "UxPlay/lib/global.h"

/* -------------------------------------------------------------------------
 * Internal structure
 * ---------------------------------------------------------------------- */
struct dnssd_s {
    char     name[256];
    char     hw_addr[18];     /* "xx:xx:xx:xx:xx:xx\0" */
    uint64_t features;

    char    *raop_txt;
    int      raop_txt_len;
    char    *airplay_txt;
    int      airplay_txt_len;

    char    *pk_str;          /* optional public-key hex string */

    unsigned short raop_port;
    unsigned short airplay_port;
};

/* -------------------------------------------------------------------------
 * Helpers
 * ---------------------------------------------------------------------- */

/* Build a DNS-SD TXT record blob: each entry is a length-prefixed string. */
static char *build_txt(const char **entries, int count, int *out_len) {
    int total = 0;
    for (int i = 0; i < count; i++) total += 1 + (int) strlen(entries[i]);
    char *buf = (char *) malloc(total);
    if (!buf) { *out_len = 0; return NULL; }
    char *p = buf;
    for (int i = 0; i < count; i++) {
        int l = (int) strlen(entries[i]);
        *p++ = (char) l;
        memcpy(p, entries[i], l);
        p += l;
    }
    *out_len = total;
    return buf;
}

static void build_records(dnssd_t *d) {
    free(d->raop_txt);
    free(d->airplay_txt);

    /* --- RAOP (_raop._tcp) TXT record --- */
    char feat1[32], feat2[32];
    snprintf(feat1, sizeof(feat1), "0x%llx", (unsigned long long)(d->features & 0xFFFFFFFF));
    snprintf(feat2, sizeof(feat2), "0x%llx", (unsigned long long)((d->features >> 32) & 0xFFFFFFFF));
    char ft_entry[64];
    snprintf(ft_entry, sizeof(ft_entry), "ft=%s,%s", feat1, feat2);

    char am_entry[64];
    snprintf(am_entry, sizeof(am_entry), "am=%s", GLOBAL_MODEL);

    const char *raop_entries[] = {
        "txtvers=" RAOP_TXTVERS,
        "ch=" RAOP_CH,
        "cn=" RAOP_CN,
        "et=" RAOP_ET,
        ft_entry,
        am_entry,
        "sv=" RAOP_SV,
        "da=" RAOP_DA,
        "sr=" RAOP_SR,
        "ss=" RAOP_SS,
        "vn=" RAOP_VN,
        "tp=" RAOP_TP,
        "md=" RAOP_MD,
        "sf=0x0",
        "vs=" RAOP_VS,
        "vv=" RAOP_VV,
    };
    d->raop_txt = build_txt(raop_entries,
                            sizeof(raop_entries) / sizeof(raop_entries[0]),
                            &d->raop_txt_len);

    /* --- AirPlay (_airplay._tcp) TXT record --- */
    char deviceid_entry[32];
    snprintf(deviceid_entry, sizeof(deviceid_entry), "deviceid=%s", d->hw_addr);

    char features_entry[64];
    snprintf(features_entry, sizeof(features_entry), "features=%s,%s", feat1, feat2);

    char model_entry[32];
    snprintf(model_entry, sizeof(model_entry), "model=%s", GLOBAL_MODEL);

    char pk_entry[80] = "pk=";
    if (d->pk_str) {
        snprintf(pk_entry, sizeof(pk_entry), "pk=%s", d->pk_str);
    } else {
        /* placeholder public key — Kotlin side should set the real one */
        strcat(pk_entry,
               "b07727d6f6cd6e08b58ede525ec3cdeaa252ad9f683feb212ef8a205246554e7");
    }

    const char *airplay_entries[] = {
        deviceid_entry,
        features_entry,
        "flags=" AIRPLAY_FLAGS,
        model_entry,
        "pi=" AIRPLAY_PI,
        "srcvers=" AIRPLAY_SRCVERS,
        "vv=" AIRPLAY_VV,
        pk_entry,
    };
    d->airplay_txt = build_txt(airplay_entries,
                               sizeof(airplay_entries) / sizeof(airplay_entries[0]),
                               &d->airplay_txt_len);
}

/* -------------------------------------------------------------------------
 * Public API (dnssd.h)
 * ---------------------------------------------------------------------- */

dnssd_t *dnssd_init(const char *name, int name_len,
                    const char *hw_addr, int hw_addr_len,
                    int *error, unsigned char pin_pw) {
    (void) pin_pw;
    dnssd_t *d = (dnssd_t *) calloc(1, sizeof(dnssd_t));
    if (!d) { if (error) *error = DNSSD_ERROR_OUTOFMEM; return NULL; }

    int n = name_len < 255 ? name_len : 255;
    memcpy(d->name, name, n);
    d->name[n] = '\0';

    int h = hw_addr_len < 17 ? hw_addr_len : 17;
    memcpy(d->hw_addr, hw_addr, h);
    d->hw_addr[h] = '\0';

    /* Default feature flags matching dnssdint.h */
    uint32_t f1 = (uint32_t) strtoul(FEATURES_1, NULL, 16);
    uint32_t f2 = (uint32_t) strtoul(FEATURES_2, NULL, 16);
    d->features = ((uint64_t) f2 << 32) | f1;

    build_records(d);
    if (error) *error = DNSSD_ERROR_NOERROR;
    return d;
}

int dnssd_register_raop(dnssd_t *dnssd, unsigned short port) {
    /* Actual registration is done from Kotlin via NsdManager */
    dnssd->raop_port = port;
    return 0;
}

int dnssd_register_airplay(dnssd_t *dnssd, unsigned short port) {
    dnssd->airplay_port = port;
    return 0;
}

void dnssd_unregister_raop(dnssd_t *dnssd)    { (void) dnssd; }
void dnssd_unregister_airplay(dnssd_t *dnssd) { (void) dnssd; }

const char *dnssd_get_raop_txt(dnssd_t *dnssd, int *length) {
    if (length) *length = dnssd->raop_txt_len;
    return dnssd->raop_txt;
}

const char *dnssd_get_airplay_txt(dnssd_t *dnssd, int *length) {
    if (length) *length = dnssd->airplay_txt_len;
    return dnssd->airplay_txt;
}

const char *dnssd_get_name(dnssd_t *dnssd, int *length) {
    if (length) *length = (int) strlen(dnssd->name);
    return dnssd->name;
}

const char *dnssd_get_hw_addr(dnssd_t *dnssd, int *length) {
    if (length) *length = (int) strlen(dnssd->hw_addr);
    return dnssd->hw_addr;
}

void dnssd_set_airplay_features(dnssd_t *dnssd, int bit, int val) {
    if (val) dnssd->features |=  (1ULL << bit);
    else     dnssd->features &= ~(1ULL << bit);
    build_records(dnssd);
}

uint64_t dnssd_get_airplay_features(dnssd_t *dnssd) {
    return dnssd->features;
}

void dnssd_set_pk(dnssd_t *dnssd, char *pk_str) {
    free(dnssd->pk_str);
    dnssd->pk_str = pk_str ? strdup(pk_str) : NULL;
    build_records(dnssd);
}

void dnssd_destroy(dnssd_t *dnssd) {
    if (!dnssd) return;
    free(dnssd->raop_txt);
    free(dnssd->airplay_txt);
    free(dnssd->pk_str);
    free(dnssd);
}
