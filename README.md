# TZX Tape Player

![Platform](https://img.shields.io/badge/platform-Android-green)
![Language](https://img.shields.io/badge/language-Kotlin-purple)
![Audio](https://img.shields.io/badge/audio-44.1%20kHz%20PCM-blue)
![Version](https://img.shields.io/badge/version-1.0.0--rc1-orange)

**An Android TZX tape player designed for real ZX Spectrum computers.**

TZX Tape Player converts TZX tape images into audio that can be played directly from an Android device. Its main goal is accurate tape signal reproduction, including complex custom loaders, while following the TZX format specification.

## Features

- 44,100 Hz, 16-bit mono PCM audio output.
- Standard, turbo and custom tape loading formats.
- Generalized Data Block (0x19) and CSW Recording (0x18) support.
- Glue Block (0x5A) support for concatenated TZX files.
- Continuous signal polarity and fractional sample timing.
- Buffered audio generation without rendering the entire tape into memory.
- Play, pause, stop, previous block and next block controls.
- Tape and block progress indicators.
- 48K and 128K playback modes.
- Tape stop and resume handling.
- Game information, hardware information and custom information display.
- Light and dark themes.
- Integrated offline help, README, About and GitHub links.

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

The following results were obtained during development. They are not a guarantee of compatibility with every tape image or device.

| Game / loader                    | Test environment                     | Result |
|----------------------------------|--------------------------------------|--------|
| Pac-Mania — Standard             | ZX Spectrum +2                       | Passed |
| Cobra — Alkatraz                 | ZX Spectrum +2                       | Passed |
| Afterburner — Speedlock v7       | ZX Spectrum +2                       | Passed |
| Knight Lore — Speedlock v1       | ZX Spectrum +2 / WinZ80              | Passed |
| Alien Highway — Generalized Data | WinZ80                               | Passed |
| Basil — Generalized Data         | WinZ80                               | Passed |
| Twister — Generalized Data       | WinZ80                               | Passed |
| Twister — CSW                    | Development testing                  | Passed |
| Glue Block — BASIC test tape     | Android audio output / Spectaculator | Passed |

WinZ80 tests use Gerton Lunter's registered emulator with **IntellIn disabled**. Some loaders fail in Spectaculator when using its audio input, despite successful playback on other test systems. Input processing may affect tape timing; the exact cause has not been established.

Further real-hardware testing is planned. CSW Z-RLE support is implemented but still awaits a dedicated playback test.

## How to use

1. Open a TZX file in the application.
2. Select the appropriate 48K or 128K mode.
3. Connect the Android device's compatible audio output to the Spectrum's tape input using a suitable cable, following the equipment documentation.
4. Prepare the Spectrum to load the tape (for example, `LOAD ""` in 48K BASIC).
5. Press Play in the application.
6. Adjust the audio volume if loading fails. Disable audio effects or equalization where possible.

When a tape contains a stop instruction, resume playback when the computer is ready.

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

| Component           | Responsibility                                    |
|---------------------|---------------------------------------------------|
| `TzxParser.kt`      | TZX file parsing and block interpretation         |
| `PulseGenerator.kt` | Tape signal generation and PCM timing             |
| `MainActivity.kt`   | Playback control, audio output and user interface |

## Format reference

- [TZX file format specification (version 1.20)](https://k1.spdns.de/Develop/Projects/zasm/Info/TZX%20format.html)

## Project status

Current release candidate: **v1.0.0-rc1**.

This project prioritizes faithful tape reproduction over emulator-specific workarounds. Compatibility reports are welcome through [GitHub Issues](https://github.com/juanpuertolla/TZX-Tape-Player/issues). Please include the tape format, loader, device or emulator, and the observed behavior.

## Acknowledgements

Thanks to the authors of the TZX specification, Gerton Lunter for WinZ80, and the ZX Spectrum preservation community.

ZX Spectrum and game names belong to their respective owners. This project is not affiliated with the original hardware or software publishers.
