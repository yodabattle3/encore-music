# Encore — music player for Android

Native Kotlin + Jetpack Compose + Media3 (ExoPlayer). No account, no ads, no tracking.

## Where the music comes from
| Source | What it gives you |
| --- | --- |
| **Audius** (open API, no key) | Full-length streaming of free tracks published by independent artists: trending charts, genres, moods, artists, playlists, search |
| **Your phone** | Every MP3/M4A/FLAC/OGG file on the device, browsable by song, album or artist |
| **radio-browser.info** | 40,000+ live internet radio stations |
| **LRCLIB** | Free time-synced lyrics |

Spotify and YouTube Music catalogs can't be streamed by third-party apps under their terms, so they aren't included.

## Features
**From Spotify:** Liked songs, playlists with collage covers, recommended songs inside playlists, follow artists,
shuffle/repeat, queue editing, "Playing from…", downloads for offline, Recap-style listening stats, sleep timer.

**From YouTube Music:** Quick picks, mood chips (Chill, Workout, Focus…), song radio, autoplay when the queue ends,
Up next / Lyrics / Related tabs in the player, player colours from the album art.

**Extras:**
- Synced lyrics for everyone; tap a line to jump there
- Equalizer with device presets, bass boost and loudness boost
- Speed **and** pitch control (nightcore / slowed)
- Fade between songs (0–12 s), skip silence
- Sleep timer that fades out gently, or stops at the end of the song
- Drag-to-reorder queue, swipe the artwork or mini-player to skip
- Internet radio with favourite stations
- Local files, streaming and radio in one library
- Recap at any time (7 days / 30 days / year / all time) with a listening-personality chart
- Pure black (AMOLED) theme and Material You colours
- Resumes your queue and position after a restart
- Lock-screen, notification, Bluetooth and headset controls

## Install on your phone
The built APK is at `app/build/outputs/apk/release/app-release.apk`.

1. Copy the APK to your phone (USB, Google Drive, email…).
2. Open it on the phone and allow "Install unknown apps" for the app you opened it with.
3. Or, with USB debugging on: `adb install app-release.apk`

## Build it yourself
Requires JDK 17+ and the Android SDK (platform 36, build-tools 35).

```
gradlew assembleRelease     # signed with the debug key, ready to install
gradlew assembleDebug
```

## Project layout
```
app/src/main/java/com/encore/music/
  data/       Audius, LRCLIB, radio and MediaStore clients; library storage; downloads; recommendations
  playback/   PlaybackService (Media3 session), PlayerConnection (UI controller), effects, sleep timer
  ui/         Compose screens, player, theme and shared components
```
