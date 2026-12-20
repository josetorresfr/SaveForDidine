"""End-to-end checks on a running stack (docker compose up in deploy/, development settings).

Creates its own accounts in Keycloak with the administrator of deploy/.env, and deletes them at the end.
Not for a server in use.
"""

import base64
import hashlib
import html
import re
import secrets
import time
from pathlib import Path
from urllib.parse import parse_qs, urlsplit

import httpx
import pytest

ENV = dict(
    line.split("=", 1)
    for line in (Path(__file__).parents[2] / "deploy/.env").read_text(encoding="utf-8").splitlines()
    if "=" in line and not line.startswith("#")
)
PUBLIC = ENV["PUBLIC_URL"]
ADMIN = f"http://127.0.0.1:{ENV['KEYCLOAK_ADMIN_PORT']}/auth"
OIDC = "/auth/realms/savefordidine/protocol/openid-connect"
REDIRECT = "com.savefordidine.app:/oauth2redirect"


class Admin:
    def __init__(self) -> None:
        self.http = httpx.Client(base_url=ADMIN, timeout=20)
        self.sign_in()

    def sign_in(self) -> None:
        self.until = time.monotonic() + 30  # the token lasts a minute
        form = {
            "grant_type": "password",
            "client_id": "admin-cli",
            "username": ENV["KEYCLOAK_ADMIN"],
            "password": ENV["KEYCLOAK_ADMIN_PASSWORD"],
        }
        r = self.http.post("/realms/master/protocol/openid-connect/token", data=form)
        r.raise_for_status()
        self.http.headers["Authorization"] = f"Bearer {r.json()['access_token']}"

    def call(self, method: str, path: str, **kwargs) -> httpx.Response:
        if time.monotonic() > self.until:
            self.sign_in()
        r = self.http.request(method, f"/admin/realms/savefordidine{path}", **kwargs)
        r.raise_for_status()
        return r


class Person:
    def __init__(self, admin: Admin, first_name: str) -> None:
        self.admin, self.first_name = admin, first_name
        self.username = f"e2e-{secrets.token_hex(4)}"
        self.password = secrets.token_urlsafe(18)
        body = {
            "username": self.username,
            "firstName": first_name,
            "lastName": "Test",
            "email": f"{self.username}@example.org",
            "enabled": True,
            "credentials": [{"type": "password", "value": self.password, "temporary": False}],
        }
        self.id = admin.call("POST", "/users", json=body).headers["Location"].rsplit("/", 1)[1]

    def submit(
        self, browser: httpx.Client, page: httpx.Response, password: str | None = None
    ) -> httpx.Response:
        action = re.search(r'<form[^>]*action="([^"]+)"', page.text)
        assert action, page.text[:500]
        form = {"username": self.username, "password": password or self.password}
        return browser.post(html.unescape(action[1]), data=form)

    def browser(self) -> httpx.Client:
        """A browser signed in to the website."""
        browser = new_browser()
        r = self.submit(browser, browser.get("/oauth2/start?rd=/"))
        assert r.status_code == 200 and r.url.path == "/", (r.status_code, r.url)
        return browser

    def phone(self) -> dict:
        """Tokens obtained the way the Android application does it."""
        verifier = secrets.token_urlsafe(48)
        challenge = base64.urlsafe_b64encode(hashlib.sha256(verifier.encode()).digest()).rstrip(b"=").decode()
        params = {
            "client_id": "savefordidine-android",
            "response_type": "code",
            "redirect_uri": REDIRECT,
            "scope": "openid offline_access",
            "code_challenge": challenge,
            "code_challenge_method": "S256",
            "state": "s",
        }
        browser = new_browser()
        page = browser.get(f"{OIDC}/auth", params=params)
        browser.follow_redirects = False
        r = self.submit(browser, page)
        assert r.status_code == 302 and r.headers["Location"].startswith(REDIRECT), r.text[:500]
        code = parse_qs(urlsplit(r.headers["Location"]).query)["code"][0]
        r = token_request(
            grant_type="authorization_code", code=code, redirect_uri=REDIRECT, code_verifier=verifier
        )
        assert r.status_code == 200, r.text
        return r.json()


class Browser(httpx.Client):
    """Like real browsers, sends the Secure cookies of Keycloak to http://localhost."""

    def build_request(self, *args, **kwargs) -> httpx.Request:
        return super().build_request(*args, **self._accept(kwargs))

    def _build_redirect_request(self, request, response):
        self._accept({})
        return super()._build_redirect_request(request, response)

    def _accept(self, kwargs: dict) -> dict:
        for cookie in self.cookies.jar:
            cookie.secure = False
        return kwargs


def new_browser(**kwargs) -> httpx.Client:
    return Browser(base_url=PUBLIC, follow_redirects=True, timeout=20, **kwargs)


def token_request(**form) -> httpx.Response:
    return httpx.post(f"{PUBLIC}{OIDC}/token", data={"client_id": "savefordidine-android"} | form, timeout=20)


def api_me(token: str) -> httpx.Response:
    return httpx.get(f"{PUBLIC}/api/v1/me", headers={"Authorization": f"Bearer {token}"})


@pytest.fixture(scope="session")
def admin():
    return Admin()


@pytest.fixture
def person(admin):
    p = Person(admin, "Didine")
    yield p
    admin.call("DELETE", f"/users/{p.id}")
