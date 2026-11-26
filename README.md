# Here-ish

Here-ish is an Android app that provides the accuracy of external GNSS device with the RTK correction data for
the Android users requiring such high accuracy. Unfortunetely no longer actively maintained
[Bluetooth GNSS](https://github.com/ykasidit/bluetooth_gnss) has been an important inspiration for this app.

The main use case is field surveying/mapping, i.e. slow moving surveyee on terrain requiring high accuracy.
This app therefore tends to be particularly usefull for orienteering mappers, with apps like
[OpenOrienteering Mapper](https://www.openorienteering.org/apps/mapper/).

## Key Features

* Classic Bluetooth SPP/RFCOM support. The device needs to paired before conenction. Bluetooth Low Enervy (BLE) is not supported.
* Minimum Android version is 7.0 (API 24), verified also with Android 15 (API 35), likely works also with never Androids but may require additional tweaks
* NTRIP v1/v2 support, with or without TLS
* Support for primary and failover NTRIP casters (tested with RTK2GO)
* Show mountpoint's distance from current location (if known) and lists mountoints ordered by distance
* Automatically re-selects next closest mountpoint on mountont failure, eventually selects (reliable) failover caster (e.g. provided by national land survey agency)
* Supports sending periodic location updates to base-station (usefull e.g. with VRS's)
* Support for receiving NMEA sentences via TCP connection
* Supprt simulated NMEA sentenses (for testing and demonstrating)
* Support Android mock location, i.e. the accurate positions are provided to other apps through Android's location service (as usual)
* Audio indication of lost or degraded GNSS fix
* Summary view & notifications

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
screen shows the state and a button for the system dialog.

1. Tap the battery warning on the main screen (or **Settings > System > Allow background running**) and accept (any Android 6+ device).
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

Mock locations use fresh PUBX or GST horizontal and vertical accuracy estimates when
available. Otherwise, horizontal accuracy is estimated as HDOP × 3 m, bounded to
0.001–100 m, or defaults to 5 m when HDOP is unavailable. Vertical accuracy is
omitted when unavailable and on Android versions before API 26. These fallback
values are estimates, not survey-grade uncertainty measurements.

For field verification, select Here-ish as the mock location app, connect a receiver,
and open a survey app such as OpenOrienteering Mapper. Compare the visible location
uncertainty ring with the receiver's reported horizontal accuracy for GNSS, DGNSS,
RTK float, and RTK fixed; also verify the app stops receiving updates after loss of
fix. Record the device, Android version, survey app version, receiver and results.
