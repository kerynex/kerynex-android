"""Verify every packaged ABI and its native core in the six release APKs."""
from pathlib import Path
import sys
import zipfile

ABIS = {"v7": "armeabi-v7a", "v8": "arm64-v8a", "intel": "x86", "intel64": "x86_64"}
EXPECTED = {flavor: {abi} for flavor, abi in ABIS.items()}
EXPECTED.update(arm={ABIS["v7"], ABIS["v8"]}, universal=set(ABIS.values()))


def verify(root):
    for flavor, expected in EXPECTED.items():
        (apk,) = (root / flavor / "release").glob("*.apk")
        suffix = ABIS.get(flavor, flavor)
        if not apk.name.endswith(f"-{suffix}.apk"):
            raise ValueError(f"Unexpected package name {apk.name}")
        with zipfile.ZipFile(apk) as archive:
            libs = [f.split("/") for f in archive.namelist() if f.startswith("lib/") and f.endswith(".so")]
            targets = {path[1] for path in libs}
            core = {path[1] for path in libs if path[-1] == "libkerynex.so"}
            if targets != expected or core != expected:
                raise ValueError(f"{apk} expected {expected}, got {targets} with native core {core}")
            print(apk.name, sorted(core))


if __name__ == "__main__":
    verify(Path(sys.argv[1]))
