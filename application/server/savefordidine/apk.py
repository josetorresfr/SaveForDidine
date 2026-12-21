"""The Android application, offered to signed-in people only (APK-1).

A release puts `savefordidine.apk` and `version.json` in deploy/apk (build/build-apk.ps1), which
compose.yaml mounts on /app/apk. Without a release, the routes answer that there is none.
"""

import hashlib
import json
import logging
from functools import lru_cache
from pathlib import Path

from fastapi import APIRouter
from fastapi.responses import FileResponse
from pydantic import BaseModel

from .deps import Claims
from .errors import ApiError
from .settings import get_settings

log = logging.getLogger(__name__)
router = APIRouter(prefix="/app")
FILE = "savefordidine.apk"


class Notes(BaseModel):
    fr: str = ""
    en: str = ""


class Version(BaseModel):
    version_code: int
    version_name: str
    size: int
    sha256: str
    notes: Notes = Notes()


@lru_cache
def _read(folder: Path, changed: float) -> Version:
    """Read again when the file changes; the checksum is checked once, not at each request."""
    described = json.loads((folder / "version.json").read_text(encoding="utf-8"))
    data = (folder / FILE).read_bytes()
    version = Version(**described, size=len(data))
    if hashlib.sha256(data).hexdigest() != version.sha256.lower():
        raise ValueError("the APK is not the one described in version.json")
    return version


def current() -> Version:
    folder = get_settings().apk_dir
    try:
        return _read(folder, (folder / FILE).stat().st_mtime + (folder / "version.json").stat().st_mtime)
    except FileNotFoundError as e:
        raise ApiError(404, "NO_APK") from e
    except ValueError as e:  # a mistake in the release: better offer nothing than a wrong file
        log.error("apk not offered: %s", e)
        raise ApiError(404, "NO_APK") from e


@router.get("/version")
def get_version(_: Claims) -> Version:
    return current()


@router.get("/apk")
def get_apk(_: Claims) -> FileResponse:
    version = current()
    return FileResponse(
        get_settings().apk_dir / FILE,
        media_type="application/vnd.android.package-archive",
        filename=f"savefordidine-{version.version_name}.apk",
        headers={"Cache-Control": "private, no-cache"},
    )
