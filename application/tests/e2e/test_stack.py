"""Sign-in and protections, on a running stack: see conftest.py."""

import os
import time

import httpx
import pytest
from conftest import ENV, PUBLIC, Person, api_me, new_browser, token_request


def test_home_page_and_its_protections():
    r = httpx.get(f"{PUBLIC}/")
    assert r.status_code == 200 and "SaveForDidine" in r.text
    assert "default-src 'self'" in r.headers["Content-Security-Policy"]
    assert r.headers["X-Content-Type-Options"] == "nosniff"


@pytest.mark.parametrize(
    ("accept", "text"), [("fr", "Mot de passe"), ("en", "Password"), ("de", "Mot de passe")]
)
def test_sign_in_page_language(accept, text):
    page = new_browser(headers={"Accept-Language": accept}).get("/oauth2/start?rd=/")
    assert text in page.text


def test_website_sign_in(person):
    browser = person.browser()
    assert browser.get("/webapi/v1/me").json() == {"name": "Didine", "language": None, "theme": None}
    assert all("HttpOnly" in c._rest for c in browser.cookies.jar if c.name.startswith("sfd_session"))


def test_wrong_password(person):
    browser = new_browser()
    person.submit(browser, browser.get("/oauth2/start?rd=/"), password="wrong-password-here")
    assert browser.get("/webapi/v1/me").status_code == 401


def test_changes_only_from_our_own_pages(person):
    browser = person.browser()
    for headers in (
        {},
        {"Origin": "https://evil.example"},
        {"Origin": f"{PUBLIC}.evil.example"},
        {"Origin": "null"},
    ):
        assert browser.patch("/webapi/v1/me", json={"language": "en"}, headers=headers).status_code == 403
    r = browser.patch("/webapi/v1/me", json={"language": "en"}, headers={"Origin": PUBLIC})
    assert r.json() == {"name": "Didine", "language": "en", "theme": None}


def test_people_are_separate(admin, person):
    other = Person(admin, "José")
    try:
        person.browser().patch("/webapi/v1/me", json={"language": "en"}, headers={"Origin": PUBLIC})
        assert other.browser().get("/webapi/v1/me").json() == {
            "name": "José",
            "language": None,
            "theme": None,
        }
    finally:
        admin.call("DELETE", f"/users/{other.id}")


def test_each_entry_accepts_only_its_own_proof(person):
    token, browser = person.phone()["access_token"], person.browser()
    assert api_me(token).json()["name"] == "Didine"
    assert browser.get("/api/v1/me").status_code == 401, "cookie on the phone entry"
    r = httpx.get(f"{PUBLIC}/webapi/v1/me", headers={"Authorization": f"Bearer {token}"})
    assert r.status_code == 401, "token on the website entry"


def test_forged_identity_headers():
    forged = {
        "X-Forwarded-User": "didine",
        "X-Auth-Request-User": "didine",
        "X-Auth-Request-Access-Token": "x",
        "X-Forwarded-Access-Token": "x",
    }
    for path in ("/api/v1/me", "/webapi/v1/me"):
        assert httpx.get(PUBLIC + path, headers=forged).status_code == 401


def test_id_token_is_not_an_access_token(person):
    assert api_me(person.phone()["id_token"]).status_code == 401


def test_phone_stays_signed_in_until_revoked(admin, person):
    tokens = person.phone()
    r = token_request(grant_type="refresh_token", refresh_token=tokens["refresh_token"])
    assert api_me(r.json()["access_token"]).status_code == 200
    client = admin.call("GET", "/clients", params={"clientId": "savefordidine-android"}).json()[0]["id"]
    sessions = admin.call("GET", f"/users/{person.id}/offline-sessions/{client}").json()
    assert len(sessions) == 1
    admin.call("DELETE", f"/sessions/{sessions[0]['id']}", params={"isOffline": "true"})
    r = token_request(grant_type="refresh_token", refresh_token=tokens["refresh_token"])
    assert (r.status_code, r.json()["error"]) == (400, "invalid_grant")


def test_disabled_account(admin, person):
    tokens = person.phone()
    admin.call("PUT", f"/users/{person.id}", json={"enabled": False})
    assert token_request(grant_type="refresh_token", refresh_token=tokens["refresh_token"]).status_code == 400


def test_sign_out_also_closes_keycloak(person):
    browser = person.browser()
    assert browser.get("/oauth2/sign_out?rd=/").status_code == 200
    assert browser.get("/webapi/v1/me").status_code == 401
    assert 'name="password"' in browser.get("/oauth2/start?rd=/").text


def test_change_name_and_password(admin, person):
    browser, own = person.browser(), {"Origin": PUBLIC}
    r = browser.put("/webapi/v1/me/account", json={"first_name": "Zoé", "last_name": "D'Été"}, headers=own)
    assert (r.status_code, r.json()["first_name"], r.json()["last_name"]) == (200, "Zoé", "D'Été"), r.text
    assert browser.get("/webapi/v1/me").json()["name"] == "Zoé"
    user = admin.call("GET", f"/users/{person.id}").json()
    assert (user["username"], user["email"]) == (person.username, f"{person.username}@example.org")

    def change(current, new, headers=own):
        body = {"current": current, "new": new}
        r = browser.put("/webapi/v1/me/password", json=body, headers=headers)
        return r.status_code, r.json().get("code") if r.status_code == 400 else None

    new = "a"  # there are no rules on the choice of a password
    assert change("wrong", new) == (400, "CURRENT_PASSWORD_REFUSED")
    assert change(person.password, new, headers={"Origin": "https://evil.example"}) == (403, None)
    before = len(admin.call("GET", f"/users/{person.id}/sessions").json())
    assert change(person.password, new) == (204, None)
    assert len(admin.call("GET", f"/users/{person.id}/sessions").json()) == before

    old = new_browser()
    person.submit(old, old.get("/oauth2/start?rd=/"))
    assert old.get("/webapi/v1/me").status_code == 401, "the old password no longer works"
    person.password = new
    assert person.browser().get("/webapi/v1/me").status_code == 200


def test_guessing_the_current_password_is_limited(person):
    browser, own = person.browser(), {"Origin": PUBLIC}
    for _ in range(6):
        browser.put("/webapi/v1/me/password", json={"current": "guess", "new": "x" * 20}, headers=own)
    body = {"current": person.password, "new": "x" * 20}
    assert browser.put("/webapi/v1/me/password", json=body, headers=own).status_code == 400


def test_account_page_is_reachable():
    assert httpx.get(f"{PUBLIC}/auth/realms/savefordidine/account/").status_code == 200


@pytest.mark.skipif(bool(ENV.get("DEV_ADMIN_URL")), reason="DEV_ADMIN_URL opens the console on purpose")
@pytest.mark.parametrize(
    "path",
    [
        "/auth",
        "/auth/",
        "/auth/admin/",
        "/auth/admin/master/console/",
        "/auth/admin/realms/savefordidine/users",
        "/auth/realms/master",
        "/auth/realms/master/protocol/openid-connect/token",
        "/auth/%61dmin/master/console/",
        "/auth/realms/savefordidine/../master/account/",
        "/auth/realms/savefordidine/%2e%2e/master/account/",
        "/auth/realms/savefordidine/..;/master/account/",
        "/auth//admin/master/console/",
        "/auth/metrics",
        "/_session",
    ],
)
def test_administration_is_not_public(path):
    # raw path: httpx would tidy it up before sending
    r = httpx.get(httpx.URL(PUBLIC).copy_with(raw_path=path.encode()))
    assert r.status_code in (400, 404), (path, r.status_code)


@pytest.mark.skipif(
    "COOKIE_REFRESH" not in os.environ, reason="needs a stack started with a short COOKIE_REFRESH"
)
def test_website_session_is_renewed(person):
    browser = person.browser()
    before = {c.name: c.value for c in browser.cookies.jar if c.name.startswith("sfd_session")}
    time.sleep(int(os.environ["COOKIE_REFRESH"]) + 1)
    r = browser.get("/webapi/v1/me")
    after = {c.name: c.value for c in browser.cookies.jar if c.name.startswith("sfd_session") and c.value}
    assert r.status_code == 200
    assert before.keys() == after.keys() and before != after
    assert browser.get("/webapi/v1/me").status_code == 200
