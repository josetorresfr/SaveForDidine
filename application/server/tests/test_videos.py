import io
import json
import uuid

import av
import pytest
from PIL import Image
from sqlalchemy import select
from test_library import Person, picture

from savefordidine import admin, images, usage, videos, worker
from savefordidine.accounts import Accounts
from savefordidine.db import Item, session_factory
from savefordidine.settings import get_settings


def film(kind="mp4", codec="mpeg4", size=(320, 240), seconds=2, colours=("black", "red")) -> bytes:
    """Ten pictures per second: the first colour for half a second, then the second."""
    out = io.BytesIO()
    with av.open(out, "w", format=kind) as video:
        stream = video.add_stream(codec, rate=10)
        stream.codec_context.width, stream.codec_context.height = size
        stream.codec_context.pix_fmt = "yuv420p"
        for n in range(seconds * 10):
            frame = av.VideoFrame.from_image(Image.new("RGB", size, colours[0] if n < 5 else colours[1]))
            for packet in stream.encode(frame):
                video.mux(packet)
        for packet in stream.encode():
            video.mux(packet)
    return out.getvalue()


def sound() -> bytes:
    out = io.BytesIO()
    with av.open(out, "w", format="mp4") as file:
        stream = file.add_stream("aac", rate=44100, layout="mono")
        frame = av.AudioFrame(format="fltp", layout="mono", samples=1024)
        frame.sample_rate = 44100
        for plane in frame.planes:
            plane.update(bytes(plane.buffer_size))
        for packet in [*stream.encode(frame), *stream.encode()]:
            file.mux(packet)
    return out.getvalue()


def upright(data: bytes) -> bytes:
    """The same film, marked like the one of a phone held upright: to be turned by 90 degrees clockwise."""
    one, zero = (0x10000).to_bytes(4), bytes(4)
    minus, end = (-0x10000).to_bytes(4, signed=True), (0x40000000).to_bytes(4)
    track = data.index(b"tkhd")
    at = data.index(one + zero * 3 + one + zero * 3 + end, track)
    return data[:at] + zero + one + zero + minus + zero * 4 + end + data[at + 36 :]


def send(person: Person, data: bytes, status: int = 200, id=None):
    return person.call("PUT", f"/items/{id or uuid.uuid4()}/video", status, content=data)


@pytest.mark.parametrize(("kind", "codec"), [("mp4", "mpeg4"), ("mov", "mpeg4"), ("webm", "libvpx")])
def test_videos_are_kept_unchanged(didine, kind, codec):
    data = film(kind, codec)
    saved = send(didine, data)
    item, mime = saved["item"], "video/webm" if kind == "webm" else "video/mp4"
    assert (saved["outcome"], item["type"], item["image"], item["thumbnail"]) == (
        "created",
        "video",
        None,
        True,
    )
    assert item["video"] == {"mime": mime, "size": len(data), "width": 320, "height": 240, "duration": 2.0}
    r = didine.call("GET", f"/items/{item['id']}/video")
    assert (r.content, r.headers["Content-Type"]) == (data, mime)
    assert didine.items(type="video") == [item] and didine.items(type="image") == []
    assert didine.changes()["items"] == [item]
    didine.call("GET", f"/items/{item['id']}/image", 404)


def test_a_player_can_ask_for_a_part(didine):
    data = film()
    id = send(didine, data)["item"]["id"]
    r = didine.call("GET", f"/items/{id}/video", 206, headers={"Range": "bytes=100-199"})
    assert (r.content, r.headers["Content-Range"]) == (data[100:200], f"bytes 100-199/{len(data)}")


def thumbnail(person: Person, id: str) -> Image.Image:
    return Image.open(io.BytesIO(person.call("GET", f"/items/{id}/thumbnail").content))


def test_the_thumbnail_is_not_the_black_beginning(didine):
    small = thumbnail(didine, send(didine, film(size=(1280, 720)))["item"]["id"])
    assert (small.format, small.size) == ("WEBP", (640, 360))
    red, green, blue = small.convert("RGB").getpixel((300, 200))
    assert red > 200 and green < 50 and blue < 50


def test_a_film_of_a_phone_held_upright(didine):
    # left half red, right half blue: turned clockwise, red is at the top
    two = Image.new("RGB", (320, 240), "blue")
    two.paste("red", (0, 0, 160, 240))
    out = io.BytesIO()
    with av.open(out, "w", format="mp4") as video:
        stream = video.add_stream("mpeg4", rate=10)
        stream.codec_context.width, stream.codec_context.height = 320, 240
        stream.codec_context.pix_fmt = "yuv420p"
        for packet in [*stream.encode(av.VideoFrame.from_image(two)), *stream.encode()]:
            video.mux(packet)
    item = send(didine, upright(out.getvalue()))["item"]
    assert (item["video"]["width"], item["video"]["height"]) == (240, 320)
    small = thumbnail(didine, item["id"]).convert("RGB")
    assert small.size == (240, 320)
    top, bottom = small.getpixel((120, 40)), small.getpixel((120, 280))
    assert top[0] > 150 > top[2] and bottom[2] > 150 > bottom[0]


@pytest.mark.parametrize(
    "data",
    [
        b"",
        b"hello",
        b"#EXTM3U\n#EXTINF:1,\nfile:///etc/passwd\n",
        picture(),
        picture("AVIF"),
        sound(),
        film()[:400],
        film("matroska"),
        film("avi"),
    ],
    ids=["empty", "text", "playlist", "png", "avif", "sound", "cut", "matroska", "avi"],
)
def test_other_files_are_refused(didine, data):
    assert send(didine, data, 415)["code"] == "VIDEO_NOT_ACCEPTED"
    assert didine.items() == [] and list(images.folder("incoming").iterdir()) == []


def test_too_big_videos_are_refused(didine, monkeypatch):
    assert videos.MAX_BYTES > images.MAX_BYTES
    assert send(didine, b"x" * (videos.MAX_BYTES + 1), 413)["code"] == "VIDEO_TOO_BIG"
    monkeypatch.setattr(videos, "MAX_PIXELS", 1000)
    assert send(didine, film(), 413)["code"] == "VIDEO_TOO_BIG"
    assert list(images.folder("incoming").iterdir()) == []


def test_sending_twice_saves_once_and_others_see_nothing(client, didine):
    id, data = str(uuid.uuid4()), film()
    assert [send(didine, data, id=id)["outcome"] for _ in range(2)] == ["created", "exists"]
    jose = Person(client, "jose")
    jose.call("GET", f"/items/{id}/video", 404)
    jose.call("GET", f"/items/{id}/thumbnail", 404)
    send(jose, data, 404, id=id)


def test_the_files_of_a_deleted_video_are_removed(didine, monkeypatch):
    id = send(didine, film())["item"]["id"]
    didine.batch("delete", id)
    didine.call("DELETE", "/trash", 204)
    monkeypatch.setattr(worker, "YOUNG", -1)
    worker.clean_files()
    assert not images.original(id).exists() and not images.thumbnail(id).exists()


# --- Disk space


@pytest.fixture
def accounts(keycloak):
    import httpx

    return Accounts(get_settings(), httpx.MockTransport(keycloak))


@pytest.fixture
def empty_disk():
    for name in ("images", "incoming"):
        for file in images.folder(name).iterdir():
            file.unlink()


def measured(accounts) -> usage.Usage:
    with session_factory()() as db:
        return usage.measure(db, accounts)


def test_disk_space_in_total_and_per_person(client, didine, accounts, empty_disk):
    jose = Person(client, "jose")
    photo, video = picture(), film()
    kept, dropped = didine.image(photo)["item"]["id"], send(didine, video)["item"]["id"]
    didine.link()
    didine.batch("delete", dropped)
    jose.image(photo)
    images.original("lost").write_bytes(b"x" * 10)
    images.temporary().write_bytes(b"x" * 5)
    small = {id: images.thumbnail(id).stat().st_size for id in (kept, dropped)}

    found = measured(accounts)
    first, second = found.people
    assert (first.username, first.items) == ("didine", 3) and (second.username, second.items) == ("jose", 1)
    assert (first.images, first.videos, first.previews) == (len(photo), len(video), sum(small.values()))
    assert first.total == first.images + first.videos + first.previews
    assert first.trash == len(video) + small[dropped]
    assert second.images == len(photo) and second.videos == second.trash == 0
    assert (found.images, found.videos, found.other) == (2 * len(photo), len(video), 15)
    assert found.previews == first.previews + second.previews
    assert found.total == first.total + second.total + found.other + found.database
    assert found.database > 0 and found.disk_size > found.disk_free > 0


def test_disk_space_without_keycloak(didine, keycloak, accounts, empty_disk):
    didine.link()
    keycloak.down = True
    assert [(p.id, p.username) for p in measured(accounts).people] == [("didine", None)]


def test_the_administrators_command(didine, accounts, empty_disk, monkeypatch):
    didine.image(picture())
    monkeypatch.setattr(admin, "get_accounts", lambda: accounts)
    text = admin.main(["usage"])
    assert "didine" in text and "Free on the disk" in text
    data = json.loads(admin.main(["usage", "--json"]))
    assert data["people"][0]["username"] == "didine" and data["people"][0]["images"] == data["images"] > 0
    with session_factory()() as db:
        assert db.scalar(select(Item.type)) == "image"


def test_sizes_in_words():
    sizes = {0: "0 B", 1023: "1023 B", 1024: "1.0 KB", 5 * 1024**2: "5.0 MB", 3 * 1024**4: "3.0 TB"}
    assert {n: usage.readable(n) for n in sizes} == sizes
