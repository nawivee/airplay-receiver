# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project Goal

An Android app that acts as an AirPlay receiver — advertises itself on the local Wi-Fi network and accepts screen mirroring from any Apple device (iPhone, iPad, Mac). Single function: receive and display AirPlay content full-screen.

---

## Build Commands

```bash
# Build debug APK
./gradlew assembleDebug

# Build release APK
./gradlew assembleRelease

# Build native (JNI/CMake) code only
./gradlew externalNativeBuildDebug

# Install on connected device
./gradlew installDebug

# Lint
./gradlew lint
```

---

## Architecture

### Layer 1 — Native (C/C++, `app/src/main/cpp/`)

| File | Role |
|------|------|
| `CMakeLists.txt` | Android build: compiles UxPlay lib + shims, links OpenSSL + libplist |
| `UxPlay/lib/` | AirPlay protocol: RTSP server, RTP demux, crypto, HTTP handlers |
| `UxPlay/lib/llhttp/` | HTTP parser (bundled) |
| `UxPlay/lib/playfair/` | FairPlay crypto (bundled) |
| `android_dnssd.c` | DNS-SD stub — implements `dnssd.h` without `dns_sd.h`/avahi; stores TXT records for Kotlin to read |
| `airplay_jni.cpp` | JNI bridge — initialises `raop_t`, sets `raop_callbacks_t`, forwards video/audio to Kotlin |

**`UxPlay/lib/dnssd.c` is excluded from the Android build** — replaced by `android_dnssd.c`.
**`UxPlay/renderers/` and `UxPlay/uxplay.cpp` are not compiled** — Android handles rendering directly.

### Layer 2 — Kotlin (`app/src/main/java/com/example/aircastreceiver/`)

| File | Role |
|------|------|
| `AirPlayNative.kt` | Abstract class with `external fun` JNI declarations + `System.loadLibrary("aircast")` |
| `AirPlayNativeImpl.kt` | Concrete subclass — routes native callbacks to `VideoRenderer` / `AudioPlayer` |
| `AirPlayService.kt` | Foreground `Service` — owns native lifetime, WakeLock, WifiLock, MulticastLock |
| `MdnsAdvertiser.kt` | Wraps `NsdManager` to register `_airplay._tcp` and `_raop._tcp` |
| `VideoRenderer.kt` | `MediaCodec` H.264/H.265 decoder → renders to `Surface` |
| `AudioPlayer.kt` | `MediaCodec` AAC-ELD/AAC-LC decoder → `AudioTrack` playback |
| `MainActivity.kt` | Full-screen `SurfaceView`; starts/stops `AirPlayService` |

### Data flow

```
Apple device
    │  mDNS discovery (_airplay._tcp / _raop._tcp)
    ▼
MdnsAdvertiser  (NsdManager — Kotlin)
    │  TCP connection on port 7000
    ▼
raop RTSP server  (UxPlay lib/ — C, native thread)
    │  decrypted H.264 NAL units  →  airplay_jni.cpp  →  onVideoData()
    │  decrypted AAC-ELD frames   →  airplay_jni.cpp  →  onAudioData()
    ▼
VideoRenderer (MediaCodec) → Surface → SurfaceView
AudioPlayer   (MediaCodec + AudioTrack)
```

---

## External Dependencies (must be set up manually)

### 1. OpenSSL for Android
UxPlay `lib/` needs `libcrypto`. Provide pre-built OpenSSL `.a`/`.so` for Android ARM64:

Option A — KDAB android_openssl (recommended):
- Add their maven repo to `settings.gradle.kts`
- Add the AAR dependency to `app/build.gradle.kts`
- Pass `-DOPENSSL_ROOT_DIR=<prefab-path>` via cmake arguments

Option B — build from source:
- Clone OpenSSL, cross-compile with the Android NDK toolchain for `arm64-v8a`
- Set `OPENSSL_ROOT_DIR` in `local.properties` and pass it to CMake

### 2. libplist
UxPlay `lib/` uses `libplist-2.0` for Apple property-list parsing (fundamental to the AirPlay protocol, not just debug). The CMakeLists.txt fetches it automatically via CMake FetchContent (requires internet during first configure):

```
libplist 2.3.0  →  https://github.com/libimobiledevice/libplist.git
```

If FetchContent is blocked (offline / corporate firewall), clone it manually:
```bash
git clone --depth=1 --branch 2.3.0 https://github.com/libimobiledevice/libplist.git \
    app/src/main/cpp/libplist
```
Then replace FetchContent in `CMakeLists.txt` with `add_subdirectory(libplist)`.

---

## Key Constants (AirPlay TXT records)

Both `android_dnssd.c` and `MdnsAdvertiser.kt` must use matching values. Source of truth is `UxPlay/lib/dnssdint.h` and `UxPlay/lib/global.h`:
- Model: `AppleTV3,2`
- Version: `220.68`
- Features: `0x5A7FFEE6,0x0`
- RAOP port: `7000` (default, dynamic)
- AirPlay port: `7100` (fixed)

---

## Required Permissions

`CHANGE_WIFI_MULTICAST_STATE` — critical. Without this Android blocks mDNS multicast, making the device invisible in the Apple AirPlay menu.

---

## AirPlay Version Target

AirPlay 1 (screen mirroring) only. AirPlay 2 adds Homekit pairing + encryption that is not in scope.
