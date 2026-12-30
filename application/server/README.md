# Server

The API of the website and of the Android application, in Python 3.14 with FastAPI. Packaged as the `savefordidine-api` image by [`Dockerfile`](Dockerfile), whose build context is the root of the repository.

| Path | Contents |
|---|---|
| `savefordidine/` | The code: `main.py` builds the application; `library*.py` the links, images, groups and Trash; `videos.py` the checking and thumbnail of videos; `previews.py` the link previews; `usage.py` the disk space used; `mcp_search.py` the search by an AI assistant; `apk.py` the download of the Android application; `worker.py` the background jobs; `admin.py` the administrator's commands |
| `migrations/`, `alembic.ini` | Database migrations, applied by the container each time it starts |
| `tests/` | Unit tests, which need a PostgreSQL database |
| `pyproject.toml`, `uv.lock` | Dependencies, managed with [uv](https://docs.astral.sh/uv/) |

The image does not contain the APK: `deploy/compose.yaml` mounts `deploy/apk` on `/app/apk`.

## Tests

With a PostgreSQL database reachable at `DATABASE_URL`:

```bash
uv sync
uv run ruff check . && uv run ruff format --check .
uv run pytest
```
