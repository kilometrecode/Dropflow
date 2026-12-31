"""Move the bundled Cyberdrop-DL engine to another upstream commit.

Usage: python engine/bump.py REF [UPSTREAM_CHECKOUT]

REF is a branch, tag or commit of github.com/Cyberdrop-DL/cyberdrop-dl. The commit
must be on upstream's main branch or carry a release tag. The script

- writes the full commit hash to engine/revision,
- takes the Android dependency set from upstream's own uv.lock at that commit,
  and rewrites constraints.txt and requirements-pinned.txt with the SHA-256
  hashes that uv.lock records (each one checked again against PyPI),
- moves the locally built native packages in native.sh and wheels.py to the
  versions in uv.lock, with the sdist hashes from uv.lock and PyPI,
- raises versionCode in app/build.gradle so the new build installs over the old one,
- writes engine/update-summary.md describing the change.

It changes nothing if the engine is already at that commit. It stops with an
explanation, changing nothing, when a new dependency needs a native build that
the scripts don't know yet; that case needs a person.
"""
from pathlib import Path
import json
import os
import re
import subprocess
import sys
import tomllib
import urllib.request

try:
    from packaging.markers import Marker
except ImportError:  # GitHub's Python images ship pip, which vendors packaging.
    from pip._vendor.packaging.markers import Marker

here = Path(__file__).resolve().parent
root = here.parent

# The packages native.sh builds from source, by their sdist folder prefix.
NATIVE = {"pydantic-core": "pydantic_core", "pycryptodome": "pycryptodome", "pyyaml": "pyyaml",
          "brotli": "brotli", "cffi": "cffi"}
# prepare.py leaves these out of the Android build.
SKIPPED = {"psutil", "backports-zstd"}
# Chaquopy's Python 3.14 on 64-bit ARM, minSdk 29.
ENVIRONMENT = {
    "implementation_name": "cpython", "implementation_version": "3.14.8", "os_name": "posix",
    "platform_machine": "aarch64", "platform_python_implementation": "CPython", "platform_release": "",
    "platform_system": "Android", "platform_version": "", "python_full_version": "3.14.8",
    "python_version": "3.14", "sys_platform": "android", "extra": "",
}
MIN_SDK = 29


def norm(name):
    return re.sub(r"[-_.]+", "-", name).lower()


def git(repo, *args):
    return subprocess.check_output(["git", "-C", str(repo), *args], text=True).strip()


def resolve(upstream, ref):
    if not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9._/-]{0,99}", ref):
        sys.exit(f"Not a branch, tag or commit: {ref!r}")
    for candidate in (f"refs/remotes/origin/{ref}", f"refs/tags/{ref}", ref):
        try:
            commit = git(upstream, "rev-parse", "--verify", "--quiet", candidate + "^{commit}")
        except subprocess.CalledProcessError:
            continue
        if commit:
            break
    else:
        sys.exit(f"Cyberdrop-DL has no branch, tag or commit called {ref!r}")
    on_main = subprocess.run(["git", "-C", str(upstream), "merge-base", "--is-ancestor", commit, "refs/remotes/origin/main"]).returncode == 0
    tagged = bool(git(upstream, "tag", "--points-at", commit))
    if not (on_main or tagged):
        sys.exit(f"{commit} is not on Cyberdrop-DL's main branch and has no release tag")
    return commit


def android_closure(lock, root_name):
    packages = {norm(p["name"]): p for p in lock["package"]}
    wanted, todo = {}, [norm(root_name)]
    while todo:
        name = todo.pop()
        for dep in packages[name].get("dependencies", []):
            dep_name = norm(dep["name"])
            if dep_name in SKIPPED or dep_name in wanted:
                continue
            if "marker" in dep and not Marker(dep["marker"]).evaluate(ENVIRONMENT):
                continue
            wanted[dep_name] = packages[dep_name]
            todo.append(dep_name)
    return wanted


def wheel_rank(filename):
    """Lower is better; None if Chaquopy can't install this wheel on the phone."""
    tags = filename[:-4].split("-")[-3:]
    python, abi, platforms = tags
    for platform in platforms.split("."):
        if platform == "any" and abi == "none" and python in ("py3", "py2.py3", "cp314"):
            return 3
        match = re.fullmatch(r"android_(\d+)_arm64_v8a", platform)
        if match and int(match[1]) <= MIN_SDK:
            if python == "cp314" and abi == "cp314":
                return 0
            abi3 = re.fullmatch(r"cp3(\d+)", python)
            if abi == "abi3" and abi3 and int(abi3[1]) <= 14:
                return 1
    return None


def pypi_hashes(name, version):
    url = f"https://pypi.org/pypi/{name}/{version}/json"
    with urllib.request.urlopen(url, timeout=30) as response:
        data = json.load(response)
    return {f["filename"]: f["digests"]["sha256"] for f in data["urls"]}


def checked(name, version, filename, digest):
    online = pypi_hashes(name, version).get(filename)
    if online != digest:
        sys.exit(f"{filename}: uv.lock says sha256:{digest} but PyPI says {online}")
    return digest


def split_hash(entry):
    algo, digest = entry["hash"].split(":")
    if algo != "sha256":
        sys.exit(f"Unexpected hash type in uv.lock: {entry['hash']}")
    return entry["url"].rsplit("/", 1)[1], digest


def read_versions(path):
    versions = {}
    for line in path.read_text().splitlines():
        line = line.split("#", 1)[0].strip()
        if line:
            name, version = line.split()[0].split("==")
            versions[norm(name)] = version
    return versions


def main():
    ref = sys.argv[1] if len(sys.argv) > 1 else "main"
    upstream = Path(sys.argv[2] if len(sys.argv) > 2 else here / "upstream")
    old = (here / "revision").read_text().strip()
    new = resolve(upstream, ref)
    summary = here / "update-summary.md"
    if new == old:
        summary.write_text(f"gooner-dl already uses Cyberdrop-DL commit {new[:8]}. Nothing to update.\n")
        print(summary.read_text())
        output(changed="false", revision=new, short=new[:8])
        return

    lock = tomllib.loads(git(upstream, "show", f"{new}:uv.lock"))
    project = tomllib.loads(git(upstream, "show", f"{new}:pyproject.toml"))["project"]
    old_version = tomllib.loads(git(upstream, "show", f"{old}:pyproject.toml"))["project"]["version"]
    deps = android_closure(lock, project["name"])

    missing = [n for n in NATIVE if n not in deps]
    if missing:
        sys.exit("No longer a dependency, so native.sh needs a manual change: " + ", ".join(missing))

    pinned, problems = [], []
    for name in sorted(deps):
        package = deps[name]
        if name in NATIVE:
            continue
        choices = [split_hash(w) for w in package.get("wheels", [])]
        choices = sorted((wheel_rank(f), f, d) for f, d in choices if wheel_rank(f) is not None)
        if not choices:
            problems.append(f"{name} {package['version']} has no wheel for Android, so it needs a native build")
            continue
        _, filename, digest = choices[0]
        digest = checked(name, package["version"], filename, digest)
        pinned.append(f"{name}=={package['version']} --hash=sha256:{digest}  # {filename}")
    if problems:
        sys.exit("Can't update automatically:\n" + "\n".join(problems))

    native_sh, wheels_py = here / "native.sh", here / "wheels.py"
    native_text, wheels_text = native_sh.read_text(), wheels_py.read_text()
    old_constraints = read_versions(here / "constraints.txt")
    for name, prefix in NATIVE.items():
        package = deps[name]
        old_v, new_v = old_constraints[name], package["version"]
        filename, digest = split_hash(package["sdist"])
        if filename != f"{prefix}-{new_v}.tar.gz":
            sys.exit(f"Unexpected source archive name {filename} for {name}")
        digest = checked(name, new_v, filename, digest)
        line = re.search(rf"^source_package \S+ {re.escape(prefix)}-{re.escape(old_v)} ([0-9a-f]{{64}})$", native_text, re.M)
        if not line:
            sys.exit(f"native.sh has no source_package line for {prefix}-{old_v}")
        native_text = native_text.replace(line[0], line[0].replace(line[1], digest))
        native_text = native_text.replace(f"{prefix}-{old_v}", f"{prefix}-{new_v}")
        wheels_text = wheels_text.replace(f"{prefix}-{old_v}", f"{prefix}-{new_v}")
    native_sh.write_text(native_text)
    wheels_py.write_text(wheels_text)

    new_constraints = {name: deps[name]["version"] for name in deps}
    (here / "constraints.txt").write_text("".join(f"{n}=={v}\n" for n, v in sorted(new_constraints.items())))
    header = [l for l in (here / "requirements-pinned.txt").read_text().splitlines() if l.startswith("#")]
    (here / "requirements-pinned.txt").write_text("\n".join(header + pinned) + "\n")
    (here / "revision").write_text(new + "\n")

    gradle = root / "app/build.gradle"
    text = gradle.read_text()
    code = int(re.search(r"versionCode (\d+)", text)[1])
    gradle.write_text(text.replace(f"versionCode {code}", f"versionCode {code + 1}", 1))

    changes = []
    for name in sorted(set(old_constraints) | set(new_constraints)):
        a, b = old_constraints.get(name), new_constraints.get(name)
        if a != b:
            changes.append(f"- {name}: {a or 'new'} → {b or 'removed'}" + (" (built from source)" if name in NATIVE else ""))
    commits = git(upstream, "log", "--format=- %h %s", f"{old}..{new}") if subprocess.run(
        ["git", "-C", str(upstream), "merge-base", "--is-ancestor", old, new]).returncode == 0 else "(not a newer commit on the same line)"
    summary.write_text(
        f"Engine update: Cyberdrop-DL {old_version} ({old[:8]}) → {project['version']} ({new[:8]})\n\n"
        f"App versionCode {code} → {code + 1}.\n\n"
        "Dependency changes:\n" + ("\n".join(changes) or "- none") + "\n\n"
        f"Upstream changes:\n{commits}\n"
    )
    print(summary.read_text())
    output(changed="true", revision=new, short=new[:8], version=project["version"])


def output(**values):
    if path := os.environ.get("GITHUB_OUTPUT"):
        with open(path, "a") as f:
            f.writelines(f"{k}={v}\n" for k, v in values.items())


if __name__ == "__main__":
    main()
