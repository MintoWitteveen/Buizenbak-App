# Buizenbak app

An Android app that shows whether Oomsjaak's Buizenbak is on, for how long, the total runtime of its tubes and pickup element, and the log. It reads this over Wi-Fi from the board described in [Buizenbak-Monitor](https://github.com/MintoWitteveen/Buizenbak-Monitor).

## What it does

- A tab for each of the two boards (`buizenbak.local` and `buizenbakmwi.local`)
- The same information as the web page of the board, updated every second while the app is on the screen
- **Download log**: saves the whole log on the phone
- **Config**: changes the settings of the board, with the password of its config page. The app doesn't store the password
- **Address**: tap it to use an IP address when the phone can't find the `.local` name

The phone must be on the same network as the board. The connection is plain http, so the password travels over that network unencrypted, as with the web page.

## Building

You need Android Studio with the Android 37.0 SDK. The app runs on Android 8 and newer.

Open this folder in Android Studio, connect a phone with USB debugging turned on and press **Run**. Or on the command line, with `JAVA_HOME` set to the `jbr` folder of Android Studio:

```
./gradlew assembleDebug testDebugUnitTest
```

The app is then in `app/build/outputs/apk/debug/app-debug.apk`.

## Code

All in `app/src/main/java/nl/buizenbak/monitor`:

| File | Contents |
|---|---|
| `Model.kt` | the data, and reading the log lines (tested in `ModelTest.kt`) |
| `BoardClient.kt` | the http requests, and finding the board by its `.local` name |
| `MonitorViewModel.kt` | when to ask what, the settings and the download; the names and addresses of the boards |
| `MonitorScreen.kt`, `ConfigScreen.kt` | the two screens |

When the log format or the answers of the board change in Buizenbak-Monitor, change `Model.kt` and `MonitorViewModel.kt` too.
