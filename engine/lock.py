"""Write engine/requirements-locked.txt for a hash-checked Chaquopy install.

Combines the PyPI hashes in requirements-pinned.txt with SHA-256 hashes of the
wheels that native.sh just built from checksum-verified sources, and checks that
every pin matches constraints.txt. Run it after native.sh and before Gradle.
"""
from pathlib import Path
import hashlib
import re
import sys

here = Path(__file__).resolve().parent


def norm(name):
    return re.sub(r"[-_.]+", "-", name).lower()


def main():
    constraints = {}
    for line in (here / "constraints.txt").read_text().split():
        name, version = line.split("==")
        constraints[norm(name)] = version

    lines = []
    pinned = {}
    for line in (here / "requirements-pinned.txt").read_text().splitlines():
        line = line.split("#", 1)[0].strip()
        if not line:
            continue
        name, version = line.split()[0].split("==")
        pinned[norm(name)] = version
        lines.append(line)

    for wheel in sorted((here / "wheels").glob("*.whl")):
        name, version = wheel.name.split("-")[:2]
        if norm(name) in pinned:
            sys.exit(f"{name} is both pinned from PyPI and built locally")
        digest = hashlib.sha256(wheel.read_bytes()).hexdigest()
        pinned[norm(name)] = version
        lines.append(f"{norm(name)}=={version} --hash=sha256:{digest}")

    problems = [f"{n}: locked {v}, constraints {constraints.get(n)}" for n, v in pinned.items() if constraints.get(n) != v]
    problems += [f"{n}: in constraints but not locked" for n in constraints if n not in pinned]
    if problems:
        sys.exit("Lock does not match constraints.txt:\n" + "\n".join(problems))

    (here / "requirements-locked.txt").write_text("\n".join(lines) + "\n")
    print(f"Locked {len(lines)} packages")


if __name__ == "__main__":
    main()
