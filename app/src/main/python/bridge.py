"""Run a single upstream CLI batch and keep the result readable on a phone."""
import contextlib
import logging
import os
import re
import sys
from collections import deque
from pathlib import Path
from file_progress import track_files
from media_tools import bundled_tools
from recovery import recoverable


class Output:
    encoding = "utf-8"

    def __init__(self):
        self.tail = deque(maxlen=200)

    def isatty(self):
        return False

    def flush(self):
        pass

    def write(self, text):
        self.tail.append(text[-2000:])
        return len(text)

    def summary(self, code):
        log = "".join(self.tail).strip()
        if not code and "Download Stats:" in log:
            stats = log.rsplit("Download Stats:", 1)[1].split("Unsupported URLs Stats:")[0]
            lines = [line.split("INFO")[-1].strip() for line in stats.splitlines()]
            lines = [line for line in lines if ":" in line and not line.startswith("Downloaded:")]
            if "Scrape Errors:" in log:
                for section in ("Scrape Errors:", "Download Errors:"):
                    if section in log:
                        errors = log.rsplit(section, 1)[1].split("-----", 1)[0].strip()
                        errors = re.sub(r"\s*INFO\s*", " ", errors).strip()
                        if errors and errors != "None":
                            lines.append(f"{section} {errors}")
            if lines:
                return "\n".join(lines)
        return f"CLI exit {code}\n" + log[-2000:]


def download(home, output, urls, limits=(), completed=None, transfers=None, native_dir=None, control=None):
    class Progress(logging.Handler):
        def emit(self, record):
            if record.getMessage().startswith("Download finished:"):
                completed.incrementAndGet()

    os.environ.update(HOME=home, CDL_APPDATA_FOLDER=home, NO_COLOR="1")
    sys.argv = ["cyberdrop-dl"]
    config = Path(home, "config.yaml")
    if not config.exists():
        # Reclaim any unused database pages reserved by a previous desktop profile.
        db = Path(home, "cyberdrop.db")
        if db.exists() and db.stat().st_size >= 250 * 1024**2:
            import sqlite3
            with contextlib.closing(sqlite3.connect(db)) as connection:
                if connection.execute("PRAGMA freelist_count").fetchone()[0] > 50000:
                    connection.execute("VACUUM")
        config.write_text("preallocate: false\n")
    stream = Output()
    with contextlib.chdir(home), track_files(transfers), bundled_tools(native_dir), recoverable(control), contextlib.redirect_stdout(stream), contextlib.redirect_stderr(stream):
        from cyberdrop_dl.__main__ import run_cdl
        root = logging.getLogger()
        previous, level = root.handlers[:], root.level
        if completed is not None:
            root.addHandler(Progress(logging.INFO))
        try:
            code = run_cdl(["download", "--ui", "disabled", "--no-update-check",
                            "--output", output, *limits, *urls])
        except SystemExit as exc:
            code = exc.code or 0
        finally:
            # The desktop CLI leaves a console handler for uncaught exceptions at exit.
            for handler in root.handlers[:]:
                if handler not in previous:
                    root.removeHandler(handler)
                    handler.close()
            root.setLevel(level)
    if code and control is not None:
        control.issue("failed")
    return stream.summary(code)
