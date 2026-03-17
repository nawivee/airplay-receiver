/**
 * JNI bridge between Android/Kotlin and UxPlay's raop library.
 *
 * Kotlin calls:
 *   AirPlayNative.startReceiver(surface, name, macAddr, port)
 *   AirPlayNative.stopReceiver()
 *
 * UxPlay calls back:
 *   raop_callbacks_t.video_process  →  Kotlin.onVideoData(byte[], nalCount, isH265)
 *   raop_callbacks_t.audio_process  →  Kotlin.onAudioData(byte[], compressionType)
 *   raop_callbacks_t.conn_init      →  Kotlin.onConnectionState(true)
 *   raop_callbacks_t.conn_reset     →  Kotlin.onConnectionState(false)
 *
 * After startReceiver() returns, Kotlin should call NsdManager to advertise
 * _airplay._tcp and _raop._tcp using the ports returned by
 * AirPlayNative.getRaopPort() and AirPlayNative.getAirPlayPort().
 */

#include <jni.h>
#include <android/log.h>
#include <android/native_window.h>
#include <android/native_window_jni.h>

#include <string>
#include <cstring>
#include <cstdlib>
#include <pthread.h>

extern "C" {
#include "UxPlay/lib/raop.h"
#include "UxPlay/lib/dnssd.h"
#include "UxPlay/lib/logger.h"
#include "UxPlay/lib/stream.h"
}

#define LOG_TAG  "AircastJNI"
#define LOGI(...)  __android_log_print(ANDROID_LOG_INFO,  LOG_TAG, __VA_ARGS__)
#define LOGE(...)  __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

/* -------------------------------------------------------------------------
 * Global state
 * ---------------------------------------------------------------------- */
static JavaVM       *g_jvm      = nullptr;
static jobject       g_callback = nullptr;   // AirPlayNative instance (global ref)
static jmethodID     g_onVideo  = nullptr;
static jmethodID     g_onAudio  = nullptr;
static jmethodID     g_onState  = nullptr;

static raop_t       *g_raop   = nullptr;
static dnssd_t      *g_dnssd  = nullptr;
static logger_t     *g_logger = nullptr;

static unsigned short g_raop_port    = 7000;
static unsigned short g_airplay_port = 7100;

/* -------------------------------------------------------------------------
 * JNI env helper (works from any native thread)
 * ---------------------------------------------------------------------- */
static JNIEnv *get_env() {
    JNIEnv *env = nullptr;
    int r = g_jvm->GetEnv(reinterpret_cast<void **>(&env), JNI_VERSION_1_6);
    if (r == JNI_EDETACHED) {
        g_jvm->AttachCurrentThread(&env, nullptr);
    }
    return env;
}

/* -------------------------------------------------------------------------
 * UxPlay log callback → Android logcat
 * ---------------------------------------------------------------------- */
static void log_callback(void *, int level, const char *msg) {
    if (level <= LOGGER_ERR)  LOGE("%s", msg);
    else                      LOGI("%s", msg);
}

/* -------------------------------------------------------------------------
 * raop_callbacks_t implementations
 * ---------------------------------------------------------------------- */
static void cb_video_process(void *, raop_ntp_t *, video_decode_struct *data) {
    JNIEnv *env = get_env();
    if (!env || !g_callback || !g_onVideo) return;

    jbyteArray jbytes = env->NewByteArray(data->data_len);
    env->SetByteArrayRegion(jbytes, 0, data->data_len,
                            reinterpret_cast<const jbyte *>(data->data));
    env->CallVoidMethod(g_callback, g_onVideo,
                        jbytes, (jint) data->nal_count, (jboolean) data->is_h265);
    env->DeleteLocalRef(jbytes);
}

static void cb_audio_process(void *, raop_ntp_t *, audio_decode_struct *data) {
    JNIEnv *env = get_env();
    if (!env || !g_callback || !g_onAudio) return;

    jbyteArray jbytes = env->NewByteArray(data->data_len);
    env->SetByteArrayRegion(jbytes, 0, data->data_len,
                            reinterpret_cast<const jbyte *>(data->data));
    env->CallVoidMethod(g_callback, g_onAudio, jbytes, (jint) data->ct);
    env->DeleteLocalRef(jbytes);
}

static void cb_conn_init(void *) {
    JNIEnv *env = get_env();
    if (env && g_callback && g_onState)
        env->CallVoidMethod(g_callback, g_onState, JNI_TRUE);
}

static void cb_conn_reset(void *, int reason) {
    LOGI("connection reset, reason=%d", reason);
    JNIEnv *env = get_env();
    if (env && g_callback && g_onState)
        env->CallVoidMethod(g_callback, g_onState, JNI_FALSE);
}

static void cb_conn_destroy(void *) {}
static void cb_conn_teardown(void *, bool *, bool *) {}
static void cb_video_flush(void *) {}
static void cb_audio_flush(void *) {}
static void cb_video_pause(void *) {}
static void cb_video_resume(void *) {}
static void cb_conn_feedback(void *) {}
static void cb_video_reset(void *) {}

static void cb_audio_set_volume(void *, float) {}
static double cb_audio_set_client_volume(void *) { return 0.0; }
static void cb_audio_set_metadata(void *, const void *, int) {}
static void cb_audio_set_coverart(void *, const void *, int) {}
static void cb_audio_stop_coverart_rendering(void *) {}
static void cb_audio_remote_control_id(void *, const char *, const char *) {}
static void cb_audio_set_progress(void *, uint32_t *, uint32_t *, uint32_t *) {}
static void cb_audio_get_format(void *, unsigned char *ct,
                                unsigned short *spf, bool *, bool *, uint64_t *) {
    /* Prefer AAC-ELD (ct=8), 480 samples/frame */
    if (ct)  *ct  = 8;
    if (spf) *spf = 480;
}
static void cb_video_report_size(void *, float *ws, float *hs, float *w, float *h) {
    (void) ws; (void) hs; (void) w; (void) h;
}
static void cb_mirror_video_activity(void *, double *) {}
static void cb_report_client_request(void *, char *, char *, char *, bool *admit) {
    if (admit) *admit = true;
}
static void cb_display_pin(void *, char *pin) {
    if (pin) LOGI("=== AirPlay pairing PIN: %s ===", pin);
}
static void cb_register_client(void *, const char *, const char *, const char *) {}
static bool cb_check_register(void *, const char *) { return true; }
static const char *cb_passwd(void *, int *len) { if (len) *len = 0; return nullptr; }
static void cb_export_dacp(void *, const char *, const char *) {}
static int  cb_video_set_codec(void *, video_codec_t) { return 0; }
static void cb_on_video_play(void *, const char *, const float) {}
static void cb_on_video_scrub(void *, const float) {}
static void cb_on_video_rate(void *, const float) {}
static void cb_on_video_stop(void *) {}
static void cb_on_video_acquire_playback_info(void *, playback_info_t *) {}

/* -------------------------------------------------------------------------
 * JNI_OnLoad — cache JavaVM
 * ---------------------------------------------------------------------- */
extern "C" JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *vm, void *) {
    g_jvm = vm;
    return JNI_VERSION_1_6;
}

/* -------------------------------------------------------------------------
 * JNI: startReceiver
 * ---------------------------------------------------------------------- */
extern "C" JNIEXPORT jboolean JNICALL
Java_com_example_aircastreceiver_AirPlayNative_startReceiver(
        JNIEnv *env,
        jobject thiz,
        jstring jName,
        jstring jMacAddr,
        jint    jPort,
        jstring jFilesDir)   // app's internal files dir for the pairing key
{
    /* Cache callback object + method IDs */
    if (g_callback) env->DeleteGlobalRef(g_callback);
    g_callback = env->NewGlobalRef(thiz);

    jclass cls = env->GetObjectClass(thiz);
    g_onVideo  = env->GetMethodID(cls, "onVideoData",  "([BIZ)V");
    g_onAudio  = env->GetMethodID(cls, "onAudioData",  "([BI)V");
    g_onState  = env->GetMethodID(cls, "onConnectionState", "(Z)V");
    if (!g_onVideo || !g_onAudio || !g_onState) {
        LOGE("Failed to find callback methods on AirPlayNative");
        return JNI_FALSE;
    }

    const char *name     = env->GetStringUTFChars(jName,     nullptr);
    const char *macAddr  = env->GetStringUTFChars(jMacAddr,  nullptr);
    const char *filesDir = env->GetStringUTFChars(jFilesDir, nullptr);

    /* Build keyfile path: <filesDir>/aircast.key */
    std::string keyfile = std::string(filesDir) + "/aircast.key";
    env->ReleaseStringUTFChars(jFilesDir, filesDir);

    /* --- dnssd --- */
    int dnssd_err = 0;
    g_dnssd = dnssd_init(name, (int) strlen(name),
                         macAddr, (int) strlen(macAddr),
                         &dnssd_err, 0);
    if (!g_dnssd) {
        LOGE("dnssd_init failed: %d", dnssd_err);
        env->ReleaseStringUTFChars(jName,    name);
        env->ReleaseStringUTFChars(jMacAddr, macAddr);
        return JNI_FALSE;
    }
    /* Disable "supports legacy pairing" (bit 27) so iOS skips pair-setup entirely */
    dnssd_set_airplay_features(g_dnssd, 27, 0);

    /* --- logger --- */
    g_logger = logger_init();
    logger_set_callback(g_logger, log_callback, nullptr);

    /* --- raop callbacks --- */
    raop_callbacks_t cbs = {};
    cbs.audio_process              = cb_audio_process;
    cbs.video_process              = cb_video_process;
    cbs.video_pause                = cb_video_pause;
    cbs.video_resume               = cb_video_resume;
    cbs.conn_feedback              = cb_conn_feedback;
    cbs.conn_reset                 = cb_conn_reset;
    cbs.video_reset                = cb_video_reset;
    cbs.conn_init                  = cb_conn_init;
    cbs.conn_destroy               = cb_conn_destroy;
    cbs.conn_teardown              = cb_conn_teardown;
    cbs.audio_flush                = cb_audio_flush;
    cbs.video_flush                = cb_video_flush;
    cbs.audio_set_client_volume    = cb_audio_set_client_volume;
    cbs.audio_set_volume           = cb_audio_set_volume;
    cbs.audio_set_metadata         = cb_audio_set_metadata;
    cbs.audio_set_coverart         = cb_audio_set_coverart;
    cbs.audio_stop_coverart_rendering = cb_audio_stop_coverart_rendering;
    cbs.audio_remote_control_id    = cb_audio_remote_control_id;
    cbs.audio_set_progress         = cb_audio_set_progress;
    cbs.audio_get_format           = cb_audio_get_format;
    cbs.video_report_size          = cb_video_report_size;
    cbs.mirror_video_activity      = cb_mirror_video_activity;
    cbs.report_client_request      = cb_report_client_request;
    cbs.display_pin                = cb_display_pin;
    cbs.register_client            = cb_register_client;
    cbs.check_register             = cb_check_register;
    cbs.passwd                     = cb_passwd;
    cbs.export_dacp                = cb_export_dacp;
    cbs.video_set_codec            = cb_video_set_codec;
    cbs.on_video_play              = cb_on_video_play;
    cbs.on_video_scrub             = cb_on_video_scrub;
    cbs.on_video_rate              = cb_on_video_rate;
    cbs.on_video_stop              = cb_on_video_stop;
    cbs.on_video_acquire_playback_info = cb_on_video_acquire_playback_info;

    /* --- raop init --- */
    g_raop = raop_init(&cbs);
    if (!g_raop) {
        LOGE("raop_init failed");
        env->ReleaseStringUTFChars(jName,    name);
        env->ReleaseStringUTFChars(jMacAddr, macAddr);
        return JNI_FALSE;
    }

    raop_set_log_level(g_raop, LOGGER_INFO);
    raop_set_log_callback(g_raop, log_callback, nullptr);
    raop_set_dnssd(g_raop, g_dnssd);

    /* raop_init2 sets up pairing keys + the HTTP daemon — must be called before raop_start_httpd */
    if (raop_init2(g_raop, 1 /*nohold*/, macAddr, keyfile.c_str()) < 0) {
        LOGE("raop_init2 failed");
        raop_destroy(g_raop);
        g_raop = nullptr;
        env->ReleaseStringUTFChars(jName,    name);
        env->ReleaseStringUTFChars(jMacAddr, macAddr);
        return JNI_FALSE;
    }

    /* Screen resolution hint */
    raop_set_plist(g_raop, "width",       1920);
    raop_set_plist(g_raop, "height",      1080);
    raop_set_plist(g_raop, "refreshRate", 60);
    raop_set_plist(g_raop, "maxFPS",      60);

    /* Port */
    g_raop_port = (jPort > 0) ? (unsigned short) jPort : 7000;
    raop_set_port(g_raop, g_raop_port);

    /* Start HTTPS server */
    if (raop_start_httpd(g_raop, &g_raop_port) < 0) {
        LOGE("raop_start_httpd failed");
        raop_destroy(g_raop);
        g_raop = nullptr;
        env->ReleaseStringUTFChars(jName,    name);
        env->ReleaseStringUTFChars(jMacAddr, macAddr);
        return JNI_FALSE;
    }

    /* Register with our stub dnssd (stores ports, builds TXT records) */
    dnssd_register_raop(g_dnssd,    g_raop_port);
    dnssd_register_airplay(g_dnssd, g_airplay_port);

    LOGI("raop server started on port %d", g_raop_port);
    env->ReleaseStringUTFChars(jName,    name);
    env->ReleaseStringUTFChars(jMacAddr, macAddr);
    return JNI_TRUE;
}

/* -------------------------------------------------------------------------
 * JNI: stopReceiver
 * ---------------------------------------------------------------------- */
extern "C" JNIEXPORT void JNICALL
Java_com_example_aircastreceiver_AirPlayNative_stopReceiver(JNIEnv *, jobject) {
    if (g_raop) {
        raop_stop_httpd(g_raop);
        raop_destroy(g_raop);
        g_raop = nullptr;
    }
    if (g_dnssd) {
        dnssd_unregister_raop(g_dnssd);
        dnssd_unregister_airplay(g_dnssd);
        dnssd_destroy(g_dnssd);
        g_dnssd = nullptr;
    }
    if (g_logger) {
        logger_destroy(g_logger);
        g_logger = nullptr;
    }
    LOGI("receiver stopped");
}

/* -------------------------------------------------------------------------
 * JNI: getRaopPort / getAirPlayPort
 * ---------------------------------------------------------------------- */
extern "C" JNIEXPORT jint JNICALL
Java_com_example_aircastreceiver_AirPlayNative_getRaopPort(JNIEnv *, jobject) {
    return (jint) g_raop_port;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_example_aircastreceiver_AirPlayNative_getAirPlayPort(JNIEnv *, jobject) {
    return (jint) g_airplay_port;
}

/* -------------------------------------------------------------------------
 * JNI: getDeviceName / getMacAddr — read back from dnssd stub
 * ---------------------------------------------------------------------- */
extern "C" JNIEXPORT jstring JNICALL
Java_com_example_aircastreceiver_AirPlayNative_getDeviceName(JNIEnv *env, jobject) {
    if (!g_dnssd) return env->NewStringUTF("AirCast");
    int len = 0;
    const char *name = dnssd_get_name(g_dnssd, &len);
    return env->NewStringUTF(name ? name : "AirCast");
}
