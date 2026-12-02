# Here-ish

Here-ish is an Android app that provides the accuracy of external GNSS device with the RTK correction data for
the Android users requiring such high accuracy. Unfortunetely no longer actively maintained
[Bluetooth GNSS](https://github.com/ykasidit/bluetooth_gnss) has been an important inspiration for this app.

The main use case is field surveying/mapping, i.e. slow moving surveyee on terrain requiring high accuracy.
This app therefore tends to be particularly usefull for orienteering mappers, with apps like
[OpenOrienteering Mapper](https://www.openorienteering.org/apps/mapper/).

See [ARCHITECTURE.MD](ARCHITECTURE.MD) for the component and key-class views,
runtime data flows and architectural constraints.

Contributors should read [CONTRIBUTING.md](CONTRIBUTING.md). Release maintainers
should follow [RELEASE.md](RELEASE.md). User-visible changes are tracked in
[CHANGELOG.md](CHANGELOG.md).

## License

Here-ish is free software, licensed under the **GNU General Public License,
version 3 or (at your option) any later version** (`GPL-3.0-or-later`).
You may redistribute and modify it under those terms. It is distributed
without any warranty, including the implied warranties of merchantability
or fitness for a particular purpose. See [LICENSE](LICENSE) for the full terms.

Maintained source, resource, build and workflow files carry
`SPDX-License-Identifier: GPL-3.0-or-later` headers. Keep these headers on
new files and preserve any applicable third-party notices.

When distributing an APK, provide the corresponding source and necessary
build files under the GPL. Release tags should identify the source matching
each distributed build. The app's Info dialogs also display the license,
warranty notice and source repository address.

## Key Features

* Classic Bluetooth SPP/RFCOM support. The device needs to paired before conenction. Bluetooth Low Enervy (BLE) is not supported.
* Minimum Android version is 7.0 (API 24), verified also with Android 15 (API 35), likely works also with never Androids but may require additional tweaks
* NTRIP v1/v2 support, with or without TLS
* Support for primary and failover NTRIP casters (tested with RTK2GO)
* Show mountpoint's distance from current location (if known) and lists mountoints ordered by distance
* Tries user-ranked mountpoints in order before selecting a fallback caster (e.g. provided by a national land survey agency)
* Supports sending periodic location updates to base-station (usefull e.g. with VRS's)
* Support for receiving NMEA sentences via TCP connection
* Supprt simulated NMEA sentenses (for testing and demonstrating)
* Support Android mock location, i.e. the accurate positions are provided to other apps through Android's location service (as usual)
* Audio indication of lost or degraded GNSS fix
* Summary view & notifications
* Light and dark appearance follows Android's system theme, with no separate app setting.
* Action-bar header shows the version above the screen title and a vertically centered app icon.

## Hardware & Android Support

Here-ish supports classic Bluetooth SPP/RFCOMM. Bluetooth Low Energy (BLE) is not supported. The device must be paired.

NMEA 0183 specification is partially supported. The supported sentenses GGA, RMC GST, PUBX,00, GSA, GSV, GSA fix DOP and constellation data.
Other NMEA 0183 compliant messages are ignored.

The app is verified with Android version 7.0 (API 24), which happens to be the one used in Samsung Tab Active2. 
Field testing is done with Android 15 (API 35) - Samsung Tab Active4 Pro. App likely works decently with never Android versions, but may
require manually setting additional permissions.

The app is particularly developed and tesed with [Ardusimple RTK Portable Bluetooth Kit](https://www.ardusimple.com/product/simplertk2blite-bt-case-kit-v1/),
supplied with u-blox ZED-F9P GNSS module, connected through classic Bluetooth SPP/RFCOMM, bluetooth 2.0+. Bluetooth Low Energy (BLE) is not supported.

While the service runs it holds a partial wake lock and a Wi-Fi lock, and it is restarted by the system if the process is killed.
Android and device makers still stop background apps to save battery, and **only the user can allow this**; the main
screen shows the state and a link to the system dialog.

1. Tap **Allow background running** on the main screen and accept (any Android 6+ device). When already allowed, tapping the status opens the system battery optimization list to manage or revoke the exemption.
2. Settings > Apps > Here-ish > Battery: choose **Unrestricted** if offered.
3. **Samsung (One UI):** Settings > Battery (Device care) > Background usage limits:
   turn off *Put unused apps to sleep* and add Here-ish to *Never sleeping apps*.
4. Other makers (Xiaomi, Huawei, OnePlus, ...) have similar "autostart" or "app
   launch" lists; see https://dontkillmyapp.com for the steps per device.
5. Keep the app in the foreground notification; do not swipe it away from recents
   on devices that kill the task when you do.

## Build and install (locally)

Install JDK 17 and the Android SDK, including platform SDK 35 and build tools
35.0.0, using Android Studio's SDK Manager or the Android command-line tools.
Set `ANDROID_HOME` to the SDK directory (or create an untracked
`local.properties` containing `sdk.dir=...`). An internet connection is
required on the first build to download Gradle and the Android Gradle plugin.
From the project directory:

```sh
./gradlew assembleDebug
```

On Windows Command Prompt use `gradlew.bat assembleDebug` instead. The debug
APK is `app/build/outputs/apk/debug/app-debug.apk`; install it with
`adb install -r app/build/outputs/apk/debug/app-debug.apk` or transfer it to
the tablet. The debug APK is signed with the local Android debug key; a release
APK requires your own signing configuration.

Open Here-ish and tap **Start service** to start it, then **Stop service** to
stop it. Tap the mock location status on the main screen to open Android
Developer options and select Here-ish as the mock location app; restart the
service after changing that selection. Android 13 and later request notification permission; if denied, the
service can still run, but its notification may only appear in Android's
foreground-service task manager. The placeholder uses the Android 14+
`specialUse` foreground-service type; a production implementation must choose
and justify the appropriate service type and permissions for its actual work,
including any Google Play policy requirements.

The Android GitHub Actions workflow also builds the debug APK and publishes it
as an artifact. When release signing secrets are configured, it also publishes
a signed snapshot whose version is the Gradle app version followed by
`-SNAPSHOT-` and the short commit SHA. Update the version in `app/build.gradle`
for both APKs.
## Testing

- `./gradlew testDebugUnitTest createDebugUnitTestCoverageReport`: JUnit tests plus a
  JaCoCo report in `app/build/reports/coverage/test/debug` (also a CI artifact).
- `./gradlew lintDebug`: Android lint (report only for now; CI artifact).
- `./gradlew connectedDebugAndroidTest`: a smoke test that runs the real service on
  the simulated receiver; CI runs it on an Android 7.1 (API 25) emulator, the oldest
  supported tablet (Galaxy Tab Active2).

Mock locations use fresh PUBX or GST horizontal and vertical accuracy estimates when
available. Otherwise, horizontal accuracy is estimated as HDOP × 3 m, bounded to
0.001–100 m, or defaults to 5 m when HDOP is unavailable. Vertical accuracy is
omitted when unavailable and on Android versions before API 26. These fallback
values are estimates, not survey-grade uncertainty measurements.

### Standalone sourcetable diagnostics (Windows)

To investigate a caster without changing the app, run this from Command Prompt
in the repository directory (Windows PowerShell is sufficient):

```cmd
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\diagnose-ntrip.ps1 -Caster rtk2go.com -ReportPath "%TEMP%\hereish-rtk2go-report.json"
```

The script prompts for the caster username and password. Use the same values
as in the app; do not put credentials in the command line. It makes three
sequential requests for `/`: the app's NTRIP 2 request, its NTRIP 1 fallback,
and a minimal legacy NTRIP 1 request. No mountpoint is subscribed to. Each
request is limited to 15 seconds and 4 MiB; use `-TimeoutSeconds 30` if needed.
Use `-Port` and `-Tls` to match the caster, or `-Anonymous` only when authentication
is intentionally omitted. Without TLS, Basic credentials travel unencrypted.

The console and optional JSON report contain only fixed response classifications,
numeric metadata and the caster hostname: HTTP status, content-type category,
transfer encoding, received body size, mountpoint-record count, table terminator,
and CRC-validated RTCM 3 detection. Raw body text, arbitrary headers and credentials
are not included. Credentials are held in process memory for the requests, not
saved. An existing report will not be overwritten; choose a fresh report filename
on subsequent runs. Review reports before sharing.

A `gnss/data` content type with a complete sourcetable body points to a different
problem than a body containing RTCM, HTML, or no data. A timeout after receiving
some table records also differs from failing to connect. Run the same command
with `-Caster opencaster.nls.fi` and a different report filename as a comparison.
Use the credentials and TLS/port settings appropriate to each caster.
These probes run on the Windows host, so Android emulator networking can still
produce different results. This diagnostic does not establish whether an account
has been blocked.

The tool's offline checks use local fake casters only:

```cmd
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\diagnose-ntrip.ps1 -SelfTest
```

### NTRIP failover

Primary and fallback casters use their own connection settings, credentials and
GGA option. Each profile also has an expected minimum fix
(default RTK float for primary and DGNSS for fallback). With NTRIP enabled,
a distinct alert sounds once when a fresh GGA fix drops below the
active caster's previously achieved goal: a soft double beep for the primary
goal and a firmer alarm-stream alert for the fallback goal. If corrections
that were flowing are lost completely, a descending error tone sounds at once
and every 30 seconds until they return. Startup and caster changes begin a
new assessment, and a stale-fix alarm is unaffected. With NTRIP disabled,
the existing alerts for any degradation remain in effect. The goal also drives
candidate failover, but does not guarantee accuracy. The corrections indicator requires
recent incoming data and a fresh GGA fix meeting the active profile's goal.
The main corrections status shows the active primary or fallback caster and
mountpoint.

In Settings, refresh each caster's sourcetable, then use **Add from
sourcetable** to select mountpoints. Use the up, down and remove controls to
set the preferred order; the two profiles have independent lists. Save the
settings and restart the service to apply changes. Previously configured
single mountpoints are retained as the first entry. Changing a caster requires
removing its old selections and selecting entries from the new sourcetable.
Refreshing a table does not remove a selected mountpoint that is absent from it.
Incoming bytes do not prove that the receiver accepted or used the corrections.
Sourcetable browsing retries with NTRIP 1 when an NTRIP 2 response is not
labeled as a sourcetable. If the retry returns an `ICY 200` correction-stream
response or times out, a final minimal, anonymous NTRIP 1 root request is tried.
This accommodates the observed RTK2go/SNIP behavior: authenticated root requests
were accepted as silent streams, while the minimal anonymous request returned
a complete sourcetable. The anonymous request omits Host, Connection, and
Authorization headers; it does not change correction-stream authentication.
Every accepted response must contain a complete, validated table. Explicit
authentication rejection is still reported, not bypassed by retrying anonymously.
The main view flags corrections as
interrupted after 10 seconds without data; the client still uses its existing
90-second idle timeout before reconnecting.

Connection and response timeouts are 30 seconds; an established
stream can be silent for 90 seconds before reconnecting. Transient DNS, network
and idle failures are reported separately and retried with a 1–30 second
backoff. A sourcetable returned instead of corrections is not forwarded to the
receiver. A complete table is cached for browsing; incomplete responses leave
the cache unchanged. An unavailable mountpoint advances to the next selected
candidate after 30 seconds. Only the user's selected mountpoints are tried, in
the saved order; distance and health do not reorder or add candidates.
When primary candidates are exhausted, the configured fallback is selected.
Fallback candidates are also tried in order, and temporary failures are retried.
Authentication rejection and HTTP 404/410 remain fatal to that connection.
Three transient failures, a fatal failure, or a persistently poor fix advances
to the next selected mountpoint before switching profiles. If no fallback is
available, exhausted lists are retried in order.

The default poor-fix timeout is 60 seconds per candidate. An acceptable fix
meets the active profile's configured goal, not a claim that the caster meets
a particular accuracy specification. On fallback, an acceptable fix and incoming
data must persist for the configured recovery period (default 120 seconds)
before trying a primary again. A failed fallback can also trigger a timed
primary trial. A trial is not considered recovered until primary data and an
acceptable fix persist for the recovery period; a fallback-derived fix alone
cannot establish primary health. Failed trials increase the minimum interval
before the next trial from 2 minutes up to 15 minutes; sustained primary
recovery resets it.

The sourcetable browser shows available distances when a position is known,
but does not exclude candidates by distance. Sourcetable coordinates and
network/VRS coverage do not establish a universal distance limit or guaranteed
accuracy, so prolonged poor GGA quality drives switching instead.

### Evaluate selected mountpoints

With the normal service stopped, **Evaluate** in Settings tests the selected
mountpoints using the current receiver, caster, fix-goal and audio settings,
including unsaved changes. Evaluation takes a snapshot when started; it does
not save those settings. For real measurements, enter the stationary antenna position in WGS 84-compatible
decimal latitude and longitude and confirm the antenna is at the reference
point. Use coordinates for the antenna itself, not an uncorrected survey mark.
The last valid coordinates entered when starting an evaluation are remembered
on this device and prefilled for either caster profile. Check them and confirm
the antenna position each time; cancelling or entering invalid values does not
replace them. No elevation comparison is made.

For demonstrations, select the simulated receiver before evaluation.
It generates a moving walk near Helsinki (starting at approximately
`60.1699`, `24.9384`) and cycles fix quality, including no-fix periods.
Enter any valid reference coordinates and acknowledge the simulation warning.
Connections and correction bytes still come from the configured real caster;
if sending GGA is enabled, the simulated position is sent to that caster.
Published mock positions are simulated. The resulting errors, reliability and
suggested order do not measure real mountpoint accuracy and should not be used
to select a correction service.

For a Finnish reference point from the Maanmittauslaitos (MML)
[Kiintopisterekisteri](https://www.maanmittauslaitos.fi/kartat-ja-paikkatieto/aineistot-ja-rajapinnat/tuotekuvaukset/kiintopisteet):

1. Select an intact, accessible point with suitable published horizontal
   coordinates and check its point description and accuracy information.
2. Enter `EUREF_FIN_GRS80_lat` in **Latitude** and `EUREF_FIN_GRS80_lon`
   in **Longitude**, in decimal degrees. Copy the available digits and use a
   decimal point (`.`), not a decimal comma. For example, `61.442345395` and
   `23.561839243` can be entered directly, in that order.
3. Check that the receiver's reported position is in a frame compatible with
   EUREF-FIN; consult the receiver and correction provider's documentation.
   If it is not, transform the reference coordinates into the receiver's
   output frame using an appropriate realization and epoch before entering
   them. EUREF-FIN and a generic WGS 84 label alone do not guarantee
   centimetre-level agreement.
4. Centre the antenna over the actual survey mark and account for any
   horizontal offset between the mark and the position reported by the
   receiver. Confirm that it is stationary before starting.

Do not enter `ETRS_TM35FIN_E` and `ETRS_TM35FIN_N` directly: these are
projected eastings and northings in metres, not latitude and longitude. The
`paikannus` coordinate fields should not be substituted for the survey
coordinates without checking MML's point documentation. `EUREF_FIN_GRS80h`
is an ellipsoidal height and is not used by this evaluation. Check the
meaning of `EUREF_FIN_tarkkuusluokka` and the point's uncertainty in MML's
documentation; the number of decimal places is not an accuracy guarantee.

The temporary foreground evaluation connects mountpoints one at a time and
does not run normal failover. It publishes receiver fixes as Android mock GPS
locations, including during acquisition; they may be uncorrected or below the
profile's fix goal. Select here-ish as the mock location app in Android
Developer options. The evaluation view reports if mock publishing is
unavailable, or waiting for a fresh fix. Stale or lost fixes disable the mock
provider until a fresh fix arrives. If mock publishing is unavailable, select
the app in Developer options and restart the evaluation. Other apps can use
these locations, but they must not be assumed to meet the evaluation's
reliability criteria.
Each attempt has up to two
minutes to connect and reach the profile's fix goal, including a 30-second
settling period. After fresh corrections and a fresh goal-meeting fix, it
measures for three minutes. It samples at most one distinct GGA epoch per second.
Success requires at least 90% of the measurement time with fresh corrections
and a fresh goal-meeting fix, plus at least 60 distinct samples.
The evaluation view counts down the remaining time in each phase. During
measurement it shows the sample count, provisional 95th-percentile horizontal
error, and reliable time as a percentage of the elapsed measurement time.
These live figures can change until the measurement finishes. An acquisition
timeout means the connection and fix requirements were not met in time; it
does not necessarily mean that the connection itself failed.
When audio alerts are enabled in Settings, a short tone signals the transition
to the next mountpoint and a different, longer tone signals completion. Both
use Android's notification audio stream and are subject to its volume and
device sound policy. The current audio setting is used when evaluation starts.

Use **Skip mountpoint** during acquisition or measurement to mark the current
mountpoint unsuccessful and immediately move on. **Finish measurement** accepts
the current result early once it has at least 60 distinct samples and 90%
reliable time over the elapsed measurement period. Results show the measurement
duration and whether they were skipped or ended early. Shorter or unequal
measurement periods may make mountpoint comparisons less representative; for
the most comparable results, let each measurement run for the full three minutes.

The suggested order puts successful mountpoints first by their 95th-percentile
horizontal error; unsuccessful ones retain their previous relative order.
Switch to a mapping app while evaluation runs and return to Settings (or tap
the evaluation notification while it is running) to see progress; return to
Settings to see the results. Cancel stops evaluation and discards partial
results. A configuration change preserves the active session; if Android
destroys the Settings screen or process, the session may be interrupted. Review
the session-only results and
approve the suggestion if desired, then Save to persist it. Mock publication
stops when evaluation completes or is cancelled. These short sequential
measurements depend on environmental and receiver conditions and are not a
guarantee of accuracy; they do not prove the receiver used the corrections.

The JVM tests exercise delayed responses and intermittent data, dropped
connections, temporary DNS errors and silent streams using local casters.
For field acceptance, repeat with real mobile connectivity or a network
emulator configured for long RTT and packet loss, and record recovery times,
caster identity (not credentials), device and receiver details. The local tests do not replace
that network or real-device validation.

### Credential and privacy review

Primary and fallback usernames and passwords are stored independently, encrypted
with AES-GCM using an app-specific Android Keystore key. Existing plaintext
credentials are migrated when each profile is first loaded or saved. Other
settings remain plaintext in app-private storage, including caster addresses,
cached sourcetables, receiver details and the last reference position. Clearing
app data or uninstalling removes the settings and key; credentials must be
entered again. A compromised app process or device can still expose credentials,
and deletion cannot guarantee erasure from underlying flash storage.

Android backup is disabled, with explicit cloud and device-transfer exclusions
for app data. Settings are blocked from screenshots, screen recording and recent
app previews; password fields are masked and excluded from saved view state.
Avoid including credentials in field notes, screenshots or diagnostic reports.

Use TLS whenever the caster supports it: certificate and hostname are verified.
Without TLS, NTRIP Basic authentication sends credentials in reversible plaintext
over the network, and GGA position and corrections are also exposed. Enabling
GGA sends the rover position to the selected caster; disable it if not required.

The app uses location and foreground-service location permissions for GNSS and
mock locations, Bluetooth permissions for paired receivers, internet for TCP and
NTRIP, notifications for the foreground service, and wake/battery-optimization
permissions to keep it running. Mock location must be selected by the user in
Android developer settings. The launcher is exported; settings and the service
are not. Review these permissions and device access before field deployment.

### Receiver recovery and fix loss

The receiver retries after 1, 2, 4, 8, then at most 15 seconds. The delay
resets after a connection has lasted at least 10 seconds and its most recent
data line is no more than 10 seconds old. Stopping
the service cancels backoff and closes the connecting or connected socket. TCP
socket connection attempts time out after 10 seconds; system DNS resolution
may take longer and cannot be interrupted by closing the socket.

A connection with no complete data line for more than 10 seconds is closed by a
watchdog checked every 2.5 seconds, then retried with the same backoff. Under
normal scheduling this means closing within 12.5 seconds and starting another
attempt within 27.5 seconds; connecting itself takes additional time. A valid
fix older than 5 seconds is stale: the next one-second check disables the mock
provider and changes the notification to no fix. The last displayed position is
marked stale. If sound alerts are enabled (the default), a loss after a fix
sounds an alarm immediately at that check and every 10 seconds until recovery.
System scheduling, battery restrictions, alarm volume and device audio policy
can affect these timings and audibility.

### Real-device recovery and soak test

Record the app version, tablet and Android version, receiver and firmware,
transport, audio settings, timestamps, observed delays, and pass/fail for each
step. Select Here-ish as the mock location app and use a separate location app
to observe updates. Keep the service running for **at least 30 minutes**; repeat
the following cycles throughout the run for Bluetooth SPP and TCP, including
both abrupt link loss and a connected but silent receiver (e.g. stop NMEA
output without closing the TCP socket). Restore the link after each outage.

1. Establish a valid fix and confirm mock updates and receiver status.
2. Stop data for over 6 seconds. Confirm stale/no-fix indication, disabled mock
   provider, no new mock positions, and audible loss alarm if enabled. Confirm
   the alarm repeats after 10 seconds and does not sound before the first fix.
3. For a silent connection, verify disconnect within 12.5 seconds and a new
   connection attempt within another 15 seconds, allowing for scheduling and
   connection setup. Restore data and confirm fresh fixes and mock updates resume
   without restarting the service.
4. Repeat with short and long outages, failed connection attempts, and a
   receiver reporting no fix while still sending NMEA. Confirm the backoff caps
   at 15 seconds and the alarm stops after fix recovery.
5. Stop the service during backoff and during a connection attempt; verify no
   further attempts or alerts. Restart it and confirm recovery.
6. Run the simulated receiver, stop and restart the service, and verify fixes
   resume. Run `connectedDebugAndroidTest` for the automated simulated and
   silent-TCP service checks. Record actual elapsed time and results; this
   procedure is a test plan, not evidence that a soak has been performed.

For field verification, select Here-ish as the mock location app, connect a receiver,
and open a survey app such as OpenOrienteering Mapper. Compare the visible location
uncertainty ring with the receiver's reported horizontal accuracy for GNSS, DGNSS,
RTK float, and RTK fixed; also verify the app stops receiving updates after loss of
fix. Record the device, Android version, survey app version, receiver and results.
