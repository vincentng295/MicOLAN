# Micro over LAN

Phone = microphone. Any browser on the same LAN = speaker.
Android 13+ (minSdk 33), targetSdk 37 (Android 17).

## Build
- Android Studio: open this folder, then Run.
- Or push to GitHub: the "Build APK" workflow builds a release APK. It is signed when the secret `MV2R_KEYSTORE_ENV` exists (format: `MV2R_KEYSTORE.env.example`); pushing a `v*` tag also publishes a GitHub Release.
- Command line: Gradle 9.6.0 + JDK 17 or newer, `gradle :app:assembleDebug`.

## Use
1. Tap "Start mic" and allow Microphone and Nearby devices (local network).
2. On a computer/TV on the same Wi-Fi, open the address shown, enter the PIN, press Listen.

Append `#123456` (your PIN) to the address to prefill it.

## Design
- `MicService`: foreground service (type microphone), AudioRecord 48 kHz mono PCM16, 20 ms chunks.
- `MicServer`: HTTP + WebSocket on a configurable port (default 8080), no third-party libraries.
- `assets/index.html`: player using Web Audio with a ~80 ms jitter buffer.
- Audio is uncompressed (~768 kbit/s per listener) and NOT encrypted. Use on trusted networks only.
  Port and PIN can be set in the app (empty PIN = random at each start); five wrong tries block that address for 60 s.

## Không build được?
Gửi log lỗi của workflow hoặc Android Studio để sửa.
