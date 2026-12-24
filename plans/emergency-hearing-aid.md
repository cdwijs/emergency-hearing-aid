# Emergency Hearing Aid — Plan

An Android app that turns a phone plus earbuds into a simple sound amplifier
("personal sound amplification product"). Audio from the phone microphone
goes through a band filter, then an amplifier, then a multi-band limiter,
and plays on headphones in real time.

- **Application ID:** `io.github.cdwijs.emergencyhearingaid`
- **License:** GPL-3.0-or-later
- **Distribution:** F-Droid (main repo), no proprietary dependencies, no `INTERNET` permission
- **Audience:** technical users. Every DSP parameter is exposed; nothing is hidden behind "smart" defaults.

> **Not a medical device.** The app says so in the UI, in the README and in the
> F-Droid description. Output is always capped by a limiter to protect the
> user's remaining hearing.

## 1. Signal chain

```mermaid
flowchart LR
    MIC[Microphone<br/>AudioRecord<br/>48 kHz mono float] --> HPF[High-pass<br/>Butterworth 4th order<br/>default 200 Hz]
    HPF --> LPF[Low-pass<br/>Butterworth 4th order<br/>default 6 kHz]
    LPF --> GAIN[Amplifier<br/>0 … +40 dB<br/>smoothed]
    GAIN --> XO{{LR4 crossover<br/>4 bands}}
    XO --> B1[Band 1 limiter<br/>&lt; 500 Hz]
    XO --> B2[Band 2 limiter<br/>500–1500 Hz]
    XO --> B3[Band 3 limiter<br/>1.5–4 kHz]
    XO --> B4[Band 4 limiter<br/>&gt; 4 kHz]
    B1 & B2 & B3 & B4 --> SUM((+))
    SUM --> CEIL[Safety brick-wall<br/>ceiling −3 dBFS]
    CEIL --> OUT[Headphones<br/>AudioTrack]
```

### 1.1 Band filter
- 4th-order Butterworth high-pass and low-pass filters, each built from two cascaded biquads (RBJ cookbook, Q = 0.5412 / 1.3066).
- The high-pass removes rumble, handling noise and wind, which would otherwise use up the limiter's headroom.
- The low-pass removes frequencies the user cannot hear anyway. Amplifying them only adds hiss and raises the risk of feedback.
- Range: HPF 50–1000 Hz, LPF 2–12 kHz. Coefficients are recalculated on the audio thread when a parameter changes, without allocating memory.

### 1.2 Amplifier
- Linear gain, 0 to +40 dB, with a one-pole smoother (~20 ms) so changes don't click.
- On start, the gain ramps up from −∞ over 500 ms.

### 1.3 Multi-band limiter
- **Crossover:** 4-band Linkwitz-Riley 4th-order (LR4) tree. Split at the middle frequency first, then split each half. All-pass filters compensate the phase, so the four bands sum back to a flat magnitude response (this is checked by a unit test).
- **Per band:** peak envelope follower with separate attack and release (defaults 1 ms and 80 ms), a hard-knee threshold (dBFS) and gain-reduction metering. No look-ahead, to keep latency at zero.
- **Output ceiling:** a final sample-peak limiter catches any overshoot from the band limiters' attack, with a hard clamp as the last line of defence.
- **Why multi-band:** a single loud low-frequency sound (a door slam, traffic) should not pull down speech in the 1–4 kHz band.

### 1.4 Latency budget

| Stage | Typical | Notes |
|---|---|---|
| Input buffer (AudioRecord, low-latency) | 5–20 ms | device dependent |
| DSP | ~0 ms | IIR only, no look-ahead, 96–256-frame blocks |
| Output buffer (AudioTrack `PERFORMANCE_MODE_LOW_LATENCY`) | 5–20 ms | |
| **Wired / USB-C headset total** | **15–45 ms** | usable for lip-reading |
| Classic Bluetooth A2DP | +100–250 ms | sound lags visibly behind lip movement; the app shows a warning |
| Bluetooth LE Audio (LC3) | +20–40 ms | acceptable if both the phone and the earbuds support it |

The Listen screen shows an estimated latency, calculated from the input and output buffer sizes the engine actually got. A loopback measurement can be added in phase 4.
**Recommendation shown to the user:** use wired or USB-C earbuds when possible.

## 2. Architecture

```mermaid
flowchart TB
    subgraph UI[UI process: Jetpack Compose]
        MA[MainActivity] --> VM[HearingAid<br/>shared StateFlows]
        VM --> SCR1[Listen screen]
        VM --> SCR2[Filter screen]
        VM --> SCR3[Limiter screen]
    end
    VM -- params / meters --> SVC
    subgraph SVC[AudioService: foreground, type=microphone]
        ENG[AudioEngine<br/>real-time thread, URGENT_AUDIO] --> CHAIN[DspChain]
        ROUTE[Route monitor<br/>AudioDeviceCallback +<br/>ACTION_AUDIO_BECOMING_NOISY]
    end
    subgraph DSP[":dsp" pure Kotlin/JVM module]
        CHAIN --> BQ[Biquad]
        CHAIN --> XOV[Lr4Crossover]
        CHAIN --> LIM[BandLimiter / Ceiling]
    end
    PREFS[(SharedPreferences)] <--> VM
```

### Modules
| Module | Type | Content |
|---|---|---|
| `:dsp` | Kotlin/JVM library | All signal processing. No Android dependencies, so it is unit-tested on the JVM. |
| `:app` | Android application | Compose UI, foreground service, audio I/O, settings. |

### Real-time rules (audio thread)
- No allocations, locks or logging inside the processing loop.
- Parameters are passed through a `@Volatile` immutable `DspParams` snapshot. The DSP compares it by reference once per block and recalculates coefficients when it changes.
- Meter values go out through `@Volatile` floats, which the UI polls at 30 Hz.

### Safety behaviour
1. **No output to the loudspeaker.** The engine only starts if a headset is connected (wired, USB or Bluetooth). Phone microphone plus phone speaker would howl with feedback and could startle the user.
2. **Unplug or disconnect → mute and stop** (`ACTION_AUDIO_BECOMING_NOISY` and `AudioDeviceCallback`).
   If only the selected *microphone* disappears, the engine restarts on the phone microphone instead.
3. **Gain ramp on start,** as described in 1.2.
4. **Output ceiling** cannot be set above −1 dBFS.
5. **Notification** with a Stop action while the engine runs (required for a microphone foreground service anyway).

### Permissions
`RECORD_AUDIO`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MICROPHONE`, `POST_NOTIFICATIONS` (API 33+), `MODIFY_AUDIO_SETTINGS`. **No** `INTERNET`.

### SDK levels
- `minSdk 26`, for AudioTrack performance mode and `AudioRecord` float input.
- `targetSdk` / `compileSdk 36`.

## 3. UI

Mockup: `docs/mockup/index.html` (open it locally in a browser; it covers the Listen, Filter and Limiter screens). Summary:

- **Listen:** large Start/Stop button, master gain slider, input and output meters, 4 gain-reduction bars, a short mic → headphones summary.
- **Filter:** live frequency-response plot, sliders for HPF and LPF, "Mic source" selector (`UNPROCESSED` / `VOICE_RECOGNITION` / `MIC`).
- **Limiter:** crossover frequencies, per-band threshold, attack and release, output ceiling.
- **Setup:** choose the microphone and the headphones, plus the mic source (moved here from Filter). See 3.1.
- Material 3, dynamic colour, dark theme by default (the app is used in public; it also uses less battery on OLED screens).

### 3.1 Device selection

Earbuds and USB hubs often contain a microphone. Android switches recording to a
headset microphone automatically, but that microphone sits next to the user's own
mouth, not near the people they want to hear. So the input is always chosen explicitly.

| | Automatic (default) | Manual choice |
|---|---|---|
| **Microphone** | Phone's built-in mic (never a headset mic) | Every input except non-mic sources (telephony, tuners, remote submix): built-in mics (bottom/back), USB, wired headset, line-in, **Bluetooth** (see 3.2). |
| **Output** | Wired/USB headset first, then Bluetooth | Same, plus generic USB audio (hub/DAC), with a warning that it could be a speaker. Never the built-in speaker or earpiece. |

- Bluetooth headphones connected for media only (no microphone exposed) are listed as unavailable, with an explanation.
- The selection is stored as `type|productName|address`, because `AudioDeviceInfo.id` changes on every reconnect. Matching tries the exact key first, then type + name (USB addresses change with the port).
- **Selected device missing at start:** the input falls back to the phone mic and the output falls back to automatic. The Listen screen shows an amber warning.
- **While running:** if the selected device reconnects, the engine switches back to it. Changing a selection restarts the engine (about 100 ms gap).
- The Setup screen has an "In use" card. While running, it shows the devices Android *actually* routed to (`routedDevice`; a preferred device is only a hint), plus latency, sample rate and all warnings (Bluetooth delay, fallbacks). While stopped, it shows what will be used.
- The Listen screen only shows a short summary (`🎤 USB audio → 🎧 Wired · 24 ms`). It turns amber with ⚠ when Setup has a warning, and tapping it opens Setup.

### 3.2 Bluetooth microphones

Android only exposes a Bluetooth microphone in call mode: classic BT through HFP/SCO, LE Audio through its voice stream. When one is selected:

1. `CallMode.enter()` switches to `MODE_IN_COMMUNICATION` and calls `setCommunicationDevice()` (API 31+) or `startBluetoothSco()` (older versions).
2. `AudioRecord` uses the `VOICE_COMMUNICATION` source. If the output is the same earbuds, `AudioTrack` uses `USAGE_VOICE_COMMUNICATION` (call link); any other output keeps `USAGE_MEDIA`.
3. If call mode is not available, the app uses the phone mic and shows a warning. It does not retry until the selection changes.

The limitations are shown in the UI: bandwidth of 4 kHz (CVSD) or 8 kHz (mSBC/LC3), call-quality playback on the same earbuds, Android's call processing always on, +20–50 ms latency, other media muted, phone calls take over, and the volume keys may map to call volume.

### 3.3 Volume keys and loudness

- While the engine runs, a `MediaSession` with remote playback (`VolumeProvider`, 20 steps) takes over the hardware volume keys, also on the lock screen. **The keys change the gain in 2 dB steps.** More gain means less dynamic range; the maximum output stays at the limiter ceiling.
- The app never changes Android's media volume by itself. The Setup screen has −/+ buttons that call `adjustStreamVolume(..., FLAG_SHOW_UI)`, so Android's hearing-protection warning (safe media volume) and its sound-dose limits stay in force.
- The "Not a medical device" disclaimer is a footer above the navigation bar on every screen.

## 4. F-Droid publishing

```mermaid
flowchart LR
    TAG[git tag v1.0.0<br/>versionCode bumped] --> GH[GitHub<br/>cdwijs/emergency-hearing-aid]
    GH --> MR[MR to fdroiddata<br/>metadata/io.github.cdwijs.emergencyhearingaid.yml]
    MR --> FBS[F-Droid build server<br/>builds from source]
    FBS --> REPO[F-Droid repo]
```

What the repository contains for this:
- `LICENSE` with the full GPL-3.0 text, plus SPDX headers in source files.
- `fastlane/metadata/android/en-US/`: `title.txt`, `short_description.txt` (≤ 80 chars), `full_description.txt`, `changelogs/<versionCode>.txt`, and `images/icon.png` and `phoneScreenshots/` (screenshots still to be added from a real device).
- `fdroid/io.github.cdwijs.emergencyhearingaid.yml`: draft metadata to copy into the `fdroiddata` MR.
- Reproducibility: `dependenciesInfo { includeInApk = false; includeInBundle = false }` (F-Droid rejects the encrypted Google dependency blob), pinned versions, Gradle wrapper with `distributionSha256Sum`.
- Only Apache/MIT-licensed AndroidX and Kotlin dependencies; no Firebase, Play Services, analytics or crash reporting.
- Version scheme: `versionName` = tag without the `v`, `versionCode` = an integer that is bumped manually. F-Droid uses `UpdateCheckMode: Tags`.

Steps to publish (manual, see `README.md`):
1. Tag `v1.0.0` and push the tag.
2. Fork `gitlab.com/fdroid/fdroiddata`, copy the draft yml to `metadata/`, then run `fdroid lint` and `fdroid build -v -l io.github.cdwijs.emergencyhearingaid` locally (fdroidserver Docker image).
3. Open the MR. Optional later step: reproducible builds with the developer's signature (`Binaries:` + `AllowedAPKSigningKeys:`).

## 5. Phases

**Status (2026-12-24):** the code for phases 1–3 is written; `./gradlew test assembleRelease lint` passes. Phases 2–3 still need testing on a real device.

| Phase | Scope | Done when |
|---|---|---|
| 1 | Repo scaffolding, `:dsp` module and unit tests, F-Droid metadata | `./gradlew test assembleRelease` is green |
| 2 | Audio engine + foreground service + Listen screen | Audio passes through on a real device with a wired headset |
| 3 | Filter and Limiter screens, settings persisted in SharedPreferences | All parameters adjustable live |
| 4 | Latency measurement and Bluetooth warning, presets | |
| 5 | Screenshots, icon polish, tag v1.0.0, fdroiddata MR | App listed on F-Droid |
| Later | Oboe/AAudio native engine if latency on Kotlin `AudioTrack` is too high; per-ear balance; Quick Settings tile; simple audiogram-based EQ | |

## 6. Risks

| Risk | Mitigation |
|---|---|
| Bluetooth latency makes it unusable for conversation | Warn in the UI; recommend wired/USB-C; LE Audio where available |
| Acoustic feedback (open earbuds near the mic) | LPF default 6 kHz, limiter, and advise closed-fit earbuds; feedback canceller later |
| OEM audio stacks add AGC or noise suppression | Prefer the `UNPROCESSED` source when `PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED` is set |
| Kotlin audio path latency too high on some devices | `:dsp` is isolated; port to C++/Oboe without touching the UI |
| Hearing damage from excessive gain | Ceiling hard-capped at −1 dBFS, gain ramp, disclaimer |
