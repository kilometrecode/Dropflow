import asyncio
from pathlib import Path
import os

os.chdir(work)
os.environ.update(HOME=work, CDL_APPDATA_FOLDER=work)
from media_tools import bundled_tools, run_android
from cyberdrop_dl import ffmpeg, ffprobe


async def exercise():
    for name in ("ffmpeg", "ffprobe"):
        code, text, err = run_android(Path(native_dir, "lib" + name + ".so"), "-version")
        if code or "8.1.4" not in text:
            raise RuntimeError((name, text, err))
    if not ffmpeg.is_installed():
        raise RuntimeError("Cyberdrop-DL cannot find both tools")
    folder = Path(work)
    video, audio = folder / "video.ts", folder / "audio.aac"
    merged = folder / "joined clip.mp4"
    result = await ffmpeg.merge(video, audio, merged)
    if not result.success:
        raise RuntimeError(result.stderr)
    result = await ffmpeg.optimize(merged)
    if not result.success:
        raise RuntimeError(result.stderr)
    info = await ffprobe.probe(merged)
    if not info.audio or not info.video or info.video.codec != "h264" or info.audio.codec != "aac":
        raise RuntimeError(str(info))
    return f"{ffmpeg.version()} {ffprobe.version()} {info.video.resolution} H.264 + AAC"


with bundled_tools(native_dir):
    verified = asyncio.run(exercise())
