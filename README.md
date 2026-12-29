# TuneWrist

Control YouTube Music on an Android phone from a Wear OS 3+ watch. The phone plays; the watch is a remote.

- Player with volume buttons, a seek screen and buttons you choose
- Library, playlists and queue
- Tile and watch face complications: TuneWrist cover, TuneWrist song, TuneWrist play
- Colours and backgrounds in the settings

## Install

No computer needed. Install `WatchPooperMusicUnlimited.apk` from the Releases page on the phone and open it.

1. "Set up this phone": turn on Wireless debugging in Developer options, tap "Pair device with pairing code" and type the code into the notification. The app sets its own permissions and turns Wireless debugging off.
2. "Install on the watch": turn on ADB debugging and Wireless debugging on the watch, tap "Pair new device" and type the code into the app. The watch app is inside the phone app.

Playlists need a Morphe build of YouTube Music with the "Android Auto third-party apps" patch.

`TuneWrist-watch.apk` is the watch app alone, for installing it by hand.
## How it works

- `phone/` browses YouTube Music through its media browser service, the same way Android Auto does, and mirrors the player to the watch: `/state`, `/art` and `/icons` as data items, plus a `/now` message while the watch app is open.
- `wear/` keeps the last state and lists in files, so everything starts from there and refreshes afterwards.
- Both apps need the same application id and signing key.

## Build

`gradlew :phone:assembleRelease :wear:assembleRelease`, with `tunewrist.signing=<path to signing.properties>` in `~/.gradle/gradle.properties`.

## Test without a watch

Debug builds have adb-only receivers: `DebugReceiver` (phone) runs any watch command and dumps the state; `ReplayReceiver` (watch) replays that dump on an emulator.
