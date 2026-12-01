# Encore — music player for Android

Native Kotlin + Jetpack Compose + Media3 (ExoPlayer). No account, no ads, no tracking.

## Where the music comes from
| Source | What it gives you |
| --- | --- |
| **Audius** (open API, no key) | Full-length streaming of free tracks published by independent artists: trending charts, genres, moods, artists, playlists, search |
| **Your phone** | Every MP3/M4A/FLAC/OGG file on the device, browsable by song, album or artist |
| **radio-browser.info** | 40,000+ live internet radio stations |
| **LRCLIB** | Free time-synced lyrics |

### Spotify and YouTube Music
Encore never pulls audio out of Spotify or YouTube (their terms forbid it). Instead:

- **Spotify connection** (Library → Spotify): sign in with your own free Spotify developer Client ID, then browse your
  playlists, liked songs and Spotify search inside Encore. Tapping a song plays it in the official Spotify app, which
  Encore controls like a remote (needs Spotify Premium). The now-playing card shows synced lyrics for what Spotify is playing.
  Setup: create an app at developer.spotify.com/dashboard, add the redirect URI `encore-music://spotify-callback`,
  tick "Web API", and paste the Client ID into Encore.
- **YouTube Music connection** (Library → YouTube Music): sign in with Google (you approve a short code at
  google.com/device) to see your YouTube Music playlists and liked songs, search YouTube Music, open songs in the
  YouTube Music app, and import them into Encore. Uses the official YouTube Data API with read-only access; needs a free
  Google Cloud "TVs and Limited Input devices" OAuth client (the app walks you through it). With notification access
  allowed, Encore also shows synced lyrics and play/skip controls for whatever the YouTube Music app is playing.
- **Playlist import** (Library → Import a playlist): paste a Spotify or YouTube Music playlist link, or a plain list of
  songs. Encore matches each song to your phone's files or a free Audius track and saves the playlist. Songs not found
  are listed. YouTube links work when signed in to YouTube Music (private playlists too), or with a free YouTube Data API
  v3 key for public playlists (Settings → YouTube API key).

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

## Updates
Every push to `main` builds the app and publishes a GitHub Release named `build-<number>`. Encore checks for a newer
release when it opens (Settings → Updates), downloads it and opens Android's installer; you confirm with one tap.
The updater reads releases anonymously, so **the repository must be public** for it to see them.

## Support prompt
An occasional "Enjoying Encore?" popup (after 5 opens and 3 days, then at most every 30 days) links to your donation
pages. Users can tap "Don't ask again" or turn it off in Settings. Add your links in
`app/src/main/java/com/encore/music/data/Support.kt` (`LINKS`); while that list is empty the popup stays hidden.

## Install on your phone
Download `encore.apk` from the newest release on the repo's Releases page (or the "Encore-apk" artifact of a build run).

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
