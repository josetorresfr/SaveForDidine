"""What most routes need: the database, and who is asking."""

from typing import Annotated

from fastapi import Depends
from sqlalchemy import select
from sqlalchemy.dialects.postgresql import insert
from sqlalchemy.orm import Session

from .auth import current_claims
from .db import User, get_session

Db = Annotated[Session, Depends(get_session, scope="function")]
Claims = Annotated[dict, Depends(current_claims)]


def current_user(db: Db, claims: Claims) -> User:
    """The signed-in person; their row is created the first time they come."""
    query = select(User).where(User.sub == claims["sub"])
    user = db.scalar(query)
    if user is None:
        db.execute(insert(User).values(sub=claims["sub"]).on_conflict_do_nothing(index_elements=["sub"]))
        user = db.scalars(query).one()
    return user


CurrentUser = Annotated[User, Depends(current_user)]


def changing_user(db: Db, user: CurrentUser) -> User:
    """For a change in the library. One change at a time per person: they become visible in the order of their
    revision numbers, so a phone never misses one."""
    db.refresh(user, with_for_update=True)
    return user


ChangingUser = Annotated[User, Depends(changing_user)]
