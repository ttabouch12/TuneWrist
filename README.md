<p align="center"><img src="docs/screenshots/banner.png" alt="TuneWrist: YouTube Music on your wrist" width="100%"></p>

<p align="center">
  <a href="https://github.com/ttabouch12/TuneWrist/releases/latest"><b>Download</b></a> ·
  <a href="#install">Install</a> ·
  <a href="#screenshots">Screenshots</a> ·
  <a href="#problems">Problems</a>
</p>

# TuneWrist

A Wear OS remote for YouTube Music. The music plays on your phone; the watch shows what is playing, controls it and opens your playlists.

On the phone the app is called **Watch Pooper Music Unlimited**. The watch app is called **TuneWrist**.

## What it is for

The standard media controls on a watch can pause, skip and change the volume. That is all. The official YouTube Music watch app wants Premium.

TuneWrist works with the YouTube Music that is already running on your phone. It gives you your playlists, library, seek bar, like, shuffle and repeat on the watch, plus a tile and watch face items.

It does not play music on the watch itself, and it does not download anything.

## Features

- **Player**: previous, next, play and pause on the album cover. Volume buttons that you can hold; the cover fills up to the level.
- **Seek**: tap the time, then slide a big bar, or jump 10 seconds.
- **Library**: playlists, albums, songs, artists, podcasts and last played. Lists are saved on the watch, so they open at once.
- **Queue**: see it and jump to a song, when YouTube Music shares it.
- **Your buttons**: choose, remove and reorder up to 4: Library, Queue, Settings, Shuffle, Repeat, Like, Dislike.
- **Your look**: 10 colours or the colour of the album cover, a separate seek bar colour, 4 backgrounds.
- **Tile**: title, previous, play/pause, next.
- **Watch face**: album cover, song title and a play/pause button.
- **When music starts**: do nothing, show an icon on the watch face, or open the player.
- **No computer needed**: the phone app sets its own permissions and installs the watch app over Wi-Fi.

## Screenshots

| Player | Volume | Seek | Library |
|:---:|:---:|:---:|:---:|
| <img src="docs/screenshots/player.png" width="190" alt="Player"> | <img src="docs/screenshots/volume.png" width="190" alt="Volume level on the cover"> | <img src="docs/screenshots/seek.png" width="190" alt="Seek bar"> | <img src="docs/screenshots/library.png" width="190" alt="Library"> |
| **Playlists** | **Tile** | **Watch face** | **Album cover theme** |
| <img src="docs/screenshots/playlists.png" width="190" alt="Playlists"> | <img src="docs/screenshots/tile.png" width="190" alt="Tile"> | <img src="docs/screenshots/face.png" width="190" alt="Watch face with cover, song and pause button"> | <img src="docs/screenshots/theme.png" width="190" alt="Player with colours from the cover"> |
| **Settings** | **Buttons** | **Colours** | |
| <img src="docs/screenshots/settings.png" width="190" alt="Settings"> | <img src="docs/screenshots/buttons.png" width="190" alt="Button editor"> | <img src="docs/screenshots/colours.png" width="190" alt="Colour list"> | |

| Phone: setup | Phone: install on the watch |
|:---:|:---:|
| <img src="docs/screenshots/phone-setup.png" width="280" alt="Phone setup screen"> | <img src="docs/screenshots/phone-install.png" width="280" alt="Screen that installs the watch app"> |

Taken on emulators. The songs and playlists are invented.

## What you need

- A phone with Android 10 or newer. The setup button needs Android 11 or newer; on Android 10 set the permissions by hand.
- A watch with Wear OS 3 or newer, paired with that phone.
- YouTube Music patched with [Morphe](https://github.com/MorpheApp/morphe-patches) v2.8.0 or newer, with the **Android Auto third-party apps** patch on. Without it, YouTube Music refuses to show its library to other apps. With it, any app on the phone can browse your YouTube Music library.

## Install

1. Download `WatchPooperMusicUnlimited.apk` from the [latest release](https://github.com/ttabouch12/TuneWrist/releases/latest), install it on the phone and open it.
2. **Set up this phone**: turn on Wireless debugging in Developer options and tap "Pair device with pairing code". Type the code into the app's notification. The app sets its permissions and turns Wireless debugging off.
3. **Install on the watch**: put both on the same Wi-Fi. On the watch, turn on ADB debugging and Wireless debugging in Developer options, tap "Pair new device" and type the code into the phone app.
4. Turn both debugging options off on the watch.
5. Tap "Check again" in the phone app. Every line should show ✓.

To update, install the new phone app, turn the watch's debugging on again and repeat step 3. The code can stay empty.

`TuneWrist-watch.apk` is the watch app alone, for installing it by hand.

### Watch face and tile

- **Watch face**: hold the watch face, edit it, and pick **TuneWrist cover**, **TuneWrist song** or **TuneWrist play** for a slot. Replace "Media controls" if it is there.
- **Tile**: add **TuneWrist** in the tile list.

## How it works

```mermaid
flowchart LR
    YTM[YouTube Music] <-->|media browser, media session| P[Phone app]
    P <-->|Wear OS Data Layer| W[Watch app]
    W --> T[Tile]
    W --> F[Watch face]
```

The phone app connects to YouTube Music the way Android Auto does. It sends the watch a small state (title, position, buttons), and the cover separately, so a slow picture never delays the title. While the watch app is open, updates go out live. When it is closed, only real changes are sent.

## Permissions and privacy

- **Notification access** (optional): Android asks for it before an app may see another app's player. TuneWrist does not read notifications. It is only needed for the watch face, tile and auto-open while the watch app is closed.
- **Background use**: lets music start while the phone is locked.
- **Internet**: only for Wireless debugging with this phone and your watch.
- There are no accounts, ads or analytics, and no server.
- The app keeps its own ADB key in private storage. To revoke it, use "Revoke USB debugging authorizations" or forget the paired device in Wireless debugging.

## Problems

| Problem | Try this |
|---|---|
| "Refused the connection" | Update Morphe's patches and patch YouTube Music again with **Android Auto third-party apps** on. |
| The app doesn't find the watch | Check that both are on the same Wi-Fi, then use "Watch not found? Type its address". |
| "Phone not connected" on the watch | Check Bluetooth, then open the phone app and tap "Check again". |
| The queue is empty | Some YouTube Music versions don't share it (seen with 9.35.54). |
| The tile is late after a change on the phone | Wear OS refreshes a tile only about every 20 seconds, unless you tap it. |
| Shuffle, Repeat, Like or Dislike is missing | YouTube Music decides per song which of them it offers. |

## Build

```
gradlew :phone:assembleRelease :wear:assembleRelease
```

Set `tunewrist.signing=<path to signing.properties>` in `~/.gradle/gradle.properties`, with `storeFile`, `storePassword`, `keyAlias` and `keyPassword` in that file. Both apps need the same application id and the same key, or they can't talk to each other. The phone APK contains the watch APK.

| Folder | What is in it |
|---|---|
| `phone/` | Talks to YouTube Music, mirrors the player to the watch, does the setup |
| `wear/` | Watch app, tile and watch face items (Compose for Wear OS) |
| `docs/screenshots/` | Pictures for this page |

To test without a watch, debug builds have receivers that only adb can reach: `DebugReceiver` on the phone runs any watch command and dumps the state, `ReplayReceiver` on the watch replays it or shows invented songs (`--ez demo true`).

## Credits

- [Morphe](https://github.com/MorpheApp/morphe-patches), whose patch makes the library available
- [libadb-android](https://github.com/MuntashirAkon/libadb-android) for ADB inside the app
- [Conscrypt](https://github.com/google/conscrypt) for the secure connection
- [Shizuku](https://github.com/RikkaApps/Shizuku) for the idea of pairing through a notification

TuneWrist is not made, approved or supported by Google, YouTube, Mobvoi or Morphe. YouTube Music and Wear OS are trademarks of Google LLC.

## ☕ Support

TuneWrist is free and always will be. If you like it, you can buy me a coffee. It's completely optional: stars, bug reports and pull requests help just as much. Donations are for my work on TuneWrist, not for YouTube Music or Morphe.

<p>
  <a href="https://ko-fi.com/ttabouch12"><img src="https://ko-fi.com/img/githubbutton_sm.svg" alt="Support me on Ko-fi" height="36"></a>
  <a href="https://github.com/ttabouch12/simbridge/blob/main/docs/donate.md#binance"><img src="https://raw.githubusercontent.com/ttabouch12/simbridge/main/docs/images/donate/binance.svg" alt="Support me on Binance" height="36"></a>
  <a href="https://github.com/ttabouch12/simbridge/blob/main/docs/donate.md#monero"><img src="https://raw.githubusercontent.com/ttabouch12/simbridge/main/docs/images/donate/monero.svg" alt="Support me with Monero" height="36"></a>
</p>
