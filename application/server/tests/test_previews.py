"""Link previews: never a save blocked, never a request to the server's own network."""

import ipaddress
import threading
from datetime import timedelta
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

import httpx
import pytest
from sqlalchemy import update
from test_library import Person, picture

from savefordidine import images, previews, worker
from savefordidine.db import ItemUrl, session_factory
from savefordidine.previews import Fetcher, Refused, is_public


@pytest.mark.parametrize(
    "address",
    [
        "127.0.0.1",
        "10.1.2.3",
        "172.17.0.1",
        "192.168.1.10",
        "169.254.169.254",
        "100.64.0.1",
        "0.0.0.0",  # noqa: S104
        "224.0.0.1",
        "255.255.255.255",
        "::1",
        "::",
        "fc00::1",
        "fd12:3456::1",
        "fe80::1",
        "ff02::1",
        "::ffff:127.0.0.1",
        "::ffff:10.0.0.1",
        "64:ff9b::7f00:1",
        "2002:7f00:1::",
        "2001:db8::1",
    ],
)
def test_private_addresses_are_refused(address):
    assert not is_public(ipaddress.ip_address(address))


@pytest.mark.parametrize("address", ["93.184.215.14", "2606:4700::6810:84e5", "::ffff:93.184.215.14"])
def test_public_addresses_are_allowed(address):
    assert is_public(ipaddress.ip_address(address))


def names(table: dict[str, list[str]]):
    return lambda host, port: [ipaddress.ip_address(a) for a in table.get(host, [])]


@pytest.mark.parametrize(
    "url",
    [
        "ftp://example.org/",
        "file:///etc/passwd",
        "https://example.org:8443/",
        "http://example.org:22/",
        "https://user:secret@example.org/",
        "https://private.example/",
        "https://mixed.example/",
        "https://unknown.example/",
        "http://127.0.0.1/",
        "http://[::1]/",
        "http://localhost/",
    ],
)
def test_addresses_refused_before_any_connection(url):
    fetcher = Fetcher(
        lookup=names(
            {
                "example.org": ["93.184.215.14"],
                "private.example": ["10.0.0.5"],
                "mixed.example": ["93.184.215.14", "127.0.0.1"],
                "127.0.0.1": ["127.0.0.1"],
                "::1": ["::1"],
                "localhost": ["127.0.0.1", "::1"],
            }
        )
    )
    with pytest.raises(Refused):
        fetcher.check(url)


class Site(BaseHTTPRequestHandler):
    """A small web site on this PC. Each test says what its pages answer."""

    pages: dict[str, tuple[int, dict[str, str], bytes]] = {}
    asked: list[str] = []

    def do_GET(self):
        Site.asked.append(f"{self.headers['Host']} {self.path}")
        status, headers, body = Site.pages.get(self.path.split("?")[0], (404, {}, b""))
        self.send_response(status)
        for name, value in headers.items():
            self.send_header(name, value)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def log_message(self, *args):
        pass


@pytest.fixture
def site():
    server = ThreadingHTTPServer(("127.0.0.1", 0), Site)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    Site.pages, Site.asked = {}, []
    port = server.server_address[1]
    # The test site is on this PC: only for it, the local address and its port are accepted
    fetcher = Fetcher(
        allowed=lambda ip: ip == ipaddress.ip_address("127.0.0.1"),
        lookup=names({"recettes.example": ["127.0.0.1"], "evil.example": ["169.254.169.254"]}),
        ports={"http": port},
    )
    yield fetcher, f"http://recettes.example:{port}"
    server.shutdown()


PAGE = b"""<html><head><title>Ignored</title>
<meta property="og:title" content="Tarte aux pommes &amp; cannelle">
<meta property="og:image" content="/tarte.png"></head><body>...</body></html>"""


def test_title_and_picture(site, tmp_path):
    fetcher, base = site
    Site.pages = {
        "/recette": (301, {"Location": "/tarte"}, b""),
        "/tarte": (200, {"Content-Type": "text/html; charset=utf-8"}, PAGE),
        "/tarte.png": (200, {"Content-Type": "image/png"}, picture()),
    }
    found = previews.fetch(fetcher, f"{base}/recette", tmp_path / "p")
    assert found.title == "Tarte aux pommes & cannelle"
    assert found.picture and found.picture.read_bytes() == picture()
    # The name is sent, even though the connection goes to the address that was checked
    assert all(a.startswith("recettes.example:") for a in Site.asked)


def test_a_redirect_to_a_private_address_is_refused(site, tmp_path):
    fetcher, base = site
    Site.pages = {"/": (302, {"Location": "http://evil.example/latest/meta-data/"}, b"")}
    with pytest.raises(Refused):
        previews.fetch(fetcher, f"{base}/", tmp_path / "p")
    Site.pages = {"/": (302, {"Location": "http://127.0.0.1:1/"}, b"")}
    with pytest.raises(Refused):
        previews.fetch(fetcher, f"{base}/", tmp_path / "p")


def test_limits(site, tmp_path, monkeypatch):
    fetcher, base = site
    Site.pages = {f"/{n}": (302, {"Location": f"/{n + 1}"}, b"") for n in range(10)}
    with pytest.raises(Refused, match="redirects"):
        previews.fetch(fetcher, f"{base}/0", tmp_path / "p")
    monkeypatch.setattr(previews, "MAX_PAGE", 1000)
    Site.pages = {"/": (200, {"Content-Type": "text/html"}, b"<title>x</title>" + b" " * 2000)}
    with pytest.raises(Refused, match="big"):
        previews.fetch(fetcher, f"{base}/", tmp_path / "p")
    Site.pages = {"/": (200, {"Content-Type": "application/pdf"}, b"%PDF")}
    with pytest.raises(Refused):
        previews.fetch(fetcher, f"{base}/", tmp_path / "p")


def test_a_picture_that_fails_keeps_the_title(site, tmp_path):
    fetcher, base = site
    page = (
        b'<title> Soupe  au\n potiron </title><meta name="twitter:image" content="http://evil.example/x.png">'
    )
    Site.pages = {"/": (200, {"Content-Type": "text/html"}, page)}
    found = previews.fetch(fetcher, f"{base}/", tmp_path / "p")
    assert (found.title, found.picture) == ("Soupe au potiron", None)


@pytest.mark.parametrize(
    ("url", "id"),
    [
        ("https://youtu.be/_ub0SNL868M?si=AV6wkJY0V-fukZxJ", "_ub0SNL868M"),
        ("https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=42", "dQw4w9WgXcQ"),
        ("https://m.youtube.com/watch?feature=share&v=dQw4w9WgXcQ", "dQw4w9WgXcQ"),
        ("https://youtube.com/shorts/aBcDeFgHiJk", "aBcDeFgHiJk"),
        ("https://www.youtube.com/live/aBcDeFgHiJk?feature=shared", "aBcDeFgHiJk"),
        ("https://www.youtube-nocookie.com/embed/aBcDeFgHiJk", "aBcDeFgHiJk"),
        ("https://www.youtube.com/@gmk01", None),
        ("https://www.youtube.com/watch?v=short", None),
        ("https://youtu.be/", None),
        ("https://notyoutube.com/watch?v=dQw4w9WgXcQ", None),
    ],
)
def test_youtube_videos_are_recognised(url, id):
    assert previews.video_id(url) == id


@pytest.fixture
def youtube(site, monkeypatch):
    """YouTube's services, answered by the test site."""
    fetcher, base = site
    monkeypatch.setattr(previews, "OEMBED", f"{base}/oembed?format=json&url=")
    monkeypatch.setattr(previews, "VIDEO_PICTURE", base + "/vi/{id}/hqdefault.jpg")
    return fetcher


def test_a_youtube_video_never_reads_its_page(youtube, tmp_path):
    """The page may be the "are you a bot" one: " - YouTube", without a picture."""
    answer = b'{"title": "Cauchemar  au volant", "thumbnail_url": "https://i.ytimg.com/x.jpg"}'
    Site.pages = {
        "/oembed": (200, {"Content-Type": "application/json"}, answer),
        "/vi/_ub0SNL868M/hqdefault.jpg": (200, {"Content-Type": "image/jpeg"}, picture()),
    }
    found = previews.fetch(youtube, "https://youtu.be/_ub0SNL868M?si=AV6wkJY0V-fukZxJ", tmp_path / "p")
    assert found.title == "Cauchemar au volant"
    assert found.picture and found.picture.read_bytes() == picture()
    assert [a.split(" ")[1].split("?")[0] for a in Site.asked] == ["/oembed", "/vi/_ub0SNL868M/hqdefault.jpg"]
    assert "url=https%3A%2F%2Fwww.youtube.com%2Fwatch%3Fv%3D_ub0SNL868M" in Site.asked[0]


def test_a_private_video_keeps_its_picture_if_any(youtube, tmp_path):
    Site.pages = {"/vi/aBcDeFgHiJk/hqdefault.jpg": (200, {"Content-Type": "image/jpeg"}, picture())}
    found = previews.fetch(youtube, "https://www.youtube.com/watch?v=aBcDeFgHiJk", tmp_path / "p")
    assert found.title is None
    assert found.picture is not None


def test_youtube_down_is_tried_again_later(youtube, tmp_path):
    Site.pages = {"/oembed": (503, {}, b"")}
    with pytest.raises(httpx.HTTPStatusError):
        previews.fetch(youtube, "https://youtu.be/aBcDeFgHiJk", tmp_path / "p")


# --- The worker


class FakeFetcher:
    """Answers as a site would, without a network."""

    def __init__(self, title=None, image: bytes | None = None, error: Exception | None = None):
        self.title, self.image, self.error, self.asked = title, image, error, []

    def __call__(self, fetcher, url, picture_to):
        self.asked.append(url)
        if self.error:
            raise self.error
        if self.image:
            picture_to.write_bytes(self.image)
        return previews.Preview(self.title, picture_to if self.image else None)


@pytest.fixture
def fake(monkeypatch):
    def use(**answer):
        fake = FakeFetcher(**answer)
        monkeypatch.setattr(previews, "fetch", fake)
        return fake

    return use


def links_due_now():
    with session_factory().begin() as db:
        db.execute(update(ItemUrl).values(next_attempt=ItemUrl.next_attempt - timedelta(hours=1)))


def test_a_save_never_waits_for_its_preview(didine: Person, fake):
    fake(title="Tarte", image=picture(size=(800, 600)))
    item = didine.link("https://example.org/tarte")["item"]
    assert (item["title"], item["thumbnail"]) == (None, False)
    before = didine.changes()
    assert worker.make_previews() == 1
    item = didine.call("GET", f"/items/{item['id']}")
    assert (item["title"], item["thumbnail"]) == ("Tarte", True)
    assert images.thumbnail(item["id"]).exists()
    didine.call("GET", f"/items/{item['id']}/thumbnail")
    # Phones receive it
    assert [i["title"] for i in didine.changes(before["revision"], before["epoch"])["items"]] == ["Tarte"]
    assert worker.make_previews() == 0


def test_a_title_given_by_the_person_stays(didine: Person, fake):
    fake(title="Titre du site")
    item = didine.link("https://example.org/a", title="Mon titre")["item"]
    worker.make_previews()
    assert didine.call("GET", f"/items/{item['id']}")["title"] == "Mon titre"


def test_a_change_waiting_on_a_phone_still_wins(didine: Person, fake):
    """The preview is the server's work, not a change made by someone after the phone's."""
    item = didine.link("https://example.org/a")["item"]
    fake(title="Titre du site")
    worker.make_previews()
    didine.call(
        "PATCH", f"/items/{item['id']}", json={"title": "Sur le téléphone", "changed_at": item["created_at"]}
    )
    assert didine.call("GET", f"/items/{item['id']}")["title"] == "Sur le téléphone"


def test_three_attempts_then_the_address_stays(didine: Person, fake):
    site = fake(error=httpx.ConnectError("down"))
    item = didine.link("https://example.org/a")["item"]
    for _ in range(5):
        worker.make_previews()
        links_due_now()
    assert len(site.asked) == 3
    assert didine.call("GET", f"/items/{item['id']}")["title"] is None


def test_a_refused_address_is_not_tried_again(didine: Person, fake):
    site = fake(error=Refused("private address"))
    didine.link("http://192.168.1.1/admin")
    worker.make_previews()
    links_due_now()
    worker.make_previews()
    assert len(site.asked) == 1


def test_a_picture_that_is_not_an_image(didine: Person, fake):
    fake(title="Page", image=b"<svg/>")
    item = didine.link("https://example.org/a")["item"]
    worker.make_previews()
    assert didine.call("GET", f"/items/{item['id']}")["thumbnail"] is False
