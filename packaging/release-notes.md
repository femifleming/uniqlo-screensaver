The UNIQLO SCREENSAVER and UNIQLOCK (seasons 1–6), rebuilt as a native screen saver for macOS and Windows. An unofficial, non-commercial fan project. It is not affiliated with or endorsed by UNIQLO or Fast Retailing.

**Download**
- **Mac:** `UNIQLO-SCREENSAVER-mac.zip` (macOS 13+, Apple Silicon and Intel). Unzip it, right-click *Install UNIQLO SCREENSAVER.command* and choose Open. Or in Terminal:
  `curl -fsSL https://raw.githubusercontent.com/femifleming/uniqlo-screensaver/main/install-mac.sh | bash`
- **Windows:** `UNIQLO-SCREENSAVER-windows.zip` (Windows 10/11, 64-bit). Extract it and double-click *Install.cmd*. Or in PowerShell:
  `irm https://raw.githubusercontent.com/femifleming/uniqlo-screensaver/main/install-windows.ps1 | iex`

- **Kindle Fire HD 7 (3rd gen) / Android 4.4:** `UNIQLO-SCREENSAVER-android.apk`. With the tablet on WiFi, ADB enabled and plugged into a Mac or Linux computer with `adb`:
  `curl -fsSL https://raw.githubusercontent.com/femifleming/uniqlo-screensaver/main/android/kiosk-setup.sh | bash`
  (it installs the app, copies the media onto the tablet and locks it down; see [android/README.md](https://github.com/femifleming/uniqlo-screensaver/blob/main/android/README.md)).

Both zips include the films, music and clock font. The `-lite` Mac zip and the bare `UniqloScreensaver.scr` come without them, for when you build the media yourself with `tools/fetch_media.py`.

The full install steps, settings, uninstall and troubleshooting are in the [README](https://github.com/femifleming/uniqlo-screensaver#readme).

Thanks to [Uniqlock Rewind](https://github.com/MegaJerk/Uniqlock) by MegaJerk and to the [Internet Archive](https://archive.org/details/uniqlock).
