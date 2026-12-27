#!/usr/bin/env -S uv run --script
# /// script
# requires-python = ">=3.12"
# dependencies = ["pillow"]
# ///
"""Take the watch screenshots for the README and the stores, on an emulator.

    scripts/screenshots.py emulator-5554

Install the debug build of the direct flavor first. It clears the app's data, signs in to a small
stand-in for an Immich server that only has drawn landscapes, and walks through the screens.
"""

import json
import math
import re
import subprocess
import sys
import threading
import time
import xml.etree.ElementTree as ET
from datetime import datetime, timedelta
from functools import cache
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from io import BytesIO
from pathlib import Path

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parent.parent
PACKAGE = "fi.nikosavola.immichwear"
PORT = 8765
# What the store and the README show.
SCREEN = "454x454"
README_SIZE = (384, 384)
SETTLE_S = 1.5
# The date and the buttons over a photo leave by themselves.
BUTTONS_LEAVE_S = 3

# Sky from top to horizon, sun, far hills, near hills.
SCENES = [
    ("#2b5f8a", "#8fc1dd", "#fff6da", "#5b8299", "#1f4257"),
    ("#d8654f", "#f6b984", "#fff0c9", "#8f5a63", "#432f4d"),
    ("#3b3f78", "#e39bb4", "#ffe3cf", "#7a5a8c", "#2d2650"),
    ("#2f7f74", "#a9d9b5", "#fdf7d7", "#4f8f78", "#1d4a44"),
    ("#141d3d", "#3f6f9c", "#eef3ff", "#2c4a70", "#0d1730"),
    ("#4d8f3f", "#cfe3a0", "#fffbe0", "#6f9c55", "#2a5130"),
]
PLACES = [("Rovaniemi", "Finland"), ("Tromsø", "Norway"), ("Porvoo", "Finland")]
PHOTOS = 24
FAVORITES = {0, 3, 4, 8, 13, 17}
ALBUMS = {"lapland": ("Lapland", range(0, 9)), "cabin": ("Summer cabin", range(9, 24))}
NOW = datetime.now().replace(hour=17, minute=42, second=0, microsecond=0)
README = ROOT / "design/screenshots"
PLAY = ROOT / "design/play/wear-screenshots"
FDROID = ROOT / "fastlane/metadata/android/en-US/images/wearScreenshots"


@cache
def picture(number: int) -> bytes:
    width, height = (900, 1200) if number % 5 == 3 else (1200, 900)
    top, horizon, sun, far, near = SCENES[number * 5 % len(SCENES)]
    sky = Image.linear_gradient("L").resize((width, height))
    image = Image.composite(
        Image.new("RGB", sky.size, horizon), Image.new("RGB", sky.size, top), sky
    )
    draw = ImageDraw.Draw(image)
    x, y, radius = width * (0.3 + number * 0.17 % 0.45), height * (0.25 + number * 0.07 % 0.2), 75
    draw.ellipse((x - radius, y - radius, x + radius, y + radius), fill=sun)
    for color, base, swing, waves in ((far, 0.62, 0.08, 1.3), (near, 0.78, 0.06, 0.9)):
        ridge = [
            (
                step,
                height
                * (
                    base
                    + swing * math.sin(waves * 2 * math.pi * step / width + number * 1.7)
                    + swing / 3 * math.sin(5 * math.pi * step / width + number)
                ),
            )
            for step in range(0, width + 1, 6)
        ]
        draw.polygon([(0, height), *ridge, (width, height)], fill=color)
    file = BytesIO()
    image.save(file, "JPEG", quality=92)
    return file.getvalue()


def photo(number: int, taken: datetime | None = None) -> dict:
    taken = taken or NOW - timedelta(days=number * 3, minutes=number * 47)
    city, country = PLACES[number % len(PLACES)]
    return {
        "id": f"photo-{number}",
        "type": "IMAGE",
        "originalFileName": f"IMG_{1482 - number}.jpg",
        "isFavorite": number in FAVORITES,
        "localDateTime": f"{taken:%Y-%m-%dT%H:%M:%S}.000Z",
        "duration": None,
        "exifInfo": {
            "make": "Google",
            "model": "Pixel 8 Pro",
            "fNumber": 1.7,
            "exposureTime": "1/250",
            "iso": 64,
            "focalLength": 6.9,
            "exifImageWidth": 4080,
            "exifImageHeight": 3072,
            "fileSizeInByte": 4_500_000,
            "city": city,
            "country": country,
        },
    }


def album(key: str) -> dict:
    name, numbers = ALBUMS[key]
    return {
        "id": key,
        "albumName": name,
        "assetCount": len(numbers),
        "albumThumbnailAssetId": f"photo-{numbers[0]}",
    }


class Immich(BaseHTTPRequestHandler):
    def answer(self, body: object, kind: str = "application/json") -> None:
        data = body if isinstance(body, bytes) else json.dumps(body).encode()
        self.send_response(200)
        self.send_header("Content-Type", kind)
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def content(self) -> dict:
        return json.loads(self.rfile.read(int(self.headers.get("Content-Length", 0))) or b"{}")

    def do_GET(self) -> None:
        path = self.path.partition("?")[0].removeprefix("/api/")
        if found := re.fullmatch(r"assets/photo-(\d+)/(thumbnail|original)", path):
            return self.answer(picture(int(found[1])), "image/jpeg")
        if found := re.fullmatch(r"assets/photo-(\d+)", path):
            return self.answer(photo(int(found[1])))
        if found := re.fullmatch(r"albums/(\w+)", path):
            return self.answer(album(found[1]))
        years_ago = NOW.replace(year=NOW.year - 3, day=min(NOW.day, 28))
        answers = {
            "server/ping": {"res": "pong"},
            "users/me": {"id": "user", "email": "demo@example.com", "name": "Demo"},
            "assets/statistics": {"images": PHOTOS, "videos": 0, "total": PHOTOS},
            "albums": [album(key) for key in ALBUMS],
            "memories": [
                {
                    "id": "memory",
                    "type": "on_this_day",
                    "data": {"year": years_ago.year},
                    "assets": [photo(number, years_ago) for number in (7, 11)],
                }
            ],
        }
        self.answer(answers.get(path, {}))

    def do_POST(self) -> None:
        wanted = self.content()
        items = [photo(number) for number in range(PHOTOS)]
        if album_ids := wanted.get("albumIds"):
            items = [photo(number) for number in ALBUMS[album_ids[0]][1]]
        if wanted.get("isFavorite"):
            items = [item for item in items if item["isFavorite"]]
        self.answer({"assets": {"items": items[: wanted.get("size", PHOTOS)], "nextPage": None}})

    def do_PUT(self) -> None:
        self.content()
        self.answer({})

    def log_message(self, *_: object) -> None:
        pass


class Watch:
    def __init__(self, serial: str) -> None:
        self.serial = serial

    def adb(self, *args: str) -> bytes:
        return subprocess.run(
            ["adb", "-s", self.serial, *args], check=True, capture_output=True
        ).stdout

    def shell(self, command: str) -> str:
        return self.adb("shell", command).decode()

    def elements(self) -> list[tuple[str, tuple[int, int]]]:
        """The label and the middle of everything on the screen."""
        dump = "rm -f {0}; uiautomator dump {0} >/dev/null 2>&1; cat {0} 2>/dev/null; true"
        for _ in range(5):
            if xml := self.adb("exec-out", dump.format("/sdcard/ui.xml")):
                break
        else:
            sys.exit("the screen never came to rest")
        found = []
        for node in ET.fromstring(xml).iter("node"):
            if label := node.get("content-desc") or node.get("text"):
                x1, y1, x2, y2 = map(int, re.findall(r"-?\d+", node.get("bounds", "")))
                found.append((label, ((x1 + x2) // 2, (y1 + y2) // 2)))
        return found

    def tap(self, label: str) -> None:
        for _ in range(8):
            for text, (x, y) in self.elements():
                if re.fullmatch(label, text) and 40 < y < 400:
                    self.shell(f"input tap {x} {y}")
                    time.sleep(SETTLE_S)
                    return
            self.swipe(up=True)
        sys.exit(f"nothing on this screen is called {label!r}: {self.elements()}")

    def swipe(self, up: bool) -> None:
        start, end = (330, 170) if up else (170, 330)
        self.shell(f"input swipe 227 {start} 227 {end} 600")
        time.sleep(SETTLE_S)

    def back(self) -> None:
        self.shell("input keyevent BACK")
        time.sleep(SETTLE_S)

    def save(self, *targets: Path) -> None:
        # Wear's clock is back three seconds after the last scroll.
        time.sleep(3)
        shot = Image.open(BytesIO(self.adb("exec-out", "screencap", "-p"))).convert("RGB")
        for target in targets:
            image = shot.resize(README_SIZE, Image.LANCZOS) if target.suffix == ".webp" else shot
            image.save(target, lossless=True) if target.suffix == ".webp" else image.save(target)
            print(target.relative_to(ROOT))


def main() -> None:
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    watch = Watch(sys.argv[1])
    if watch.shell("getprop ro.kernel.qemu").strip() != "1":
        sys.exit(f"{watch.serial} is not an emulator, and this clears the app's data")
    threading.Thread(
        target=ThreadingHTTPServer(("127.0.0.1", PORT), Immich).serve_forever, daemon=True
    ).start()

    watch.adb("reverse", f"tcp:{PORT}", f"tcp:{PORT}")
    watch.shell(f"wm size {SCREEN}")
    watch.shell("settings put system font_scale 1.0")
    watch.shell("settings put global auto_time 0")
    watch.shell(f"cmd alarm set-time {int(NOW.timestamp() * 1000)}")
    # Or Wear shows how it charges, over the app.
    watch.shell("dumpsys battery unplug; settings put system screen_off_timeout 600000")
    watch.shell("input keyevent WAKEUP; input keyevent HOME")
    # The watch keyboard keeps what adb types to itself.
    keyboards = {name.partition("/")[0] for name in watch.shell("ime list -s").split()}
    for package in keyboards:
        watch.shell(f"pm disable-user --user 0 {package}")
    try:
        sign_in(watch)
    finally:
        for package in keyboards:
            watch.shell(f"pm enable {package}")
    walk(watch)


def sign_in(watch: Watch) -> None:
    watch.shell(f"pm clear {PACKAGE}")
    launcher = "-a android.intent.action.MAIN -c android.intent.category.LAUNCHER"
    resolve = f"cmd package resolve-activity --brief {launcher} {PACKAGE}"
    watch.shell(f"am start -W -n $({resolve} | tail -1)")
    time.sleep(2 * SETTLE_S)
    watch.tap("Connect")
    for field, value in (("Server URL", f"http://localhost:{PORT}"), ("API key", "demo")):
        watch.tap(field)
        watch.shell(f"input text '{value}'")
        time.sleep(SETTLE_S)
    watch.tap("Connect")
    time.sleep(2 * SETTLE_S)


def walk(watch: Watch) -> None:
    """Goes through the screens in the order of the pictures in the stores."""
    watch.save(PLAY / "01-home.png", FDROID / "1.png")
    watch.swipe(up=True)
    watch.swipe(up=True)
    watch.save(README / "home.webp")
    watch.tap("All photos")
    watch.save(PLAY / "02-recent-photos.png", FDROID / "2.png", README / "recent-photos.webp")
    watch.tap(spoken(0))
    time.sleep(BUTTONS_LEAVE_S)
    watch.save(PLAY / "03-photo-viewer.png", FDROID / "3.png", README / "photo-viewer.webp")
    # Brings the buttons back.
    watch.shell("input tap 227 170")
    watch.tap("Details")
    watch.save(README / "exif-favorite.webp")
    watch.back()
    watch.back()
    watch.tap(spoken(3))
    time.sleep(BUTTONS_LEAVE_S)
    watch.save(PLAY / "04-photo-portrait.png", FDROID / "4.png")
    watch.back()
    watch.back()
    watch.tap("Favorites")
    watch.save(README / "favorites.webp")


def spoken(number: int) -> str:
    """What the app calls a photo, up to the day it was taken."""
    taken = datetime.fromisoformat(photo(number)["localDateTime"])
    return f"Photo, .*{taken:%b} {taken.day}.*"


if __name__ == "__main__":
    main()
