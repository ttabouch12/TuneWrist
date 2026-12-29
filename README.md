# TuneWrist

Control YouTube Music on an Android phone from a Wear OS 3+ watch. The phone plays; the watch is a remote.

- Player with volume buttons, a seek screen and buttons you choose
- Library, playlists and queue
- Tile and watch face complications: TuneWrist cover, TuneWrist song, TuneWrist play
- Colours and backgrounds in the settings

## Install

Both APKs are on the Releases page. The phone app has no icon.

    adb -s PHONE install TuneWrist-phone.apk
    adb -s PHONE shell am start -n io.github.ttabouch12.tunewrist/.SetupActivity
    adb -s WATCH install TuneWrist-watch.apk
    adb -s WATCH shell cmd package compile -m speed -f io.github.ttabouch12.tunewrist

The last line is optional: it makes the watch app fast at once instead of after a night on the charger.

Playlists need a Morphe build of YouTube Music with the "Android Auto third-party apps" patch.
Notification access on the phone is optional. It is only for noticing music while the watch app is closed (watch face, tile, auto-open).

## How it works

- `phone/` browses YouTube Music through its media browser service, the same way Android Auto does, and mirrors the player to the watch: `/state`, `/art` and `/icons` as data items, plus a `/now` message while the watch app is open.
- `wear/` keeps the last state and lists in files, so everything starts from there and refreshes afterwards.
- Both apps need the same application id and signing key.

## Build

`gradlew :phone:assembleRelease :wear:assembleRelease`, with `tunewrist.signing=<path to signing.properties>` in `~/.gradle/gradle.properties`.

## Test without a watch

Debug builds have adb-only receivers: `DebugReceiver` (phone) runs any watch command and dumps the state; `ReplayReceiver` (watch) replays that dump on an emulator.
