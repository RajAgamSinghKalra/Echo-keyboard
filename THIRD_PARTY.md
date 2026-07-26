# Third-party components

EchoKey integrates with components that are not vendored in this repository:

- [RunAnywhere SDK](https://github.com/RunanywhereAI/runanywhere-sdks) for
  on-device language-model and speech inference on Android
- [Google ML Kit Text Recognition](https://developers.google.com/ml-kit/vision/text-recognition/v2/android)
  for bundled, on-device chat OCR
- AndroidX, Material Components, Kotlin coroutines, and the Android Gradle
  Plugin for the Android application

Gradle resolves application dependencies from their configured repositories.
The app downloads selected model weights on first use and stores them in its
private app data; model weights are not part of this Git repository.

Each dependency and model remains subject to its own license, privacy policy,
and distribution terms. Review those terms before redistributing a built APK.
