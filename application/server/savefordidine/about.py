"""What the website's About window shows about the server: its version, its libraries and its components.

The versions are the ones really running: the libraries are read from the installed packages, PostgreSQL
answers for itself, and compose.yaml gives the images of Keycloak and oauth2-proxy (KEYCLOAK_IMAGE,
OAUTH2_PROXY_IMAGE). pyproject.toml is copied into the image for the version and the list of libraries.
"""

import platform
import re
import tomllib
from functools import lru_cache
from importlib import metadata
from pathlib import Path

from fastapi import APIRouter
from pydantic import BaseModel
from sqlalchemy import text

from . import apk
from .deps import Claims, Db
from .errors import ApiError
from .settings import get_settings

router = APIRouter()
PROJECT = Path(__file__).parent.parent / "pyproject.toml"


class Part(BaseModel):
    name: str
    version: str


class About(BaseModel):
    version: str
    android: str | None
    components: list[Part]
    libraries: list[Part]


def _tag(image: str) -> str:
    """quay.io/keycloak/keycloak:26.8.3 -> 26.8.3; v7.15.6 -> 7.15.6"""
    tag = image.rpartition(":")[2] if ":" in image.rpartition("/")[2] else ""
    return tag.removeprefix("v") or "?"


@lru_cache
def _project() -> tuple[str, list[Part]]:
    project = tomllib.loads(PROJECT.read_text(encoding="utf-8"))["project"]
    libraries = []
    for requirement in project["dependencies"]:
        name = re.split(r"[\[<>=!~ ;]", requirement, maxsplit=1)[0]
        try:
            libraries.append(Part(name=name, version=metadata.version(name)))
        except metadata.PackageNotFoundError:
            libraries.append(Part(name=name, version="?"))
    return project["version"], sorted(libraries, key=lambda x: x.name.lower())


@router.get("/about")
def get_about(_: Claims, db: Db) -> About:
    settings = get_settings()
    version, libraries = _project()
    try:
        android = apk.current().version_name
    except ApiError:
        android = None
    postgres = db.execute(text("SHOW server_version")).scalar_one().split(" ")[0]
    components = [
        Part(name="Python", version=platform.python_version()),
        Part(name="PostgreSQL", version=postgres),
        Part(name="Keycloak", version=_tag(settings.keycloak_image)),
        Part(name="oauth2-proxy", version=_tag(settings.oauth2_proxy_image)),
    ]
    return About(version=version, android=android, components=components, libraries=libraries)
