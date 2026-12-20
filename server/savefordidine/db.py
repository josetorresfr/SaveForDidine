import uuid
from collections.abc import Iterator
from datetime import datetime
from functools import lru_cache

from sqlalchemy import BigInteger, CheckConstraint, DateTime, String, create_engine, func
from sqlalchemy.orm import DeclarativeBase, Mapped, Session, mapped_column, sessionmaker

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
    revision: Mapped[int] = mapped_column(BigInteger, server_default="0")
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), server_default=func.now())


@lru_cache
def session_factory() -> sessionmaker[Session]:
    engine = create_engine(get_settings().database_url, pool_pre_ping=True)
    return sessionmaker(engine, expire_on_commit=False)


def get_session() -> Iterator[Session]:
    with session_factory().begin() as session:
        yield session
