"""A server on a real PostgreSQL, with a stand-in for Keycloak."""

import json
import os
import tempfile
import time
from urllib.parse import parse_qs

import httpx
import jwt
import pytest
from cryptography.hazmat.primitives.asymmetric import rsa

ISSUER = "http://localhost/auth/realms/savefordidine"
os.environ.setdefault("OIDC_ISSUER", ISSUER)
os.environ.setdefault("OIDC_JWKS_URL", "http://127.0.0.1:9/unused")
os.environ.setdefault("KEYCLOAK_URL", "http://keycloak/auth")
os.environ.setdefault("ACCOUNT_CLIENT_SECRET", "client-secret")
os.environ.setdefault("DATA_DIR", tempfile.mkdtemp())

from alembic import command  # noqa: E402
from alembic.config import Config  # noqa: E402
from fastapi.testclient import TestClient  # noqa: E402

from savefordidine import auth  # noqa: E402
from savefordidine.accounts import Accounts, get_accounts  # noqa: E402
from savefordidine.db import User, session_factory  # noqa: E402
from savefordidine.main import create_app  # noqa: E402
from savefordidine.settings import get_settings  # noqa: E402

KEY = rsa.generate_private_key(public_exponent=65537, key_size=2048)
OTHER_KEY = rsa.generate_private_key(public_exponent=65537, key_size=2048)


def token(key=KEY, algorithm="RS256", without=(), **changes) -> str:
    now = int(time.time())
    claims = {
        "iss": ISSUER,
        "aud": "savefordidine-api",
        "sub": "didine",
        "iat": now,
        "exp": now + 300,
    } | changes
    return jwt.encode({k: v for k, v in claims.items() if k not in without}, key, algorithm=algorithm)


def bearer(value: str) -> dict[str, str]:
    return {"Authorization": f"Bearer {value}"}


@pytest.fixture(scope="session", autouse=True)
def schema():
    command.upgrade(Config("alembic.ini"), "head")


class FakeKeycloak:
    """Two accounts; just enough of Keycloak to see what the server asks of it."""

    def __init__(self) -> None:
        self.down = False
        self.admin_token = "admin"
        self.sessions = 0
        self.passwords = {"didine": "current password", "jose": "other password"}
        self.users = {
            s: {"id": s, "username": s, "firstName": f, "lastName": "Torres", "email": f"{s}@example.org"}
            for s, f in (("didine", "Didine"), ("jose", "José"))
        }

    def __call__(self, request: httpx.Request) -> httpx.Response:
        if self.down:
            raise httpx.ConnectError("down")
        path = request.url.path.removeprefix("/auth")
        if path.endswith("/logout"):
            self.sessions -= 1
            return httpx.Response(204)
        if path.endswith("/token"):
            form = {k: v[0] for k, v in parse_qs(request.content.decode()).items()}
            assert form["client_secret"] == "client-secret"
            if form["grant_type"] == "client_credentials":
                return httpx.Response(200, json={"access_token": self.admin_token, "expires_in": 300})
            if self.passwords[form["username"]] != form["password"]:
                return httpx.Response(401, json={"error": "invalid_grant"})
            self.sessions += 1
            return httpx.Response(200, json={"access_token": "x", "refresh_token": "r"})
        if request.headers["Authorization"] != f"Bearer {self.admin_token}":
            return httpx.Response(401)
        sub, _, rest = path.removeprefix("/admin/realms/savefordidine/users/").partition("/")
        body = json.loads(request.content) if request.content else None
        match request.method, rest:
            case "GET", "":
                return httpx.Response(200, json=self.users[sub])
            case "PUT", "":
                if "<" in body["firstName"]:
                    return httpx.Response(400, json={"errorMessage": "error-person-name-invalid-character"})
                self.users[sub] = body
                return httpx.Response(204)
            case "PUT", "reset-password":
                if body["value"] == "refused":
                    return httpx.Response(400, json={"error": "invalidPassword"})
                self.passwords[sub] = body["value"]
                return httpx.Response(204)
        raise AssertionError((request.method, path))


@pytest.fixture
def keycloak():
    return FakeKeycloak()


@pytest.fixture
def client(monkeypatch, keycloak):
    with session_factory().begin() as db:
        db.query(User).delete()
    monkeypatch.setattr(auth, "signing_key", lambda token, settings: KEY.public_key())
    app = create_app()
    accounts = Accounts(get_settings(), httpx.MockTransport(keycloak))
    app.dependency_overrides[get_accounts] = lambda: accounts
    return TestClient(app)


@pytest.fixture
def didine(client):
    from test_library import Person

    return Person(client, "didine")
