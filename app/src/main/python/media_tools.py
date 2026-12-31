"""Route Cyberdrop-DL's two local media commands through Android's process API."""
import asyncio
import contextlib
import functools
import tempfile
import uuid
from pathlib import Path


def run_android(program, *args, timeout=1800, cwd=None):
    from java import jclass

    command = jclass("java.util.ArrayList")()
    for arg in (program, *args):
        command.add(str(arg))
    builder = jclass("java.lang.ProcessBuilder")(command)
    file = jclass("java.io.File")
    if cwd is not None:
        builder.directory(file(str(cwd)))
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
    from cyberdrop_dl import ffprobe

    paths = {name: str(Path(native_dir, f"lib{name}.so")) for name in ("ffmpeg", "ffprobe")}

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

    def program(name):
        if str(name) not in paths:
            raise ValueError(f"Unexpected program {name}")
        return paths[str(name)]

    try:
        from cyberdrop_dl import aio_subprocess
    except ImportError:
        # Newer engines: system.which plus aio.subprocess_call returning system.SubprocessResult.
        from cyberdrop_dl import aio, system

        async def subprocess_call(cmd, *, cwd=None):
            name, *args = cmd
            path = program(name)
            code, stdout, stderr = await asyncio.to_thread(run_android, path, *args, cwd=cwd)
            exe = system.SubprocessCMD(process_id=str(uuid.uuid4()), name=name, path=path, args=list(args))
            return system.SubprocessResult(cmd=exe, return_code=code, stdout=stdout, stderr=stderr)

        patches = [(system, "which", which), (aio, "subprocess_call", subprocess_call)]
    else:
        # Older engines: one aio_subprocess module.
        async def call(command):
            name, *args = command
            code, stdout, stderr = await asyncio.to_thread(run_android, program(name), *args)
            return aio_subprocess.Result(return_code=code, stdout=stdout, stderr=stderr)

        patches = [(aio_subprocess, "which", which), (aio_subprocess, "call", call)]
    patches.append((ffprobe, "_get_bin_version", version))

    original = [(module, name, getattr(module, name)) for module, name, _ in patches]
    for module, name, value in patches:
        setattr(module, name, value)
    try:
        yield
    finally:
        for module, name, value in original:
            setattr(module, name, value)
