# Building TuneWright

## Requirements

- JDK 21
- Android SDK with platform 37 (`compileSdk` 37)

## Commands

```sh
./gradlew :app:testDebugUnitTest   # unit tests
./gradlew :app:assembleDebug       # debug APK
./gradlew :app:assembleRelease     # release APK in app/build/outputs/apk/release/
```

CI runs `:app:testDebugUnitTest :app:lintRelease :app:assembleRelease`.

## Signing

Release builds use the debug key unless a `keystore.properties` file exists in the project root with `storeFile`, `storePassword`, `keyAlias` and `keyPassword`. Switching an installed copy from the debug key to a real key means uninstalling it first.

## Testing without a microphone

Debug builds can replace the microphone with a PCM file, which is useful on an emulator, whose mic only gives silence. Push a 48 kHz, 16-bit mono file to the app's external files folder as `tap.pcm`; the app plays it through the real capture loop and deletes it at the end. See `app/src/debug`. Release builds replace this with an empty stub.

## How it works

Built with Kotlin and Jetpack Compose. Pitch detection uses the McLeod Pitch Method, with no audio libraries.

| File | What |
| --- | --- |
| `audio/PitchDetector.kt` | McLeod Pitch Method, refined on the lowest five harmonics, so it works when the fundamental is missing |
| `audio/TunerEngine.kt` | Noise gate, smoothing, string choice and in-tune tracking. Plain JVM code, so tests run faster than real time |
| `audio/MicListener.kt` | Microphone capture |
| `audio/TonePlayer.kt`, `StringSynth.kt` | Reference tones |
| `music/Tunings.kt` | The built-in tunings |
| `ui/` | Compose screens, the gauge and the bottom sheets |

## Details worth knowing

- Retuning from E to Drop D shows both the target ("D2, tune down") and what it hears ("Hearing E2, +200 cents").
- Any note also repeats at two, three or four times its period, so a high E still at D looks like a perfect D3. `PitchDetector.ownShare` tells them apart by looking for harmonics that only the lower string makes.
- Tapping a string tunes only that one, which is the most reliable choice for very low notes.
- Phone speakers can't reproduce a bass's lowest notes, so low reference tones rely on their overtones.
- Microphone audio is only used to measure pitch while the app is open. It's never saved or sent anywhere.
