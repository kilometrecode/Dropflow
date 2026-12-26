"""Stage upstream code from Git. No downloads or changes to the checkout."""
from pathlib import Path
import io
import re
import shutil
import subprocess
import tarfile
import tomllib
import sys

here = Path(__file__).resolve().parent
source = Path(sys.argv[1]).resolve() if len(sys.argv) > 1 else here / "upstream"
revision = (here / "revision").read_text().strip()
out = here / "generated"


def git(repo, *args):
    return subprocess.check_output(["git", "-C", repo, *args])


def extract(repo, commit, folder, target):
    data = git(repo, "archive", f"{commit}:{folder}")
    with tarfile.open(fileobj=io.BytesIO(data)) as archive:
        archive.extractall(target, filter="data")


def prepare():
    if not re.fullmatch("[0-9a-f]{40}", revision):
        sys.exit("Expected a full Git commit in engine/revision")
    project = tomllib.loads(git(source, "show", revision + ":pyproject.toml").decode())["project"]
    sub = source / "vendor/aiosqlite"
    sub_pin = git(source, "rev-parse", revision + ":vendor/aiosqlite").decode().strip()
    if not (sub / ".git").exists() or git(sub, "rev-parse", "HEAD").decode().strip() != sub_pin:
        sys.exit(f"Missing aiosqlite {sub_pin}. Run git submodule update --init in the pinned checkout.")
    if out.exists():
        shutil.rmtree(out)
    pkg = out / "cyberdrop_dl"
    extract(source, revision, "cyberdrop_dl", pkg)
    extract(sub, sub_pin, "aiosqlite", pkg / "_aiosqlite")
    version = project["version"]
    metadata = out / f"cyberdrop_dl-{version}.dist-info"
    metadata.mkdir()
    requirements = [r for r in project["dependencies"] if not r.startswith(("psutil ", "backports.zstd "))]
    (metadata / "METADATA").write_text(
        f"Metadata-Version: 2.1\nName: cyberdrop-dl\nVersion: {version}\n"
        + "".join(f"Requires-Dist: {r}\n" for r in requirements)
    )
    (metadata / "LICENSE").write_bytes(git(source, "show", revision + ":LICENSE"))
    (here / "requirements.txt").write_text("\n".join(requirements) + "\n")
    (out / "revision.txt").write_text(revision)
    print(f"Staged Cyberdrop-DL {version} at {revision}")


if __name__ == "__main__":
    prepare()
