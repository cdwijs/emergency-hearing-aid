# Emergency Hearing Aid

> ⚠️ **WARNING: This code is untested and should not be used.**
>
> It has not been tested on any real device. Do not install it, do not rely on
> it, and do not use it to amplify sound into your ears: untested audio software
> can produce sudden loud output and damage your hearing.
>
> This is **not a medical device**.

Android app that turns a phone and a pair of earbuds into a simple sound
amplifier: microphone → band filter → amplifier → 4-band limiter → headphones.

> **Not a medical device.** For emergencies and temporary use only. Have your
> hearing checked by a professional.

## Signal chain

| Stage | Implementation | Range |
|---|---|---|
| High-pass | 4th-order Butterworth (2 biquads) | 50–1000 Hz |
| Low-pass | 4th-order Butterworth (2 biquads) | 2–12 kHz |
| Amplifier | smoothed gain, 500 ms fade-in on start | 0 … +40 dB |
| Crossover | 4-band Linkwitz-Riley LR4 tree, all-pass phase compensated | 150 Hz–8 kHz |
| Band limiters | peak envelope, no look-ahead (zero added latency) | threshold, attack, release per band |
| Ceiling | brick-wall limiter + hard clamp | −30 … −1 dBFS (never above −1) |

Safety: audio only goes to headphones (never the speaker), and stops when the
headphones are unplugged or disconnected.

Latency: wired/USB-C ≈ 15–45 ms. Classic Bluetooth A2DP adds 100–250 ms; the
app shows a warning when it is used.

## Project layout

| Path | Content |
|---|---|
| `dsp/` | Pure Kotlin/JVM signal processing + unit tests (no Android dependency) |
| `app/` | Android app: Compose UI, foreground service, AudioRecord/AudioTrack engine |
| `fastlane/metadata/android/` | Store listing used by F-Droid |
| `fdroid/` | Draft metadata file for the fdroiddata merge request |
| `docs/mockup/index.html` | UI mockup (open locally in a browser) |
| `plans/emergency-hearing-aid.md` | Design plan with architecture and roadmap |

## Build

Requirements: JDK 17+, Android SDK with platform 36.

```sh
./gradlew test               # DSP unit tests
./gradlew assembleDebug      # app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease    # unsigned release APK
./gradlew lint
```

Install on a device: `adb install app/build/outputs/apk/debug/app-debug.apk`.

## Releasing to F-Droid

1. Bump `versionCode` and `versionName` in `app/build.gradle.kts`.
2. Add `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt`.
3. Commit, tag `v<versionName>` and push the tag. F-Droid's
   `UpdateCheckMode: Tags` picks up new tags automatically once the app is listed.

First submission:

1. Add screenshots to `fastlane/metadata/android/en-US/images/phoneScreenshots/`.
2. Fork <https://gitlab.com/fdroid/fdroiddata>, copy
   `fdroid/io.github.cdwijs.emergencyhearingaid.yml` to `metadata/`.
3. Test locally with fdroidserver (e.g. its Docker image):
   `fdroid readmeta && fdroid lint io.github.cdwijs.emergencyhearingaid && fdroid build -v -l io.github.cdwijs.emergencyhearingaid`
4. Open a merge request against fdroiddata.

F-Droid requirements already met: GPL-3.0-or-later, only FOSS dependencies
(AndroidX, Kotlin), no `INTERNET` permission, no tracking, and the Google
dependency-info block is disabled (`dependenciesInfo` in `app/build.gradle.kts`).

## License

GPL-3.0-or-later. See [LICENSE](LICENSE).
