#!/usr/bin/env python3
"""Build a static, signed Quiet TV gallery. No network or device operations."""
import argparse
import base64
import hashlib
import io
import json
from pathlib import Path
import re
import subprocess
import zipfile


def publish(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    if path.exists():
        if path.read_bytes() != data:
            raise ValueError(f"Immutable resource changed: {path}")
        return
    with path.open("xb") as stream:
        stream.write(data)


def encode(data):
    return base64.b64encode(data).decode("ascii")


def digest(data):
    return hashlib.sha256(data).hexdigest()


def check_jpeg(data, width, height):
    """Read SOF dimensions, leaving the supplied JPEG bytes untouched."""
    if data.startswith(b"\xff\xd8"):
        start = 2
        while start + 9 < len(data) and data[start] == 255:
            marker = data[start + 1]
            size = int.from_bytes(data[start + 2:start + 4], "big")
            if size < 2 or start + 2 + size > len(data):
                break
            if marker in (0xc0, 0xc1, 0xc2):
                if (int.from_bytes(data[start + 5:start + 7], "big") == height and
                        int.from_bytes(data[start + 7:start + 9], "big") == width):
                    return
                break
            start += size + 2
    raise ValueError(f"Expected a {width}x{height} JPEG")


def check_hd(data):
    # The preview pipeline exports a single opaque VP8 key frame, without metadata.
    if not (30 <= len(data) <= 512 * 1024 and data[:4] == b"RIFF" and
            int.from_bytes(data[4:8], "little") == len(data) - 8 and data[8:16] == b"WEBPVP8 " and
            data[23:26] == b"\x9d\x01\x2a" and
            [int.from_bytes(data[i:i+2], "little") for i in (26, 28)] == [1280, 720]):
        raise ValueError("Expected a static 1280x720 WebP preview")


def check_layout(card):
    for field, low, high in (("x", 240, 1680), ("y", 320, 760), ("width", 480, 1720),
                             ("size", 60, 210), ("small", 30, 60), ("version", 1, 2147483647)):
        value = card[field]
        if type(value) is not int or not low <= value <= high:
            raise ValueError(f"Invalid {field}")
    for field, minimum, limit in (("name", 1, 32), ("nameEn", 1, 64), ("title", 1, 24), ("message", 0, 64)):
        if not minimum <= len(card[field].encode("utf-16-le")) // 2 <= limit:
            raise ValueError(f"Invalid {field}")
    if (card["theme"] not in ("wedding", "birthday", "anniversary", "custom") or
            type(card["vertical"]) is not bool or (card["vertical"] and not card["message"]) or
            card["width"] // 2 > min(card["x"], 1920-card["x"]) or
            not all(re.fullmatch("#[a-fA-F0-9]{6}", card[k]) for k in ("ink", "sub"))):
        raise ValueError("Invalid design parameters")


def pack(source, card):
    layers = ["base.jpg", "title.png"]
    if card["message"]:
        layers.append("message.png")
    buffer = io.BytesIO()
    with zipfile.ZipFile(buffer, "w") as z:
        for name in layers:
            data = (source / name).read_bytes()
            if name.endswith(".png"):
                rect = card[name.split(".")[0] + "Rect"]
                x, y, width, height = rect
                if (any(type(v) is not int for v in rect) or x < 0 or y < 0 or
                        width < 1 or height < 1 or x + width > 1920 or y + height > 1080 or
                        len(data) > 512*1024 or data[:8] != b"\x89PNG\r\n\x1a\n" or
                        [int.from_bytes(data[n:n+4], "big") for n in (16, 20)] != rect[2:]):
                    raise ValueError(f"Invalid layer {source / name}")
            else:
                check_jpeg(data, 1920, 1080)
                if len(data) > 3*1024*1024:
                    raise ValueError("Background exceeds 3 MiB")
            z.writestr(zipfile.ZipInfo(name), data)
    return buffer.getvalue()


def build(source, output, revision, key, bootstrap=None):
    public = subprocess.check_output(["openssl", "rsa", "-in", str(key), "-pubout", "-outform", "DER"])
    cards = json.loads((source / "templates.json").read_text(encoding="utf8"))
    if not 0 < len(cards) <= 128 or not 1 <= revision <= 2147483647:
        raise ValueError("Invalid gallery size or revision")
    resources = {}
    hd = {}
    seen = set()
    for card in cards:
        slug, version = card["id"], card["version"]
        if not re.fullmatch("[a-z][a-z0-9-]{0,47}", slug) or slug in seen:
            raise ValueError("Invalid or repeated ID/version")
        check_layout(card)
        seen.add(slug)
        preview = (source / slug / "preview.jpg").read_bytes()
        check_jpeg(preview, 384, 216)
        blob = pack(source / slug, card)
        if not 0 < len(blob) <= 4*1024*1024 or not 0 < len(preview) <= 131072:
            raise ValueError(f"Resource too large: {slug}")
        card.update(bytes=len(blob), sha256=digest(blob), previewBytes=len(preview), previewHash=digest(preview))
        resources[output / "previews" / f"{slug}-v{version}.jpg"] = preview
        resources[output / "packs" / f"{slug}-v{version}.zip"] = blob
        large = source / slug / "preview.webp"
        if large.is_file():
            data = large.read_bytes()
            check_hd(data)
            sha = digest(data)
            hd[slug] = dict(version=version, bytes=len(data), sha256=sha)
            resources[output / "hd" / f"{slug}-v{version}-{sha}.webp"] = data
        if bootstrap:
            resources[bootstrap / "previews" / f"{slug}-v{version}.jpg"] = preview

    # Keep original cards byte-compatible with clients that only understand thumbnails.
    gallery = dict(kind="quiet-tv-screensavers", version=1, revision=revision, items=cards)
    if hd:
        gallery["hd"] = hd
    payload = json.dumps(gallery,
                         ensure_ascii=False, separators=(",", ":"), sort_keys=True).encode()
    signature = subprocess.check_output(["openssl", "dgst", "-sha256", "-sign", str(key)], input=payload)
    envelope = json.dumps(dict(payload=encode(payload), signature=encode(signature)), separators=(",", ":")).encode()
    if len(envelope) > 256*1024:
        raise ValueError("Signed catalog too large")
    resources[output / "public-key.der"] = public
    resources[output / "catalogs" / f"r{revision}.json"] = envelope
    if bootstrap:
        resources[bootstrap / "public-key.der"] = public
        resources[bootstrap / "catalog.json"] = envelope
    pointer = output / "latest.signed.json"
    if pointer.exists() and pointer.read_bytes() != envelope:
        previous = json.loads(base64.b64decode(json.loads(pointer.read_bytes())["payload"]))
        if previous["revision"] >= revision:
            raise ValueError("Increase the gallery revision")
        old = {item["id"]: item for item in previous["items"]}
        for card in cards:
            before = old.get(card["id"])
            if before and before != card and before["version"] >= card["version"]:
                raise ValueError("Increase the changed template version")
    for path, data in resources.items():
        if path.exists() and path.read_bytes() != data:
            raise ValueError(f"Immutable resource changed: {path}")
    for path, data in resources.items():
        publish(path, data)
    if pointer.exists() and pointer.read_bytes() == envelope:
        print(f"Verified {len(cards)} templates, revision {revision}")
        return
    temp = pointer.with_suffix(".pending")
    publish(temp, envelope)
    temp.replace(pointer)
    print(f"{len(cards)} templates, {sum(c['bytes'] for c in cards)} bytes, revision {revision}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    for option in ("source", "output", "key", "bootstrap"):
        parser.add_argument("--" + option, type=Path, required=option != "bootstrap")
    parser.add_argument("--revision", type=int, required=True)
    build(**vars(parser.parse_args()))
