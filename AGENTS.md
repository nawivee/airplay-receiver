# AGENTS.md

This file provides guidance to OpenCode when working with code in this repository.

## Build

```bash
./gradlew assembleDebug      # full build (APK → app/build/outputs/apk/debug/)
./gradlew installDebug       # install on connected device
./gradlew lint               # Android lint
```

## Pre-build setup (one-time)

Two native dependencies are NOT in the repo. Both must be present before the first CMake configure succeeds:

1. **OpenSSL** — clone `openssl-cmake` into the native source tree:
   ```bash
   git clone --depth=1 https://github.com/rep-nop/openssl-cmake.git \
       app/src/main/cpp/openssl-cmake
   ```

2. **libplist** — CMake `FetchContent` pulls it automatically at configure time (requires internet).
   If offline, clone manually and replace `FetchContent` with `add_subdirectory(libplist)` in `CMakeLists.txt`.

## Architecture

Two layers bridged by JNI:

- **Native (C/C++)** — `app/src/main/cpp/`. UxPlay's `lib/` handles the AirPlay RTSP protocol, RTP demux, and crypto. The `airplay_jni.cpp` bridge initiates `raop_t`, wires `raop_callbacks_t`, and forwards decrypted frames to Kotlin.
- **Kotlin** — `app/src/main/java/com/example/aircastreceiver/`. Decodes video via `MediaCodec` → `SurfaceView`, audio via `MediaCodec` → `AudioTrack`. Advertises via Android `NsdManager`.

## Critical: what files are NOT compiled

- `UxPlay/lib/dnssd.c` — excluded from CMake; replaced by `android_dnssd.c` (implements the same `dnssd_t` interface without Bonjour/avahi, just builds TXT records that Kotlin reads back for NsdManager registration).
- `UxPlay/renderers/` and `UxPlay/uxplay.cpp` — not compiled; Android handles rendering and app lifecycle in Kotlin.

## JNI state is global (singleton)

The JNI bridge in `airplay_jni.cpp` uses file-scope `static` globals (`g_raop`, `g_dnssd`, `g_callback`, etc.). Only one receiver instance can exist at a time. `startReceiver` caches the Kotlin callback object as a JNI global reference.

## Key constants must stay in sync

`android_dnssd.c` and `MdnsAdvertiser.kt` both encode AirPlay TXT records. If you change values in one, you must change the other. Source of truth is `UxPlay/lib/dnssdint.h` and `UxPlay/lib/global.h`:
- Model: `AppleTV3,2`
- Version: `220.68`
- Features: `0x5A7FFEE6,0x0`

## Port scheme

- RAOP (RTSP): default `7000`, dynamic — `getRaopPort()` returns the actual bound port.
- AirPlay (HTTP): fixed at `7100`.
- The Kotlin side reads both ports via JNI and passes them to `MdnsAdvertiser`.

## CMake compile definitions that matter

- `OPENSSL_API_COMPAT=0x10101000L` — pins to OpenSSL 1.1 API surface.
- `PLIST_230` — required for libplist ≥ 2.3.0; switches free function from `plist_to_xml_free` to `plist_mem_free`.
- `SUPPRESS_AVAHI_COMPAT_WARNING` — silences warnings from the dnssd stub.
- `NO_MARCH_NATIVE` / `NOHOLD` — UxPlay behavioral flags.

## Permissions — do not remove

`CHANGE_WIFI_MULTICAST_STATE` is the one permission that's easy to miss but critical. Without it, Android drops mDNS multicast packets and the receiver will never appear in the Apple AirPlay menu.

## AirPlay pairing

PIN-based pairing is **disabled** by clearing bit 27 of the AirPlay features TXT record (`dnssd_set_airplay_features(g_dnssd, 27, 0)`). This lets iOS connect without showing a PIN dialog. Only AirPlay 1 is supported — AirPlay 2 (HomeKit pairing + encryption) is out of scope.

## Target ABIs

`arm64-v8a`, `armeabi-v7a`, `x86_64` — no `x86`. Set in `app/build.gradle.kts` → `abiFilters`.

## ProGuard

Minification is disabled (empty proguard-rules.pro defaults). If you enable it, you must keep all `AirPlayNative` JNI methods:

```
-keep class com.example.aircastreceiver.AirPlayNative { *; }
```
