import time

import jwt
import pytest
from conftest import ISSUER, OTHER_KEY, bearer, token
from sqlalchemy import func, select

from savefordidine import auth
from savefordidine.db import Base, User, session_factory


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
