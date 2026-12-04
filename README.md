# Here-ish

Here-ish is an Android app for using an external GNSS receiver with RTK
corrections in mapping and field surveying. It is particularly useful for
orienteering mappers using apps such as
[OpenOrienteering Mapper](https://www.openorienteering.org/apps/mapper/).

[Project website](https://jjojala.github.io/here-ish/) ·
[Download the latest release](https://github.com/jjojala/here-ish/releases/latest)

## What it does

- Connects to an external receiver over paired Bluetooth Classic (SPP/RFCOMM)
  or TCP. Bluetooth Low Energy (BLE) is not supported.
- Receives corrections from NTRIP casters and can send rover position updates
  for services such as VRS.
- Publishes receiver positions as Android mock locations for other apps.
- Monitors fix and correction status, with optional audio alerts.
- Helps compare selected mountpoints against a known reference position.

Here-ish relays correction data to the receiver; the receiver calculates its
position. It does not guarantee a particular accuracy. See the
[user guide](docs/USER_GUIDE.md) for setup, use, limitations, privacy and
troubleshooting.

## Documentation

- [User guide](docs/USER_GUIDE.md) — device setup, NTRIP, mock locations,
  evaluation and troubleshooting.
- [Architecture](ARCHITECTURE.md) — components, runtime flows and design
  constraints.
- [Contributing](CONTRIBUTING.md) — local build, tests and contribution process.
- [Release process](RELEASE.md) — maintainer instructions.
- [Changelog](CHANGELOG.md) — user-visible changes.

## License

Here-ish is free software under the
[GNU General Public License, version 3 or later](LICENSE). It is provided
without warranty. Distributed APKs must be accompanied by the corresponding
source and necessary build files.
