# ZX Spectrum Tape Player

![Platform](https://img.shields.io/badge/platform-Android-green)
![Language](https://img.shields.io/badge/language-Kotlin-purple)
![Audio](https://img.shields.io/badge/audio-48%20kHz%20PCM-blue)
![Version](https://img.shields.io/badge/version-1.5.0-red)

**An Android TAP and TZX tape player designed for real ZX Spectrum computers.**

ZX Spectrum Tape Player converts TAP and TZX tape images into audio that can be played directly from an Android device. Its main goal is accurate tape signal reproduction, including complex custom loaders, while following the TZX format specification.

## Screenshots

Real Android screenshots from ZX Spectrum Tape Player, showing the playback screen, ZXInfo library and the named DSP profiles introduced in v1.5.0.

| Player (dark) | Tape playback | Player (light) |
|:---:|:---:|:---:|
| <img src="docs/screenshots/player-ready.webp" width="220" alt="Player with a TZX tape loaded in dark mode"> | <img src="docs/screenshots/player-playing.webp" width="220" alt="Turbo block playback with tape and block progress"> | <img src="docs/screenshots/player-light.webp" width="220" alt="Player in light mode with tape information"> |
| Tape ready | Playing a turbo block | Light theme |

| ZX Library | Game details | Favorites |
|:---:|:---:|:---:|
| <img src="docs/screenshots/zx-library.webp" width="220" alt="ZXInfo alphabetic directory and title search"> | <img src="docs/screenshots/game-tap-tzx.webp" width="220" alt="Game detail with a running screen and TAP and TZX choices"> | <img src="docs/screenshots/favorites.webp" width="220" alt="Saved favorite games"> |
| Browse and search | Choose a tape format | Saved games |

| Audio DSP | Tape editions | Player without a tape |
|:---:|:---:|:---:|
| <img src="docs/screenshots/audio-dsp.webp" width="220" alt="Nine-band equalizer and named DSP profiles"> | <img src="docs/screenshots/game-editions.webp" width="220" alt="Game detail with multiple tape editions"> | <img src="docs/screenshots/player-empty.webp" width="220" alt="Main player with no tape loaded"> |
| Named DSP profiles | Select a release | Start screen |

Game screenshots and catalog metadata shown in the app are provided by ZXInfo and its upstream sources; game content belongs to the respective rights holders.

## Illustrated user manual

A practical guide to connecting a real Spectrum, using the player, browsing ZXInfo, selecting tape editions, managing favorites and tuning the DSP.

- [English user manual (PDF)](docs/ZX_Spectrum_Tape_Player_User_Manual_EN.pdf)
- [Manual de usuario en español (PDF)](docs/ZX_Spectrum_Tape_Player_Manual_ES.pdf)

## How to use

1. Open a TAP or TZX file in the application.
2. Select the appropriate 48K or 128K mode.
3. Disable all native audio processing on the Android device, including system equalization, sound enhancement, surround effects and volume normalization.
4. Connect the Android device's audio output directly to the Spectrum's EAR input with a 3.5 mm mono-to-mono (TS) audio cable. The original mono cassette cable supplied with the ZX Spectrum has been tested and works perfectly with the tested setup; no adapter is required. If the device requires a stereo connection, a stereo (TRS) cable with a suitable stereo-to-mono adapter at the Spectrum end is also an option.
5. With the cable connected to the Spectrum (not headphones), set the headphone output volume to maximum.
6. Select the **Low** preset in the Audio DSP menu (enabled by default).
7. Prepare the Spectrum to load the tape (for example, `LOAD ""` in 48K BASIC).
8. Press Play in the application.

When a tape contains a stop instruction, resume playback when the computer is ready. If loading fails, use the Audio DSP menu to adjust the signal.

## ZX Library and favorites

Select **ZX LIBRARY** to browse the ZXInfo catalog by letter or search by title. Open a game to view its metadata, running screenshot (when available), and available TAP and TZX editions. Select **LOAD TAPE** to download a tape; if a ZIP contains multiple TAP or TZX files, choose the desired file. The tape is prepared before playback; press PLAY when ready.

Use **FAVORITE** to save a game and **FAVORITES** to access saved entries, including offline. Downloads require Internet access and saved tape availability is checked again before downloading. Catalog results are cached temporarily. Cancel a download or tape preparation to retain the previous tape.

The library uses the ZXInfo v5 API and retrieves tape files from Spectrum Computing. It lists available and distribution-denied non-adult entries. Games with distribution denied or no supported TAP or TZX files cannot be downloaded. Tap an author or publisher to browse related games. Availability is rechecked before every download. Availability does not imply permission to redistribute a game. External services and content remain subject to their own terms and rights. Catalog access may be unavailable or change over time.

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
- Independent DSP profile for Generalized Data (0x19), soft peak limiter, digital silence preservation and signal monitoring. The 0x19 controls are shown only when the loaded tape contains that block type.
- Named DSP profiles with alphabetical selection, persistent storage, explicit overwrite confirmation and deletion.
- Background tape preparation, audio focus and audio disconnection handling.
- Light and dark themes with a Sinclair-inspired red palette, pink favorite action and red/green/yellow transport controls.
- ZXInfo library, title search, persistent favorites and cancellable TAP, TZX and ZIP downloads.
- DSP settings can be changed while stopped or paused; clipping statistics accumulate across filter changes within a playback session.
- Integrated offline help, README, About and GitHub links.
- Automatic end-of-data pulse termination before zero-duration tape stops and at the end of the tape.
- ZX Spectrum-inspired playback controls with animated mechanical buttons.
- Dedicated light and dark playback control styles.

## TAP support

Local and ZXInfo TAP files use the existing standard-speed tape engine, with a 1000 ms pause after each block. TAP playback uses the general DSP profile. Local and downloaded TAP files were successfully loaded on real ZX Spectrum hardware in testing with the revised DSP presets.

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

| Device                             | Result                                                    |
|------------------------------------|-----------------------------------------------------------|
| Samsung Galaxy S4 (LineageOS 18.0) | Passed; +6 to +8 dB preamp required for tested 0x19 loads |
| Samsung Galaxy S7 (Android 8.0)    | Passed                                                    |
| Samsung Galaxy A15 (Android 17)    | Passed                                                    |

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

### Additional turbo loading tests (v1.2.0)

All game loading tests documented in this section were performed on a real **ZX Spectrum 48K+**, not an emulator. The following additional turbo-loading tape images loaded successfully during v1.2.0 testing. Filenames are retained to identify the tested images.

| Tested TZX file                                      | Result |
|------------------------------------------------------|--------|
| `Samurai_Warrior_-_The_Battles_of_Usaji_Yojimbo.TZX` | Passed |
| `Savage.TZX`                                         | Passed |
| `Sentinel,_The.TZX`                                  | Passed |
| `Shadow_Skimmer.TZX`                                 | Passed |
| `Sir_Fred.TZX`                                       | Passed |
| `Skull_&_Crossbones.TZX`                             | Passed |
| `Soldier_of_Fortune.TZX`                             | Passed |
| `Stainless_Steel.TZX`                                | Passed |
| `Strider.TZX`                                        | Passed |
| `Taipan.TZX`                                         | Passed |
| `Target_-_Renegade_(48K).TZX`                        | Passed |
| `Three_Weeks_In_Paradise-48k.TZX`                    | Passed |
| `Thunder_Blade.TZX`                                  | Passed |
| `Thundercats.TZX`                                    | Passed |
| `Total_Eclipse.TZX`                                  | Passed |
| `Tres_Luces_de_Glaurung,_Las.TZX`                    | Passed |
| `Typhoon.TZX`                                        | Passed |
| `Vindicator,_The.TZX`                                | Passed |
| `Way_of_the_Tiger.TZX`                               | Passed |

These results apply to the tested tape images and devices and do not guarantee compatibility with every tape image or Android device.

Playback at 48 kHz has been successfully tested on real ZX Spectrum 48K+ hardware, including Twister in CSW Recording (0x18) format. Dedicated CSW Z-RLE playback testing remains pending.

An Android AudioFlinger diagnostic confirmed matching 48 kHz playback and mixer rates on the tested device, avoiding sample-rate conversion at the mixer. Other devices and output routes may differ, and additional system audio processing may still occur.

## End-of-data signal termination

Version 1.0.1 introduced automatic end-of-data termination with a 1 ms effective pause. Version 1.1.0 increases this to 1000 ms for data blocks with no internal pause when they are followed by a zero-duration tape stop (0x20) or the end of the tape.

This correction applies to:

- Standard Speed Data (0x10).
- Turbo Speed Data (0x11).
- Pure Data (0x14).
- Generalized Data (0x19).

The first millisecond provides the final signal transition required to complete the last data pulse correctly. The remaining pause provides additional silence to improve loading reliability and reduce unexpected resets.

The player examines the expanded playback sequence, taking intervening informational blocks into account.

Existing pauses, continuous data sequences and pilot blocks remain unchanged. The additional samples are included in playback duration and progress calculations.

The original tape file is never modified.

This correction has been successfully validated on real ZX Spectrum 48K+ hardware.

## Audio DSP

Low is the default on first launch. The global Equalizer ON/OFF switch bypasses both EQ and preamp without losing the selected profile. Generalized Data (0x19) always has independent DSP settings when enabled.

| Preset | General preamp / EQ | 0x19 preamp / EQ |
|--------|---------------------|------------------|
| Low    | +2 / 2,2,2,2        | +2 / 4,4,4,2     |
| Medium | +5 / 4,4,4,4        | +4 / 4,4,4,2     |
| High   | +8 / 4,4,4,4        | +6 / 4,4,4,2     |

EQ values are in dB at 63, 125, 250 and 500 Hz; all remaining bands are zero. Fixed presets use Q = 2.5, with limiter and silence preservation disabled. Custom copies both profiles from the currently selected preset and allows manual adjustments. The selected preset, ON/OFF state and custom settings persist across app restarts.

### Saved DSP profiles

Use the **SAVE** button at the top of the Audio DSP menu to store the current settings under a name, such as a game or loader name. A saved profile includes the Equalizer ON/OFF state and the complete General and Block 0x19 configurations: preamp, all nine band gains, Filter Q, soft peak limiter and preserve digital silence.

- Select a saved name from **Saved profiles** to restore its settings into Custom. Profiles are listed alphabetically, ignoring case.
- Enter a new name to save a separate profile. A matching existing name requires **REPLACE** confirmation.
- An asterisk indicates unsaved changes to the selected named profile. Changes affect the current working settings, but do not modify the saved snapshot until explicitly saved.
- Choose **Delete selected profile** from the dropdown and confirm to remove the saved snapshot; this leaves the current DSP settings unchanged.

Named profiles are stored locally on the Android device and survive app restarts and normal updates. They are selected manually, not automatically linked to a particular tape or ZXInfo game. Uninstalling the app or clearing its data may remove saved profiles.

The **General / Block 0x19** selectors appear only when the currently loaded tape contains Generalized Data blocks (0x19). For TAP files, TZX tapes without these blocks, or when no tape is loaded, the Audio DSP menu displays General settings directly. Hidden 0x19 settings are retained in the saved profile and can be edited when an appropriate TZX file is loaded.

The original nine-band equalizer and established Low, Medium and High factory presets are retained unchanged.

### Audio cable quality matters

A reliable audio cable and secure contacts can make a substantial difference to loading. Direct mono-to-mono connection using the original ZX Spectrum cassette cable has also been tested successfully. A stereo-to-mono adapter is not required when the audio output works correctly with a mono cable. In testing on a real ZX Spectrum 48K+, replacing the previous cable with a better-quality cable substantially reduced the DSP gain needed on a Samsung Galaxy S7. The Galaxy S4 still required more reinforcement. Gold plating alone is not proof of better signal quality; the exact cause of the improvement was not measured.

Check the cable, connectors and any adapter in use before increasing DSP gain. Start with Low and use Medium or High only if necessary. For finer adjustment, select Custom and change preamp in 1 dB increments, monitoring clipping. The 500 Hz band proved important in the tested setup: omitting its +2 dB boost from Low caused pilot detection and loading failures. Results vary with hardware; use the lowest gain that loads reliably. Adjust the separate 0x19 profile for Generalized Data loads if needed.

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
| `TapParser.kt` | TAP parsing into standard-speed blocks |
| `TzxParser.kt`      | TZX file parsing and block interpretation              |
| `PulseGenerator.kt` | Tape signal generation and PCM timing                  |
| `AudioDsp.kt`       | PCM equalization, gain, limiting and signal monitoring |
| `DspSavedProfiles.kt` | Persistent named DSP profile serialization and validation |
| `MainActivity.kt`   | Playback control, audio output and user interface      |
| `ZxInfoClient.kt` | ZXInfo catalog queries and availability checks |
| `ZxLibraryScreen.kt`, `ZxGameDetail.kt` | Library and game detail UI |
| `ZxFavorites.kt`, `ZxLibraryCache.kt` | Persistent favorites and bounded catalog cache |
| `TzxDownloader.kt`, `ZxRequest.kt` | Bounded downloads, cancellation and request deadlines |

## License

Free of charge for private, personal, non-commercial use only. Personal modifications are permitted; distributing modified versions requires prior written permission. Commercial, corporate, business, institutional and professional use is prohibited. See [LICENSE](https://github.com/juanpuertolla/TZX-Tape-Player/blob/master/LICENSE) for the complete terms. Third-party rights and earlier valid license grants are unaffected.

## Format reference

- [TZX file format specification (version 1.20)](https://k1.spdns.de/Develop/Projects/zasm/Info/TZX%20format.html)

## Project status

Version documented: **v1.5.0**.

This project prioritizes faithful tape reproduction on real ZX Spectrum hardware. Compatibility reports are welcome through [GitHub Issues](https://github.com/juanpuertolla/TZX-Tape-Player/issues). Please include the tape format, loader, Android device and Spectrum model, and the observed behavior.

## Acknowledgements

Thanks to the authors of the TZX specification, Gerton Lunter for WinZ80, [ZXInfo](https://zxinfo.dk/), [ZXDB](https://github.com/zxdb/ZXDB), [Spectrum Computing](https://spectrumcomputing.co.uk/) and the ZX Spectrum preservation community. Catalog metadata, screenshots and tape images are supplied by external services; this project is not affiliated with or endorsed by them.

ZX Spectrum and game names belong to their respective owners. This project is not affiliated with the original hardware or software publishers.
