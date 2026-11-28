# UNIQLO SCREENSAVER (fan rebuild)

A native rebuild of the old Flash **UNIQLO SCREENSAVER** and **UNIQLOCK** for today's computers: a macOS screen saver (`.saver`) and a Windows screen saver (`.scr`). There is also an Android version that turns an old Kindle Fire tablet into a dedicated UNIQLO SCREENSAVER display (see [below](#on-a-kindle-fire-tablet)).

It shuffles through the channels of the original line-up:

- **UNIQLOCK, seasons 1 to 6.** Every 10 seconds the clock and a 5-second dance clip take turns. The clock wipes between the hour's colour and white every second. In the night hours it stops and the digits glow. On the hour a film plays with its chime. The music changes every minute in step with the clock. Season 3's "germs" take the hour's colour, and season 4 shows its little clock (and its reflection at night) under the hour films.
- **UNIQLO CALENDAR.** Films from around Japan, with the calendar side panel and the original background music (VOL.01 to VOL.08).
- **UNIQLO WAKE UP.** A wake-up film with today's weather jingle and a big clock.

Every few minutes it switches to another channel (SHUFFLE PLAY). There's one setting: sound on or off.

> **Unofficial fan project.** This is a non-commercial fan rebuild and preservation project. It is **not affiliated with, endorsed by or connected to UNIQLO Co., Ltd. or Fast Retailing Co., Ltd.** UNIQLO, UNIQLOCK and the UNIQLO logo are trademarks of their owners. The films, music, sounds and the UNIQLO typeface in the downloads belong to their copyright holders. They are shared here only to preserve a piece of internet history that can't run any more since Flash was retired. Nothing here is for sale. If you are a rights holder and want something taken down, please [open an issue](https://github.com/femifleming/uniqlo-screensaver/issues).

## Install on a Mac

macOS 13 Ventura or newer, Apple Silicon or Intel.

**The quick way.** Open Terminal and paste this. It downloads the latest release (about 750 MB) and installs it:

```sh
curl -fsSL https://raw.githubusercontent.com/femifleming/uniqlo-screensaver/main/install-mac.sh | bash
```

Then open **System Settings > Screen Saver** and choose **UNIQLO SCREENSAVER** (it's under *Other*).

**With Homebrew:**

```sh
brew tap femifleming/tap
brew trust --tap femifleming/tap      # Homebrew 7 and newer
brew install --cask femifleming/tap/uniqlo-screensaver
```

**By hand:**

1. Download `UNIQLO-SCREENSAVER-mac.zip` from the [latest release](https://github.com/femifleming/uniqlo-screensaver/releases/latest) and unzip it.
2. Right-click **Install UNIQLO SCREENSAVER.command** and choose **Open**, then **Open** again. Or copy `UNIQLO SCREENSAVER.saver` into `~/Library/Screen Savers` yourself.
3. The screen saver is signed ad hoc, not notarised by Apple. If macOS says it "can't be opened" or "is damaged", run this once in Terminal:
   ```sh
   /usr/bin/xattr -dr com.apple.quarantine ~/Library/Screen\ Savers/UNIQLO\ SCREENSAVER.saver
   ```
4. Choose it in **System Settings > Screen Saver**.

## Install on Windows

Windows 10 or 11, 64-bit.

**The quick way.** Open PowerShell and paste this. It downloads the latest release (about 800 MB), installs it for your user account and opens the Screen Saver Settings:

```powershell
irm https://raw.githubusercontent.com/femifleming/uniqlo-screensaver/main/install-windows.ps1 | iex
```

**By hand:**

1. Download `UNIQLO-SCREENSAVER-windows.zip` from the [latest release](https://github.com/femifleming/uniqlo-screensaver/releases/latest). Right-click it, choose **Extract All**, and open the folder.
2. Double-click **Install.cmd**. It copies the screen saver and its `media` folder to `%LOCALAPPDATA%\UNIQLO SCREENSAVER`, makes it your screen saver and opens the settings.
   - If SmartScreen says "Windows protected your PC", click **More info > Run anyway**. The program isn't code-signed.
   - Without the installer: copy `UniqloScreensaver.scr` and the `media` folder together to any folder you like (they must stay side by side). Then right-click `UniqloScreensaver.scr` and choose **Install**.
3. To change it later, go to **Settings > Personalization > Lock screen > Screen saver**. On Windows 10 you can also search the Start menu for "screen saver".

To have it listed in the Screen Saver dropdown for every user, run the installer as administrator with `-SystemWide`. That also copies the `.scr` into `C:\Windows\System32`.

## On a Kindle Fire tablet

The [`android/`](android/) folder turns a **Kindle Fire HD 7** (3rd generation, 2013, Fire OS 4) into a display that runs UNIQLO SCREENSAVER and nothing else: always on, shuffling through every channel, with the real weather and time over WiFi, a 12-hour clock, one setting (brightness) and sound on the speaker or only in headphones when they're plugged in. No root, and one command undoes it.

With the tablet on WiFi, **Enable ADB** turned on (Settings > Device Options > Developer Options) and plugged into a Mac or Linux computer that has `adb` (`brew install --cask android-platform-tools`), run:

```sh
curl -fsSL https://raw.githubusercontent.com/femifleming/uniqlo-screensaver/main/android/kiosk-setup.sh | bash
```

It downloads the app (`UNIQLO-SCREENSAVER-android.apk` in the release) and the media, copies them onto the tablet and starts it. Full instructions, the limits Fire OS sets, uninstalling and building from source are in [android/README.md](android/README.md).

## Settings

- **Sound.** On the Mac: System Settings > Screen Saver > UNIQLO SCREENSAVER > **Options…** > *Play music and sounds*. On Windows: the **Settings…** button in the Screen Saver dialog. The small preview is always silent. On Windows with several monitors, the music plays on the main screen only.
- **Volume.** The sound plays through your system's default output and follows its volume and mute. When the computer is muted or turned all the way down, the screen saver is silent too. It plays a little below the system level and never louder.
- **Which channels play.** It shuffles through every channel that is installed. To play only some UNIQLOCK seasons, build the media yourself with `--seasons` (see *Build from source*). It then plays UNIQLOCK alone, because CALENDAR and WAKE UP have no public source.
- **How long until it starts.** That is your system setting: System Settings > Lock Screen on the Mac, or *Wait* in the Windows Screen Saver dialog.

## Uninstall

**Mac:**

```sh
curl -fsSL https://raw.githubusercontent.com/femifleming/uniqlo-screensaver/main/install-mac.sh | bash -s -- --uninstall
```

or delete `~/Library/Screen Savers/UNIQLO SCREENSAVER.saver` (and `~/Library/Application Support/UNIQLO SCREENSAVER`, if you built media yourself). With Homebrew: `brew uninstall --cask uniqlo-screensaver`.

**Windows:** run `.\install-windows.ps1 -Uninstall` from the unzipped folder. Or choose another screen saver and delete `%LOCALAPPDATA%\UNIQLO SCREENSAVER`.

## Troubleshooting

- **Mac: it doesn't appear in System Settings.** Check that `~/Library/Screen Savers/UNIQLO SCREENSAVER.saver` exists, then quit and reopen System Settings. If it shows but stays black, run the `xattr` command above, then run `killall legacyScreenSaver` once.
- **Mac: an old version keeps running after an update.** macOS keeps screen savers loaded. Run `killall legacyScreenSaver`, or log out and back in.
- **"No media found".** You have the `-lite` download or the bare `.scr`, which come without the films. Install the full zip, or build the media yourself (below).
- **Windows: black picture, no video.** The films are H.264 MP4, played by Windows' own Media Foundation. On "N" editions of Windows, install the *Media Feature Pack* (Settings > Apps > Optional features).
- **Windows: no sound.** Check the sound setting above and that the main monitor's audio device is on.
- **Windows: the .scr won't start.** Right-click it, choose Properties, and tick **Unblock** if it's there. The installer does this for you.

## Build from source

**macOS screen saver** (Xcode command line tools):

```sh
./build.sh saver          # -> build/UNIQLO SCREENSAVER.saver
```

If a `media/` folder sits next to `build.sh`, it is copied into the bundle. If not, the screen saver reads `~/Library/Application Support/UNIQLO SCREENSAVER/media`. `./build.sh` with no arguments also builds the desktop player app (`src/App.swift`).

**Windows screen saver** (.NET 8 SDK; Windows is needed to run it, but any OS can build it):

```sh
dotnet run --project windows/Uniqlock.Tests          # schedule tests: a simulated day for each season
dotnet publish windows/UniqloScreensaver -c Release -r win-x64 --self-contained -p:PublishSingleFile=true -o out
# rename out/UniqloScreensaver.exe to UniqloScreensaver.scr
```

Season 3's germ colouring needs `windows/UniqloScreensaver/GermEffect.ps`, compiled from `GermEffect.fx` with `fxc /T ps_2_0 /E main` (Windows SDK). CI does this. Without it, the germs stay black.

**The media, from its public sources** (Python 3 and ffmpeg; numpy for the season 3 germs):

```sh
python3 tools/fetch_media.py                       # all six seasons, about 850 MB of downloads
python3 tools/fetch_media.py --seasons 1,2,6       # only some seasons
```

This downloads the original Flash files from the Internet Archive's [`uniqlock`](https://archive.org/details/uniqlock) item and converts them (`tools/convert_ia.py`). It fills the clips that item lacks from [Uniqlock Rewind](https://github.com/MegaJerk/Uniqlock) (`tools/fill_from_rewind.py`), makes the season 3 germ mattes (`tools/germ_matte.py`) and fetches the clock font. The result goes to `~/Library/Application Support/UNIQLO SCREENSAVER/media` on the Mac, or to `%LOCALAPPDATA%\UNIQLO SCREENSAVER\media` on Windows. UNIQLO CALENDAR, WAKE UP and their music came from the original 2013 screen saver installer, so this path doesn't rebuild them.

### How it is put together

| | |
|---|---|
| `src/Uniqlock.swift` | UNIQLOCK on macOS: clock, wipes, clips, hour films, music |
| `src/UniqloStage.swift` | the channels, CALENDAR / WAKE UP, shuffle, where the media lives |
| `src/Saver.swift` | the `ScreenSaverView` and its Options sheet |
| `windows/Uniqlock.Core` | the UNIQLOCK schedule ported to C# (no UI), plus the playlists and screen saver arguments |
| `windows/UniqloScreensaver` | the WPF screen saver: `/s`, `/p <hwnd>`, `/c`, multi-monitor, settings in `HKCU\Software\UNIQLO SCREENSAVER` |
| `windows/Uniqlock.Tests` | runs each season through a simulated day and checks every second against the rules |
| `android/` | the Kindle Fire / Android 4.4 port: the same engine in Java + OpenGL ES, and the kiosk scripts ([README](android/README.md)) |
| `tools/` | the media pipeline (above) |
| `media/uniqlock/uniqlock.json` | the playlist: per season `day`, `night`, `midnight`, `hour` (hour → film), `germ` |

The timings, colours and night hours follow Uniqlock Rewind, MegaJerk's frame-accurate web remake of the original.

## Credits

- **UNIQLOCK** and the **UNIQLO SCREENSAVER** were made for UNIQLO (2007–2013). All of their content belongs to UNIQLO / Fast Retailing and its creators.
- **[Uniqlock Rewind](https://github.com/MegaJerk/Uniqlock)** by MegaJerk: the reference for how the clock behaves, and the source of the clips the archive lacks and of the clock font.
- **[The Internet Archive](https://archive.org/details/uniqlock)**, and whoever saved the original Flash UNIQLOCK there.

The code in this repository (Swift, C#, Python, scripts) is under the MIT license (see `LICENSE`). The license does not cover the UNIQLO media or font in the release downloads.

What was asked for along the way is in [REQUESTS.md](REQUESTS.md).
