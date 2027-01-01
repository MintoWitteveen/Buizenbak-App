# Buizenbak app

An Android app that shows whether Oomsjaak's Buizenbak is on, for how long, the total runtime of its tubes and pickup element, the log and how full its memory is. It reads this over Wi-Fi from the board described in [Buizenbak-Monitor](https://github.com/MintoWitteveen/Buizenbak-Monitor).

## What it does

- The same information as the web page of the board, updated every second while the app is on the screen
- **Download log**: saves the whole log on the phone
- **Usage per day**: the same bar graph as on the web page of the board, of the last week, month or year
- **Config**: the same as the config page of the board, with the same password: the settings, the Wi-Fi networks (also searching for them), starting a new log and downloading the previous one. The app doesn't store the password
- A warning when the memory for the log is almost full
- **Show a demo**: a button that appears when the app can't reach the board. It shows a board that only exists in the app, with real logs moved to the present, so you can try every screen. Changes are forgotten when the demo stops. The photo is the last one that the app got from a real board, or else `app/src/main/assets/demo/buizenbak.jpg`; that file is not in this repository, and the app works without it
- **Address**: the app connects to `buizenbak-monitor.local`. Tap the address to use an IP address when the phone can't find that name, or to connect to another board

The phone must be on the same network as the board. The connection is plain http, so the password travels over that network unencrypted, as with the web page.

## Building

You need Android Studio with the Android 37.0 SDK. The app runs on Android 8 and newer.

Open this folder in Android Studio, connect a phone with USB debugging turned on and press **Run**. Or on the command line, with `JAVA_HOME` set to the `jbr` folder of Android Studio:

```
./gradlew assembleDebug testDebugUnitTest
```

The app is then in `app/build/outputs/apk/debug/app-debug.apk`.

### Release build

The APK files on the [releases page](https://github.com/MintoWitteveen/Buizenbak-App/releases) are signed with a key that is not in this repository. `make-key.ps1` makes such a key, once, in the folder `key`, and asks for a password. Git ignores that folder, so `git clean -x` deletes it. Keep a copy of the key and the password: without them a new version can't be installed over an old one. Then:

```
./gradlew assembleRelease
```

The app is then in `app/build/outputs/apk/release/app-release.apk`. A debug build and a release build can't be installed over each other.

## Code

All in `app/src/main/java/nl/buizenbak/monitor`:

| File | Contents |
|---|---|
| `Model.kt` | the data, and reading the log lines (tested in `ModelTest.kt`) |
| `Usage.kt` | adding up the usage per day (tested in `UsageTest.kt`) |
| `BoardClient.kt` | the http requests, and finding the board by its `.local` name |
| `DemoBoard.kt`, `assets/demo` | the board of the demo and its logs (tested in `DemoTest.kt`) |
| `MonitorViewModel.kt` | when to ask what, the settings and the download; the standard address of the board |
| `MonitorScreen.kt`, `UsageScreen.kt`, `ConfigScreen.kt` | the three screens |

When the log format or the answers of the board change in Buizenbak-Monitor, change `Model.kt`, `Usage.kt`, `DemoBoard.kt` and `MonitorViewModel.kt` too.
