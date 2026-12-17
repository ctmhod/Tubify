<p align="center"><img src="docs/icon.png" width="128" alt="Tubify app icon"></p>

<h1 align="center">Tubify</h1>

A minimal YouTube client for Android. No ads, no Shorts, no suggestions, no comments. Just YouTube.

Tubify is a small WebView app: one APK of well under 1 MB that works on every Android 10+ device (arm64, 32-bit ARM and x86 alike), because it has no native code.

## Screenshots

| Home | Settings | About |
| --- | --- | --- |
| <img src="docs/screenshots/01-home.png" width="240" alt="Tubify home"> | <img src="docs/screenshots/02-settings.png" width="240" alt="Tubify settings: ad blocking, playback, interface"> | <img src="docs/screenshots/03-about.png" width="240" alt="Tubify About section"> |
| **Home, dark** | **Settings, dark** | |
| <img src="docs/screenshots/04-home-dark.png" width="240" alt="Tubify home in dark theme"> | <img src="docs/screenshots/05-settings-dark.png" width="240" alt="Tubify settings in dark theme"> | |

## Features

- Ad blocking (built-in request blocking plus an ad cleaner)
- Gear button in the YouTube header with instant toggles:
  - Ad blocking
  - Hide Shorts (including the bottom-nav Shorts tab)
  - Hide suggestions / related feed
  - Hide comments
- Theme: follows the system by default, or force dark/light in the settings sheet
- Black launch screen with the Tubify icon while the app starts
- One About section in settings: check for updates, source code, issue reporting and developer contact
- Built-in error log appears when Android Developer options are on
- In-app updater: check for updates from the settings sheet and install the new APK in place
- Dark, app-like (PWA) feel
- Themed launcher icon (adaptive + monochrome)
- Signed with the permanent Tubify release key, so updates install over old versions

## Install

Requires Android 10 (API 29) or newer.

1. Open [Releases](https://github.com/ctmhod/Tubify/releases) and pick the latest version.
2. Download **[Tubify.apk](https://github.com/ctmhod/Tubify/releases/latest/download/Tubify.apk)**. It is the only APK on each release, it is always named `Tubify.apk`, and it works on every device.
3. Open the APK and allow "install unknown apps" when Android asks.

Coming from an older Tubify (Full or Lite) build? The GeckoView "Full" builds and the per-processor and universal APKs are gone. Install the new APK once by hand; from then on the in-app updater keeps it current. The old Full app (`com.tubify.app`) is a separate install and can be uninstalled.

### "App not installed"?

- **Uninstall the old version first.** Older test builds were signed with a different key, so Android won't update over them. Your settings reset; nothing else is lost.
- **Don't downgrade.** Uninstall first if you must go back to an older version.

## Notes

- Tubify is a web wrapper around [m.youtube.com](https://m.youtube.com). Using it is subject to the [YouTube Terms of Service](https://www.youtube.com/t/terms).
- Tubify is not affiliated with, sponsored or endorsed by YouTube or Google. "YouTube" is a trademark of Google LLC.
- Tubify depends on the system WebView and needs a WebView provider (Chrome) installed.
- Sponsor skipping uses segment data from [SponsorBlock](https://sponsor.ajay.app) by Ajay Ramachandran, licensed [CC BY-NC-SA 4.0](https://creativecommons.org/licenses/by-nc-sa/4.0/).

## Build

Every release is smoke-tested on an Android 10 (API 29) emulator in CI before publishing: install, launch, crash check, screenshot, ad cleaner check.

Releases are built by GitHub Actions (`.github/workflows/release.yml`) straight from this source tree and signed with the Tubify release key stored in CI secrets. `.github/workflows/test.yml` builds a debug APK and checks that it launches on an Android emulator, with a screenshot as evidence.

## License

Tubify is free software licensed under the [MIT License](LICENSE).
