import json
import os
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

from alembic import command  # noqa: E402
from alembic.config import Config  # noqa: E402
from fastapi.testclient import TestClient  # noqa: E402
from sqlalchemy import func, select  # noqa: E402

from savefordidine import auth  # noqa: E402
from savefordidine.accounts import Accounts, get_accounts  # noqa: E402
from savefordidine.db import Base, User, session_factory  # noqa: E402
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


def test_server_information_is_public(client):
    body = client.get("/api/v1/server").json()
    assert body == {
        "product": "savefordidine",
        "issuer": ISSUER,
        "android_client_id": "savefordidine-android",
    }


def test_first_visit_creates_one_user(client):
    for _ in range(2):
        r = client.get("/api/v1/me", headers=bearer(token(given_name="Didine")))
        assert r.status_code == 200
        assert r.json() == {"name": "Didine", "language": None, "theme": None}
    with session_factory()() as db:
        assert db.scalar(select(func.count()).select_from(User)) == 1


def test_language_is_kept_per_person(client):
    assert (
        client.patch("/api/v1/me", json={"language": "en"}, headers=bearer(token())).json()["language"]
        == "en"
    )
    assert client.get("/api/v1/me", headers=bearer(token())).json()["language"] == "en"
    assert client.get("/api/v1/me", headers=bearer(token(sub="jose"))).json()["language"] is None


def test_name_comes_from_keycloak_then_from_the_token(client, keycloak):
    headers = bearer(token(given_name="Old name"))
    assert client.get("/api/v1/me", headers=headers).json()["name"] == "Didine"
    keycloak.down = True
    assert client.get("/api/v1/me", headers=headers).json()["name"] == "Old name"


def test_change_one_s_name(client, keycloak):
    body = {"first_name": "  Claudine ", "last_name": "Torres"}
    r = client.put("/api/v1/me/account", json=body, headers=bearer(token()))
    assert r.json() == {
        "username": "didine",
        "first_name": "Claudine",
        "last_name": "Torres",
    }
    assert keycloak.users["didine"]["email"] == "didine@example.org", "the rest of the account is kept"
    assert keycloak.users["jose"]["firstName"] == "José"


@pytest.mark.parametrize(
    ("body", "status", "code"),
    [
        ({"first_name": " ", "last_name": "T"}, 422, "INVALID_REQUEST"),
        ({"first_name": "D", "last_name": "T" * 101}, 422, "INVALID_REQUEST"),
        ({"first_name": "D", "last_name": "T", "username": "jose"}, 422, "INVALID_REQUEST"),
        ({"first_name": "<b>", "last_name": "T"}, 400, "NAME_REFUSED"),
    ],
)
def test_refused_names(client, keycloak, body, status, code):
    r = client.put("/api/v1/me/account", json=body, headers=bearer(token()))
    assert (r.status_code, r.json()["code"]) == (status, code)
    assert keycloak.users["didine"]["firstName"] == "Didine"


def change_password(client, current="current password", new="a brand new password"):
    return client.put("/api/v1/me/password", json={"current": current, "new": new}, headers=bearer(token()))


def test_change_one_s_password(client, keycloak, caplog):
    caplog.set_level("DEBUG")
    assert change_password(client).status_code == 204
    assert keycloak.passwords == {"didine": "a brand new password", "jose": "other password"}
    assert keycloak.sessions == 0, "the session opened by the check is closed"
    assert "brand new" not in caplog.text and "current password" not in caplog.text


@pytest.mark.parametrize(
    ("change", "code"),
    [
        ({"current": "other password"}, "CURRENT_PASSWORD_REFUSED"),
        ({"new": "refused"}, "PASSWORD_REFUSED"),
    ],
)
def test_refused_passwords(client, keycloak, change, code):
    r = change_password(client, **change)
    assert (r.status_code, r.json()) == (400, {"code": code})
    assert keycloak.passwords["didine"] == "current password"


def test_refused_request_does_not_repeat_the_password(client):
    r = change_password(client, current="", new="my secret choice")
    assert r.status_code == 422 and "secret choice" not in r.text


def test_refused_administration_token_is_renewed(client, keycloak):
    headers = bearer(token())
    assert client.get("/api/v1/me/account", headers=headers).status_code == 200
    keycloak.admin_token = "renewed"
    assert client.get("/api/v1/me/account", headers=headers).status_code == 503
    assert client.get("/api/v1/me/account", headers=headers).status_code == 200


def test_account_needs_a_token_and_keycloak(client, keycloak):
    assert client.get("/api/v1/me/account").status_code == 401
    assert client.put("/api/v1/me/password", json={"current": "a", "new": "b"}).status_code == 401
    keycloak.down = True
    assert client.get("/api/v1/me/account", headers=bearer(token())).status_code == 503
    assert change_password(client).status_code == 503


def test_theme_and_language_are_changed_separately(client):
    def patch(**body):
        return client.patch("/api/v1/me", json=body, headers=bearer(token())).json()

    assert patch(language="en")["theme"] is None
    assert patch(theme="album") == {"name": "Didine", "language": "en", "theme": "album"}
    assert patch(language="fr")["theme"] == "album"


@pytest.mark.parametrize("body", [{"theme": "dark"}, {"theme": None}, {"language": None}, {"name": "x"}])
def test_unknown_preference_is_refused(client, body):
    assert client.patch("/api/v1/me", json=body, headers=bearer(token())).status_code == 422


def test_unknown_language_is_refused(client):
    assert client.patch("/api/v1/me", json={"language": "de"}, headers=bearer(token())).status_code == 422


@pytest.mark.parametrize(
    "headers",
    [
        {},
        {"Authorization": "Basic abc"},
        bearer("not-a-token"),
        bearer(token(key=OTHER_KEY)),
        bearer(token(exp=int(time.time()) - 120)),
        bearer(token(aud="http://localhost/mcp")),
        bearer(token(iss="http://elsewhere/realms/savefordidine")),
        bearer(token(without=["sub"])),
        bearer(token(without=["exp"])),
        bearer(token(without=["aud"])),
        bearer(token(key="x" * 32, algorithm="HS256")),
        bearer(token(key=None, algorithm="none")),
        {"X-Forwarded-User": "didine", "X-Auth-Request-User": "didine"},
    ],
    ids=["none", "basic", "garbage", "signature", "expired", "audience", "issuer", "no-sub", "no-exp",
         "no-aud", "hs256", "alg-none", "forged-headers"],
)  # fmt: skip
def test_refused_identity(client, headers):
    r = client.get("/api/v1/me", headers=headers)
    assert r.status_code == 401
    assert r.json() == {"code": "UNAUTHENTICATED"}
    assert r.headers["WWW-Authenticate"].startswith("Bearer")


def test_unreachable_keycloak_is_not_a_refusal(client, monkeypatch):
    def unreachable(token, settings):
        raise jwt.PyJWKClientConnectionError("down")

    monkeypatch.setattr(auth, "signing_key", unreachable)
    assert client.get("/api/v1/me", headers=bearer(token())).status_code == 503


def test_migrations_match_the_models():
    from alembic.autogenerate import compare_metadata
    from alembic.migration import MigrationContext

    with session_factory()() as db:
        assert compare_metadata(MigrationContext.configure(db.connection()), Base.metadata) == []
