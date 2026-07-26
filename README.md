# EchoKey

EchoKey is an Android keyboard with private, on-device AI shortcuts:

- **Voice** records speech, transcribes it locally, and inserts the text into
  the focused field.
- **Reply** reads the visible conversation, drafts a context-aware response
  locally, and lets you tap the suggestion to insert it.

It also works as a normal QWERTY keyboard in any Android app with a standard
text field.

## Built with RunAnywhere

EchoKey uses the
[RunAnywhere Android SDK](https://github.com/RunanywhereAI/runanywhere-sdks)
for local language-model and speech inference. The SDK is resolved as an
external Maven dependency; its source, AAR files, native libraries, and model
weights are not vendored in this repository.

EchoKey is an independent project and is not an official RunAnywhere product.

## Fully on-device architecture

```text
Voice
microphone -> RunAnywhere speech model -> transcription -> text field

Reply
Android screenshot -> on-device ML Kit OCR -> conversation text
                   -> RunAnywhere language model -> suggested reply
                   -> text field
```

The initial model setup needs an internet connection to download the selected
models into the app's private storage. After setup, Voice and Reply inference
run on the Android device without a PC service, USB cable, ADB tunnel, cloud
inference endpoint, or EchoKey account.

## Models and device tiers

EchoKey offers two reply-model profiles:

| Profile | Model | Intended devices |
|---|---|---|
| Faster / low memory | Qwen 2.5 0.5B Q6_K | Phones and tablets with less than 6 GB RAM |
| Better replies | Qwen 2.5 1.5B Q4_K_M | 64-bit devices with at least 6 GB RAM |

The app chooses the larger default only on a 64-bit, non-low-RAM device with
at least 6 GB total memory. You can change it in EchoKey before preparing
local AI. Voice uses the compact Sherpa ONNX Whisper Tiny English model.

The lower-memory model expands practical device coverage, while the larger
model trades additional storage and memory for stronger replies. Actual speed
depends on the device CPU, memory bandwidth, thermal state, and the native
architectures included in the published RunAnywhere Android packages.

## Android support

- Android 7.0 or newer (API 24+) for the keyboard and Voice
- Android 11 or newer (API 30+) for Reply, because Android's accessibility
  screenshot API is required
- A microphone is optional unless Voice is used
- Complete RunAnywhere inference backends are packaged for `arm64-v8a`,
  `armeabi-v7a`, and `x86_64`
- 64-bit ARM Android devices are recommended for best real-phone performance
- Free storage for the selected reply model and voice model

RunAnywhere native architecture support comes from its published Maven
artifacts instead of machine-specific AAR files checked into this repository.

## Build

Requirements:

- JDK 17
- Android SDK 35
- Internet access for Gradle to resolve dependencies

On Windows, optionally copy the local toolchain template:

```powershell
Copy-Item config.example.bat config.local.bat
```

Set machine-specific JDK or Android SDK paths in `config.local.bat`, then build:

```powershell
.\build-app.bat
```

You can also open the `app` directory in Android Studio, or build directly:

```powershell
cd app
.\gradlew.bat assembleDebug
```

The debug APK is written to
`app/app/build/outputs/apk/debug/app-debug.apk`.

### Optional developer installation

Android Studio can deploy the app directly. ADB is also convenient during
development, but it is not part of EchoKey's inference architecture and is not
needed after installation:

```powershell
adb install -r app\app\build\outputs\apk\debug\app-debug.apk
```

Do not configure `adb reverse`; EchoKey has no desktop inference service or
loopback API.

## First use

1. Launch EchoKey and choose a reply-model profile.
2. Tap **Prepare local AI** and let the first-use model downloads finish.
3. Enable EchoKey in Android's keyboard settings.
4. Switch the active keyboard to EchoKey.
5. Grant microphone permission if you want Voice.
6. On Android 11+, enable the EchoKey accessibility service if you want Reply.
7. Open a conversation and use **Voice** or **Reply** from the keyboard bar.

Model downloads may be large. Keep the app open and use a stable connection
during initial setup.

## Privacy and accessibility

Voice audio, screenshots, OCR text, prompts, and generated replies are
processed on the Android device. EchoKey does not send them to a companion PC
or an EchoKey cloud service.

The Reply feature uses Android accessibility access to capture the screen only
after the user requests a reply. Accessibility access is powerful: review the
source and enable it only if you are comfortable with that capability.

The first-use SDK and model downloads contact their respective distribution
hosts. Those downloads and third-party components remain subject to their own
privacy policies, licenses, and model terms.

## Repository layout

```text
echokey/
|-- app/                 Android app, keyboard, OCR, and on-device AI layer
|-- build-app.bat        Windows debug-build helper
|-- install.bat          Optional developer APK installation helper
|-- config.example.bat   Safe local-toolchain template
|-- CONTRIBUTING.md
`-- THIRD_PARTY.md
```

Model weights, SDK binaries, generated APKs, local configuration, captures,
and build output are intentionally excluded from Git.

## Development

See [CONTRIBUTING.md](CONTRIBUTING.md) for validation and repository-boundary
rules. Third-party components are listed in
[THIRD_PARTY.md](THIRD_PARTY.md).
