"""Route Cyberdrop-DL's two local media commands through Android's process API."""
import asyncio
import contextlib
import functools
import tempfile
from pathlib import Path


def run_android(program, *args, timeout=1800):
    from java import jclass

    command = jclass("java.util.ArrayList")()
    for arg in (program, *args):
        command.add(str(arg))
    builder = jclass("java.lang.ProcessBuilder")(command)
    file = jclass("java.io.File")
    seconds = jclass("java.util.concurrent.TimeUnit").SECONDS
    # Keep stdout (ffprobe JSON) separate from warnings, without filling either pipe.
    with tempfile.TemporaryDirectory() as work:
        out, err = Path(work, "out"), Path(work, "err")
        builder.redirectOutput(file(str(out)))
        builder.redirectError(file(str(err)))
        process = builder.start()
        process.getOutputStream().close()
        if not process.waitFor(timeout, seconds):
            process.destroyForcibly()
            process.waitFor()
            raise TimeoutError(f"{Path(program).name} exceeded the time limit")
        return process.exitValue(), out.read_text(errors="replace"), err.read_text(errors="replace")


@contextlib.contextmanager
def bundled_tools(native_dir):
    if not native_dir:
        yield
        return
    from cyberdrop_dl import aio_subprocess, ffprobe

    paths = {name: str(Path(native_dir, f"lib{name}.so")) for name in ("ffmpeg", "ffprobe")}
    original = aio_subprocess.which, aio_subprocess.call, ffprobe._get_bin_version

    def which(program):
        return paths.get(str(program))

    @functools.cache
    def version(path):
        if path not in paths.values():
            return None
        try:
            code, stdout, _ = run_android(path, "-version", timeout=5)
        except Exception:
            return None
        if not code:
            return stdout.partition("version ")[2].split(" Copyright")[0].strip()

    async def call(command):
        name, *args = command
        code, stdout, stderr = await asyncio.to_thread(run_android, paths[str(name)], *args)
        return aio_subprocess.Result(return_code=code, stdout=stdout, stderr=stderr)

    aio_subprocess.which, aio_subprocess.call, ffprobe._get_bin_version = which, call, version
    try:
        yield
    finally:
        aio_subprocess.which, aio_subprocess.call, ffprobe._get_bin_version = original
