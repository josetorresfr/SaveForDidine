"""Background work, in its own container: link previews, cleaning of the Trash and of the files."""

import logging
import os
import time
import uuid
from datetime import timedelta
from pathlib import Path

import httpx
from sqlalchemy import select

from . import images, library, previews
from .db import Item, ItemUrl, User, session_factory
from .errors import ApiError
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


ATTEMPTS = 3
#: after a failure: a site may be down for a moment
RETRY = (timedelta(minutes=1), timedelta(minutes=30))
PREVIEWS_AT_ONCE = 20


def _next_links() -> list[tuple[uuid.UUID, str]]:
    with session_factory()() as db:
        query = (
            select(ItemUrl.item_id, ItemUrl.address)
            .where(ItemUrl.preview == "waiting", ItemUrl.next_attempt <= library.now())
            .order_by(ItemUrl.next_attempt)
            .limit(PREVIEWS_AT_ONCE)
        )
        return [(id, address) for id, address in db.execute(query)]


def make_previews(fetcher: previews.Fetcher | None = None) -> int:
    """Reads the title and picture of links saved recently. Returns how many were tried."""
    links = _next_links()
    if not links:
        return 0
    fetcher = fetcher or previews.Fetcher()
    for id, address in links:
        found, failed, final = None, False, False
        picture, small = images.temporary(), images.temporary()
        try:
            found = previews.fetch(fetcher, address, picture)
            if found.picture:
                try:
                    (images.icon if found.icon else images.read)(found.picture, small)
                except ApiError:
                    found.picture = None
        except previews.Refused as e:
            log.info("preview refused: %s", e)
            failed = final = True
        except (httpx.HTTPError, OSError, ValueError) as e:
            log.info("preview failed: %s", type(e).__name__)
            failed = True
        finally:
            picture.unlink(missing_ok=True)
        try:
            _keep(id, found, small if found and found.picture else None, failed, final)
        finally:
            small.unlink(missing_ok=True)
    return len(links)


def _keep(
    id: uuid.UUID, found: previews.Preview | None, small: Path | None, failed: bool, final: bool
) -> None:
    with session_factory().begin() as db:
        link = db.get(ItemUrl, id)
        if link is None:
            return  # deleted in the meantime
        user = db.get(User, link.user_id, with_for_update=True)
        item = db.get(Item, id)
        if user is None or item is None:
            return
        if failed:
            link.attempts += 1
            if final or link.attempts >= ATTEMPTS:
                link.preview = "failed"
            else:
                link.next_attempt = library.now() + RETRY[link.attempts - 1]
            return
        link.preview = "done"
        changed = False
        if found and found.title and not item.title:  # a title given by the person stays
            item.title, changed = found.title, True
        if small is not None:
            os.replace(small, images.thumbnail(id))
            link.picture = changed = True
        if changed:
            library.refreshed(user, item)


def main() -> None:
    logging.basicConfig(level=logging.INFO, format="%(levelname)s %(name)s %(message)s")
    logging.getLogger("httpx").setLevel(logging.WARNING)  # the addresses people save stay out of the logs
    log.info("started")
    every = {make_previews: PAUSE, clean_trash: CLEANING_EVERY, clean_files: FILES_EVERY}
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
