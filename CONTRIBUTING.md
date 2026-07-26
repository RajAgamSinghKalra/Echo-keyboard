# Contributing

Thanks for improving EchoKey.

## Validate a change

From the `app` directory, run:

```powershell
.\gradlew.bat testDebugUnitTest lintDebug assembleDebug
```

Before submitting a behavior change, also test the relevant flow on a real
Android device:

1. Regular keyboard input and both keyboard layouts.
2. First-use model download and a second launch with the downloaded models.
3. Voice transcription on Android 7.0 or newer.
4. Screenshot OCR and Reply on Android 11 or newer.
5. Both reply-model tiers when the change affects inference or model setup.
6. Operation after disconnecting the development machine.

ADB may be used to install and inspect a development build. It must never be a
runtime dependency: do not add reverse tunnels, desktop services, or PC-hosted
inference.

## Repository boundaries

RunAnywhere is consumed through its published Android Maven artifacts. Do not
commit:

- RunAnywhere AARs or other SDK binaries
- native libraries or desktop executables
- model weights or extracted model directories
- APKs, app bundles, Gradle output, logs, or local configuration
- credentials, signing keys, tokens, audio, screenshots, or conversation data

Use `config.example.bat` when documenting Windows build configuration and keep
machine-specific values in the ignored `config.local.bat`.

## On-device and privacy expectations

Audio, screenshots, recognized text, prompts, and generated replies must stay
on the Android device. Network access is for dependency resolution and
first-use model downloads, not inference.

EchoKey's accessibility service can view screen content. Keep capture behavior
user-triggered, document any expansion of scope, and avoid retaining captured
content.

## Compatibility

Keep the keyboard and Voice path compatible with API 24+. Code that uses the
accessibility screenshot API must remain gated to API 30+. Avoid device- or
vendor-specific assumptions unless a portable fallback remains available.
