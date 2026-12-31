# PCM Player & Converter

An Android app for working with raw **PCM** audio:
- Play raw PCM files.
- Convert PCM to WAV, M4A (AAC) or FLAC.
- Convert other audio files to PCM.
- Record new PCM audio.

[Get it on Google Play](https://play.google.com/store/apps/details?id=com.rajatnagpure.pcmplayerconverter)

## Features

- **Converter tab**: pick or share a `.pcm` file, choose the sample rate, channels, encoding and output format, then play it or convert it. A WAV file fills in its own settings. No file at hand? There's a short sample to try.
- **Generator tab**: record from the microphone to PCM, or convert any audio file (WAV, MP3, M4A, …) or the sound of a video to PCM.
- Conversions run in a foreground service. When one finishes, the app shows **"Conversion completed"** both on screen and as a notification. Tap the notification to open the file.
- Open files straight from other apps with **Share** or **Open with**. The app looks at what's in the file, so it opens on the right tab even without its name. A file without sound is explained in one line.
- Neumorphic UI with four themes and optional haptics. See [DESIGN_LANGUAGE.md](DESIGN_LANGUAGE.md).
- Analytics and crash reports with an in-app opt-out (Settings → Privacy). See the [privacy policy](https://pcm-player-and-converter.web.app/privacy).

## Requirements

| Tool | Version |
|---|---|
| JDK | 21 (Android Studio's bundled JBR, or any installed JDK 21) |
| Android SDK | compileSdk / targetSdk 36, minSdk 23 |
| Gradle | 9.8 (via the wrapper) |
| AGP / Kotlin | 9.0 / 2.2 |

All versions are defined in [`gradle/libs.versions.toml`](gradle/libs.versions.toml).

Versions are pinned to what **Android Studio 2025.2** supports:
- **AGP 9.0.0.** Studio can't sync anything newer ("Latest supported version is AGP 9.0.0").
- **Kotlin 2.2.21** and **Hilt 2.59.2.** Studio's built-in Kotlin support reads Kotlin libraries only up to 2.3. Kotlin 2.4, or Hilt 2.60+ (which pulls in `kotlin-stdlib` 2.3.21), triggers "Kotlin runtime library has an unsupported binary format".

After updating Android Studio you can raise `agp`, `kotlin` and `hilt` in the catalog. To check which Kotlin runtime the app ends up with, run:

```bash
./gradlew :app:dependencyInsight --configuration debugRuntimeClasspath --dependency org.jetbrains.kotlin:kotlin-stdlib
```

> **Android Studio tips for this project**
> - Don't run a terminal `./gradlew` build while Android Studio is building. Both write to `app/build/`, which can corrupt the output (for example, dex-merge errors).
> - Studio 2025.2's **Apply Changes / Live Edit** compiles with Studio's built-in Kotlin, which can differ from the project's. If the app crashes right after a hot-swap with `NoSuchMethodError`, use **Run** with a full reinstall, or turn Live Edit off under *Settings → Editor → Live Edit*.

### "Gradle requires JVM 17 or later to run"

You'll see this error when `java` / `JAVA_HOME` in your terminal points to an older JDK, such as Java 8.

[`gradle/gradle-daemon-jvm.properties`](gradle/gradle-daemon-jvm.properties) tells Gradle to run its daemon on **JDK 21**, so `./gradlew` works from any shell **as long as a JDK 21 is installed somewhere Gradle can find it**. Gradle auto-detects JDKs in `/Library/Java/JavaVirtualMachines` and `~/Library/Java/JavaVirtualMachines`.

If Gradle can't find a JDK 21, do one of these:

- Point your shell at Android Studio's bundled JDK by adding this line to `~/.zshrc`:
  ```bash
  export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
  ```
- Or tell Gradle where the JDK is, in `~/.gradle/gradle.properties`:
  ```properties
  org.gradle.java.installations.paths=/Applications/Android Studio.app/Contents/jbr/Contents/Home
  ```

## Build and run

```bash
./gradlew installDebug
```

```bash
./gradlew assembleRelease
```

### Firebase (optional for local development)

Analytics, Crashlytics and Remote Config read their configuration from `app/google-services.json`.
- The file is **git-ignored**. Download your own copy from the Firebase console.
- **Without the file**, the app still builds and runs; analytics simply does nothing.
- **Debug builds send nothing** unless you build with `-PanalyticsInDebug=true`.

Full setup instructions, including Remote Config, key events, custom dimensions and the Play Data safety form, are in **[docs/FIREBASE_SETUP.md](docs/FIREBASE_SETUP.md)**.

Most of the console setup can be done from the terminal:
- `python3 scripts/firebase/ga4.py setup`: creates the key events and custom dimensions/metrics, and sets data retention, from `firebase/ga4_definitions.json`.
- `python3 scripts/firebase/ga4.py report`: prints the standard reports.
- `firebase deploy --only remoteconfig`: publishes the Remote Config parameters.

## Tests

Run the unit tests (JVM and Robolectric):

```bash
./gradlew testDebugUnitTest
```

Run the instrumented UI tests. These need a running emulator or a connected device:

```bash
./gradlew connectedDebugAndroidTest
```

Run lint:

```bash
./gradlew lintDebug
```

## Project docs

- [docs/technical_architecture.md](docs/technical_architecture.md): layers, dependency injection, analytics and the conversion pipeline
- [docs/navigation_map.md](docs/navigation_map.md): screens and how incoming files are routed
- [docs/FIREBASE_SETUP.md](docs/FIREBASE_SETUP.md): Firebase console setup and the full list of analytics events
- [DESIGN_LANGUAGE.md](DESIGN_LANGUAGE.md): the neumorphic design system

## Contributing

Issues and pull requests are welcome. Feature requests can also go through the in-app **Request Feature** form.

## Debugging on a phone over Wi-Fi

If your phone has **Wireless debugging** on but `adb devices` doesn't list it, the adb server is usually just stuck. Restart it:

```bash
adb kill-server && adb start-server && adb devices
```

The phone and the Mac must be on the same Wi-Fi. Wireless debugging switches itself off after the phone reboots or changes network, so turn it back on under *Settings → Developer options → Wireless debugging*.

## Release builds (R8)

Release builds are **shrunk and obfuscated with R8** (`minifyEnabled true`, `shrinkResources true`). Play Console's "DEX code optimisation" vital requires this. Rules are in [`app/proguard-rules.pro`](app/proguard-rules.pro).

- **Readable crash reports:** the Crashlytics plugin uploads the mapping file during the release build. The mapping is also packed into the `.aab`, so Play Console deobfuscates its crash reports automatically.
- **Reflection:** if you add code that looks up classes, fields or enum constants by name (for example saved enum names, JSON parsing or reflection), add a `-keep` rule for it.
- **Before every release, test the release build on a device**, because R8 problems only appear at runtime. One way is to sign it with the debug key:

```bash
./gradlew assembleRelease
```

```bash
$ANDROID_HOME/build-tools/36.1.0/apksigner sign --ks ~/.android/debug.keystore --ks-pass pass:android --ks-key-alias androiddebugkey --out app-release-test.apk app/build/outputs/apk/release/app-release-unsigned.apk
```

```bash
adb install -r app-release-test.apk
```
