"""Routes of the library: items, groups, Trash and synchronisation."""

import base64
import binascii
import uuid
from collections.abc import AsyncIterator, Callable
from datetime import UTC, datetime, timedelta
from pathlib import Path
from typing import Annotated, Literal

from fastapi import APIRouter, Depends, Header, Query, Request, Response
from fastapi.responses import FileResponse
from pydantic import AwareDatetime, BaseModel, ConfigDict, Field, StringConstraints
from sqlalchemy import func, select, tuple_
from starlette.concurrency import run_in_threadpool

from . import images, library, videos
from .db import Group, Item, Library, Removal
from .deps import ChangingUser, Claims, CurrentUser, Db
from .errors import ApiError

router = APIRouter()

PAGE = 60
CHANGES = 500
TOLERANCE = timedelta(seconds=10)

# PostgreSQL cannot store the character zero
Title = Annotated[str, StringConstraints(strip_whitespace=True, max_length=500, pattern=r"^[^\x00]*$")]
Note = Annotated[str, StringConstraints(strip_whitespace=True, max_length=10_000, pattern=r"^[^\x00]*$")]
GroupName = Annotated[
    str, StringConstraints(strip_whitespace=True, min_length=1, max_length=60, pattern=r"^[^\x00]*$")
]


class Body(BaseModel):
    model_config = ConfigDict(extra="forbid")


class ImageOut(BaseModel):
    model_config = ConfigDict(from_attributes=True)
    mime: str
    size: int
    width: int
    height: int


class VideoOut(ImageOut):
    #: in seconds
    duration: float


class ItemOut(BaseModel):
    id: uuid.UUID
    type: str
    title: str | None
    note: str | None
    group_id: uuid.UUID | None
    url: str | None
    image: ImageOut | None
    video: VideoOut | None
    #: a small picture can be shown
    thumbnail: bool
    created_at: datetime
    changed_at: datetime
    deleted_at: datetime | None
    revision: int

    @classmethod
    def of(cls, item: Item) -> ItemOut:
        return cls(
            id=item.id,
            type=item.type,
            title=item.title,
            note=item.note,
            group_id=item.group_id,
            url=item.link and item.link.address,
            image=item.image and ImageOut.model_validate(item.image),
            video=item.video and VideoOut.model_validate(item.video),
            thumbnail=bool(item.image or item.video or (item.link and item.link.picture)),
            created_at=item.created_at,
            changed_at=item.changed_at,
            deleted_at=item.deleted_at,
            revision=item.revision,
        )


class ItemsOut(BaseModel):
    items: list[ItemOut]
    #: to ask for the next page; none at the end
    next: str | None


class Saved(BaseModel):
    #: "exists" and "restored": the address was already there, possibly under another id
    outcome: Literal["created", "exists", "restored"]
    item: ItemOut


class LinkIn(Body):
    url: str
    title: Title | None = None
    note: Note | None = None
    group_id: uuid.UUID | None = None
    created_at: AwareDatetime | None = None


class ItemPatch(Body):
    """Only the fields sent are changed."""

    title: Title | None = None
    note: Note | None = None
    group_id: uuid.UUID | None = None
    deleted: bool = False
    #: an item saved again while it was in the Trash goes back to the top
    created_at: AwareDatetime | None = None
    changed_at: AwareDatetime | None = None


class BatchIn(Body):
    ids: list[uuid.UUID] = Field(min_length=1, max_length=500)
    action: Literal["move", "delete", "restore"]
    group_id: uuid.UUID | None = None
    changed_at: AwareDatetime | None = None


class GroupOut(BaseModel):
    model_config = ConfigDict(from_attributes=True)
    id: uuid.UUID
    name: str
    position: int
    revision: int


class GroupWithCount(GroupOut):
    count: int


class GroupsOut(BaseModel):
    groups: list[GroupWithCount]
    all: int
    inbox: int
    trash: int


class GroupIn(Body):
    name: GroupName


class OrderIn(Body):
    ids: list[uuid.UUID] = Field(max_length=1000)


class RemovedOut(BaseModel):
    kind: Literal["item", "group"]
    id: uuid.UUID


class ChangesOut(BaseModel):
    epoch: uuid.UUID
    #: forget everything already received, and ask again from 0
    reset: bool = False
    items: list[ItemOut] = []
    groups: list[GroupOut] = []
    removed: list[RemovedOut] = []
    #: to send next time
    revision: int
    more: bool = False


class Clock:
    """Corrects the times given by a phone whose clock is wrong.

    A small difference is only the time the request took to arrive: correcting it would change the order of
    two changes sent one after the other.
    """

    def __init__(self, x_client_time: Annotated[int | None, Header()] = None) -> None:
        self.now = library.now()
        self.gap = timedelta()
        if x_client_time is not None:
            try:
                gap = self.now - datetime.fromtimestamp(x_client_time / 1000, UTC)
                self.gap = gap if abs(gap) > TOLERANCE else timedelta()
            except (OverflowError, OSError, ValueError) as e:
                raise ApiError(422, "INVALID_REQUEST") from e

    def __call__(self, when: datetime | None) -> datetime:
        try:
            return min(when + self.gap, self.now) if when else self.now
        except OverflowError as e:
            raise ApiError(422, "INVALID_REQUEST") from e


ClientClock = Annotated[Clock, Depends()]

# --- Items


def _cursor(when: datetime, id: uuid.UUID) -> str:
    return base64.urlsafe_b64encode(f"{when.isoformat()} {id}".encode()).decode()


def _position(cursor: str) -> tuple[datetime, uuid.UUID]:
    try:
        when, id = base64.urlsafe_b64decode(cursor).decode().split(" ")
        return datetime.fromisoformat(when), uuid.UUID(id)
    except (ValueError, binascii.Error) as e:
        raise ApiError(422, "INVALID_REQUEST") from e


@router.get("/items")
def get_items(
    db: Db,
    user: CurrentUser,
    group: uuid.UUID | Literal["inbox"] | None = None,
    type: str | None = None,
    q: Annotated[str, Query(max_length=200)] = "",
    trash: bool = False,
    cursor: str | None = None,
    limit: Annotated[int, Query(ge=1, le=200)] = PAGE,
) -> ItemsOut:
    order = Item.deleted_at if trash else Item.created_at
    query = select(Item).where(Item.user_id == user.id, library.matching(q.replace("\x00", "")))
    query = query.where(Item.deleted_at.is_not(None) if trash else Item.deleted_at.is_(None))
    if group:
        query = query.where(Item.group_id.is_(None) if group == "inbox" else Item.group_id == group)
    if type:
        query = query.where(Item.type == type)
    if cursor:
        query = query.where(tuple_(order, Item.id) < _position(cursor))
    found = list(db.scalars(query.order_by(order.desc(), Item.id.desc()).limit(limit + 1)))
    page = found[:limit]
    after = None
    if len(found) > limit:
        after = _cursor(page[-1].deleted_at if trash else page[-1].created_at, page[-1].id)
    return ItemsOut(items=[ItemOut.of(i) for i in page], next=after)


@router.post("/items/batch", status_code=204)
def post_batch(body: BatchIn, db: Db, user: ChangingUser, clock: ClientClock) -> None:
    library.change_many(db, user, body.ids, body.action, body.group_id, clock(body.changed_at))


@router.get("/items/{id}")
def get_item(id: uuid.UUID, db: Db, user: CurrentUser) -> ItemOut:
    return ItemOut.of(library.get_item(db, user, id))


@router.put("/items/{id}")
def put_link(id: uuid.UUID, body: LinkIn, db: Db, user: ChangingUser, clock: ClientClock) -> Saved:
    """Saves a link. Safe to repeat with the same id."""
    outcome, item = library.add_link(
        db, user, id, body.url, body.title or None, body.note or None, body.group_id, clock(body.created_at)
    )
    return Saved(outcome=outcome, item=ItemOut.of(item))


@router.patch("/items/{id}")
def patch_item(id: uuid.UUID, body: ItemPatch, db: Db, user: ChangingUser, clock: ClientClock) -> ItemOut:
    item, when = library.get_item(db, user, id), clock(body.changed_at)
    changes = body.model_dump(exclude_unset=True, exclude={"changed_at"})
    if library.newer(item, when) and changes:
        if "group_id" in changes:
            changes["group_id"] = library.own_group(db, user, changes["group_id"])
        if "deleted" in changes and changes.pop("deleted") != (item.deleted_at is not None):
            item.deleted_at = None if item.deleted_at else library.now()
        if created_at := changes.pop("created_at", None):
            item.created_at = clock(created_at)
        for name, value in changes.items():
            setattr(item, name, value or None)
        library.touch(user, item, when)
    return ItemOut.of(item)


def received(limit: int, too_big: str) -> Callable[[Request, Claims], AsyncIterator[Path]]:
    async def body(request: Request, _: Claims) -> AsyncIterator[Path]:
        """The body of the request, in a temporary file."""
        path, size = images.temporary(), 0
        try:
            with path.open("wb") as file:
                async for part in request.stream():
                    size += len(part)
                    if size > limit:
                        raise ApiError(413, too_big)
                    await run_in_threadpool(file.write, part)
            yield path
        finally:
            path.unlink(missing_ok=True)

    return body


def _save(
    db: Db, user: CurrentUser, id: uuid.UUID, file: Path, read: Callable, add: Callable, when: datetime
) -> Saved:
    small = images.temporary()
    try:
        if item := library.already_sent(db, user, id):
            return Saved(outcome="exists", item=ItemOut.of(item))
        details = read(file, small)
        db.refresh(user, with_for_update=True)
        if item := library.already_sent(db, user, id):  # sent twice at the same time
            return Saved(outcome="exists", item=ItemOut.of(item))
        item = add(db, user, id, details, when)
        images.keep(file, small, id)
        return Saved(outcome="created", item=ItemOut.of(item))
    finally:
        small.unlink(missing_ok=True)


@router.put("/items/{id}/image")
def put_image(
    id: uuid.UUID,
    clock: ClientClock,  # before the file: receiving it can take a long time
    file: Annotated[Path, Depends(received(images.MAX_BYTES, "IMAGE_TOO_BIG"))],
    db: Db,
    user: CurrentUser,
    created_at: AwareDatetime | None = None,
) -> Saved:
    """Saves an image: the body is the file itself. Safe to repeat with the same id."""
    return _save(db, user, id, file, images.read, library.add_image, clock(created_at))


@router.put("/items/{id}/video")
def put_video(
    id: uuid.UUID,
    clock: ClientClock,
    file: Annotated[Path, Depends(received(videos.MAX_BYTES, "VIDEO_TOO_BIG"))],
    db: Db,
    user: CurrentUser,
    created_at: AwareDatetime | None = None,
) -> Saved:
    """Saves a video, in the same way as an image."""
    return _save(db, user, id, file, videos.read, library.add_video, clock(created_at))


def _file(request: Request, path: Path, mime: str) -> Response:
    """Kept by the browser, but only shown again after the server has checked who is asking."""
    try:
        tag = f'"{path.stat().st_mtime_ns:x}"'
    except FileNotFoundError as e:
        raise ApiError(404, "NOT_FOUND") from e
    headers = {
        "ETag": tag,
        "Cache-Control": "private, no-cache",
        "Content-Security-Policy": "default-src 'none'; sandbox",
        "X-Content-Type-Options": "nosniff",
    }
    if request.headers.get("If-None-Match") == tag:
        return Response(status_code=304, headers=headers)
    return FileResponse(path, media_type=mime, headers=headers)


@router.get("/items/{id}/image", response_class=FileResponse)
def get_image(id: uuid.UUID, request: Request, db: Db, user: CurrentUser) -> Response:
    item = library.get_item(db, user, id)
    if item.image is None:
        raise ApiError(404, "NOT_FOUND")
    return _file(request, images.original(id), item.image.mime)


@router.get("/items/{id}/video", response_class=FileResponse)
def get_video(id: uuid.UUID, request: Request, db: Db, user: CurrentUser) -> Response:
    """Answers requests for a part of the file (Range), so a player can jump ahead."""
    item = library.get_item(db, user, id)
    if item.video is None:
        raise ApiError(404, "NOT_FOUND")
    return _file(request, images.original(id), item.video.mime)


@router.get("/items/{id}/thumbnail", response_class=FileResponse)
def get_thumbnail(id: uuid.UUID, request: Request, db: Db, user: CurrentUser) -> Response:
    library.get_item(db, user, id)
    return _file(request, images.thumbnail(id), "image/webp")


@router.delete("/trash", status_code=204)
def delete_trash(db: Db, user: ChangingUser) -> None:
    library.remove_for_ever(db, user, db.scalars(select(Item).where(*library.in_trash(user))).all())


# --- Groups


@router.get("/groups")
def get_groups(db: Db, user: CurrentUser) -> GroupsOut:
    rows = db.execute(
        select(Item.group_id, func.count())
        .where(Item.user_id == user.id, Item.deleted_at.is_(None))
        .group_by(Item.group_id)
    )
    counts = {id: n for id, n in rows}
    trash = db.scalar(select(func.count()).select_from(Item).where(*library.in_trash(user)))
    return GroupsOut(
        groups=[
            GroupWithCount(**GroupOut.model_validate(g).model_dump(), count=counts.get(g.id, 0))
            for g in library.own_groups(db, user)
        ],
        all=sum(counts.values()),
        inbox=counts.get(None, 0),
        trash=trash,
    )


@router.post("/groups", status_code=201)
def post_group(body: GroupIn, db: Db, user: ChangingUser) -> GroupOut:
    return GroupOut.model_validate(library.add_group(db, user, body.name))


@router.put("/groups/order", status_code=204)
def put_order(body: OrderIn, db: Db, user: ChangingUser) -> None:
    library.order_groups(db, user, body.ids)


@router.patch("/groups/{id}")
def patch_group(id: uuid.UUID, body: GroupIn, db: Db, user: ChangingUser) -> GroupOut:
    group = library.get_group(db, user, id)
    library.rename_group(db, user, group, body.name)
    return GroupOut.model_validate(group)


@router.delete("/groups/{id}", status_code=204)
def delete_group(id: uuid.UUID, db: Db, user: ChangingUser) -> None:
    library.remove_group(db, user, library.get_group(db, user, id))


# --- Synchronisation


@router.get("/changes")
def get_changes(
    db: Db, user: CurrentUser, since: Annotated[int, Query(ge=0)] = 0, epoch: uuid.UUID | None = None
) -> ChangesOut:
    """Everything that changed after `since`, oldest change first."""
    current = db.scalars(select(Library.epoch)).one()
    # read before the rest: what changes while we are reading is left for the next call
    upto = user.revision
    if since and (epoch != current or since < user.forgotten or since > upto):
        return ChangesOut(epoch=current, reset=True, revision=0)
    rows = []
    for table in (Item, Group, Removal):
        query = select(table).where(table.user_id == user.id, table.revision > since, table.revision <= upto)
        rows += db.scalars(query.order_by(table.revision).limit(CHANGES + 1))
    rows.sort(key=lambda row: row.revision)
    more = len(rows) > CHANGES
    page = rows[:CHANGES]
    return ChangesOut(
        epoch=current,
        items=[ItemOut.of(r) for r in page if isinstance(r, Item)],
        groups=[GroupOut.model_validate(r) for r in page if isinstance(r, Group)],
        removed=[RemovedOut(kind=r.kind, id=r.id) for r in page if isinstance(r, Removal)],
        revision=page[-1].revision if more else upto,
        more=more,
    )
