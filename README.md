# here-ish

A Java Android starter app with a user-controlled foreground service. The service
reads NMEA 0183 sentences from a pluggable `NmeaSource`; for now this is a
simulated receiver (a walker moving north-east from Helsinki, GGA + RMC at
1 Hz). The latest fix is shown in the app and in the notification. Bluetooth
## Receiver

Under **Receiver settings** choose where NMEA comes from: the built-in
simulated receiver (default), NMEA over TCP (e.g. `socat`/`gpsfake` on a PC, for
testing without hardware), or a paired Bluetooth SPP receiver. The link
reconnects with backoff, and RTCM corrections from NTRIP are written back to
the same link. The Bluetooth transport has not been tried on real hardware yet. If a receiver
won't connect, turn off "Secure Bluetooth connection" in Settings.

## Accuracy (u-blox ZED-F9P)

The reported location accuracy comes from the receiver when possible: `$PUBX,00`
(hAcc/vAcc) or `GST` (std-dev lat/lon/alt), otherwise HDOP x 3 m. HDOP, VDOP, PDOP
and fix quality (RTK fixed/float, DGNSS) are parsed from `GGA`/`GSA`/`PUBX,00`.
The main screen shows satellites in view (`GSV`: GPS, GLONASS, Galileo, BeiDou) as
used/in-view counts per constellation (`GSA`) and a five-level signal summary
(average SNR of the used satellites: poor <25, weak <32, fair <38, good <43, excellent dB-Hz). The simulated
receiver cycles through GNSS, DGNSS, RTK float and RTK fixed to exercise this.
In u-center, enable `NMEA-GGA`, `RMC`, `GST`, `GSA`, `GSV` and `PUBX,00` output on the
port you connect to (1 Hz is plenty for walking). Values older than 3 s relative
to the fix are ignored.

## Settings

All settings (receiver, NTRIP, alerts, system shortcuts) are on one **Settings** screen
and are saved together with **Save**. They are read when the service starts, so the
Settings button is disabled while the service runs.

## Reliability

- **Silent link:** if the receiver connection stays open but sends nothing for 10 s,
  it is closed and reopened with backoff (status "Disconnected: No data ...").
- **Stale fix:** if no valid fix arrives for 5 s (receiver lost its fix, link down),
  the main screen warns with the age of the last fix, the notification says
  "No fix from the receiver", and the mock GPS provider is disabled so other apps
  don't keep trusting the last position. It is enabled again on the next fix.

## Keeping it running

While the service runs it holds a partial wake lock and a Wi-Fi lock, and it is
restarted by the system if the process is killed. Android and device makers still
stop background apps to save battery, and **only the user can allow this**; the main
screen shows the state and a button for the system dialog.

1. Tap the battery warning on the main screen (or **Settings > System > Allow background running**) and accept (any Android 6+ device).
2. Settings > Apps > here-ish > Battery: choose **Unrestricted** if offered.
3. **Samsung (One UI):** Settings > Battery (Device care) > Background usage limits:
   turn off *Put unused apps to sleep* and add here-ish to *Never sleeping apps*.
4. Other makers (Xiaomi, Huawei, OnePlus, ...) have similar "autostart" or "app
   launch" lists; see https://dontkillmyapp.com for the steps per device.
5. Keep the app in the foreground notification; do not swipe it away from recents
   on devices that kill the task when you do.

If the system stops the app anyway, the stale-fix warning shows the age of the last fix.

## Sound alerts

A short tone plays when the fix type degrades (RTK fixed > RTK float > DGNSS > GNSS;
at most once per 5 s). When the fix is lost (no valid fix for 5 s) a loud alarm tone
plays on the alarm stream, repeating every 10 s until a fix returns. Recovery is
silent. Switch it off under **Settings > Alerts** (applies when the service is next started).

## Status notification

While another app (e.g. OpenOrienteering Mapper) fills the screen, swipe down to see
the notification: fix type, accuracy and satellite count on the first line; expand it
for hAcc/vAcc, HDOP, satellites per constellation, signal level and NTRIP state with
the RTCM byte count. The status-bar icon shows the fix type (solid = RTK fixed,
ring = RTK float/DGNSS, dot = GNSS, warning = no fix). It is hidden on the lock screen.

## NTRIP

Enter the caster, mountpoint and credentials under **Settings > NTRIP** and enable
it; it applies when the service starts. The client supports NTRIP Rev1 and
Rev2, optional TLS, reconnects with backoff, and sends the current GGA sentence
to the caster every 10 s (for VRS mountpoints). The status is shown in the app.
The RTCM stream is forwarded to the selected receiver. Settings, including the password, are stored in the
app's private preferences without extra encryption.

## Mock locations

The service publishes each fix to Android as a mock `gps` location, so other
apps on the tablet see it. One-time device setup: enable Developer options and
choose here-ish under **Select mock location app** (the app has a shortcut
button), grant the location permission, then start the service. The app shows
whether mock publishing is active. The foreground service type is now
`location`.

Unit tests for the NMEA parser run with `./gradlew testDebugUnitTest`.

## Device support

The intended devices are the **Samsung Galaxy Tab Active2** and **Galaxy Tab
Active4 Pro** (not the Galaxy Watch Active2). The app supports Android 7.0
(API 24) and later. The Active2 ships with Android 7.1 and the Active4 Pro with
Android 12. Actual device testing is still needed.

## Build and install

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

Open here-ish and tap **Start service** to start it, then **Stop service** to
stop it. Android 13 and later request notification permission; if denied, the
service can still run, but its notification may only appear in Android's
foreground-service task manager. The placeholder uses the Android 14+
`specialUse` foreground-service type; a production implementation must choose
and justify the appropriate service type and permissions for its actual work,
including any Google Play policy requirements.

The Android GitHub Actions workflow also builds the debug APK and publishes it
as an artifact.
## Testing

- `./gradlew testDebugUnitTest createDebugUnitTestCoverageReport`: JUnit tests plus a
  JaCoCo report in `app/build/reports/coverage/test/debug` (also a CI artifact).
- `./gradlew lintDebug`: Android lint (report only for now; CI artifact).
- `./gradlew connectedDebugAndroidTest`: a smoke test that runs the real service on
  the simulated receiver; CI runs it on an Android 7.1 (API 25) emulator, the oldest
  supported tablet (Galaxy Tab Active2).
