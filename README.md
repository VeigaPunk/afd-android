# afd for Android

Share a video to afd and it saves it to your Downloads. Works with X, Instagram, TikTok, the other sites yt-dlp knows, most pages with a video on them, and direct links.

**[Download the APK](https://github.com/VeigaPunk/afd-android/releases/latest/download/afd.apk)** · Android 10 or newer, 64-bit ARM · 25 MB

![afd](docs/showcase/card-en.png)

## Use it

1. In X, your browser or any other app, press **Share** on the video and pick **afd**.
2. The download starts by itself. You can go back to what you were doing; a notification shows the progress.
3. The video is in your **Downloads** folder. Tap it in afd to play it, or share it on.

You can also copy a link and press **Paste** in afd, or choose afd under **Open with** where an app offers it.

Four buttons pick what you get: 1080p (the start setting), 720p, the best there is, or only the audio. Videos come as MP4, with H.264 and AAC where the site has them, because every phone and chat app plays those.

## Good to know

- Some videos need an account: private posts, age-restricted ones, some of Instagram. afd has no login, so it can't get those, and says so.
- Copy-protected (DRM) video, such as Netflix, can't be saved. Live streams can be saved once they have ended.
- From a post or page with several videos, afd takes up to ten.
- Video sites change often. afd looks for a newer [yt-dlp](https://github.com/yt-dlp/yt-dlp) on PyPI once a day after a download, and right away when a site stops working. The file is checked against PyPI's checksum and has to start before it replaces the old one.
- No account, no ads, no analytics, no server of ours. afd talks to the site of the video and to PyPI.
- Save what you have the right to save.

## What is inside

| Part | What it is |
|---|---|
| The app | Plain Java in [`app/src/main/java`](app/src/main/java/dev/veigapunk/afd), no AndroidX and no other library |
| [yt-dlp](https://github.com/yt-dlp/yt-dlp) 2026.12.12 | Finds and fetches the video |
| Python 3.12 and [QuickJS](https://bellard.org/quickjs/) | Run yt-dlp, and the scripts some sites need. Android builds from [youtubedl-android](https://github.com/yausername/youtubedl-android) 0.18.1 |
| [FFmpeg](https://ffmpeg.org) 8.1.2 | Joins picture and sound. Built here with only the parts that takes: 12 MB instead of 78 |

## Build it

You need the Android SDK (platform 36, build tools 36.0.0), NDK 29, a JDK 17 or newer, Gradle 8.14 and Python 3.12. `tools/ffmpeg.sh` builds FFmpeg from source, `tools/runtime.py` fetches the rest, pinned by checksum.

```sh
export ANDROID_HOME=… ANDROID_NDK=… KEYSTORE=release.p12 KEYSTORE_PASSWORD_FILE=password
tools/build.sh             # phones
tools/build.sh x86_64      # emulators
```

## Licences

afd is under the [GPL 3.0](LICENSE), like youtubedl-android. yt-dlp is in the public domain, FFmpeg is built under the LGPL 2.1, Python is under the PSF licence, QuickJS is MIT. afd is not affiliated with any of the sites it works with.
