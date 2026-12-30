# Dropflow

**Powered by CyberDL** · Android 10+ · ARM64 · [GPL-3.0-only](LICENSE)

> **About this fork.** gooner-dl (package `com.kilometrecode.goonerdl`) is a personal fork of [Dropflow by nab240100](https://github.com/nab240100/Dropflow), maintained at [kilometrecode/Dropflow](https://github.com/kilometrecode/Dropflow). It is sideloaded only and is not published on Google Play or the App Store. Builds from this fork are signed with a different key from the original, so they install as a separate app alongside the original Dropflow. See [Credits](#credits) for the projects it is built on.

Dropflow is an independent Android app for [Cyberdrop-DL](https://github.com/Cyberdrop-DL/cyberdrop-dl). Share links from other apps, review them together and start a batch when you’re ready. The APK includes Python and the download engine. No Termux setup is required.

[Get the latest release](https://github.com/kilometrecode/Dropflow/releases/latest) · [Build from source](BUILDING.md) · [Upstream engine revision](engine/revision)

Original Dropflow release signing certificate (SHA-256). This fork's own releases will list their own certificate.

`f586f1e7ddf50aa3264b3bfb405c8cc7e47886655a59c9fd90a147b1b33e0ede`

## Get started

1. Download the signed APK from **Releases** and open it on an ARM64 Android phone. If prompted, allow installation from the app you used to open the APK.
2. Paste HTTPS links into Dropflow, one per line, or choose **Add to download list** in Android’s share menu.
3. Pick a download profile and tap **Start downloads** for the queue or **Download** for pasted links.
4. Open completed files from **History** or find them under **Downloads/CDL** after the batch finishes.

If you previously installed a debug build, Android may reject a release signed with another key. Uninstalling clears the private queue, settings and duplicate records. Save anything you need before switching builds.

## What to expect

- **Share now, download later.** The queue accepts up to 100 distinct links and survives restarts. Notifications show counts only. Tap a notification to review the queue. Sharing alone never starts a transfer.
- **Track individual files.** See bytes written and a progress bar for each active file. Hosts that omit the total size get an indeterminate bar. Six recent completions stay on the home screen.
- **Control server load.** Choose Standard, Large album or Gentle. Under **Settings → Advanced** you can change parallel files, per-domain limits, scrape request rates, delays and attempts. Respect the host’s limits and retry instructions.
- **Check for updates manually.** The button in Settings contacts GitHub for Dropflow and PyPI for Cyberdrop-DL. Engine upgrades ship inside a new APK. No background update checks run.

## Recover a download

Tap **Pause** to keep a batch for later or **Cancel** to stop fetching files and save finished downloads. Dropflow keeps a private record of the active links and limits until the batch ends. Links shared during that time stay queued. **Settings → Advanced** lets you clear unused partial files once the batch is closed.

Automatic recovery is on by default. Dropflow waits for connectivity and retries recognized temporary errors up to five times with increasing delays. Rate-limit retries start at five minutes. You can change the limit, disable automatic recovery or restrict resumes to Wi-Fi in **Settings → Advanced**. Wi-Fi only applies to resumed transfers, including manual resumes.

If Android stops the process, Dropflow tries to recover when Android restarts the service or you reopen the app. After reboot, open Dropflow and tap **Resume**. Allow notifications for reminders. Storage errors and Android time limits can also require manual intervention. Recovery may revisit album pages. The host and protocol determine whether a partial file can continue from its previous byte position.

## Responsible use

You are responsible for what you download and share. Only download material you have a legal right to access and copy. Respect copyright, privacy and applicable law. Dropflow does not grant permission to use third-party content.

## Media tools

Dropflow uses code from [FFmpeg](https://ffmpeg.org/) under the [GNU LGPL 2.1 or later](https://www.gnu.org/licenses/old-licenses/lgpl-2.1.html). Cyberdrop-DL downloads supported streams, including HLS segments. The bundled FFmpeg and FFprobe tools inspect and combine local files without re-encoding. No separate installation is required.

See **Settings → Open-source licences** for offline notices, or get the [FFmpeg 8.1.4 source archive](https://github.com/nab240100/Dropflow/releases/download/v0.6.0/ffmpeg-8.1.4.tar.xz) and [build script](engine/ffmpeg.sh).

## Limitations

Dropflow is experimental. Some streams use unsupported formats or require authentication, a browser or DRM. Dropflow does not provide login settings, browser automation, transcoding or DRM support. Downloads use private staging until the batch finishes. Leave space for the batch and an extra copy of its largest file.

History lists exported files that still exist. The engine separately tracks previously downloaded URLs and can skip a file even after you delete it. App-private logs may contain sensitive URLs. Remove them before sharing logs.

## Credits

This app is built on the work of these projects. Each keeps its own licence.

- [Cyberdrop-DL](https://github.com/Cyberdrop-DL/cyberdrop-dl), the download engine, by the Cyberdrop-DL contributors (GPL-3.0).
- [Dropflow](https://github.com/nab240100/Dropflow) by nab240100, the Android app this fork starts from (GPL-3.0).
- [Python](https://www.python.org/) and [Chaquopy](https://chaquo.com/chaquopy/) for running Python on Android.
- [FFmpeg](https://ffmpeg.org/) for local media tools (LGPL 2.1 or later).

## Support

This fork has no ads. Donations are optional. When a donation link is set as the `DONATE_URL` repository variable, builds show a **Support development** entry in Settings.

## Project status

This is a personal project maintained as time allows. Forks and contributions are welcome. Ongoing support and compatibility with every host are not guaranteed. Dropflow is independent of the Cyberdrop-DL maintainers.

The [build guide](BUILDING.md) explains the Kotlin interface, Python bridge, native libraries, pinned dependencies and GitHub Actions workflow. See the [license](LICENSE) for redistribution terms. Upstream projects retain their own licenses.
