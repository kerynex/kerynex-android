"""Check the Java Lite reflection contract in the actual release APK and AAB."""
import argparse
import hashlib
import os
from pathlib import Path
import re
import subprocess
import tempfile
import zipfile


def expected_messages(source):
    messages = {}
    for package in ("com/api/v1", "com/shared/v1"):
        for src in (source / package).glob("*.java"):
            text = src.read_text(encoding="utf-8")
            if "com.google.protobuf.GeneratedMessageLite<" not in text:
                continue
            name = f"L{package}/{src.stem};"
            messages[name] = set(re.findall(r"^  private (?!static ).*? (\w+_)(?=;| =)", text, re.M))
    config = messages.get("Lcom/api/v1/GetClientConfigResponse;", set())
    if not {"login_", "gateway_"} <= config or "Lcom/shared/v1/MessageBody;" not in messages:
        raise ValueError("Missing generated protocol sources. Build the Android release first.")
    return messages


def check_class(name, lines, expected):
    body = b"".join(lines).decode("utf-8", errors="replace")
    members = re.findall(r"name\s+: '([^']+)'\s+type\s+: '([^']+)'\s+access\s+: 0x[0-9a-fA-F]+ \(([^)]*)\)", body)
    if not any(n == "getDefaultInstance" and typ == "()" + name and
               {"PUBLIC", "STATIC"} <= set(access.split()) for n, typ, access in members):
        raise ValueError(f"{name} lost public static getDefaultInstance()")
    fields = {n for n, typ, access in members if not typ.startswith("(") and "STATIC" not in access}
    missing = expected - fields
    if missing:
        raise ValueError(f"{name} lost fields: {sorted(missing)}")


def verify_emoji(bundle, archive):
    prefix = ("base/" if bundle.suffix == ".aab" else "") + "assets/emoji/"
    for name in ("index.tsv", "emoji.pack"):
        if archive.read(prefix + name) != (Path("app/src/main/assets/emoji") / name).read_bytes():
            raise ValueError(f"{bundle.name} has stale emoji assets")
    if bundle.suffix == ".apk" and archive.getinfo(prefix + "emoji.pack").compress_type != zipfile.ZIP_STORED:
        raise ValueError("The emoji pack must support AssetManager.openFd")


def verify_notices(bundle, archive):
    directory = Path("app/build/generated/assets/collectUniversalReleaseNotices/third-party")
    prefix = ("base/" if bundle.suffix == ".aab" else "") + "assets/third-party/"
    index = (directory / "index.tsv").read_bytes()
    if not index or archive.read(prefix + "index.tsv") != index:
        raise ValueError(f"{bundle.name} has a missing or stale notice index")
    seen = set()
    labels = {}
    for row in index.decode("utf-8").splitlines():
        name, digest = row.split("\t")
        if not name.strip() or not re.fullmatch(r"[0-9a-f]{64}", digest):
            raise ValueError("Invalid notice index entry")
        if digest in labels.setdefault(name, set()):
            raise ValueError("Duplicate notice index entry")
        labels[name].add(digest)
        if digest in seen:
            continue
        text = archive.read(prefix + digest + ".txt")
        if not text or hashlib.sha256(text).hexdigest() != digest:
            raise ValueError(f"{bundle.name} has an invalid notice for {name}")
        text.decode("utf-8")
        seen.add(digest)
    sources = Path("app/notices")
    packaged = set((directory.parent / "runtime-modules.tsv").read_text(encoding="utf-8").splitlines())
    if not packaged or not packaged.issubset(labels):
        raise ValueError("Missing runtime notices")
    if not {"Noto Emoji (Google)", "Noto Emoji and emoji-data"}.issubset(labels):
        raise ValueError("Missing emoji notices")
    if "Material Symbols Rounded (Google)" not in labels:
        raise ValueError("Missing Material Symbols license")
    for line in (sources / "native/index.tsv").read_text(encoding="utf-8").splitlines():
        name, digest = line.split("\t")
        if digest not in labels.get(name, set()):
            raise ValueError(f"Missing native notice for {name}")
    catalog = {}
    for line in (sources / "runtime.tsv").read_text(encoding="utf-8").splitlines():
        name, policy, checksum, scope = line.split("\t")
        if name in catalog or not re.fullmatch(r"[a-f0-9]{64}", checksum):
            raise ValueError(f"Invalid catalog entry for {name}")
        if scope not in {"release", "debug"} or (name in packaged and scope != "release"):
            raise ValueError(f"Unexpected notice scope for {name}")
        catalog[name] = policy
    if not packaged.issubset(catalog):
        raise ValueError("Unreviewed runtime archive")
    for filename, expected_digest in (
        ("Apache-2.0.txt", "cfc7749b96f63bd31c3c42b5c471bf756814053e847c10f3eb003417bc523d30"),
        ("libyuv.txt", "2b2cc1180c7e6988328ad2033b04b80117419db9c4c584918bbb3cfec7e9364f"),
        ("glide.txt", "52973598be02761fb153f9c237f6c6706841d666611bc1c5fd18edfdcb3d47fa"),
        ("protobuf.txt", "6e5e117324afd944dcf67f36cf329843bc1a92229a8cd9bb573d7a83130fea7d"),
    ):
        if hashlib.sha256((sources / filename).read_bytes()).hexdigest() != expected_digest:
            raise ValueError(f"Unexpected notice source for {filename}")
        policy = {"glide.txt": "glide", "libyuv.txt": "camera", "protobuf.txt": "protobuf", "Apache-2.0.txt": "apache"}[filename]
        for name, kind in catalog.items():
            if kind == policy and name in labels and expected_digest not in labels[name]:
                raise ValueError(f"{bundle.name} is missing {filename} for {name}")
    expected = {prefix + key + ".txt" for key in seen} | {prefix + "index.tsv"}
    actual = [n for n in archive.namelist() if n.startswith(prefix) and not n.endswith("/")]
    if sorted(expected) != sorted(actual):
        raise ValueError(f"{bundle.name} has unexpected or duplicate notices")
    print(f"{bundle.name}: {len(seen)} notice texts verified")


def verify(bundle, tool, messages):
    found = set()
    with tempfile.TemporaryDirectory() as folder, zipfile.ZipFile(bundle) as archive:
        verify_notices(bundle, archive)
        verify_emoji(bundle, archive)
        dex = Path(folder) / "classes.dex"
        for entry in archive.namelist():
            if not re.fullmatch(r"(?:base/dex/)?classes[0-9]*\.dex", entry):
                continue
            dex.write_bytes(archive.read(entry))
            current, lines = None, []
            with subprocess.Popen([tool, dex], stdout=subprocess.PIPE) as proc:
                for line in proc.stdout:
                    if line.startswith(b"  Class descriptor"):
                        if current:
                            check_class(current, lines, messages[current])
                            found.add(current)
                        name = line.split(b"'")[1].decode("utf-8", errors="replace")
                        current, lines = (name if name in messages else None), []
                    elif current:
                        lines.append(line)
                if current:
                    check_class(current, lines, messages[current])
                    found.add(current)
                if proc.wait():
                    raise RuntimeError("dexdump failed")
    missing = sorted(messages.keys() - found)
    if missing:
        raise ValueError(f"{bundle.name} missing {len(missing)} message classes, including {missing[:3]}")
    print(f"{bundle.name}: {len(found)} protocol classes verified")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("bundles", nargs="+", type=Path)
    parser.add_argument("--dexdump", type=Path)
    args = parser.parse_args()
    tool = args.dexdump or Path(os.environ["ANDROID_HOME"]) / "build-tools/36.0.0/dexdump"
    messages = expected_messages(Path("protocol/build/generated/source/buf/main"))
    for bundle in args.bundles:
        verify(bundle, tool, messages)
