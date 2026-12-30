"""The rules of a library. Every function works on one person's library only.

A change needs the user row locked first (deps.ChangingUser): it gives the revision numbers.
"""

import uuid
from collections.abc import Iterable
from datetime import UTC, datetime, timedelta

from sqlalchemy import ColumnElement, and_, delete, exists, func, or_, select
from sqlalchemy.orm import Session

from . import videos
from .db import Group, Item, ItemImage, ItemUrl, ItemVideo, Removal, User
from .errors import ApiError
from .images import Details
from .text import address_key, plain

TRASH_DAYS = 30
REMOVALS_DAYS = 180


def now() -> datetime:
    return datetime.now(UTC)


def next_revision(user: User) -> int:
    user.revision += 1
    return user.revision


def touch(user: User, item: Item, when: datetime | None = None) -> None:
    item.search = plain(" ".join(filter(None, (item.title, item.link and item.link.address, item.note))))
    item.changed_at = when or now()
    item.revision = next_revision(user)


# --- Items


def get_item(db: Session, user: User, id: uuid.UUID) -> Item:
    """Someone else's item is "not found", like one that does not exist."""
    item = db.scalar(select(Item).where(Item.id == id, Item.user_id == user.id))
    if item is None:
        raise ApiError(404, "NOT_FOUND")
    return item


def own_group(db: Session, user: User, id: uuid.UUID | None) -> uuid.UUID | None:
    """A group deleted in the meantime becomes the Inbox."""
    return id and db.scalar(select(Group.id).where(Group.id == id, Group.user_id == user.id))


def already_sent(db: Session, user: User, id: uuid.UUID) -> Item | None:
    """The phone sends again when it did not receive the answer: the id it chose tells us."""
    if db.scalar(select(exists().where(Removal.user_id == user.id, Removal.id == id))):
        raise ApiError(410, "GONE")
    if db.scalar(select(exists().where(Item.id == id))):
        return get_item(db, user, id)
    return None


def add_link(
    db: Session,
    user: User,
    id: uuid.UUID,
    address: str,
    title: str | None,
    note: str | None,
    group_id: uuid.UUID | None,
    created_at: datetime,
) -> tuple[str, Item]:
    if item := already_sent(db, user, id):
        return "exists", item
    key = address_key(address)
    if key is None:
        raise ApiError(422, "NOT_A_LINK")
    item = db.scalar(select(Item).join(ItemUrl).where(ItemUrl.user_id == user.id, ItemUrl.address_key == key))
    if item is None:
        link = ItemUrl(user_id=user.id, address=address, address_key=key)
        item = Item(id=id, user_id=user.id, type="url", link=link, title=title, note=note)
        item.group_id, item.created_at = own_group(db, user, group_id), created_at
        touch(user, item, created_at)  # a change made on the phone before sending is more recent
        db.add(item)
        return "created", item
    outcome = "exists"
    if item.deleted_at:
        item.deleted_at, item.created_at, outcome = None, now(), "restored"
    if note and not item.note:
        item.note = note
    elif outcome == "exists":
        return outcome, item
    touch(user, item)
    return outcome, item


def refreshed(user: User, item: Item) -> None:
    """Changed by the server itself: phones must receive it, but it is not a change made by someone,
    so it does not win over a change made earlier on a phone and not sent yet."""
    item.search = plain(" ".join(filter(None, (item.title, item.link and item.link.address, item.note))))
    item.revision = next_revision(user)


def add_image(db: Session, user: User, id: uuid.UUID, details: Details, created_at: datetime) -> Item:
    item = Item(id=id, user_id=user.id, type="image", image=ItemImage(**vars(details)), created_at=created_at)
    touch(user, item, created_at)
    db.add(item)
    return item


def add_video(db: Session, user: User, id: uuid.UUID, details: videos.Details, created_at: datetime) -> Item:
    item = Item(id=id, user_id=user.id, type="video", video=ItemVideo(**vars(details)), created_at=created_at)
    touch(user, item, created_at)
    db.add(item)
    return item


def newer(item: Item, when: datetime) -> bool:
    """The latest change wins for the whole item."""
    return when >= item.changed_at


def change_many(
    db: Session, user: User, ids: list[uuid.UUID], action: str, group_id: uuid.UUID | None, when: datetime
) -> None:
    """Items that no longer exist are skipped: there is nothing left to do for them."""
    group = own_group(db, user, group_id)
    for item in db.scalars(select(Item).where(Item.user_id == user.id, Item.id.in_(ids)).order_by(Item.id)):
        if not newer(item, when):
            continue
        match action:
            case "move" if item.group_id != group:
                item.group_id = group
            case "delete" if item.deleted_at is None:
                item.deleted_at = now()
            case "restore" if item.deleted_at is not None:
                item.deleted_at = None
            case _:
                continue
        touch(user, item, when)


def matching(words: str) -> ColumnElement[bool]:
    """Every word must be in the item or in the name of its group."""
    conditions = []
    for word in plain(words).split():
        pattern = "%" + word.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
        in_group = select(Group.id).where(Group.search.like(pattern))
        conditions.append(or_(Item.search.like(pattern), Item.group_id.in_(in_group)))
    return and_(True, *conditions)


def in_trash(user: User) -> list[ColumnElement[bool]]:
    return [Item.user_id == user.id, Item.deleted_at.is_not(None)]


def remove_for_ever(db: Session, user: User, items: Iterable[Item]) -> int:
    """The worker deletes the files afterwards."""
    ids = [i.id for i in items]
    for id in ids:
        db.add(Removal(user_id=user.id, id=id, kind="item", revision=next_revision(user)))
    db.flush()
    db.execute(delete(Item).where(Item.id.in_(ids)).execution_options(synchronize_session=False))
    return len(ids)


def daily_cleaning(db: Session, user: User) -> int:
    old = Item.deleted_at < now() - timedelta(days=TRASH_DAYS)
    removed = remove_for_ever(db, user, db.scalars(select(Item).where(*in_trash(user), old)).all())
    forgettable = [Removal.user_id == user.id, Removal.removed_at < now() - timedelta(days=REMOVALS_DAYS)]
    last = db.scalar(select(func.max(Removal.revision)).where(*forgettable))
    if last:
        user.forgotten = last
        db.execute(delete(Removal).where(*forgettable))
    return removed


# --- Groups


def get_group(db: Session, user: User, id: uuid.UUID) -> Group:
    group = db.scalar(select(Group).where(Group.id == id, Group.user_id == user.id))
    if group is None:
        raise ApiError(404, "NOT_FOUND")
    return group


def own_groups(db: Session, user: User) -> list[Group]:
    return list(
        db.scalars(select(Group).where(Group.user_id == user.id).order_by(Group.position, Group.name))
    )


def rename_group(db: Session, user: User, group: Group, name: str) -> None:
    name = " ".join(name.split())
    key = name.casefold()
    twin = select(exists().where(Group.user_id == user.id, Group.name_key == key, Group.id != group.id))
    if db.scalar(twin):
        raise ApiError(409, "GROUP_EXISTS")
    group.name, group.name_key, group.search = name, key, plain(name)
    group.revision = next_revision(user)


def add_group(db: Session, user: User, name: str) -> Group:
    last = db.scalar(select(func.max(Group.position)).where(Group.user_id == user.id))
    group = Group(id=uuid.uuid4(), user_id=user.id, position=0 if last is None else last + 1)
    rename_group(db, user, group, name)
    db.add(group)
    return group


def remove_group(db: Session, user: User, group: Group) -> None:
    """Its items return to the Inbox."""
    for item in db.scalars(select(Item).where(Item.group_id == group.id).order_by(Item.id)):
        item.group_id = None
        item.revision = next_revision(user)
    db.add(Removal(user_id=user.id, id=group.id, kind="group", revision=next_revision(user)))
    db.flush()
    db.delete(group)


def order_groups(db: Session, user: User, ids: list[uuid.UUID]) -> None:
    """Groups the caller did not know about yet stay at the end."""
    wanted = {id: n for n, id in enumerate(ids)}
    groups = sorted(own_groups(db, user), key=lambda g: wanted.get(g.id, len(wanted)))
    for position, group in enumerate(groups):
        if group.position != position:
            group.position, group.revision = position, next_revision(user)
