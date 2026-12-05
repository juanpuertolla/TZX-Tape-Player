# Changelog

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
