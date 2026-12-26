import logging
import os
import sys
import tempfile
import unittest
from pathlib import Path
from unittest.mock import Mock, patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "app/src/main/python"))
import bridge


class TestBridge(unittest.TestCase):
    def test_batch(self):
        cwd = Path.cwd()
        urls = ["https://example.org/a?x=1&y=2", "https://example.org/b"]
        limits = ["--downloads", "2", "--downloads.per-domain", "1", "--rate-limit", "0.5",
                  "--delay", "2", "--jitter", "1", "--attempts", "2"]
        with tempfile.TemporaryDirectory() as home:
            completed = Mock()
            def cli(args):
                self.assertEqual(Path.cwd(), Path(home))
                self.assertEqual(os.environ["CDL_APPDATA_FOLDER"], home)
                self.assertEqual(args, ["download", "--ui", "disabled", "--no-update-check",
                                        "--output", "staging", *limits, *urls])
                logging.getLogger().setLevel(logging.INFO)
                logging.info("Download finished: sample")
                print("ok")
                raise SystemExit(0)

            with patch.dict(sys.modules, {"cyberdrop_dl.__main__": Mock(run_cdl=cli)}), \
                    patch.dict(os.environ), patch.object(sys, "argv", []):
                result = bridge.download(home, "staging", urls, limits, completed)
            completed.incrementAndGet.assert_called_once_with()
            self.assertEqual(result, "CLI exit 0\nok")
            self.assertEqual(Path.cwd(), cwd)

    def test_skip_summary(self):
        stream = bridge.Output()
        stream.write("INFO Download Stats:\nINFO Skipped (previously downloaded): 1 files\n"
                     "INFO Unsupported URLs Stats:\nINFO Scrape Errors:\nINFO None\nINFO -----")
        self.assertEqual(stream.summary(0), "Skipped (previously downloaded): 1 files")
