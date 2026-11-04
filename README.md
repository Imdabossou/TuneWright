# <img src="docs/icon.png" width="36" align="top" alt=""> TuneWright

A guitar and bass tuner for Android that knows about more than standard tuning. Pick Drop D, DADGAD or your own custom tuning, play a string, and it tells you which way to turn the peg.

There's no account and no ads, and the app doesn't have the internet permission. Microphone audio is only used to measure pitch while the app is open. It's never saved or sent anywhere.

<p>
  <img src="docs/screenshots/dropd-dark.png" width="216" alt="A low E string being tuned down to D for Drop D, 201 cents sharp">
  <img src="docs/screenshots/intune-light.png" width="216" alt="The same string in tune, shown in green with a check mark, in the light theme">
  <img src="docs/screenshots/tunings-dark.png" width="216" alt="Choosing a tuning from a list">
  <img src="docs/screenshots/bass-light.png" width="216" alt="A 4-string bass in Drop D with the lowest string selected">
</p>

## What it does

- **49 built-in tunings:** Drop D, Drop C, half and whole step down, DADGAD, open tunings, Nashville and more, for 6, 7 and 8-string guitar and 4, 5 and 6-string bass.
- **Custom tunings:** set any note on each string and save it under your own name.
- **Shows target and actual note:** retuning from E to Drop D reads "D2, tune down" along with what it hears ("Hearing E2, +200 cents"), so a string that's far off still makes sense.
- **Auto or one string:** Auto works out which string you're playing. Tap a string to tune only that one, which is the most reliable choice for very low notes.
- **Reference tones:** turn on **Play tone** and tap a string to tune by ear.
- **Keeps track:** a string gets a check mark and a small buzz once it has held in tune, and loses the mark if it drifts.
- **Reference pitch:** A can be set anywhere from 415 to 466 Hz.
- **Easy to use one-handed:** strings and tuning sit at the bottom of the screen, and nothing jumps around as readings change.
- **Matches your phone:** uses your wallpaper colours and system font on Android 12 and newer, and supports themed icons. Light and dark follow your system, or choose one yourself. Green always means in tune.

## Good to know

- Phone microphones barely pick up the lowest notes of a bass. TuneWright measures how the sound repeats, so it works from the overtones, but it helps to hold the phone close, and to tap the string if Auto picks the wrong one. A bass through an amp is easier to hear than one unplugged.
- Phone speakers can't reproduce a bass's lowest notes either, so low reference tones rely on their overtones.

## Install

Requires Android 8 or newer. Build it yourself with the steps below.

## Build

You need JDK 21 and the Android SDK with platform 37.

```sh
./gradlew :app:testDebugUnitTest   # unit tests
./gradlew :app:assembleRelease     # app/build/outputs/apk/release/
```

Release builds use the debug key unless you add a `keystore.properties` file with `storeFile`, `storePassword`, `keyAlias` and `keyPassword`.

Debug builds can replace the microphone with a PCM file, for testing on an emulator. See `app/src/debug`. Release builds don't include this.

Built with Kotlin and Jetpack Compose. Pitch detection uses the McLeod Pitch Method, with no audio libraries.

## Licence

TuneWright is free software under the [GNU GPL v3 or later](LICENSE). You can use, change and share it, and anything you distribute based on it must stay open source too.
