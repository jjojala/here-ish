# Architecture

Here-ish bridges an external GNSS receiver to Android's location system. It
receives NMEA position sentences, optionally sends NTRIP correction data back
to the receiver, and publishes fixes through an Android mock GPS provider so
mapping and surveying apps can consume them without a Here-ish-specific API.

This document describes the current implementation, not a proposed design.
The application is a single Android app module written in Java. Android
activities and a foreground service share one application process; receiver
and caster communication use background threads.

## Component view

The `<<component>>` stereotype identifies application responsibilities;
`<<external>>` identifies participants outside the application boundary.
Boxes inside the application boundary are logical responsibilities, not
separate deployable services. Arrows show only the main data and control
flows; settings, diagnostics and platform support are described below.

```mermaid
flowchart LR
    receiver["#60;#60;external#62;#62;<br/>GNSS receiver"]
    casters["#60;#60;external#62;#62;<br/>NTRIP caster"]
    consumers["#60;#60;external#62;#62;<br/>Mapping apps"]

    subgraph app["Here-ish Android application"]
        ui["#60;#60;component#62;#62;<br/>User interface"]
        service["#60;#60;component#62;#62;<br/>Foreground service"]
        source["#60;#60;component#62;#62;<br/>Receiver connection"]
        parser["#60;#60;component#62;#62;<br/>NMEA parser"]
        ntrip["#60;#60;component#62;#62;<br/>NTRIP corrections"]
        publication["#60;#60;component#62;#62;<br/>Mock location publisher"]
    end

    location["#60;#60;external#62;#62;<br/>Android location system"]

    ui <-->|"Controls / status"| service
    receiver -->|"NMEA"| source
    source -->|"Sentences"| parser
    parser -->|"Fixes"| service
    service <-->|"Lifecycle / GGA / status"| ntrip
    casters <-->|"RTCM / optional GGA"| ntrip
    ntrip -->|"RTCM"| source
    source -->|"RTCM"| receiver
    service -->|"Fresh fixes"| publication
    publication --> location
    location -->|"Locations"| consumers
```

The simulator replaces the external receiver at the transport boundary.
NTRIP is optional: the NMEA-to-mock-location path runs without a caster.
RTCM is forwarded as opaque bytes; Here-ish does not calculate the RTK
solution. The receiver applies corrections and reports the resulting fix
quality and accuracy through NMEA.

### Component inventory

Names match the component view; external participants are included to clarify
the application boundary.

| Component / participant | Implementation | Role |
|---|---|---|
| User interface | `MainActivity`, `SettingsActivity` | Starts/stops the service, displays fixes and status, and configures the receiver and casters. |
| Foreground service | `ForegroundService` | Owns the runtime lifecycle, coordinates receiver and caster connections, and manages freshness, failover and feedback. |
| Receiver connection | `StreamNmeaSource`, `GnssTransport` implementations | Reads NMEA over Bluetooth SPP, TCP or simulation, forwards RTCM to the receiver, and reconnects failed or stalled links. |
| NMEA parser | `NmeaParser`, `GnssFix`, `Satellite` | Validates sentences and combines position, quality, accuracy and satellite data into immutable fix snapshots. |
| NTRIP corrections | `NtripClient` with selection and failover helpers | Receives caster correction bytes, optionally sends rover GGA, and supports primary/fallback operation under service control. |
| Mock location publisher | `MockLocationPublisher`, `LocationAccuracy` | Converts fresh fixes to Android locations and disables the mock provider when fixes become stale. |
| GNSS receiver (external) | Paired Bluetooth SPP device or TCP peer | Supplies NMEA and applies RTCM corrections to its positioning solution; simulation replaces this participant for demonstrations/tests. |
| NTRIP caster (external) | Configured primary or fallback caster | Streams RTCM from a selected mountpoint and may use rover GGA for position-dependent corrections. |
| Android location system (external) | `LocationManager` | Hosts the mock GPS provider and exposes published locations through Android's standard location API. |
| Mapping apps (external) | Location-consuming Android apps | Consume the receiver-derived locations without a Here-ish-specific integration. |

## Key class view

The diagram keeps only the central service, position pipeline, transport
extension point and correction client. UI callbacks, configuration,
freshness, satellite details and mountpoint helpers are omitted for clarity.

```mermaid
classDiagram
    direction TB

    class MainActivity {
        <<Activity>>
    }
    class ForegroundService {
        <<Service>>
    }
    class StreamNmeaSource
    class GnssTransport {
        <<interface>>
    }
    class BluetoothSppTransport
    class TcpTransport
    class SimulatedTransport
    class NmeaParser {
        +feed(String sentence) GnssFix
    }
    class GnssFix {
        <<immutable>>
        +double latitude
        +double longitude
        +int quality
    }
    class MockLocationPublisher
    class NtripClient
    class NtripFailoverPolicy

    MainActivity --> ForegroundService : binds
    ForegroundService *-- NmeaParser
    ForegroundService *-- StreamNmeaSource
    ForegroundService *-- MockLocationPublisher
    ForegroundService *-- "0..1" NtripClient : active client
    ForegroundService *-- NtripFailoverPolicy
    ForegroundService --> GnssFix : latest fix
    StreamNmeaSource --> "0..1" GnssTransport : current connection
    GnssTransport <|.. BluetoothSppTransport
    GnssTransport <|.. TcpTransport
    GnssTransport <|.. SimulatedTransport
    NmeaParser ..> GnssFix : creates
    MockLocationPublisher ..> GnssFix : publishes
```

`<<Activity>>` and `<<Service>>` identify the Android framework base classes
of the application entry points without adding separate framework nodes.
`<<interface>>` identifies a Java interface.

The service wires the client's RTCM callback to `StreamNmeaSource`; the
client does not depend directly on the receiver source.

## Responsibilities and source layout

All production Java code is under
`app\src\main\java\com\github\jjojala\hereish`.

| Area | Main classes | Responsibility |
|---|---|---|
| Android entry points | `MainActivity`, `SettingsActivity`, `ForegroundService`, `EvaluationService` | Permissions, controls, settings, bound status API, normal foreground operation and temporary mountpoint evaluation. Declared in `app\src\main\AndroidManifest.xml`. |
| Receiver input (`nmea` and root package) | `StreamNmeaSource`, `GnssTransport`, `BluetoothSppTransport`, `TcpTransport`, `SimulatedTransport` | Bidirectional connections, line extraction, reconnect backoff and stalled-stream detection. |
| Fix model (`nmea`) | `NmeaParser`, `GnssFix`, `Satellite`, `Freshness` | Checksum validation, merging position/accuracy/satellite sentences, immutable snapshots and monotonic age tracking. |
| Corrections (`ntrip`) | `NtripClient`, `RtcmSink`, `NtripFailoverPolicy`, sourcetable and mountpoint classes | Caster protocol, optional TLS/GGA, retries, ordered candidates and primary/fallback decisions. |
| Android output and feedback | `MockLocationPublisher`, `LocationAccuracy`, `StatusText`, `FixAlerts`, `AlertPlayer`, `KeepAlive` | Mock GPS adaptation, consistent diagnostics, audible fix-loss/degradation alerts and power locks. |
| Persistence | `GnssSettings`, `NtripSettings`, `AlertSettings`, `CredentialStore` | App-private preferences, cached sourcetables, reference position, mountpoint health and encrypted credentials. |

`SimulatedNmeaSource` is also an implementation of `NmeaSource`, but the
foreground service uses `StreamNmeaSource` with `SimulatedTransport` for its
simulated receiver, keeping the same connection pipeline as Bluetooth/TCP.

## Runtime and lifecycle

1. **Startup:** `MainActivity` requests the required permissions and starts
   the foreground service. `ForegroundService.onCreate()` creates its
   notification, acquires power locks, prepares the mock provider, loads
   settings and starts the receiver and optional NTRIP client.
2. **Position path:** the `gnss-source` thread reads complete NMEA sentences.
   The service's sentence callback feeds the stateful parser on that thread.
   Valid position updates become immutable `GnssFix` snapshots and are posted
   to the Android main thread for publication, alerts, notifications and the
   activity's fix callback.
3. **Correction path:** raw GGA sentences update the client's latest position
   when sending position is enabled. The `ntrip-client` thread sends GGA
   periodically and forwards incoming RTCM through a service-supplied
   `RtcmSink` to the receiver's output stream. This byte path does not pass
   through the main thread or the NMEA parser.
4. **Monitoring:** a receiver watchdog closes stalled connections so the
   source can reconnect. A main-thread timer checks fix/GGA freshness.
   NTRIP state callbacks are posted to the main thread, where the service
   applies failover actions and replaces the active client when needed.
5. **Shutdown:** `onDestroy()` stops receiver/caster communication, removes
   the mock provider, releases locks/audio resources and clears callbacks.
   Generation checks reject callbacks from replaced NTRIP clients.

`MainActivity` binds to an already started service; closing the activity
does not stop collection. The service returns `START_STICKY`, allowing
Android to recreate it after process termination, but battery policy and
user permissions still govern background execution. Settings are persisted,
not pushed as a complete live reconfiguration; restarting the service
reloads them. Caster switches also reread relevant NTRIP settings.
Sourcetable refreshes run on separate worker threads and update the settings
UI on the main thread.

Mountpoint evaluation runs only while the normal service is stopped. The
settings screen starts a separate temporary foreground service using a snapshot
of current receiver, profile and audio settings without saving them; it forwards corrections and publishes fresh
receiver fixes through the shared mock GPS publisher, even during acquisition.
The same transport factory supports TCP, Bluetooth and simulated receivers.
Simulated evaluation uses a real caster stream but cannot assess its accuracy.
Publication does not imply the fix meets the measurement goal. A plain Java
evaluation model checks fresh, distinct GGA fixes and
fresh correction data against the reference point. Settings can skip the current
mountpoint or finish its measurement early after the model's sample and
elapsed-time reliability requirements are met. The service advances through
the same completion path for timed and user-initiated transitions. Switching
apps keeps evaluation running; cancelling or destroying Settings ends it and
discards partial results, except during configuration changes. Completion
stops receiver, caster and mock publication; approving the completed suggestion
changes the on-screen list until the user saves it.

## Architectural constraints

- **Receiver owns positioning:** Here-ish parses NMEA and relays RTCM, rather
  than implementing a GNSS/RTK engine. Bluetooth support is classic
  SPP/RFCOMM with a paired device, not BLE.
- **Freshness is part of correctness:** stale fixes disable mock publication,
  while the UI retains a marked last-known position. Fresh GGA quality and
  actual caster bytes drive failover; a fallback-derived fix can authorize a
  primary trial but cannot by itself prove primary recovery.
- **Policy is separate from I/O:** `NtripFailoverPolicy` returns actions;
  `ForegroundService` executes them. Each profile's explicitly selected,
  user-ordered mountpoints are the only connection candidates; sourcetable
  distance sorting is for browsing and does not change their order.
- **Android integration stays at the edges:** transports, activities,
  persistence, publication and power/audio adapters handle platform APIs.
  Parsing, models, selection and policy are plain Java and can be exercised
  by JVM tests.
- **Credentials and position cross different boundaries:** credentials are
  AES-GCM encrypted in preferences with Android Keystore keys and
  field-name authentication data; legacy plaintext credentials are migrated
  on load/save. Other settings and caches remain app-private plaintext.
  TLS protects caster traffic when enabled; without it, Basic authentication
  is not confidential. Enabling GGA shares the rover position with the caster.

Local unit tests are in `app\src\test`; Android integration tests are in
`app\src\androidTest`. See [CONTRIBUTING.md](CONTRIBUTING.md) for build and
automated test commands, and the [user guide](docs/USER_GUIDE.md) for device
setup, operational recovery behavior and caster diagnostics.
