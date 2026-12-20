"""The application is offered to signed-in people only, and only when it is the one described."""

import hashlib
import json

import pytest
from conftest import bearer, token

from savefordidine import apk
from savefordidine.settings import get_settings


@pytest.fixture
def release(tmp_path, monkeypatch):
    monkeypatch.setattr(get_settings(), "apk_dir", tmp_path)

    def publish(data: bytes = b"PK fake apk", code: int = 4, checksum: str | None = None):
        (tmp_path / "savefordidine.apk").write_bytes(data)
        described = {
            "version_code": code,
            "version_name": f"0.{code}",
            "sha256": checksum or hashlib.sha256(data).hexdigest(),
            "notes": {"fr": "Aperçus des liens", "en": "Link previews"},
        }
        (tmp_path / "version.json").write_text(json.dumps(described), encoding="utf-8")
        apk._read.cache_clear()

    return publish


def test_without_a_release(client, release):
    r = client.get("/api/v1/app/version", headers=bearer(token()))
    assert (r.status_code, r.json()) == (404, {"code": "NO_APK"})


def test_version_and_download(client, release):
    release()
    r = client.get("/api/v1/app/version", headers=bearer(token()))
    assert (
        r.json()["version_code"] == 4
        and r.json()["size"] == 11
        and r.json()["notes"]["en"] == "Link previews"
    )
    r = client.get("/api/v1/app/apk", headers=bearer(token()))
    assert r.content == b"PK fake apk"
    assert r.headers["content-type"] == "application/vnd.android.package-archive"
    assert 'filename="savefordidine-0.4.apk"' in r.headers["content-disposition"]


def test_only_after_signing_in(client, release):
    release()
    for path in ("/api/v1/app/version", "/api/v1/app/apk"):
        assert client.get(path).status_code == 401


def test_a_file_that_is_not_the_one_described_is_not_offered(client, release):
    release(checksum="0" * 64)
    for path in ("/api/v1/app/version", "/api/v1/app/apk"):
        assert client.get(path, headers=bearer(token())).json() == {"code": "NO_APK"}
