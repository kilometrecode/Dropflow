import asyncio
import sys
import unittest
from dataclasses import dataclass
from pathlib import Path
from types import ModuleType
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "app/src/main/python"))
import media_tools


def engine(layout):
    """Fake cyberdrop_dl modules with the subprocess API of an older or newer engine."""
    package, ffprobe = ModuleType("cyberdrop_dl"), ModuleType("cyberdrop_dl.ffprobe")
    ffprobe._get_bin_version = lambda path: "desktop"
    modules = {"cyberdrop_dl": package, "cyberdrop_dl.ffprobe": ffprobe}
    package.ffprobe = ffprobe
    if layout == "old":
        sub = ModuleType("cyberdrop_dl.aio_subprocess")

        @dataclass
        class Result:
            return_code: int
            stdout: str
            stderr: str

        sub.Result, sub.which, sub.call = Result, lambda p: "/usr/bin/x", None
        package.aio_subprocess = sub
        modules["cyberdrop_dl.aio_subprocess"] = sub
    else:
        system, aio = ModuleType("cyberdrop_dl.system"), ModuleType("cyberdrop_dl.aio")

        @dataclass
        class SubprocessCMD:
            process_id: str
            name: str
            path: str
            args: list

        @dataclass
        class SubprocessResult:
            cmd: SubprocessCMD
            return_code: int
            stdout: str
            stderr: str

        system.SubprocessCMD, system.SubprocessResult = SubprocessCMD, SubprocessResult
        system.which, aio.subprocess_call = (lambda p: "/usr/bin/x"), None
        package.system, package.aio = system, aio
        modules |= {"cyberdrop_dl.system": system, "cyberdrop_dl.aio": aio}
    return modules


def fake_run(path, *args, timeout=1800, cwd=None):
    if args == ("-version",):
        return 0, "ffprobe version 8.0 Copyright", ""
    return 0, f"{Path(path).name} {' '.join(args)}", ""


class MediaToolsTests(unittest.TestCase):
    def test_newer_engine(self):
        modules = engine("new")
        system, aio, ffprobe = modules["cyberdrop_dl.system"], modules["cyberdrop_dl.aio"], modules["cyberdrop_dl.ffprobe"]
        originals = system.which, aio.subprocess_call, ffprobe._get_bin_version
        with patch.dict(sys.modules, modules), patch.object(media_tools, "run_android", fake_run):
            with media_tools.bundled_tools("/lib"):
                self.assertEqual(system.which("ffmpeg"), "/lib/libffmpeg.so")
                self.assertIsNone(system.which("git"))
                self.assertEqual(ffprobe._get_bin_version("/lib/libffprobe.so"), "8.0")
                result = asyncio.run(aio.subprocess_call(("ffprobe", "-i", "a.mp4")))
                self.assertEqual((result.return_code, result.stdout), (0, "libffprobe.so -i a.mp4"))
                self.assertEqual((result.cmd.name, result.cmd.path, result.cmd.args), ("ffprobe", "/lib/libffprobe.so", ["-i", "a.mp4"]))
                with self.assertRaises(ValueError):
                    asyncio.run(aio.subprocess_call(("git", "status")))
            self.assertEqual((system.which, aio.subprocess_call, ffprobe._get_bin_version), originals)

    def test_older_engine(self):
        modules = engine("old")
        sub, ffprobe = modules["cyberdrop_dl.aio_subprocess"], modules["cyberdrop_dl.ffprobe"]
        originals = sub.which, sub.call, ffprobe._get_bin_version
        with patch.dict(sys.modules, modules), patch.object(media_tools, "run_android", fake_run):
            with media_tools.bundled_tools("/lib"):
                self.assertEqual(sub.which("ffprobe"), "/lib/libffprobe.so")
                result = asyncio.run(sub.call(("ffmpeg", "-y")))
                self.assertEqual((result.return_code, result.stdout), (0, "libffmpeg.so -y"))
            self.assertEqual((sub.which, sub.call, ffprobe._get_bin_version), originals)

    def test_no_native_dir(self):
        with media_tools.bundled_tools(None):
            pass


if __name__ == "__main__":
    unittest.main()
