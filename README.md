# DeskCam

An Android desk clock that can also share its camera with a PC over Wi‑Fi.

## Features
- **Always-on display** toggle, on the clock screen and in Settings. It keeps the screen awake and shows the clock over the lock screen while the app is open. Optional burn-in protection and night dimming.
- **Now playing + synced lyrics:** shows what's playing on your **Windows PC** (Spotify, browsers, most media apps), or what your **Spotify account** is playing on any device (needs Premium). The **Music** face shows the album art, time and progress next to lyrics that scroll in time with the song and fill in **word by word**, over a slowly **moving background** made from the album art's colours. Albums with Apple Music **animated covers** (motion artwork) play them full height beside the lyrics, like the iPhone lock screen. All of these can be turned off in Settings → Music.
  - **Word timings** are real when [NetEase Cloud Music](https://music.163.com)'s public lyrics API has a word-timed ("yrc") version of the song, or LRCLIB has word-timed LRC. Otherwise each line's time is spread across its words.
  - **Animated covers** are found with the public iTunes Search API and the album's public music.apple.com page. The H.264 video (about 5–6 MB at 768×768) is downloaded once, and the 12 most recent are cached. No Apple account is used.
  - Only the song title, artist, album and length are sent to these services. A small chip on every other face shows the current song; tap it to open the Music face. See [Music from your PC](#music-from-your-windows-pc) and [Music setup (Spotify)](#music-setup-spotify).
- **11 iOS StandBy-inspired clock styles:** Music, Lock Screen, Analog (with a calendar widget), Flip, Thin, Rounded, Sunlight, Rings (activity-style, with calendar), Words, World (four city clocks) and Widgets (time card plus calendar or Pomodoro timer). Swipe left or right on the clock, or tap it to show the style picker. Other options: 12/24h, seconds, date, and 9 iOS system accent colours.
- Type is set in [Inter](https://github.com/rsms/inter) and [Nunito](https://github.com/googlefonts/nunito), both under the SIL Open Font License (copies in `app/src/main/assets/licenses/`). Apple's San Francisco font can't be bundled.
- **Built for landscape:** locked to landscape by default (Settings → Orientation → Auto-rotate to change that). In landscape:
  - Navigation is a slim side rail that hides itself on the clock.
  - System bars stay hidden.
  - Camera and Settings use two columns.
- **Camera sharing:** the phone serves an MJPEG stream over HTTP. The **selfie camera is the default**, and you can pick any other camera (back, ultra-wide, telephoto…) even while streaming. Resolutions are 480p, 720p and 1080p, with settings for JPEG quality, mirroring and extra rotation.
- **Pomodoro timer:** focus, short break and long break, with the number of sessions before a long break configurable. It can auto-start the next phase and plays a chime with vibration. It keeps running in the background with a notification.

## Build
Requirements: JDK 17 and the Android SDK (platform 35).
```powershell
.\gradlew.bat assembleDebug            # app\build\outputs\apk\debug\app-debug.apk
.\gradlew.bat assembleRelease          # app\build\outputs\apk\release\app-release.apk (~1.2 MB, debug-signed)
.\gradlew.bat testDebugUnitTest        # Pomodoro engine, NV21 rotation, MJPEG server, LRC/Spotify/LRCLIB parsing, PKCE
adb install -r app\build\outputs\apk\release\app-release.apk
```

## Use the phone as a PC webcam
1. Put the phone and the PC on the same Wi‑Fi. In the **Camera** tab, tap **Share camera with PC**. The app shows something like `http://192.168.1.23:8080`.
2. To check it works, open that address in a browser on the PC.
3. To use it in **OBS Studio**: Sources → **+** → **Browser**.
   - URL: `http://<phone-ip>:8080/obs`
   - Width/Height: the stream resolution, e.g. 1280 × 720
4. Click **Start Virtual Camera** in OBS. Then choose **OBS Virtual Camera** as the webcam in Zoom, Teams, Meet or Discord.

> **Don't use OBS's Media Source** for this stream. It plays the URL through FFmpeg, which buffers network
> input. An MJPEG stream has no timestamps, so FFmpeg plays it at an assumed fixed frame rate, and the delay keeps
> growing. The Browser source shows each frame as it arrives, as a normal browser does.

The phone serves these endpoints: `/` (viewer page), `/obs` (video only, for an OBS Browser source; reconnects by itself),
`/stream` (raw MJPEG), `/snapshot.jpg` (a single frame).

Streaming uses battery only while someone is watching: frames are encoded only when a PC client or the in-app preview is connected. If the picture is sideways, set **Settings → Extra rotation**.

## Music from your Windows PC
The script `pc\deskcam-nowplaying.ps1` reads what Windows shows in its media pop-up (Spotify, Chrome/Edge/Firefox, YouTube, VLC, Apple Music, most media apps). It sends the title, artist, album art and position to the phone over your Wi‑Fi, about once a second when something changes and every 3 s otherwise. It doesn't install anything and needs no Spotify Premium.

1. In DeskCam, open **Settings → Music → Now playing from: Windows PC**. It shows the exact command, with your pairing key, plus a copy button.
2. On the PC, run it from the `DeskCam` folder:
   ```powershell
   powershell -ExecutionPolicy Bypass -File pc\deskcam-nowplaying.ps1 -Key ABC123
   ```
   The script finds the phone on your network by itself. Settings should then show **PC connected**. Stop the script with Ctrl+C.
3. Optional: to start it with Windows, without a window, put a shortcut in `shell:startup` with this target:
   `powershell -WindowStyle Hidden -ExecutionPolicy Bypass -File "C:\path\to\DeskCam\pc\deskcam-nowplaying.ps1" -Key <key>`

Notes:
- **The phone's IP address doesn't matter.** The script finds the phone and looks again whenever it stops answering, for example after a router restart gives it a new address:
  - It sends a small UDP "DESKCAM-FIND <key>" packet to port 8765 as a broadcast, and also to each address on the PC's local networks, since many routers don't pass broadcasts on to Wi‑Fi devices.
  - DeskCam replies with its port only when the key matches.
  - `-Phone <ip[:port]>` still works as an address to try first.
- The phone listens on port **8765** (TCP for updates, UDP for discovery) only while DeskCam is on screen. Updates without the right key are refused, and **New key** in Settings changes the key.
- Use **Windows PowerShell** (`powershell.exe`, built into Windows 10/11), not PowerShell 7 (`pwsh`). Add `-Verbose` to see what the script sends.
- Lyrics are matched by title, artist and length. For browser and YouTube titles such as "Artist - Song (Official Video)", DeskCam tidies the title before searching.

## Music setup (Spotify)
DeskCam reads your Spotify account's playback through the Spotify Web API, so it sees songs playing on any device. You register your own (free) Spotify app once:
1. Go to [developer.spotify.com/dashboard](https://developer.spotify.com/dashboard) → **Create app**. Any name and description; tick **Web API**.
2. Add the redirect URI **`deskcam://spotify-callback`** (Settings → Music has a copy button) and save.
3. Copy the app's **Client ID** into DeskCam's **Settings → Music (Spotify)** and tap **Connect Spotify**. Log in in the browser; it returns to DeskCam and shows *Connected*.

Notes:
- Login uses Authorization Code with PKCE, so there is no client secret. Tokens stay in the app's private storage. **Disconnect** deletes them.
- **Spotify requires the developer app's owner to have an active Premium subscription.** Without it, every request is refused with HTTP 403, and DeskCam shows Spotify's reason on the Music face and in Settings. After Premium is added, it can take a few hours to start working. Apps in development mode also only work for the owner and up to 25 users added under **User Management**.
- DeskCam asks Spotify what's playing only while the app is on screen: every 3 s on the Music face, 8 s elsewhere, 20 s when nothing is playing.
- Lyrics come from [LRCLIB](https://lrclib.net), a free, open, community-run lyrics database. Only the song title, artist, album and length are sent to it. Some songs have no lyrics there, or only lyrics without timings. Those scroll with the song's progress instead.
- Debug builds include a preview hook that shows a sample track without a Spotify login:
  `adb shell am broadcast -n com.homelab.deskcam/.music.PreviewMusicReceiver --es title Imagine --es artist "'John Lennon'" --es album Imagine --el duration 183000 --el progress 40000`

## Notes
- JSON is parsed with Gson's tree API (no reflection). Gson was already in the local Gradle cache.
- The camera uses Camera2 directly and settings use SharedPreferences, so the app has no CameraX or DataStore dependency. This was done because Google's Maven repository returned 404 from this machine during setup.
- `lint.checkReleaseBuilds = false` is set in `app/build.gradle.kts` for the same reason. Remove it once Google Maven can be reached again.
- Video only, no audio.
