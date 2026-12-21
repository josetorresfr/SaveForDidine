"""Title and picture of a saved link, read by the worker from the site itself.

The address comes from a user, so the server must never be used to reach its own network (design 7.4):
only http and https on ports 80 and 443, every address of the name checked, the connection made to the
address that was checked, each redirect checked again, and small limits on time and size.
"""

import ipaddress
import logging
import socket
import time
from collections.abc import Callable, Iterator
from contextlib import contextmanager
from dataclasses import dataclass
from html.parser import HTMLParser
from pathlib import Path
from urllib.parse import urljoin, urlsplit

import httpx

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


def _clean(text: str | None) -> str | None:
    text = " ".join((text or "").replace("\x00", "").split())
    return text[:MAX_TITLE] or None


def fetch(fetcher: Fetcher, url: str, picture_to: Path) -> Preview:
    """Reads the page, then its picture if it has one. A picture that fails does not lose the title."""
    deadline = time.monotonic() + TIME_LIMIT
    body, response, final = fetcher.read(url, "text/html,application/xhtml+xml", MAX_PAGE, deadline)
    kind = response.headers.get("content-type", "").split(";")[0].strip().lower()
    if kind not in ("text/html", "application/xhtml+xml", ""):
        raise Refused("not a page")
    page = _Page()
    page.feed(body.decode(response.encoding or "utf-8", errors="replace"))
    title = _clean(next((page.meta[k] for k in TITLES if page.meta.get(k)), page.title))
    image = next((page.meta[k] for k in PICTURES if page.meta.get(k)), None)
    picture = None
    if image:
        try:
            data, _, _ = fetcher.read(urljoin(final, image), "image/*", MAX_IMAGE, deadline + TIME_LIMIT)
            picture_to.write_bytes(data)
            picture = picture_to
        except (Refused, httpx.HTTPError) as e:
            log.info("preview picture not read: %s", type(e).__name__)
    return Preview(title, picture)
