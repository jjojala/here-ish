# Here-ish user guide

Here-ish connects an Android device to an external GNSS receiver, optionally
relays NTRIP corrections to it, and publishes fresh receiver fixes as Android
mock locations. The receiver—not Here-ish—calculates the corrected position.
Correction data, a mountpoint name or a displayed accuracy estimate is not a
guarantee of survey-grade results.

## Requirements and limitations

- The receiver must provide NMEA 0183 sentences. Here-ish uses GGA, RMC, GST,
  PUBX,00, GSA and GSV data; other sentences are ignored.
- Receiver connections use paired Bluetooth Classic SPP/RFCOMM or TCP.
  Bluetooth Low Energy (BLE) is not supported.
- Here-ish has been verified on Android 7.0 (API 24) and field-tested on
  Android 15 (API 35). Device-maker background restrictions may require
  additional configuration.
- Android mock locations must be enabled by selecting Here-ish in Developer
  options. Other apps can then receive its locations through Android's
  standard location API.

## First use

1. Pair the Bluetooth receiver in Android settings, or prepare the TCP
   receiver address and port.
2. Open Here-ish, grant the requested permissions, configure the receiver and
   (if needed) NTRIP caster settings, then tap **Start service**.
3. In Android Developer options, select Here-ish as the mock location app.
   Restart the service after changing this selection.
4. Open the mapping app. Confirm that it is receiving Here-ish locations and
   check the fix and corrections status in Here-ish.

Android 13 and later request notification permission. If denied, the service
can still run, but its notification may only appear in Android's foreground
service task manager.

### Keep the service running

The service holds partial wake and Wi-Fi locks while running, and Android may
restart it if its process is killed. Device power-management policies can
still stop background apps.

1. Tap **Allow background running** on the main screen and accept the system
   prompt. When already allowed, the status opens the battery-optimization
   list so the exemption can be managed or revoked.
2. In Settings > Apps > Here-ish > Battery, choose **Unrestricted** if offered.
3. On Samsung devices, turn off *Put unused apps to sleep* and add Here-ish to
   *Never sleeping apps* under Battery (Device care) > Background usage limits.
4. Other manufacturers may have similar autostart or app-launch settings; see
   [dontkillmyapp.com](https://dontkillmyapp.com) for device-specific guidance.
5. Leave the foreground-service notification in place. Some devices stop the
   service when its task is swiped away from recents.

## NTRIP corrections

Configure a primary caster and, optionally, an independent fallback caster.
Each profile has its own connection settings, credentials, GGA option,
mountpoint list and minimum acceptable fix goal. Use TLS when supported by
the caster; without TLS, Basic authentication credentials are not encrypted
in transit.

Refresh a caster's sourcetable, choose **Add from sourcetable**, and arrange
the selected mountpoints using the up and down controls. The two profiles
have independent lists. Only selected mountpoints are tried, in the order
saved; distance and sourcetable health do not add or reorder candidates.
Changing casters requires removing old selections and selecting entries from
the new table. A refresh does not remove a selected mountpoint missing from
the refreshed table. Save settings and restart the service to apply changes.

The main corrections status identifies the active profile and mountpoint.
The indicator requires recent correction data and a fresh GGA fix that meets
the active profile's goal. Incoming bytes do not prove that the receiver
accepted or used the corrections. When GGA sending is enabled, the rover
position is sent to the active caster.

The service tries ordered candidates and then the configured fallback when
primary candidates are exhausted. Temporary connection failures are retried;
authentication rejection and HTTP 404/410 are fatal to that connection.
Unavailable candidates, repeated transient failures, fatal failures and
persistently poor fix quality can advance the selection. With no fallback,
exhausted lists are retried in order.

The default poor-fix timeout is 60 seconds per candidate. An acceptable fix
must meet the configured profile goal. After switching to fallback, acceptable
fix quality and incoming correction data must persist for the configured
recovery period (default 120 seconds) before a primary retry. Failed primary
trials increase the interval before the next trial from 2 to at most 15
minutes. A fallback-derived fix alone cannot establish that the primary is
healthy.

The status marks corrections interrupted after 10 seconds without data; the
client reconnects after its 90-second idle timeout. Connection and response
timeouts are 30 seconds. A complete sourcetable is cached for browsing;
incomplete responses leave the cache unchanged. If a sourcetable request is
misidentified by a caster, browsing may retry using NTRIP 1 and a minimal
anonymous root request. Explicit authentication rejection is reported and is
not bypassed. A sourcetable received instead of correction data is never
forwarded to the receiver.

## Evaluate mountpoints

With the normal service stopped, tap **Evaluate** in Settings to test selected
mountpoints one at a time. Evaluation uses the current receiver, caster,
fix-goal and audio settings, including unsaved changes; it takes a snapshot
when started and does not save those settings.

For real measurements, enter the stationary antenna position in decimal
latitude and longitude, using a reference in a coordinate frame compatible
with the receiver's reported position. Enter coordinates for the antenna,
not an uncorrected survey mark, and account for any horizontal offset. The
last valid coordinates are remembered on the device and prefilled next time;
verify them and confirm the antenna position for each evaluation. No
elevation comparison is made.

For a demonstration, select the simulated receiver. It generates a moving
walk near Helsinki (starting around `60.1699`, `24.9384`) and cycles fix
quality, including no-fix periods. Connections and correction bytes still
come from the configured real caster; if GGA sending is enabled, the
simulated position is sent to it. Simulated positions and evaluation results
do not measure mountpoint accuracy and must not be used to select a correction
service.

The temporary evaluation service connects to one mountpoint at a time and
does not run normal failover. It can publish fixes during acquisition,
including uncorrected or below-goal fixes. Each attempt allows up to two
minutes to connect and reach the profile goal, including a 30-second settling
period, then measures for three minutes. It samples at most one distinct GGA
epoch per second. Success requires fresh corrections and a fresh goal-meeting
fix for at least 90% of measurement time and at least 60 distinct samples.
During measurement the screen shows sample count, provisional 95th-percentile
horizontal error and reliable time; these figures can change until completion.

Use **Skip mountpoint** to mark the current one unsuccessful and move on.
**Finish measurement** accepts the result early if it has at least 60 samples
and 90% reliable time over the elapsed period. Full three-minute measurements
are more comparable. Successful mountpoints are suggested first, ordered by
95th-percentile horizontal error; unsuccessful ones retain their previous
relative order. Review and approve the suggestion, then Save to persist it.
Cancel discards partial results. Mock publishing stops when evaluation ends
or is cancelled.

For a Finnish reference point from the Maanmittauslaitos (MML)
[Kiintopisterekisteri](https://www.maanmittauslaitos.fi/kartat-ja-paikkatieto/aineistot-ja-rajapinnat/tuotekuvaukset/kiintopisteet),
check the point's description and accuracy information. Enter
`EUREF_FIN_GRS80_lat` as latitude and `EUREF_FIN_GRS80_lon` as longitude in
decimal degrees, using a decimal point. Do not enter `ETRS_TM35FIN_E` or
`ETRS_TM35FIN_N` directly; those are projected coordinates in metres.
Confirm the receiver output frame is compatible: EUREF-FIN and a generic WGS
84 label alone do not guarantee centimetre-level agreement. The number of
decimal places is not an accuracy guarantee.

## Accuracy and privacy

Mock locations use fresh PUBX or GST horizontal and vertical accuracy
estimates when available. Otherwise, horizontal accuracy is estimated as
HDOP × 3 m, bounded to 0.001–100 m, or defaults to 5 m when HDOP is
unavailable. Vertical accuracy is omitted when unavailable and on Android
versions before API 26. These fallback values are estimates, not survey-grade
uncertainty measurements.

Primary and fallback usernames and passwords are stored independently,
encrypted with AES-GCM using an app-specific Android Keystore key. Existing
plaintext credentials are migrated when each profile is first loaded or
saved. Other settings remain plaintext in app-private storage, including
caster addresses, cached sourcetables, receiver details and the last reference
position. Clearing app data or uninstalling removes the settings and key, so
credentials must be entered again. A compromised app process or device can
still expose credentials.

Android backup is disabled. Settings are blocked from screenshots, screen
recording and recent-app previews; password fields are masked and excluded
from saved view state. Avoid including credentials in field notes,
screenshots or diagnostic reports.

Use TLS whenever the caster supports it; certificate and hostname are
verified. Without TLS, NTRIP Basic credentials travel in reversible plaintext,
and GGA position and corrections are also exposed. Disable GGA sending if
the caster does not need the rover position. Review Android permissions and
device access before field use.

## Troubleshooting and diagnostics

A fix older than 5 seconds is stale: the mock provider is disabled and the
notification changes to no fix. The last displayed position is marked stale.
When sound alerts are enabled, loss after a fix sounds an alarm and repeats
every 10 seconds until recovery. The receiver reconnects after failed
connections with a 1, 2, 4, 8, then at most 15 second backoff. A connection
without a complete data line for more than 10 seconds is closed by a watchdog
checked every 2.5 seconds; scheduling and connection setup can add delay.
System scheduling, battery restrictions, alarm volume and device audio policy
affect timings and audibility.

To investigate a caster from Windows without changing the app, run this in
Command Prompt or PowerShell from the repository directory:

```cmd
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\diagnose-ntrip.ps1 -Caster rtk2go.com -ReportPath "%TEMP%\hereish-rtk2go-report.json"
```

The script prompts for credentials; do not put them on the command line. It
makes three sequential requests for `/` (NTRIP 2, NTRIP 1 fallback, and a
minimal legacy NTRIP 1 request) and does not subscribe to a mountpoint. Each
request is limited to 15 seconds and 4 MiB; use `-TimeoutSeconds 30` if needed.
Use `-Port` and `-Tls` to match the caster, or `-Anonymous` only when
authentication is intentionally omitted. Without TLS, Basic credentials are
unencrypted in transit.

The console and optional JSON report contain fixed response classifications,
numeric metadata and caster hostname—not raw body text, arbitrary headers or
credentials. Credentials stay in process memory and are not saved. Existing
reports are not overwritten; choose a fresh filename and review reports
before sharing. The offline self-test uses local fake casters:

```cmd
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\diagnose-ntrip.ps1 -SelfTest
```

The tool runs on the Windows host, so Android emulator networking can produce
different results. Diagnostics do not establish whether an account has been
blocked.
