#!/usr/bin/env python3
"""Start a real Immich server in Docker and fill it with a few drawn photos.

    scripts/immich_server.py v3.4.3      or "release" for the newest version

Prints IMMICH_TEST_URL and IMMICH_TEST_KEY for RealServerTest, and IMMICH_TEST_PASSWORD for
RealServerSignInTest. The key has the permissions that the README asks for, and no others.
"""

import json
import struct
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.request
import uuid
import zlib
from datetime import UTC, datetime, timedelta
from pathlib import Path

URL = "http://localhost:2283"
# More than one page of the watch's list.
PHOTOS = 35
PERMISSIONS = [
    "user.read",
    "asset.read",
    "asset.view",
    "asset.update",
    "asset.statistics",
    "album.read",
    "memory.read",
]
STARTUP_SECONDS = 300


def start(version: str) -> None:
    folder = Path(tempfile.mkdtemp(prefix="immich-"))
    release = "latest/download" if version == "release" else f"download/{version}"
    source = f"https://github.com/immich-app/immich/releases/{release}"
    for name, target in (("docker-compose.yml", "docker-compose.yml"), ("example.env", ".env")):
        with urllib.request.urlopen(f"{source}/{name}") as response:
            (folder / target).write_bytes(response.read())
    with (folder / ".env").open("a") as env:
        env.write(f"\nIMMICH_VERSION={version}\nIMMICH_MACHINE_LEARNING_ENABLED=false\n")
    # The database refuses to run in a folder that Docker shares with a Mac.
    (folder / "docker-compose.override.yml").write_text(
        "services:\n  database:\n    volumes: [database:/var/lib/postgresql/data]\n"
        "volumes:\n  database:\n"
    )
    # Its database and cache come along, the machine learning doesn't.
    command = ["docker", "compose", "up", "--detach", "--quiet-pull", "immich-server"]
    subprocess.run(command, cwd=folder, check=True, stdout=sys.stderr)


def call(
    method: str, path: str, token: str = "", body: bytes = b"", kind: str = "application/json"
):
    headers = {"Accept": "application/json", "Content-Type": kind}
    if token:
        headers["Authorization"] = f"Bearer {token}"
    request = urllib.request.Request(f"{URL}/api{path}", body or None, headers, method=method)
    try:
        with urllib.request.urlopen(request) as response:
            answer = response.read() or b"null"
    except urllib.error.HTTPError as error:
        sys.exit(f"{method} {path}: {error.code} {error.read().decode()}")
    return json.loads(answer)


def post(path: str, token: str = "", **values) -> dict:
    return call("POST", path, token, json.dumps(values).encode())


def wait_for(what: str, ready) -> None:
    deadline = time.monotonic() + STARTUP_SECONDS
    while not ready():
        if time.monotonic() > deadline:
            sys.exit(f"{what} took too long")
        time.sleep(2)


def answers() -> bool:
    try:
        with urllib.request.urlopen(f"{URL}/api/server/ping", timeout=5) as response:
            return response.status == 200
    except OSError:
        return False


def picture(shade: int) -> bytes:
    """A PNG in one colour, which no two photos share."""
    width, height = 640, 480

    def chunk(kind: bytes, data: bytes) -> bytes:
        checksum = struct.pack(">I", zlib.crc32(kind + data))
        return struct.pack(">I", len(data)) + kind + data + checksum

    row = b"\0" + bytes((shade * 7 % 256, 90, 255 - shade * 7 % 256)) * width
    header = struct.pack(">IIBBBBB", width, height, 8, 2, 0, 0, 0)
    body = chunk(b"IHDR", header) + chunk(b"IDAT", zlib.compress(row * height))
    return b"\x89PNG\r\n\x1a\n" + body + chunk(b"IEND", b"")


def upload(token: str, index: int, taken: datetime) -> str:
    boundary = uuid.uuid4().hex
    fields = {
        # Required before version 3.
        "deviceAssetId": f"photo-{index}",
        "deviceId": "test",
        "fileCreatedAt": taken.isoformat(),
        "fileModifiedAt": taken.isoformat(),
    }
    parts = [
        f'--{boundary}\r\nContent-Disposition: form-data; name="{name}"\r\n\r\n{value}\r\n'
        for name, value in fields.items()
    ]
    parts.append(
        f'--{boundary}\r\nContent-Disposition: form-data; name="assetData"; '
        f'filename="IMG_{index:03}.png"\r\nContent-Type: image/png\r\n\r\n'
    )
    body = "".join(parts).encode() + picture(index) + f"\r\n--{boundary}--\r\n".encode()
    return call("POST", "/assets", token, body, f"multipart/form-data; boundary={boundary}")["id"]


def share_albums(token: str, taken: datetime, own: list[str]) -> None:
    """Two albums with two photos of another person, one of them next to a page and more of [own]."""
    friend = {"email": "friend@example.org", "password": uuid.uuid4().hex}
    friends_id = post("/admin/users", token, name="Friend", **friend)["id"]
    friends_token = post("/auth/login", **friend)["accessToken"]
    ids = [upload(friends_token, 100 + i, taken - timedelta(days=100 + i)) for i in range(2)]
    me = call("GET", "/users/me", token)["id"]
    viewer = [{"userId": me, "role": "viewer"}]
    post("/albums", friends_token, albumName="Shared", assetIds=ids, albumUsers=viewer)
    everyone = [{"userId": friends_id, "role": "editor"}]
    family = post("/albums", token, albumName="Family", assetIds=own, albumUsers=everyone)["id"]
    call("PUT", f"/albums/{family}/assets", friends_token, json.dumps({"ids": ids}).encode())


def fill(password: str) -> str:
    account = {"email": "test@example.org", "password": password}
    post("/auth/admin-sign-up", name="Test", **account)
    token = post("/auth/login", **account)["accessToken"]

    today = datetime.now(UTC).replace(hour=0, minute=30, second=0, microsecond=0)
    ids = [upload(token, i, today - timedelta(days=i)) for i in range(PHOTOS)]
    # Newer than all others, or a list that wrongly has it could end before it.
    archived = upload(token, PHOTOS, today + timedelta(minutes=10))
    archive = json.dumps({"ids": [archived], "visibility": "archive"}).encode()
    call("PUT", "/assets", token, archive)
    post("/albums", token, albumName="Trip", assetIds=[*ids[3:7], archived])
    share_albums(token, today, ids)
    post(
        "/memories",
        token,
        type="on_this_day",
        data={"year": today.year - 2},
        memoryAt=today.isoformat(),
        assetIds=ids[8:10],
    )

    # The server reads the dates and draws the thumbnails in the background.
    def processed() -> bool:
        assets = [call("GET", f"/assets/{i}", token) for i in ids]
        return all(asset.get("thumbhash") and asset.get("exifInfo") for asset in assets)

    wait_for("Processing the photos", processed)
    return post("/api-keys", token, name="watch", permissions=PERMISSIONS)["secret"]


def main() -> None:
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    start(sys.argv[1])
    wait_for("Starting Immich", answers)
    password = uuid.uuid4().hex
    print(f"IMMICH_TEST_URL={URL}\nIMMICH_TEST_KEY={fill(password)}")
    print(f"IMMICH_TEST_PASSWORD={password}")


if __name__ == "__main__":
    main()
