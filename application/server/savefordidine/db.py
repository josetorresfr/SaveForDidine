import uuid
from collections.abc import Iterator
from datetime import datetime
from functools import lru_cache

from sqlalchemy import (
    BigInteger,
    CheckConstraint,
    DateTime,
    ForeignKey,
    Index,
    String,
    UniqueConstraint,
    create_engine,
    func,
    text,
)
from sqlalchemy.orm import DeclarativeBase, Mapped, Session, mapped_column, relationship, sessionmaker

from .settings import get_settings


class Base(DeclarativeBase):
    pass


class User(Base):
    """Link between a Keycloak account and its library. No name, e-mail or password here."""

    __tablename__ = "users"
    __table_args__ = (
        CheckConstraint("language IN ('fr', 'en')", name="users_language_check"),
        CheckConstraint("theme IN ('turquoise', 'garden', 'album')", name="users_theme_check"),
    )

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, server_default=func.gen_random_uuid())
    sub: Mapped[str] = mapped_column(String(255), unique=True)
    language: Mapped[str | None] = mapped_column(String(2))
    theme: Mapped[str | None] = mapped_column(String(16))
    #: number of the last change in this library
    revision: Mapped[int] = mapped_column(BigInteger, server_default="0")
    #: removals up to this number are no longer remembered
    forgotten: Mapped[int] = mapped_column(BigInteger, server_default="0")
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), server_default=func.now())


class Group(Base):
    __tablename__ = "groups"
    __table_args__ = (UniqueConstraint("user_id", "name_key", name="groups_name_unique"),)

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True)
    user_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("users.id", ondelete="CASCADE"))
    name: Mapped[str]
    #: two names that differ by case or surrounding spaces are the same group
    name_key: Mapped[str]
    search: Mapped[str]
    position: Mapped[int]
    revision: Mapped[int] = mapped_column(BigInteger)


class ItemUrl(Base):
    __tablename__ = "item_urls"
    __table_args__ = (
        UniqueConstraint("user_id", "address_key", name="item_urls_address_unique"),
        Index("item_urls_waiting", "next_attempt", postgresql_where=text("preview = 'waiting'")),
    )

    item_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("items.id", ondelete="CASCADE"), primary_key=True)
    user_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("users.id", ondelete="CASCADE"))
    address: Mapped[str]
    #: hash of the normalised address: an address can be too long for an index
    address_key: Mapped[str] = mapped_column(String(64))
    #: title and picture read from the site by the worker: waiting, done or failed
    preview: Mapped[str] = mapped_column(String(8), default="waiting", server_default="waiting")
    attempts: Mapped[int] = mapped_column(default=0, server_default="0")
    next_attempt: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), default=func.now(), server_default=func.now()
    )
    #: the worker made a small picture from the site's own
    picture: Mapped[bool] = mapped_column(default=False, server_default="false")


class ItemImage(Base):
    """The files are named after the item, in the data folder."""

    __tablename__ = "item_images"

    item_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("items.id", ondelete="CASCADE"), primary_key=True)
    mime: Mapped[str]
    size: Mapped[int]
    width: Mapped[int]
    height: Mapped[int]


class ItemVideo(Base):
    """The files are named and stored like those of images."""

    __tablename__ = "item_videos"

    item_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("items.id", ondelete="CASCADE"), primary_key=True)
    mime: Mapped[str]
    size: Mapped[int]
    width: Mapped[int]
    height: Mapped[int]
    #: in seconds
    duration: Mapped[float]


class Item(Base):
    """What every type has in common. Each type keeps its own details in its own table."""

    __tablename__ = "items"
    __table_args__ = (
        Index("items_group", "group_id"),
        Index("items_revision", "user_id", "revision"),
        Index(
            "items_newest",
            "user_id",
            text("created_at DESC"),
            text("id DESC"),
            postgresql_where=text("deleted_at IS NULL"),
        ),
        Index("items_trash", "user_id", "deleted_at", postgresql_where=text("deleted_at IS NOT NULL")),
        Index("items_search", "search", postgresql_using="gin", postgresql_ops={"search": "gin_trgm_ops"}),
    )

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True)
    user_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("users.id", ondelete="CASCADE"))
    type: Mapped[str]
    #: no group means Inbox
    group_id: Mapped[uuid.UUID | None] = mapped_column(ForeignKey("groups.id", ondelete="SET NULL"))
    title: Mapped[str | None]
    note: Mapped[str | None]
    #: title, address and note without accents or capitals
    search: Mapped[str]
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True))
    changed_at: Mapped[datetime] = mapped_column(DateTime(timezone=True))
    deleted_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
    revision: Mapped[int] = mapped_column(BigInteger)

    link: Mapped[ItemUrl | None] = relationship(lazy="joined", passive_deletes=True)
    image: Mapped[ItemImage | None] = relationship(lazy="joined", passive_deletes=True)
    video: Mapped[ItemVideo | None] = relationship(lazy="joined", passive_deletes=True)


class Removal(Base):
    """What no longer exists, so that a phone can forget it too."""

    __tablename__ = "removals"
    __table_args__ = (Index("removals_revision", "user_id", "revision"),)

    user_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("users.id", ondelete="CASCADE"), primary_key=True)
    id: Mapped[uuid.UUID] = mapped_column(primary_key=True)
    kind: Mapped[str]
    revision: Mapped[int] = mapped_column(BigInteger)
    removed_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), server_default=func.now())


class Library(Base):
    """One row. The epoch changes when a backup is restored: every phone then starts again from zero."""

    __tablename__ = "library"

    epoch: Mapped[uuid.UUID] = mapped_column(primary_key=True)


@lru_cache
def session_factory() -> sessionmaker[Session]:
    engine = create_engine(get_settings().database_url, pool_pre_ping=True)
    return sessionmaker(engine, expire_on_commit=False)


def get_session() -> Iterator[Session]:
    with session_factory().begin() as session:
        yield session
