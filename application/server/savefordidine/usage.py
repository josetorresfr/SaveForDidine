"""Disk space used by the libraries, for the administrator (admin.py usage, and the Cockpit page).

The sizes are those of the files really there, not the ones written in the database.
"""

import os
import shutil
from dataclasses import dataclass, field

from sqlalchemy import func, select
from sqlalchemy.orm import Session

from . import images
from .accounts import Accounts
from .db import Item, User
from .errors import ApiError
from .settings import get_settings


@dataclass
class Person:
    #: identifier of the Keycloak account
    id: str
    #: None when Keycloak does not know this account, or does not answer
    username: str | None = None
    items: int = 0
    images: int = 0
    videos: int = 0
    #: thumbnails, and the pictures of links
    previews: int = 0
    #: part of the bytes above that emptying the Trash would free
    trash: int = 0
    total: int = 0


@dataclass
class Usage:
    images: int = 0
    videos: int = 0
    previews: int = 0
    #: files being received, or waiting for the worker to delete them
    other: int = 0
    #: the libraries' database; Keycloak has its own
    database: int = 0
    total: int = 0
    disk_size: int = 0
    disk_free: int = 0
    people: list[Person] = field(default_factory=list)


def _username(accounts: Accounts, sub: str) -> str | None:
    try:
        return accounts.get(sub).username
    except ApiError:
        return None


def measure(db: Session, accounts: Accounts) -> Usage:
    usage = Usage()
    people = {id: Person(sub) for id, sub in db.execute(select(User.id, User.sub))}
    items = {}
    for id, owner, type, deleted_at in db.execute(select(Item.id, Item.user_id, Item.type, Item.deleted_at)):
        items[str(id)] = (owner, type, deleted_at is not None)
        if owner in people:
            people[owner].items += 1
    for name in ("images", "incoming"):
        with os.scandir(images.folder(name)) as files:
            for file in files:
                try:
                    size = file.stat().st_size
                except FileNotFoundError:  # deleted in the meantime
                    continue
                owner, type, in_trash = items.get(file.name.removesuffix(".webp"), (None, None, False))
                if name != "images" or owner not in people:
                    usage.other += size
                    continue
                kind = "previews" if file.name.endswith(".webp") else f"{type}s"
                for counted in (usage, people[owner]):
                    setattr(counted, kind, getattr(counted, kind) + size)
                people[owner].total += size
                people[owner].trash += size if in_trash else 0
    usage.database = db.scalar(select(func.pg_database_size(func.current_database())))
    usage.total = usage.images + usage.videos + usage.previews + usage.other + usage.database
    usage.disk_size, _, usage.disk_free = shutil.disk_usage(get_settings().data_dir)
    usage.people = sorted(people.values(), key=lambda p: (-p.total, p.id))
    for person in usage.people:
        person.username = _username(accounts, person.id)
    return usage


def readable(size: int) -> str:
    if size < 1024:
        return f"{size} B"
    value, units = float(size), ["KB", "MB", "GB", "TB"]
    while (value := value / 1024) >= 1024 and len(units) > 1:
        del units[0]
    return f"{value:.1f} {units[0]}"


def as_text(usage: Usage) -> str:
    rows = [("", "ITEMS", "IMAGES", "VIDEOS", "PREVIEWS", "TOTAL", "IN TRASH")]
    for p in usage.people:
        sizes = (readable(n) for n in (p.images, p.videos, p.previews, p.total, p.trash))
        rows.append((p.username or p.id, str(p.items), *sizes))
    widths = [max(map(len, column)) for column in zip(*rows, strict=True)]
    lines = [
        f"{name:<{widths[0]}}  "
        + "  ".join(f"{cell:>{w}}" for cell, w in zip(cells, widths[1:], strict=True))
        for name, *cells in rows
    ]
    summary = [
        ("Images", usage.images),
        ("Videos", usage.videos),
        ("Previews", usage.previews),
        ("Being received or deleted", usage.other),
        ("Database of the libraries", usage.database),
        ("Total", usage.total),
        ("Free on the disk", usage.disk_free),
        ("Size of the disk", usage.disk_size),
    ]
    return "\n".join([*lines, "", *(f"{name:<26}{readable(size):>10}" for name, size in summary)])
