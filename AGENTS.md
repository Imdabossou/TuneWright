# AGENTS.md

Guitar and bass tuner for Android with alternate and custom tunings. Kotlin, Jetpack Compose, no audio libraries. Package `uk.jimtec.tunewright`, minSdk 26, targetSdk 36, compileSdk 37.

## Commands

- Unit tests: `./gradlew :app:testDebugUnitTest`
- Build: `./gradlew :app:assembleDebug`
- CI: `./gradlew :app:testDebugUnitTest :app:lintRelease :app:assembleRelease`
- More in [BUILDING.md](BUILDING.md)

## Conventions

- Branches: work on `development`; `main` only gets tested releases.
- No internet permission. Don't add one. Microphone audio is never stored or sent.
- UI: strings and tuning controls near the bottom of the screen, and nothing jumps as readings change.
- Colours: Material You dynamic colour, system font and themed icon. Green is the one fixed colour, and it always means in tune.
- Light and dark follow the system, with a saved override.
- Keep `TunerEngine` and `PitchDetector` free of Android classes so they stay testable on the JVM.
- Keep README.md short. Build and technical detail goes in BUILDING.md.

## Traps

- If Gradle refuses to run, `unset ANDROID_SDK_ROOT`. It conflicts with `ANDROID_HOME`.
- The emulator's microphone gives silence. Use the debug-only `AudioTap` (`tap.pcm` in the app's external files folder, 48 kHz 16-bit mono). Wait for one file to finish before pushing the next; it deletes the file at the end.
- Don't change the host's audio server to fake a microphone.
- Never commit copyrighted recordings as test data. Tests use synthetic plucks.
- Real microphone capture, haptics, audible tones and how Auto copes in a real room need a real phone.
