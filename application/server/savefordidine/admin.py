"""Maintenance, from the server only.

docker compose exec api python -m savefordidine.admin libraries
docker compose exec api python -m savefordidine.admin delete-library <Keycloak id>
docker compose exec api python -m savefordidine.admin usage [--json]    disk space, in total and per person
"""

import json
import sys
from dataclasses import asdict

from sqlalchemy import func, select

from . import usage
from .accounts import get_accounts
from .db import Item, User, session_factory


def main(arguments: list[str]) -> str:
    with session_factory().begin() as db:
        match arguments:
            case ["libraries"]:
                count = select(func.count()).where(Item.user_id == User.id).scalar_subquery()
                return "\n".join(f"{sub}  {n} items" for sub, n in db.execute(select(User.sub, count)))
            case ["delete-library", sub]:
                user = db.scalar(select(User).where(User.sub == sub))
                if user is None:
                    sys.exit(f"No library for {sub}")
                if input(f"Delete this library for ever? Type {sub} to confirm: ") != sub:
                    sys.exit("Nothing was deleted.")
                db.delete(user)
                return "Deleted. The worker removes the files within a few minutes."
            case ["usage"]:
                return usage.as_text(usage.measure(db, get_accounts()))
            case ["usage", "--json"]:
                return json.dumps(asdict(usage.measure(db, get_accounts())))
    sys.exit(__doc__)


if __name__ == "__main__":
    print(main(sys.argv[1:]))
