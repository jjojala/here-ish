# Changelog

All notable user-visible changes to Here-ish are documented here.

The format follows SemVer-like release entries:

- `Added` - new user-visible capabilities
- `Changed` - changed behavior or defaults
- `Fixed` - corrected behavior
- `Removed` - removed capabilities
- `Known limitations` - accepted limitations in the release

## Unreleased

### Added

- Evaluate a profile's selected mountpoints against a stationary, known antenna
  position and optionally apply a suggested order based on fix reliability and
  95th-percentile horizontal error.
- Show acquisition and measurement countdowns and live provisional measurement
  figures. Skip a mountpoint or finish its measurement early after at least
  60 samples and 90% reliable time; results identify skipped or shortened runs.
- Publish receiver fixes as mock locations during evaluation and continue the
  evaluation when switching to another app.
- Signal the next mountpoint and evaluation completion with distinct sounds
  when audio alerts are enabled.
- Support evaluation with the simulated receiver for demonstrations and testing;
  simulated results do not assess real mountpoint accuracy.
- Remember the last valid evaluation reference coordinates on the device and
  prefill them for either caster profile.

### Changed

- Evaluation uses the current Settings values, including unsaved changes,
  without saving them. Full measurement time is three minutes; shorter
  measurements may be less comparable.

## 0.6.0

### Added

- Independently select, reorder, and remove primary and fallback mountpoints
  from their sourcetables in Settings. Existing mountpoints are retained.

### Changed

- Try only user-selected mountpoints in their saved order, advancing after
  connection failures or a sustained fix below the profile's goal before
  switching profiles. Restart the service after saving settings.

### Known limitations

- A working lower-ranked mountpoint is not automatically replaced by a
  higher-ranked mountpoint within the same profile.

## 0.5.7

### Added

- Distinct sound alerts for dropping below the primary fix goal, below the fallback fix goal, and for losing corrections completely.

### Changed

- Show the active caster and mountpoint in the main corrections status.

### Fixed

- Recover from unavailable NTRIP mountpoints by caching complete sourcetables,
  trying alternatives and retrying primary and fallback connections.
- Retry sourcetable browsing with NTRIP 1 for casters that do not label an
  NTRIP 2 response as a sourcetable.

## 0.5.6

### Changed

- Fix degradation alerts now sound when the active NTRIP caster's configured fix target is lost, rather than for every quality drop.

## 2.5.5

### Fixed
- Fixed APK build issue preventing installation on same devices
- Release artifact name change to here-ish-<version>.apk

## 2.5.4

### Added
- Release build support on gihub

## 2.5.3

### Added

- Separate primary and fallback NTRIP caster profiles
- NTRIP mountpoint browsing and cached sourcetables
- Distance-based mountpoint ordering
- NTRIP mountpoint health ranking and cooldown
- Runtime primary/fallback switching
- Visible app version in the Info dialogs
- Signed CI snapshot APK support
