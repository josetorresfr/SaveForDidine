"""Title and picture of a saved link, read by the worker from the site itself.

The address comes from a user, so the server must never be used to reach its own network (design 7.4):
only http and https on ports 80 and 443, every address of the name checked, the connection made to the
address that was checked, each redirect checked again, and small limits on time and size.
"""

import io
import ipaddress
import json
import logging
import re
import socket
import time
from collections.abc import Callable, Iterator
from contextlib import contextmanager
from dataclasses import dataclass
from html.parser import HTMLParser
from pathlib import Path
from urllib.parse import parse_qs, quote, urljoin, urlsplit

import httpx
from PIL import Image

log = logging.getLogger(__name__)

PORTS = {"http": 80, "https": 443}
MAX_REDIRECTS = 5
TIME_LIMIT = 10.0
MAX_PAGE = 2 * 1024 * 1024
MAX_IMAGE = 5 * 1024 * 1024
MAX_TITLE = 500
#: what a page proposes for sharing, best first
TITLES = ("og:title", "twitter:title")
PICTURES = ("og:image:secure_url", "og:image", "og:image:url", "twitter:image")
AGENT = "Mozilla/5.0 (compatible; SaveForDidine preview)"
#: YouTube often answers a server with its "are you a bot" page, which has neither title nor picture:
#: its videos are read from the service YouTube offers for this, and their picture from its image server
YOUTUBE = {
    "youtube.com",
    "www.youtube.com",
    "m.youtube.com",
    "music.youtube.com",
    "youtube-nocookie.com",
    "www.youtube-nocookie.com",
}
VIDEO_ID = re.compile(r"[A-Za-z0-9_-]{11}")
OEMBED = "https://www.youtube.com/oembed?format=json&url="
VIDEO_PICTURE = "https://i.ytimg.com/vi/{id}/hqdefault.jpg"
MAX_OEMBED = 64 * 1024
#: Without a picture for sharing, the site's own icon: the largest one it names, then the usual addresses
MAX_ICON = 1024 * 1024
ICONS_TRIED = 3
ICON_TYPES = ["PNG", "ICO", "WEBP", "JPEG", "GIF"]
#: an apple-touch-icon is 180 pixels when it does not say; another icon, of unknown size, comes last
TOUCH_ICON = 180

Address = ipaddress.IPv4Address | ipaddress.IPv6Address


class Refused(Exception):
    """Not fetched, and it will not be tried again: the address is not a public web page."""


def is_public(ip: Address) -> bool:
    """Private, local, link-local, shared, reserved and multicast addresses are all refused."""
    if isinstance(ip, ipaddress.IPv6Address):
        # The same IPv4 address in another form: ::ffff:127.0.0.1, 64:ff9b::7f00:1, 2002:7f00:1::
        mapped = ip.ipv4_mapped or ip.sixtofour
        if mapped is not None:
            return is_public(mapped)
        if ip in ipaddress.IPv6Network("64:ff9b::/96"):
            return is_public(ipaddress.IPv4Address(int(ip) & 0xFFFFFFFF))
    return ip.is_global and not ip.is_multicast


def resolve(host: str, port: int) -> list[Address]:
    try:
        answers = socket.getaddrinfo(host, port, type=socket.SOCK_STREAM)
    except UnicodeError as e:
        raise Refused("bad name") from e
    except socket.gaierror as e:
        # The name server may only be out of reach for a moment: the worker tries again later
        raise httpx.ConnectError(f"name not found: {e.strerror}") from e
    return [ipaddress.ip_address(a[4][0].split("%")[0]) for a in answers]


@dataclass
class Target:
    url: str
    host: str
    ip: Address


class Fetcher:
    """Reads public web pages and pictures. [allowed] and [lookup] can be replaced by the tests."""

    def __init__(
        self,
        allowed: Callable[[Address], bool] = is_public,
        lookup: Callable[[str, int], list[Address]] = resolve,
        ports: dict[str, int] = PORTS,
    ) -> None:
        self.allowed, self.lookup, self.ports = allowed, lookup, ports
        self.client = httpx.Client(follow_redirects=False, timeout=TIME_LIMIT, headers={"User-Agent": AGENT})

    def check(self, url: str) -> Target:
        parts = urlsplit(url)
        if parts.scheme not in self.ports or not parts.hostname or parts.username or parts.password:
            raise Refused("not a public web address")
        try:
            port = parts.port or PORTS[parts.scheme]
        except ValueError as e:
            raise Refused("bad port") from e
        if port != self.ports[parts.scheme]:
            raise Refused("port")
        addresses = self.lookup(parts.hostname, port)
        # Every answer is checked: a name may give a public address and a private one
        if not addresses or not all(self.allowed(ip) for ip in addresses):
            raise Refused("private address")
        return Target(url, parts.hostname, addresses[0])

    @contextmanager
    def open(self, url: str, accept: str) -> Iterator[tuple[httpx.Response, str]]:
        """Follows the redirects itself, checking each one. Gives the answer and the address it came from."""
        deadline = time.monotonic() + TIME_LIMIT
        for _ in range(MAX_REDIRECTS + 1):
            target = self.check(url)
            parts = urlsplit(url)
            # The connection goes to the address checked, not to a second answer of the name server
            ip = f"[{target.ip}]" if target.ip.version == 6 else str(target.ip)
            direct = parts._replace(netloc=f"{ip}:{parts.port or self.ports[parts.scheme]}").geturl()
            request = self.client.build_request(
                "GET",
                direct,
                headers={"Host": parts.netloc.rsplit("@", 1)[-1], "Accept": accept},
                extensions={"sni_hostname": target.host},
            )
            response = self.client.send(request, stream=True)
            try:
                if response.is_redirect and "location" in response.headers:
                    url = urljoin(url, response.headers["location"])
                    continue
                if time.monotonic() > deadline:
                    raise httpx.TimeoutException("too slow")
                response.raise_for_status()
                yield response, url
                return
            finally:
                response.close()
        raise Refused("too many redirects")

    def read(self, url: str, accept: str, limit: int, deadline: float) -> tuple[bytes, httpx.Response, str]:
        with self.open(url, accept) as (response, final):
            body = bytearray()
            for part in response.iter_bytes():
                body += part
                if len(body) > limit:
                    raise Refused("too big")
                if time.monotonic() > deadline:
                    raise httpx.TimeoutException("too slow")
            return bytes(body), response, final


class _Page(HTMLParser):
    """The title, and the picture proposed for sharing (Open Graph, then Twitter)."""

    def __init__(self) -> None:
        super().__init__(convert_charrefs=True)
        self.meta: dict[str, str] = {}
        #: (size, address) of each icon
        self.icons: list[tuple[int, str]] = []
        self.title = ""
        self._in_title = False

    def handle_starttag(self, tag: str, attrs: list[tuple[str, str | None]]) -> None:
        values = {k.lower(): v or "" for k, v in attrs}
        if tag == "title":
            self._in_title = True
        elif tag == "meta":
            name = (values.get("property") or values.get("name") or "").lower()
            if name in TITLES + PICTURES:
                self.meta.setdefault(name, values.get("content", "").strip())
        elif tag == "link":
            self._icon(values)

    def _icon(self, values: dict[str, str]) -> None:
        rel = values.get("rel", "").lower().split()
        href = values.get("href", "").strip()
        touch = "apple-touch-icon" in rel or "apple-touch-icon-precomposed" in rel
        if not href or not (touch or "icon" in rel):
            return
        # Pillow does not draw SVG
        if "svg" in values.get("type", "").lower() or urlsplit(href).path.lower().endswith(".svg"):
            return
        sizes = re.findall(r"(\d+)x\d+", values.get("sizes", "").lower())
        size = max((int(n) for n in sizes), default=TOUCH_ICON if touch else 0)
        self.icons.append((size, href))

    def handle_endtag(self, tag: str) -> None:
        if tag == "title":
            self._in_title = False

    def handle_data(self, data: str) -> None:
        if self._in_title:
            self.title += data


@dataclass
class Preview:
    title: str | None
    picture: Path | None
    #: the picture is the site's icon, to be drawn small in the middle of the thumbnail
    icon: bool = False


def _clean(text: str | None) -> str | None:
    text = " ".join((text or "").replace("\x00", "").split())
    return text[:MAX_TITLE] or None


def video_id(url: str) -> str | None:
    """The video of a YouTube address: youtu.be/ID, /watch?v=ID, /shorts/ID, /live/ID or /embed/ID."""
    parts = urlsplit(url)
    host = (parts.hostname or "").lower()
    path = parts.path.split("/")
    if host == "youtu.be":
        found = path[1] if len(path) > 1 else ""
    elif host in YOUTUBE:
        if parts.path == "/watch":
            found = parse_qs(parts.query).get("v", [""])[0]
        elif len(path) > 2 and path[1] in ("shorts", "live", "embed", "v"):
            found = path[2]
        else:
            return None
    else:
        return None
    return found if VIDEO_ID.fullmatch(found) else None


def _picture(fetcher: Fetcher, url: str, picture_to: Path, deadline: float) -> Path | None:
    try:
        data, _, _ = fetcher.read(url, "image/*", MAX_IMAGE, deadline)
    except (Refused, httpx.HTTPError) as e:
        log.info("preview picture not read: %s", type(e).__name__)
        return None
    picture_to.write_bytes(data)
    return picture_to


def _video(fetcher: Fetcher, id: str, picture_to: Path, deadline: float) -> Preview:
    """A video that is private or removed has no title (an error 401, 403 or 404), and is not tried again."""
    title = None
    watch = f"https://www.youtube.com/watch?v={id}"
    try:
        body, _, _ = fetcher.read(OEMBED + quote(watch, safe=""), "application/json", MAX_OEMBED, deadline)
        answer = json.loads(body)
        title = _clean(answer.get("title")) if isinstance(answer, dict) else None
    except httpx.HTTPStatusError as e:
        if e.response.status_code >= 500:
            raise
        log.info("video without a title: %s", e.response.status_code)
    return Preview(title, _picture(fetcher, VIDEO_PICTURE.format(id=id), picture_to, deadline + TIME_LIMIT))


def fetch(fetcher: Fetcher, url: str, picture_to: Path) -> Preview:
    """Reads the page, then its picture if it has one. A picture that fails does not lose the title."""
    deadline = time.monotonic() + TIME_LIMIT
    video = video_id(url)
    if video:
        return _video(fetcher, video, picture_to, deadline)
    body, response, final = fetcher.read(url, "text/html,application/xhtml+xml", MAX_PAGE, deadline)
    kind = response.headers.get("content-type", "").split(";")[0].strip().lower()
    if kind not in ("text/html", "application/xhtml+xml", ""):
        raise Refused("not a page")
    page = _Page()
    page.feed(body.decode(response.encoding or "utf-8", errors="replace"))
    title = _clean(next((page.meta[k] for k in TITLES if page.meta.get(k)), page.title))
    image = next((page.meta[k] for k in PICTURES if page.meta.get(k)), None)
    picture = _picture(fetcher, urljoin(final, image), picture_to, deadline + TIME_LIMIT) if image else None
    if picture is None:
        picture = _icon(fetcher, page, final, picture_to, deadline + TIME_LIMIT)
        return Preview(title, picture, icon=picture is not None)
    return Preview(title, picture)


def _readable(data: bytes) -> bool:
    try:
        with Image.open(io.BytesIO(data), formats=ICON_TYPES) as image:
            image.verify()
        return True
    except Exception:  # a damaged file can fail in many ways
        return False


def _icon(fetcher: Fetcher, page: _Page, final: str, picture_to: Path, deadline: float) -> Path | None:
    named = [urljoin(final, href) for _, href in sorted(page.icons, key=lambda icon: -icon[0])]
    usual = [urljoin(final, "/apple-touch-icon.png"), urljoin(final, "/favicon.ico")]
    tried = 0
    for url in dict.fromkeys(named + usual):  # in order, each address once
        if tried == ICONS_TRIED or time.monotonic() > deadline:
            break
        tried += 1
        try:
            data, _, _ = fetcher.read(url, "image/*", MAX_ICON, deadline)
        except (Refused, httpx.HTTPError) as e:
            log.info("icon not read: %s", type(e).__name__)
            continue
        if _readable(data):
            picture_to.write_bytes(data)
            return picture_to
    return None
