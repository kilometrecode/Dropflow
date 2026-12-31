# Building and maintaining Dropflow

## Build

Use x86_64 Linux with Git, curl, tar, xz, unzip, make, Python 3.14 with setuptools 84.2.1, Rust stable via rustup, JDK 21, Android SDK platform 36, Build Tools 36.0.0 and NDK 28.2.13676358. Set ANDROID_HOME to the SDK directory. Use a virtual environment for Python build dependencies. From this directory run

```sh
rustup target add --toolchain stable aarch64-linux-android
./engine/fetch.sh
python3.14 -m unittest discover tests
./engine/native.sh
./engine/ffmpeg.sh
python3.14 engine/lock.py
./gradlew :app:assembleDebug
adb -d install -r app/build/outputs/apk/debug/app-debug.apk
```

The APK embeds Python through [Chaquopy 17.2](https://chaquo.com/chaquopy/doc/current/android.html). The phone needs no extra runtime. Only the build machine downloads dependencies.

`engine/native.sh` fetches checksum-verified sources and Python headers, builds the missing ARM64 libraries using the NDK and Rust, and calls `engine/wheels.py` to stage local wheels in `engine/wheels/`. PyYAML uses its Python implementation. The small `android-cc` wrapper keeps host include and library paths out of cross-compilation. Re-run this step when changing Python, the native dependencies or the target architecture. Gradle resolves the rest using `engine/constraints.txt`.

`engine/ffmpeg.sh` verifies the unmodified source archive and builds ARM64 FFmpeg and FFprobe with the NDK. Gradle packages the executables as native libraries so Android extracts them at install time. The script also stages licence texts and its own build instructions. When publishing, attach the exact `engine/media/ffmpeg-*.tar.xz` archive and `engine/ffmpeg.sh` to the same release as the signed APK. Update the version, checksum and source links together.

To use an existing checkout at the pinned revision, initialize its submodules and run `python3.14 engine/prepare.py ../cyberdrop-dl` in place of the fetch script. It reads committed files and leaves the checkout untouched.

For the independent direct-file test, run `./gradlew -PdirectOnly :app:assembleDebug`. This skips Python and uses package ID `org.cdl.mobile.direct`. Both commands write to the same build output path. Check the app label before installing.

## How the pieces fit

- `app/src/main/python/file_progress.py` wraps the engine's byte hook during each batch. It forwards samples to `Transfers.kt` at most every 150 ms per file plus start and end events. Check the signatures of `_make_hook` and `download_file` when changing the pinned engine.
- `ShareActivity.kt` receives shared links and posts count-only notifications. `DownloadQueue.kt` persists the list locally. `DownloadLimits.kt` saves profiles and passes a snapshot of the selected limits to the CLI at the start of each batch.
- Dropflow uses Kotlin and Jetpack Compose Material 3. In `app/src/engine/java/org/cdl/mobile`, `MainActivity.kt` owns navigation and theme, `Downloads.kt` renders downloads and file search, `History.kt` queries app-owned files from MediaStore, and `Settings.kt` provides profiles and settings. The original package ID and Downloads/CDL folder preserve compatibility with CDL Mobile.
- `app/src/engine/java` starts one data-sync foreground service. It embeds Python and passes the URL array to `app/src/main/python/bridge.py`. The bridge sets a private profile, calls the upstream download command with its terminal UI and update check disabled, and returns a summary of the console output.
- `Export.kt` copies files from private staging into Downloads/CDL using MediaStore after the command returns. It skips .part files and .cdl_hls directories. Keep space for the staged batch and a copy of the largest file. Moving the files means the paths stored in upstream history may become stale.
- `app/src/direct` contains the independent DownloadManager implementation.
- `engine/prepare.py` exports the pinned Git trees, maps the aiosqlite submodule to the same location as upstream's wheel, and generates distribution metadata and requirements. It omits psutil on Android and backports.zstd on Python 3.14. Generated files are ignored by Git.
- `media_tools.py` temporarily routes the engine’s FFmpeg and FFprobe calls to Android’s ProcessBuilder. These tools only handle local files. When changing the engine, check the interfaces in `aio_subprocess` and `ffprobe`.

## Recovery

`DownloadQueue.begin` commits the active batch and queue removal together. `Recovery.kt` stores links, limits, retry state, completed count, pause reason and export phase in private preferences. `DownloadService` requests intent redelivery and rechecks the saved job ID. The boot receiver only posts a reminder. The activity can also restart interrupted work. User pauses, boot changes, background limits and recognized user stops require manual resumption.

`recovery.py` wraps the pinned engine’s asyncio runner to allow cooperative cancellation and observes structured error summaries. The filename adapter normalizes new empty history entries because this engine writes NULL while its later SQL update expects an empty string. Check these interfaces and range support when upgrading. `Export.kt` journals one MediaStore row before copying. Recovery removes an incomplete row or finishes cleanup of an already published file before continuing. Never clear private staging while the service owns it.

## Device test

With an ARM64 test phone connected via ADB and desktop FFmpeg with libx264 installed, run `./tests/media-device.sh`. Set `ANDROID_SERIAL` to the device shown by `adb devices` if several devices are connected. The script generates synthetic video and silent audio, then installs a separate debug app and instrumentation package. It serves a synthetic file over loopback and verifies pause, a byte-range request, identical output, recovery from saved state, cancellation, queue isolation and interrupted MediaStore exports. It also checks discovery, merging, MP4 optimization and probing through the bundled engine. Remove the test packages with `adb uninstall org.cdl.mobile.mediatest.test` and `adb uninstall org.cdl.mobile.mediatest`.

## Manual update checks

**Settings → Check for updates** queries the Cyberdrop-DL project on PyPI. With a release repository configured, it also checks the latest stable GitHub release for Dropflow. No check runs at launch or after downloading. The installed engine stays bundled in the APK. History shows currently saved files, so deleting a file removes it from that view. The engine keeps separate duplicate records.

The included Actions workflow uses the current GitHub repository for update checks. For a local build, pass `-PdropflowRepo=owner/repository` to Gradle once the project has a public GitHub release. Use stable tags like `v0.4.0` matching the app version. Without this property the UI explains that app checks are unavailable.

## Updating the engine with one button

**Actions → Update engine → Run workflow** moves the bundled Cyberdrop-DL to the newest commit on its main branch, or to the branch, tag or commit you type. Upstream fixes for sites usually land on main well before a release.

1. `engine/bump.py` writes the new commit to `engine/revision`. It only accepts commits on upstream's main branch or with a release tag. It takes the Android dependency set and SHA-256 hashes from upstream's own `uv.lock`, checks every hash again against PyPI, rewrites `constraints.txt` and `requirements-pinned.txt`, moves the source builds in `native.sh` and `wheels.py` to the locked versions, and raises `versionCode` so the build installs over the previous one. It stops without changing anything if a new dependency has no Android wheel, because that needs a new native build.
2. `engine/check_engine.py` reads the staged engine and fails if a function the app patches or calls has moved, if something imports one of them directly, or if a command-line flag the app passes is gone. Fix `app/src/main/python` before trying again. `media_tools.py` supports both the older `aio_subprocess` module and the newer `system` plus `aio` layout.
3. The change is committed to a branch named `engine-update/<commit>`, the normal build runs on that branch, and a pull request is opened if repository settings allow Actions to do so. Otherwise the run summary links to the page where you can open one.

Download **gooner-dl-release-unsigned** from that run, sign it with your own key as below, and install it. Merge the pull request once it works on your phone. Nothing reaches main until then. Running it again for the same commit replaces the branch.

## Updating and publishing

Replace the single full commit hash in `engine/revision` with a reviewed Cyberdrop-DL commit, review changes to its dependencies and CLI, update constraints and native versions where needed, then push the change. The included workflow builds a debug APK on pushes and manual runs. It never publishes a release or signs with a production key. GitHub runners can generate different debug keys, so their artifacts may not install over one another. For release updates, increase versionCode and keep a stable signing key outside Git.

There is no in-app code updater. This lets reviewers inspect the bundled engine before distributing an update. Before submitting to [F-Droid](https://f-droid.org/en/docs/Inclusion_Policy/), verify dependency licenses and native binary origins, provide source builds where required, and write and test an fdroiddata recipe that stages both Git trees during source preparation. Acceptance has not been assessed.

Before tagging, install on an ARM64 phone, share a controlled HTTPS file and a supported test album, verify the saved contents, try a second batch, and check behavior when offline and when backgrounded. Remove sensitive URLs from any shared logs.

### Signing a release

Create a dedicated Android release keystore and keep a secure backup outside the repository. Set `KEYSTORE` to its path and `KEY_ALIAS` to its signing alias. Use the same key for each update. The following commands assume Android Build Tools are on PATH. Replace the owner and repository with your own fork.

```sh
./gradlew :app:assembleRelease -PdropflowRepo=owner/repository
apksigner sign --ks "$KEYSTORE" --ks-key-alias "$KEY_ALIAS" --out Dropflow.apk app/build/outputs/apk/release/app-release-unsigned.apk
apksigner verify --verbose --print-certs Dropflow.apk
sha256sum Dropflow.apk
```

Check the package name, version and signing certificate before attaching the APK to a release. Never include keys or credentials in release assets.
