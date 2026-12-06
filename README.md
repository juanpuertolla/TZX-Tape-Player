# TZX Tape Player

![Platform](https://img.shields.io/badge/platform-Android-green)
![Language](https://img.shields.io/badge/language-Kotlin-purple)
![Audio](https://img.shields.io/badge/audio-48%20kHz%20PCM-blue)
![Version](https://img.shields.io/badge/version-1.1.0-green)

**An Android TZX tape player designed for real ZX Spectrum computers.**

TZX Tape Player converts TZX tape images into audio that can be played directly from an Android device. Its main goal is accurate tape signal reproduction, including complex custom loaders, while following the TZX format specification.

## How to use

1. Open a TZX file in the application.
2. Select the appropriate 48K or 128K mode.
3. Disable all native audio processing on the Android device, including system equalization, sound enhancement, surround effects and volume normalization.
4. Connect the Android device's headphone output to the Spectrum's EAR input using a 3.5 mm stereo (TRS) audio cable and a stereo-to-mono adapter at the Spectrum end only. Keep the connection at the Android device end stereo. Use an adapter suitable for combining stereo audio outputs.
5. With the cable connected to the Spectrum (not headphones), set the headphone output volume to maximum.
6. Select the **48K Boost** preset in the Audio DSP menu (enabled by default).
7. Prepare the Spectrum to load the tape (for example, `LOAD ""` in 48K BASIC).
8. Press Play in the application.

When a tape contains a stop instruction, resume playback when the computer is ready. If loading fails, use the Audio DSP menu to adjust the signal.

## Features

- 48,000 Hz, 16-bit mono PCM audio output.
- Standard, turbo and custom tape loading formats.
- Generalized Data Block (0x19) and CSW Recording (0x18) support.
- Glue Block (0x5A) support for concatenated TZX files.
- Continuous signal polarity and fractional sample timing.
- Buffered audio generation without rendering the entire tape into memory.
- Play, pause, stop, previous block and next block controls.
- Tape and block progress indicators.
- 48K and 128K playback modes.
- Tape stop and resume handling.
- Game information and hardware information display. Custom information blocks are parsed without a Decode Info button on the main screen.
- Device-independent nine-band DSP equalizer, adjustable preamp and filter Q.
- Optional independent DSP profile for Generalized Data (0x19), soft peak limiter, digital silence preservation and signal monitoring.
- Background tape preparation, audio focus and audio disconnection handling.
- Light and dark themes.
- Integrated offline help, README, About and GitHub links.
- Automatic end-of-data pulse termination before zero-duration tape stops and at the end of the tape.
- ZX Spectrum-inspired playback controls with animated mechanical buttons.
- Dedicated light and dark playback control styles.

## TZX block support

| Block ID      | Description                  |
|---------------|------------------------------|
| `0x10`        | Standard Speed Data          |
| `0x11`        | Turbo Speed Data             |
| `0x12`        | Pure Tone                    |
| `0x13`        | Pulse Sequence               |
| `0x14`        | Pure Data                    |
| `0x15`        | Direct Recording             |
| `0x18`        | CSW Recording                |
| `0x19`        | Generalized Data             |
| `0x20`        | Pause / Stop the Tape        |
| `0x21`–`0x22` | Group Start / End            |
| `0x23`        | Jump to Block                |
| `0x24`–`0x25` | Loop Start / End             |
| `0x26`–`0x27` | Call Sequence / Return       |
| `0x28`        | Select Block                 |
| `0x2A`        | Stop the Tape if in 48K Mode |
| `0x2B`        | Set Signal Level             |
| `0x30`        | Text Description             |
| `0x31`        | Message                      |
| `0x32`        | Archive Info                 |
| `0x33`        | Hardware Type                |
| `0x35`        | Custom Info                  |
| `0x5A`        | Glue Block                   |

All current TZX blocks relevant to ZX Spectrum tape playback are implemented, including the Glue Block (`0x5A`). Glue blocks are recognized and validated, retain their version information and physical block position, and generate no audio or additional pauses. Signal polarity and fractional sample timing are preserved.

The only current defined block intentionally left without full implementation is **Kansas City Standard (`0x4B`)**. It is intended for other computer systems, such as MSX, and is outside the scope of this ZX Spectrum tape player. The parser skips it while preserving its physical block position; Kansas City audio is not generated.

Obsolete historical blocks (`0x16`, `0x17`, `0x34` and `0x40`) are not supported.

## Compatibility and testing

The 48K Boost preset has been successfully tested on a real **ZX Spectrum 48K+** using the following Android devices across project versions:

| Device                             | Result |
|------------------------------------|--------|
| Samsung Galaxy S4 (LineageOS 18.0) | Passed |
| Samsung Galaxy S7 (Android 8.0)    | Passed |
| Samsung Galaxy A15 (Android 17)    | Passed |

The following games have been reported to load successfully on the real ZX Spectrum 48K+:

| Game                    | Loader / TZX block type    | Result |
|-------------------------|----------------------------|--------|
| Pac-Mania               | Standard Speed Data (0x10) | Passed |
| Cobra                   | Alkatraz                   | Passed |
| Afterburner             | Speedlock v7               | Passed |
| Knight Lore             | Speedlock v1               | Passed |
| Three Weeks in Paradise | Custom turbo loader        | Passed |
| Alien Highway           | Generalized Data (0x19)    | Passed |
| Basil                   | Generalized Data (0x19)    | Passed |
| Twister                 | Generalized Data (0x19)    | Passed |

These results apply to the tested tape images and devices and do not guarantee compatibility with every tape image or Android device.

Playback at 48 kHz has been successfully tested on real ZX Spectrum 48K+ hardware, including Twister in CSW Recording (0x18) format. Dedicated CSW Z-RLE playback testing remains pending.

An Android AudioFlinger diagnostic confirmed matching 48 kHz playback and mixer rates on the tested device, avoiding sample-rate conversion at the mixer. Other devices and output routes may differ, and additional system audio processing may still occur.

## End-of-data signal termination

Version 1.0.1 introduced automatic end-of-data termination with a 1 ms effective pause. Version 1.1.0 increases this to 1000 ms to data blocks with no internal pause when they are followed by a zero-duration tape stop (0x20) or the end of the tape.

This correction applies to:

- Standard Speed Data (0x10).
- Turbo Speed Data (0x11).
- Pure Data (0x14).
- Generalized Data (0x19).

The first millisecond provides the final signal transition required to complete the last data pulse correctly. The remaining pause provides additional silence to improve loading reliability and reduce unexpected resets.

The player examines the expanded playback sequence, taking intervening informational blocks into account.

Existing pauses, continuous data sequences and pilot blocks remain unchanged. The additional samples are included in playback duration and progress calculations.

The original TZX file is never modified.

This correction has been successfully validated on real ZX Spectrum 48K+ hardware.

## Audio DSP

The default **48K Boost** preset uses +4 dB preamp, Q = 2.5, +8 dB at 63, 125 and 250 Hz, and 0 dB at all remaining bands (500 Hz to 16 kHz). The soft peak limiter and digital silence preservation are disabled by default.

- Off: disables the equalizer bands; preamp and other DSP options remain independent.
- 48K Boost: restores the optimized preset.
- Custom: manually adjust nine bands, preamp and Q.
- Independent DSP for 0x19: optionally use a separate profile for Generalized Data blocks. Disabled by default.

DSP processing does not resample the signal or change the number of generated samples. Filter response and analog output can still affect detected pulse edges. Signal monitoring reports peak level and samples exceeding full scale before limiting.

## Build from source

Clone the repository:

```sh
git clone https://github.com/juanpuertolla/TZX-Tape-Player.git
cd TZX-Tape-Player
```

Open the project in Android Studio, install the required Android SDK components and synchronize Gradle.

To build a debug APK on Windows:

```powershell
.\gradlew.bat assembleDebug
```

On Linux or macOS:

```sh
./gradlew assembleDebug
```

The debug APK is normally generated in `app/build/outputs/apk/debug/`.

Release signing requires your own signing configuration and private key. Never commit signing credentials to the repository.

## Project architecture

| Component           | Responsibility                                         |
|---------------------|--------------------------------------------------------|
| `TzxParser.kt`      | TZX file parsing and block interpretation              |
| `PulseGenerator.kt` | Tape signal generation and PCM timing                  |
| `AudioDsp.kt`       | PCM equalization, gain, limiting and signal monitoring |
| `MainActivity.kt`   | Playback control, audio output and user interface      |

## Format reference

- [TZX file format specification (version 1.20)](https://k1.spdns.de/Develop/Projects/zasm/Info/TZX%20format.html)

## Project status

Version documented: **v1.1.0**.

This project prioritizes faithful tape reproduction on real ZX Spectrum hardware. Compatibility reports are welcome through [GitHub Issues](https://github.com/juanpuertolla/TZX-Tape-Player/issues). Please include the tape format, loader, Android device and Spectrum model, and the observed behavior.

## Acknowledgements

Thanks to the authors of the TZX specification and the ZX Spectrum preservation community.

ZX Spectrum and game names belong to their respective owners. This project is not affiliated with the original hardware or software publishers.
