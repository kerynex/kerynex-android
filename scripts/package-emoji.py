"""Rebuild offline emoji assets from the unmodified emoji-datasource-google npm tarball."""

import argparse
import base64
import hashlib
import json
from pathlib import Path
import struct
import tarfile

# https://registry.npmjs.org/emoji-datasource-google/-/emoji-datasource-google-16.0.0.tgz
SHA512 = "ZRexfzs7MVoLnmzZmNsO4TKhnAJp5D++Vm6PpUpH/jEQQlemp3l88CjZ+DoZ2faM9R4QxZkOPJCoT8DlPhfQ3A=="
CATEGORIES = {
    "Smileys & Emotion": "😀",
    "People & Body": "👋",
    "Animals & Nature": "🐶",
    "Food & Drink": "🍔",
    "Travel & Places": "🚗",
    "Activities": "⚽",
    "Objects": "💡",
    "Symbols": "💯",
    "Flags": "🏁",
}


def generate(archive, target):
    with archive.open("rb") as stream:
        if hashlib.file_digest(stream, "sha512").digest() != base64.b64decode(SHA512):
            raise ValueError("Expected emoji-datasource-google 16.0.0")
    images = bytearray()
    index = []
    seen = set()
    with tarfile.open(archive, "r:gz") as source:
        entries = json.load(source.extractfile("package/emoji.json"))
        # Read each PNG in archive order. The pack contains the original PNG bytes verbatim.
        files = {
            Path(item.name).name: source.extractfile(item).read()
            for item in source if item.name.startswith("package/img/google/64/") and item.isfile()
        }
        for entry in sorted(entries, key=lambda row: row["sort_order"]):
            # Match the desktop picker's Emoji 15.1 grid. Newer sequences still render inline.
            group = "-" if entry["added_in"] == "16.0" else CATEGORIES.get(entry["category"], "-")
            for record in [entry, *entry.get("skin_variations", {}).values()]:
                glyph = "".join(chr(int(cp, 16)) for cp in record["unified"].split("-"))
                key = glyph.replace("\ufe0f", "")
                image = files[record["image"]]
                if key in seen or not image.startswith(b"\x89PNG\r\n\x1a\n") or struct.unpack_from(">II", image, 16) != (64, 64):
                    raise ValueError(record["image"])
                seen.add(key)
                # Variants and standalone modifiers render in messages but do not repeat in the grid.
                index.append(f"{glyph}\t{len(images)}\t{len(image)}\t{group}\n")
                images.extend(image)
                group = "-"
        if len(seen) != len(files) or not set(CATEGORIES.values()) <= seen:
            raise ValueError("Incomplete emoji catalog")
    target.mkdir(parents=True, exist_ok=True)
    (target / "index.tsv").write_text("".join(index), encoding="utf-8", newline="\n")
    (target / "emoji.pack").write_bytes(images)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("archive", type=Path)
    parser.add_argument("target", type=Path, nargs="?", default=Path("app/src/main/assets/emoji"))
    args = parser.parse_args()
    generate(args.archive, args.target)
