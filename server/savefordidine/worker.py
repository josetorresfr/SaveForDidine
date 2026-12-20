"""Background work, in its own container: cleaning of the Trash and of the files."""

import logging
import time
from datetime import timedelta
from pathlib import Path

from sqlalchemy import select

from . import images, library
from .db import Item, User, session_factory
from .settings import get_settings

log = logging.getLogger("worker")

PAUSE = 10
FILES_EVERY = 600
CLEANING_EVERY = 86_400
#: a file this recent may belong to an item still being saved
YOUNG = timedelta(hours=1).total_seconds()
#: a backup that stopped halfway must not block the cleaning for ever
BACKUP_LIMIT = timedelta(hours=6).total_seconds()


def _age(path: Path) -> float:
    try:
        return time.time() - path.stat().st_mtime
    except FileNotFoundError:
        return 0.0


def backup_running() -> bool:
    """backup.sh creates this file first: nothing may disappear between its two copies."""
    mark = get_settings().data_dir / "backup-running"
    return mark.exists() and _age(mark) < BACKUP_LIMIT


def clean_trash() -> None:
    with session_factory()() as db:
        users = list(db.scalars(select(User.id)))
    for id in users:
        with session_factory().begin() as db:
            user = db.get(User, id, with_for_update=True)
            if user and (removed := library.daily_cleaning(db, user)):
                log.info("%s items removed after %s days in the Trash", removed, library.TRASH_DAYS)


def clean_files() -> None:
    """Deletes the files whose item no longer exists."""
    for path in images.folder("incoming").iterdir():
        if _age(path) > YOUNG:
            path.unlink(missing_ok=True)
    old = [p for p in images.folder().iterdir() if _age(p) > YOUNG]
    with session_factory()() as db:
        known = {str(id) for id in db.scalars(select(Item.id))}
    orphans = [p for p in old if p.name.removesuffix(".webp") not in known]
    for path in orphans:
        path.unlink(missing_ok=True)
    if orphans:
        log.info("%s files removed", len(orphans))


def main() -> None:
    logging.basicConfig(level=logging.INFO, format="%(levelname)s %(name)s %(message)s")
    log.info("started")
    every = {clean_trash: CLEANING_EVERY, clean_files: FILES_EVERY}
    due = dict.fromkeys(every, 0.0)
    while True:
        for work, when in due.items():
            if time.monotonic() >= when and not backup_running():
                due[work] = time.monotonic() + every[work]
                try:
                    work()
                except Exception:
                    log.exception("%s failed", work.__name__)
        (get_settings().data_dir / "worker-alive").touch()
        time.sleep(PAUSE)


if __name__ == "__main__":
    main()
