"""Package Android extensions and matching Python sources from native.sh."""
from pathlib import Path
from zipfile import ZipFile, ZIP_DEFLATED
import hashlib
import base64

dest = Path(__file__).resolve().parent / "wheels"
dest.mkdir(exist_ok=True)
tag = "cp314-cp314-android_24_arm64_v8a"


def wheel(dist, *paths):
    root = Path(dist)
    info = f"{dist}.dist-info"
    files = {
        f"{info}/METADATA": (root / "PKG-INFO").read_bytes(),
        f"{info}/WHEEL": f"Wheel-Version: 1.0\nRoot-Is-Purelib: false\nTag: {tag}\n".encode(),
    }
    for lic in root.glob("LICENSE*"):
        files[f"{info}/{lic.name}"] = lic.read_bytes()
    if dist.startswith("cffi-"):
        files[f"{info}/libffi-LICENSE"] = Path("libffi-3.4.8/LICENSE").read_bytes()
    for path in paths:
        path = Path(path)
        for item in path.rglob("*") if path.is_dir() else [path]:
            if item.is_file() and "__pycache__" not in item.parts and "SelfTest" not in item.parts:
                files[item.relative_to(path.parent).as_posix()] = item.read_bytes()
    records = []
    with ZipFile(dest / f"{dist}-{tag}.whl", "w", ZIP_DEFLATED) as archive:
        for name, data in sorted(files.items()):
            digest = base64.urlsafe_b64encode(hashlib.sha256(data).digest()).decode().rstrip("=")
            records.append(f"{name},sha256={digest},{len(data)}\n")
            archive.writestr(name, data)
        archive.writestr(f"{info}/RECORD", "".join(records) + f"{info}/RECORD,,\n")


wheel("pyyaml-6.0.5", "pyyaml-6.0.5/lib/yaml", "pyyaml-6.0.5/lib/_yaml")
wheel("pycryptodome-4.8.0", "pycryptodome-4.8.0/lib/Crypto", "libs/Crypto")
wheel("cffi-2.1.1", "cffi-2.1.1/src/cffi", "libs/_cffi_backend.so")
wheel("brotli-1.2.1", "brotli-1.2.1/python/brotli.py", "libs/_brotli.so")
wheel("pydantic_core-2.50.5", "pydantic_core-2.50.5/python/pydantic_core", "libs/pydantic_core")
