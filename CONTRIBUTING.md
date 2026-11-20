# Contributing to TuneWright

Thanks for helping! A few things to know first.

- **Bugs and ideas:** open an issue. For detection problems, include your phone model, the instrument (and whether it's plugged into an amp), the tuning and the string.
- **Branches:** open pull requests against `development`. `main` only gets tested releases.
- **Checks:** `./gradlew :app:testDebugUnitTest :app:lintRelease :app:assembleRelease` must pass. CI runs the same command. See [BUILDING.md](BUILDING.md).
- **Detection changes need tests** in `TunerTests.kt`, using synthetic signals. Never commit copyrighted recordings.
- **Keep it private:** no internet permission, analytics or ads, and microphone audio is never stored or sent.
- **Design:** the controls you use most stay near the bottom of the screen and don't move as readings change. Colours come from the system (Material You); green always means in tune.
- **Licence:** contributions are accepted under the project's licence (GPL-3.0-or-later). Third-party code must be GPL-compatible.
- **Security issues:** please report them privately, see [SECURITY.md](SECURITY.md).
