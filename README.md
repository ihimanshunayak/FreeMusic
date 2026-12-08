<div align="center">

<img src="app/src/main/ic_launcher-playstore.png" alt="Free Music icon" width="160" />

# FreeMusic

### Your music. Your way.

An open-source Android music player with background playback, lyrics, a local library and artwork-driven colors.

[**Get FreeMusic for Android**](https://freemusic-android.dustypheasant16.chatgpt.site/download.html) · [**Explore the app**](https://freemusic-android.dustypheasant16.chatgpt.site/) · [Release notes](https://github.com/ihimanshunayak/FreeMusic/releases/latest)

Android 8.0 or newer · GPLv3 · Windows development build available

[हिन्दी में पढ़ें](README.hi.md)

</div>

> [!IMPORTANT]
> Free Music is not affiliated with, endorsed by, or connected to YouTube or Google in any way. Use it at your own discretion.

---

## See FreeMusic

<table>
  <tr>
    <td><img src="docs/marketing/discover.jpg" alt="FreeMusic discovery screen with albums and music recommendations" width="260" /></td>
    <td><img src="docs/marketing/player.jpg" alt="FreeMusic player with album artwork and playback controls" width="260" /></td>
    <td><img src="docs/marketing/lyrics.jpg" alt="FreeMusic synchronized lyrics screen" width="260" /></td>
  </tr>
</table>

Interface previews may show development builds. [See more screenshots](https://freemusic-android.dustypheasant16.chatgpt.site/#screens) and check the [current release notes](https://github.com/ihimanshunayak/FreeMusic/releases/latest) for shipped features.

## Platforms

| Platform | Status | Where |
| --- | --- | --- |
| **Android** | Stable | Install the signed APK from [Releases](https://github.com/ihimanshunayak/FreeMusic/releases) |
| **Windows** | New | See [desktop/README.md](desktop/README.md) — `.\gradlew.bat :desktop:run` |

<details>
<summary>Developer notes: Android and Windows architecture</summary>

Both platforms share the same data layer: the YouTube Music client
(InnerTubeX), the stream extractor (NewPipeExtractor) and the script engine
(Rhino) are plain JVM libraries, so search, stream resolution and metadata behave
identically on either. Only the UI toolkit and the audio backend differ —
Jetpack Compose and ExoPlayer on Android, Compose Fluent UI (the Kotlin port of
WinUI 3's design system) and libVLC on Windows.

</details>

---

## Features

### Playback
- **Search, browse and play** tracks, artists, albums and playlists from available sources.
- **Hi-Res lossless audio** - FLAC/ALAC from a configured module source, with YouTube Music as fallback.
- **Gapless playback with true crossfade**, adjustable 0-12s.
- **Automix [Beta]** - DJ-style transitions with beat-matching and tempo-stretching.
- **Offline downloads** - save tracks with embedded metadata.
- **Local music library** integration.
- **Background playback** via a proper foreground media session.

### Experience
- **Animated album canvas** - motion artwork on the now-playing screen.
- **Word-synced lyrics** - word/syllable-level highlighting from multiple sources.
- **Dynamic, artwork-driven theming** - Material palette extracted from album art.
- **Frosted-glass UI** - Telegram-style translucent bars via Haze, Material 3 theming.

### Connectivity & Accounts
- **Sign in with your Google account** for personalized content.
- **Discord Rich Presence** - in-app login, live track/artist/album and progress.
- **Scrobbling** to Last.fm and ListenBrainz.
- **Pluggable sources** - add, edit, test and health-check module sources.

### Controls & Tweaks
- **Per-network audio quality** - separate quality ceilings for Wi-Fi and mobile data.
- **Playback speed control** (0.5x-2.0x) and **skip silence**.
- **Sleep timer** - fixed presets or "stop after this track".
- **Built-in equalizer** - Dynamic tone pad, seven-band manual EQ, presets, and balance; open it from Settings or the player’s audio output panel. System equalizer access is also available.
- **Stats for nerds** - codec, bit depth, sample rate, and more on the now-playing screen.

---

## Download

Compare file sizes and get step-by-step help in the [Android download and installation guide](https://freemusic-android.dustypheasant16.chatgpt.site/download.html) · [हिन्दी गाइड](https://freemusic-android.dustypheasant16.chatgpt.site/download-hi.html).

**[Download the universal Android APK](https://github.com/ihimanshunayak/FreeMusic/releases/latest/download/app-prod-universal-release.apk)** if you are unsure which architecture your device uses. Requires Android 8.0 or newer.

| APK | Choose this for |
| --- | --- |
| [Universal](https://github.com/ihimanshunayak/FreeMusic/releases/latest/download/app-prod-universal-release.apk) | All supported architectures in one APK |
| [ARM64](https://github.com/ihimanshunayak/FreeMusic/releases/latest/download/app-prod-arm64-v8a-release.apk) | Most recent Android phones and tablets |
| [ARMv7](https://github.com/ihimanshunayak/FreeMusic/releases/latest/download/app-prod-armeabi-v7a-release.apk) | Older 32-bit ARM devices |
| [x86_64](https://github.com/ihimanshunayak/FreeMusic/releases/latest/download/app-prod-x86_64-release.apk) | Compatible Intel devices and emulators |

1. Download the APK on your Android device.
2. Open the downloaded file. If Android asks, allow installs from the browser or file manager you are using.
3. Complete Android’s installation prompts and open FreeMusic.

[Release notes and all files](https://github.com/ihimanshunayak/FreeMusic/releases/latest) · [SHA-256 checksums](https://github.com/ihimanshunayak/FreeMusic/releases/latest/download/SHA256SUMS.txt)

Installing an update? Use the same app variant and signing source to keep Android’s update compatibility.

Looking for what has already been built and shipped? See the [Project Status & Work Summary](docs/PROJECT_STATUS.md) — every delivered feature, the release history, the test coverage and the build runbook.

---

## Contributing

Contributions to Free Music are welcome. Please read the [Contributing Guide](CONTRIBUTING.md) and the [Code of Conduct](CODE_OF_CONDUCT.md) before opening a Pull Request.

[**Contributing Guide**](CONTRIBUTING.md) - [**Code of Conduct**](CODE_OF_CONDUCT.md) - [**Maintainers**](MAINTAINERS.md) - [**Additional Docs**](ADDITIONAL.md)

---

## Disclaimer & Legal Notice

Free Music is an independent, community-driven third-party audio player and client. It is **not** associated with Google LLC, YouTube Music, Deezer, Telegram, or any of their parent companies.

* **No Media Hosting:** Free Music does not host, upload, or store copyrighted music files. It operates strictly as an interface to scan local device storage or stream media directly from public, public-facing, or user-authenticated APIs.
* **Fair Use & API Usage:** This software is created solely for personal research, educational, and fair-use purposes. The user is entirely responsible for ensuring their usage aligns with their local copyright laws and the YouTube Terms of Service.
* **No Ad-Blocking Guarantee:** While Free Music focuses on providing a clean listening environment, it does not guarantee permanent bypasses or modifications of commercial third-party platform conditions.
* **Copyleft:** Free Music is free software under the GPLv3. The license does not let anyone forbid others from selling or redistributing copies, but any distribution must come with the Corresponding Source under the same license.

---

## Attribution

Free Music is a rebranded fork of **BitChord**, an open-source YouTube Music
client by Kushagra Singh. It stands on the work of that original project and of
every upstream project BitChord itself builds on - Orchard, NewPipeExtractor,
InnerTubeX, Media3 and ONNX Runtime among others.

Their copyright notices and license terms remain in the source tree exactly as
they were and are not affected by this rebrand. Per GPLv3, redistributions of
Free Music must keep those notices intact. See [LICENSE](LICENSE).

---

## License

Licensed under the **GNU General Public License v3.0 (GPLv3)**. See the [LICENSE](LICENSE) file for details.

---

<div align="center">

Maintained by [Himanshu Nayak](https://github.com/ihimanshunayak)

</div>
