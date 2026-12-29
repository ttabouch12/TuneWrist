# TuneWrist

Control YouTube Music on an Android phone from a Wear OS 3+ watch: player, library, volume, seek, like/shuffle/repeat, a tile, and an icon or auto-open when music starts. The phone plays; the watch is a remote.

## How it works

- `phone/` browses YouTube Music through its media browser service, the same way Android Auto does, and mirrors the player state to the watch.
- `wear/` is the watch app. Both apps need the same application id and signing key.
- Playlists need a Morphe build of YouTube Music with the "Android Auto third-party apps" patch.

## Build

`gradlew :phone:assembleRelease :wear:assembleRelease`

## Test without a watch

Debug builds have adb-only receivers: `DebugReceiver` (phone) runs any watch command and dumps the state; `ReplayReceiver` (watch) replays that dump on an emulator.
