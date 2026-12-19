# Changelog

## v1.5.0

### Added

- Save multiple named DSP profiles locally, including complete General and Block 0x19 settings and the Equalizer ON/OFF state.
- Restore saved configurations from a case-insensitive alphabetical dropdown into Custom for further adjustments.
- Explicit confirmation for replacing or deleting saved profiles, and an indicator for unsaved changes.

### Changed

- Show General and Block 0x19 selectors only for loaded tapes containing Generalized Data (0x19); otherwise show General settings directly.
- Preserve hidden 0x19 settings and existing normal DSP preferences and saved profiles.
- Retain the proven nine-band DSP equalizer, factory presets, 48 kHz audio engine and TAP/TZX playback behavior unchanged.

### Documentation

- Document creating, selecting, updating and deleting saved DSP profiles.
- Update the app version to 1.5.0 (versionCode 9).

## v1.4.0

- Add local TAP playback using the existing standard-speed tape engine.
- Support TAP and TZX downloads from ZXInfo, including ZIP archives and favorites.
- Rename the app to ZX Spectrum Tape Player while retaining its application ID.
- Separate game detail actions into a bottom footer.
- Preserve the 48 kHz audio engine and DSP presets.

## v1.3.0

- Expand ZXInfo browsing to distribution-denied games and entries without TZX downloads; disable loading when unavailable.
- Browse related games by author and publisher.
- Introduce Low, Medium, High and Custom DSP profiles, global ON/OFF and persistent settings.
- Always use independent DSP for 0x19 when enabled.
- Update the main title to TZX Tape Player and document audio cable quality and gain troubleshooting.

## v1.2.0

### Added

- ZXInfo v5 library with alphabetical browsing, title search, game details and running screenshots.
- Persistent favorites with offline listing and availability checks before downloading.
- Direct TZX and multi-TZX ZIP downloads with cancellation and file selection.
- Personal Use License for this release.

### Changed

- Allow DSP adjustments while stopped or paused and retain session clipping statistics.
- Initialize the optional independent 0x19 DSP profile with the same settings as 48K Boost.
- Document Galaxy S4 preamp requirements and 1 dB gain adjustments for turbo and 0x19 troubleshooting.
- Sinclair-inspired red theme, pink favorite action, classic transport colors and crisp screenshot scaling.

### Fixed

- Bound parser resources, playback expansion, catalog cache and download sizes.
- Cache duration calculations and check accumulated durations.
- Cancel stale requests and preparation tasks; enforce request deadlines.
- Recover valid favorite records and unify download path validation.
- Stream ZIP extraction, discard non-TZX entries without retaining them, and preserve the previous tape until selection and preparation succeed.
- Improve download error reporting.

## v1.1.0

### Changed

- Increase PCM output from 44.1 kHz to 48 kHz for finer pulse timing and to match common Android mixer rates.
- Reduce the default 48K Boost preamp from +5 dB to +4 dB.

- Increase the automatic end-of-data termination pause from 1 ms to 1000 ms to improve tape loading reliability.
- Redesign playback controls with a ZX Spectrum-inspired appearance.
- Add mechanical button press animations.
- Add green playback and yellow pause state indicators.
- Add decorative Spectrum rainbow stripes behind the NEXT button.
- Introduce dedicated light and dark playback control styles.

### Compatibility

- Retain the standard Android typography for readability.
- Preserve existing pulse generation algorithms and DSP processing.
- Retain 16-bit mono PCM audio output at the new 48 kHz sample rate.
- Preserve existing tape stop and resume behaviour.
- Leave original TZX files unchanged.
- Validate 48 kHz playback on real ZX Spectrum 48K+ hardware, including Twister in CSW Recording (0x18) format.
- Confirm matching playback and mixer sample rates using AudioFlinger on the tested Android device.
- Dedicated CSW Z-RLE playback testing remains pending.

### Documentation

- Update project README for the new sample rate, DSP preset and termination pause.

## v1.0.1

### Fixed

- Fix missing end-of-data signal transitions before zero-duration tape stops (0x20) and at the end of the tape.
- Prevent tape loading errors and unexpected Spectrum resets caused by incomplete final pulse termination.
- Automatically apply a 1 ms effective pause to affected Standard Speed Data (0x10), Turbo Speed Data (0x11), Pure Data (0x14) and Generalized Data (0x19) blocks.
- Account for intervening informational blocks using the expanded playback sequence.
- Include additional termination samples in playback duration and progress calculations.

### Compatibility

- Preserve existing block pauses and continuous data sequences.
- Preserve pilot tones, pulse generation algorithms and fractional sample timing.
- Preserve zero-duration stop and resume behaviour.
- Leave original TZX files unchanged.
- Retain the existing DSP implementation and 44.1 kHz, 16-bit mono PCM output.
- Successfully validated on real ZX Spectrum 48K+ hardware, including previously failing tape images.

### Release

- Update project and bundled documentation.
- Set versionName to 1.0.1 and versionCode to 4.

## v1.0.0

### Added
- Device-independent nine-band DSP equalizer, adjustable preamp (-12 to +12 dB) and filter Q.
- Optimized default 48K Boost preset: +5 dB preamp, Q 2.5, +8 dB at 63/125/250 Hz, remaining bands flat; limiter and silence preservation off.
- Optional independent 0x19 DSP profile, soft peak limiter, digital silence preservation and pre-limiter signal monitoring.
- Background TZX parsing and playback preparation (A7), with controls locked during loading.
- Android audio focus and audio disconnection handling (A8).

### Changed
- Simplify main screen: equalizer icon, remove Decode Info buttons and numeric progress percentages.
- Preserve DSP settings across Activity recreation; handle configuration changes (A4).
- Rename generalized symbol decoding helper without changing pulse generation (B13).
- Update project and bundled README; set versionName 1.0.0 and versionCode 3.

### Fixed
- Improve AudioTrack resume error handling (B3).
- Guard against empty playback sequences (B5).
- Validate last-byte bit counts and pulse durations in 0x11, and pure tone duration in 0x12.
- Report unsupported blocks with block number, ID, description and file offset (A5).

### Compatibility
- Retain 44.1 kHz, 16-bit mono PCM and existing pulse timing algorithms.
- Successful reported real ZX Spectrum 48K+ tests with standard and turbo loaders, including Generalized Data, on Galaxy S7 and A15.
- Kansas City Standard (0x4B) remains intentionally skipped; dedicated CSW Z-RLE playback testing remains pending.

## v1.0.0-rc2
- Synchronize release sources and embedded documentation.

## v1.0.0-rc1
- Initial release candidate with TZX playback and Glue Block support.
