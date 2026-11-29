# Tubify

<p align="center">
  <img src="docs/icon.png" width="128" alt="Tubify icon">
</p>

A minimal YouTube client for Android in two flavors. No ads, no Shorts, no suggestions, no comments. Just YouTube.

## Two variants

| | **Tubify** (Full) | **Tubify Lite** |
|---|---|---|
| Engine | GeckoView (real Firefox engine) | Android WebView |
| Ad blocking | uBlock Origin, installed from addons.mozilla.org on first run | Built-in request blocking (weaker, no filter lists) |
| Size | Large (includes the Firefox engine) | Very small |
| Google sign-in | Works | Works |
| Good for | Daily use | The lightest possible YouTube |

## Features

- Ad blocking (uBlock Origin in Full, built-in blocking in Lite)
- Gear button in the YouTube header with instant toggles:
  - Ad blocking
  - Hide Shorts (including the bottom-nav Shorts tab)
  - Hide suggestions / related feed
  - Hide comments
- Theme: follows the system by default, or force dark/light in the settings sheet
- Black launch screen with the Tubify icon while the app starts
- One About section in settings: check for updates, source code, issue reporting and developer contact
- Built-in error log (with diagnostics in Full: tweaks extension state, app bridge, uBlock Origin state) appears when Android Developer options are on
- In-app updater: check for updates from the settings sheet and install the new APK in place
- Dark, app-like (PWA) feel
- Themed launcher icon (adaptive + monochrome)
- Signed with the permanent Tubify release key, so updates install over old versions

## Install

Requires Android 10 (API 29) or newer.

1. Open [Releases](https://github.com/ctmhod/Tubify/releases) and pick the latest version.
2. Download the right APK (the universal files come first on the release page; Tubify Lite is one all-device APK):
   - **Tubify-Lite-vX.Y.Z.apk** - the tiny WebView build; one file that works on every device (it has no native code)
   - **Tubify-vX.Y.Z-all-universal.apk** - Full build, works on every device; large (GeckoView inside)
   - **Tubify-vX.Y.Z-arm64-v8a.apk** - Full build for most phones from the last years (much smaller than universal)
   - **Tubify-vX.Y.Z-armeabi-v7a.apk** - Full build for older 32-bit phones
   - **Tubify-vX.Y.Z-x86.apk** and **Tubify-vX.Y.Z-x86_64.apk** - Full build for x86 devices and emulators
3. Open the APK and allow "install unknown apps" when Android asks.
4. Full version: on first run, uBlock Origin installs itself from addons.mozilla.org and the page reloads once. Tap the gear in the YouTube header to set your tweaks.

### "App not installed"?

- **Uninstall the old version first.** Older test builds were signed with a different key, so Android won't update over them. Your settings reset; nothing else is lost.
- **Use the build made for your phone.** The all-universal APK works on every device. If it won't install, pick the one for your CPU: arm64-v8a for most phones, armeabi-v7a for older 32-bit phones, x86 or x86_64 for emulators and x86 devices.
- **Don't downgrade.** Uninstall first if you must go back to an older version.

## Notes

- Tubify is a web wrapper around [m.youtube.com](https://m.youtube.com) with extensions. Using it is subject to the [YouTube Terms of Service](https://www.youtube.com/t/terms).
- Tubify is not affiliated with, sponsored or endorsed by YouTube or Google. "YouTube" is a trademark of Google LLC.
- Tubify Lite depends on the system WebView and needs a WebView provider (Chrome) installed; its Google sign-in and ad blocking are less reliable by design.
- Sponsor skipping uses segment data from [SponsorBlock](https://sponsor.ajay.app) by Ajay Ramachandran, licensed [CC BY-NC-SA 4.0](https://creativecommons.org/licenses/by-nc-sa/4.0/).

## Build

Every release is smoke-tested on an Android 10 (API 29) emulator in CI before publishing: install, launch, crash check, screenshot.

Releases are built by GitHub Actions (`.github/workflows/release.yml`) straight from this source tree and signed with the Tubify release key stored in CI secrets. Old-release icon refreshes use `.github/workflows/reicon.yml`, which swaps icon pixels inside the published APKs and re-signs them with the same key, without deleting or recreating any release.
