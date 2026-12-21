"""The About window: versions really running, for signed-in people only."""

from importlib import metadata

from conftest import bearer, token

from savefordidine import about
from savefordidine.settings import get_settings


def test_versions(client, monkeypatch, tmp_path):
    settings = get_settings()
    monkeypatch.setattr(settings, "keycloak_image", "quay.io/keycloak/keycloak:26.8.3")
    monkeypatch.setattr(settings, "oauth2_proxy_image", "quay.io/oauth2-proxy/oauth2-proxy:v7.15.6")
    monkeypatch.setattr(settings, "apk_dir", tmp_path)  # no release
    r = client.get("/api/v1/about", headers=bearer(token()))
    assert r.status_code == 200
    body = r.json()
    assert body["version"] == about._project()[0] and body["android"] is None
    components = {x["name"]: x["version"] for x in body["components"]}
    assert components["Keycloak"] == "26.8.3" and components["oauth2-proxy"] == "7.15.6"
    assert components["PostgreSQL"][0].isdigit()
    libraries = {x["name"]: x["version"] for x in body["libraries"]}
    assert libraries["fastapi"] == metadata.version("fastapi") and "psycopg" in libraries


def test_only_after_signing_in(client):
    assert client.get("/api/v1/about").status_code == 401


def test_image_tags():
    assert about._tag("postgres:18.7-alpine") == "18.7-alpine"
    assert about._tag("localhost:5000/keycloak") == "?"
    assert about._tag("") == "?"
