# AirCast Receiver

Turn any Android device into an AirPlay screen mirroring receiver.

Open the app, configure your device name, tap "Start", then mirror your iPhone, iPad, or Mac screen via the AirPlay menu.

## Requirements

- Android 5.0+ (API 21)
- Wi-Fi network shared with the Apple device

## Build

Requires Android Studio with NDK installed.

```bash
./gradlew assembleDebug
# APK → app/build/outputs/apk/debug/app-debug.apk
```

## Usage

1. Install the app on your Android device
2. Open the app — you'll see the home screen with settings
3. Set your preferred device name (this is what shows up in the AirPlay menu)
4. Tap "Start Receiving"
5. On your iPhone/iPad: open Control Center → Screen Mirroring → select your device
6. On Mac: click the Screen Mirroring icon in the menu bar → select your device

The device name can be changed anytime from the home screen. The app will remain in the foreground while receiving.

## Features

- **Configurable device name** — set whatever name you want to appear in the AirPlay menu
- **Custom port** — change the RTSP port if needed (default: 7000)
- **Screen rotation** — follows your device orientation automatically
- **Disconnect detection** — returns to home screen when the Apple device stops casting
- **Always-on display option** — keep the screen awake during casting

## How it works

Uses [UxPlay](https://github.com/antimof/UxPlay) for the AirPlay protocol (RTSP server, RTP demux, crypto). The native layer is bridged to Kotlin via JNI. Video is decoded with `MediaCodec` and rendered to a `SurfaceView`. Audio is decoded with `MediaCodec` and played via `AudioTrack`. mDNS advertisement uses Android's `NsdManager`.

## Disclaimer

Project was built with AI assistance. The goal is to close the gap between the Apple and Android ecosystems and enable screen streaming from any Apple device to a personal projector or TV box.

## License

UxPlay is licensed under GPLv3.
