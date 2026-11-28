# UNIQLO SCREENSAVER on a Kindle Fire tablet

This folder turns an old **Kindle Fire HD 7** into a dedicated UNIQLO SCREENSAVER display: plug it in,
and it plays UNIQLOCK, UNIQLO CALENDAR and UNIQLO WAKE UP forever, and nothing else.

It is a native Android 4.4 app (a port of the Mac/Windows screen saver in this repository) plus a script
that locks the tablet down. **No root and nothing flashed**: one command undoes it all.

> Same rules as the rest of this repository: an unofficial, non-commercial fan project, not affiliated with
> UNIQLO or Fast Retailing. See the main [README](../README.md).

**Tested on:** Kindle Fire HD 7, 3rd generation (2013, model KFSOWI), Fire OS 4.5.5.3 (Android 4.4.3).
It should install on other Android 4.4+ tablets too, but the lock-down was built for and checked on this one.

## What it does

- **Always shuffles** through the channels, a new one every 3 minutes, like the screen saver:
  - **UNIQLOCK, seasons 1–6**: the 10-second clock/dance cycle, the colour wipe every second, night hours
    with glowing digits, hour films with chimes, season 4's little clock and reflection, season 3's germs
    in the hour's colour, music every minute in step with the clock.
  - **UNIQLO CALENDAR**: films from around Japan, the calendar side panel and the original music.
  - **UNIQLO WAKE UP**: the weather film and jingle for **today's real weather**, with a big clock.
- **A big 12-hour clock** with AM/PM (twice the original's size, to read across a room on a 7" screen).
- **Over WiFi**: the time comes from the network, WAKE UP shows the weather where you are, and the calendar
  shows your city. Without WiFi it still runs (random weather like the original, the timezone's city).
- **One setting, brightness**: press and hold anywhere on the screen, then slide. The slider hides itself.
- **Sound** plays on the speaker at the level you set with the tablet's volume buttons. While headphones are
  plugged in it plays **only** through the headphones.
- **Locked down**: it starts by itself, keeps the screen on while plugged in, ignores Back, closes the
  notification shade if someone pulls it down, and comes straight back if anything else gets in front.

## Install

You need the tablet, its USB cable and a computer (Mac or Linux; on Windows use WSL or Git Bash).

1. **On the tablet, join WiFi** (Settings > Wireless). Do this first: Settings are out of reach afterwards.
2. **Turn on ADB on the tablet:** Settings > Device Options > **Developer Options** > **Enable ADB** > On.
   If there is no Developer Options entry, tap **Serial Number** seven times first.
3. **Install adb on the computer:**
   - Mac: `brew install --cask android-platform-tools`
   - Linux: `sudo apt install adb` (or your distribution's `android-tools` package)
4. **Plug the tablet in.** It asks *Allow USB debugging?*: tick **Always allow from this computer** and tap **OK**.
5. **Run this on the computer:**
   ```sh
   curl -fsSL https://raw.githubusercontent.com/femifleming/uniqlo-screensaver/main/android/kiosk-setup.sh | bash
   ```
   It downloads the app and the films/music (about 750 MB), copies them onto the tablet (a few minutes over
   USB), sets the tablet up and starts the screen saver.

Then **keep the tablet plugged in**: it runs with the screen always on.

From a clone of this repository you can run `android/kiosk-setup.sh` instead. It uses the repository's
`media/` folder if you have one (or `~/Library/Application Support/UNIQLO SCREENSAVER/media`), and builds the
app from source if the Android SDK is installed (see below). Options: `--apk FILE`, `--media DIR`, `--build`,
`--no-media`, `--force-media`.

## Using it

- **Brightness:** press and hold anywhere for a second, then slide. It's remembered.
- **Volume:** the tablet's volume buttons. Plug in headphones to hear it only there.
- **After a power cut or restart:** the tablet comes up on Amazon's lock screen. **Swipe it up once** and the
  screen saver starts by itself. (While it stays plugged in, the lock screen never comes back.)
- **Change WiFi later:** with the tablet connected to the computer,
  ```sh
  adb shell am force-stop com.femi.uniqlo && adb shell am start -a android.settings.WIFI_SETTINGS
  ```
  join the new network, then `adb shell am start -n com.femi.uniqlo/.MainActivity`.

## Uninstall

```sh
curl -fsSL https://raw.githubusercontent.com/femifleming/uniqlo-screensaver/main/android/kiosk-undo.sh | bash
```

This removes the app and restores the tablet's settings. Add `-s -- --wipe-media` after `bash` to also delete
the films from the tablet (`/sdcard/uqmedia`). A factory reset also returns the tablet to stock.

## What it can't do (without rooting the tablet)

Fire OS keeps a few things out of an app's reach, and this project deliberately doesn't root or flash it:

- **Amazon's lock screen** can't be turned off. It never appears while the tablet is plugged in, but after a
  restart you swipe it once.
- **Home can't be replaced.** Fire OS ignores a third-party Home app. If someone reaches the Home button
  (it only shows after a swipe in from the edge), Amazon's Home chooser shows for about 5 seconds before the
  screen saver takes over again.
- **The notification shade** can be pulled down for a moment; the app closes it again within about 2 seconds.
- **Video is the original 960×540.** That's the highest quality the films exist in; nothing is re-encoded.

## Troubleshooting

- **`No tablet on adb`:** check the cable (some are charge-only), that *Enable ADB* is on, and accept the
  prompt on the tablet. `adb devices` should list it as `device`, not `unauthorized`.
- **Black screen with a clock but no films:** the media isn't on the tablet. Run the setup again with
  `--force-media`.
- **It shows the weather/city of the wrong place:** the location comes from your internet connection's
  address, so a VPN moves it.
- **Something looks wrong:** the self-test plays every film and opens every sound, and writes the result
  to the tablet:
  ```sh
  adb shell am force-stop com.femi.uniqlo
  adb shell am start -n com.femi.uniqlo/.MainActivity --ez selftest true --ez kiosk false
  # about 10 minutes later:
  adb shell cat /sdcard/uqmedia/selftest.txt | head -1
  ```

## Build from source

The app is plain Java against the Android 4.4 framework: no Gradle, no AndroidX. `build.sh` calls the SDK
tools directly.

You need the Android SDK command-line tools with `build-tools;34.0.0`, `build-tools;30.0.3` (for `dx`) and
`platforms;android-19`, plus a JDK 17:

```sh
brew install --cask android-commandlinetools temurin@17        # Mac
sdkmanager --sdk_root="$HOME/Library/Android/sdk" "build-tools;34.0.0" "build-tools;30.0.3" "platforms;android-19"
android/build.sh                                               # -> android/build/app.apk
```

`build.sh` makes a local signing key (`android/debug.keystore`, not in git) the first time. Keep it: an
installed copy can only be updated by an APK signed with the same key (the setup script otherwise
uninstalls the old copy first).

### Test hooks

```sh
adb shell am start -n com.femi.uniqlo/.MainActivity \
  --ei channel N      # 1–6 UNIQLOCK season, 101 CALENDAR, 102 WAKE UP (default: shuffle)
  --ei offset SEC     # shift the UNIQLOCK clock, e.g. to see an hour film or the night hours
  --es clip NAME      # play this dance clip next (e.g. 5sec75 for a season 3 germ clip)
  --ei segment SEC    # shuffle faster
  --ez selftest true  # play every film + open every sound -> /sdcard/uqmedia/selftest.txt
  --ez kiosk false    # don't block the edges or come back to the front (for testing over adb)
  --ez perflog true   # log draw times and dropped frames
```

### How it is put together

| | |
|---|---|
| `Engine.java` | UNIQLOCK: the clock, wipes, dance clips, hour films, night hours, music (port of `src/Uniqlock.swift`) |
| `Films.java` | UNIQLO CALENDAR and WAKE UP: playlists, music, captions, the side panel, the wake-up clock |
| `Stage.java` | SHUFFLE PLAY across the channels |
| `UQRenderer.java` | one OpenGL ES 2.0 surface: clock, video, wipes (scissor masks), the germ shader, overlays |
| `ClockBitmap.java` | the clock digits as an alpha stencil the GPU colours |
| `VideoTexture.java` / `Audio.java` / `MediaThread.java` | the single video decoder, the music, and the thread all media calls run on |
| `Net.java` | location + timezone (ip-api.com) and the current weather (Open-Meteo), over plain HTTP |
| `MainActivity.java` | the kiosk: full screen, brightness, edge blockers, come-back, boot start |
| `UQData.java` | season rules and colours, and the `uniqlock.json` playlist |
| `SelfTest.java` | the play-everything test |

### Notes on this hardware

- The tablet's OMAP4 chip decodes **one** H.264 stream at a time, so the engine uses a single player. A
  clip loaded in advance is played up to its first frame and held there, because on Android 4.4 a player
  that was never started shows nothing.
- The previous player is detached from the video surface before it is released. Otherwise the next one
  can find the surface "already connected" and play without a picture.
- Every media call runs on its own thread with a watchdog. If Fire OS's media server ever hangs, the app
  restarts itself instead of freezing.
- The screen is redrawn only when something changes (a new video frame, the clock's tick, a wipe or fade in
  progress) rather than 60 times a second: at 60 fps the PowerVR SGX544 was saturated and dropped frames.
  The clock isn't drawn while a full-screen clip covers it.
- Nothing large is uploaded to the GPU every second, and nothing is allocated per frame or per tick (Dalvik's
  garbage collector pauses every thread, video included): the clock is one small reused alpha stencil coloured
  by a shader, and the overlays upload only what changed.
- `d8` from build-tools 34 crashes on this code (anonymous classes that implement nested interfaces), so
  `build.sh` uses the older `dx`. `javac` compiles against the Android 4.4 boot class path, because Java 9+
  class libraries add method signatures that don't exist on Android 4.4.
