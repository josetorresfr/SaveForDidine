# Build context: repository root. The APK is not in the image: compose.yaml mounts deploy/apk on /app/apk
FROM python:3.14.9-slim AS deps
ENV UV_COMPILE_BYTECODE=1 UV_LINK_MODE=copy
RUN pip install --no-cache-dir uv
WORKDIR /app
COPY application/server/pyproject.toml application/server/uv.lock ./
RUN uv sync --frozen --no-dev

FROM python:3.14.9-slim
ENV PYTHONUNBUFFERED=1 PYTHONDONTWRITEBYTECODE=1 PATH="/app/.venv/bin:$PATH"
WORKDIR /app
COPY --from=deps /app/.venv ./.venv
# pyproject.toml: the version and the list of libraries, for the website's About window
COPY application/server/alembic.ini application/server/pyproject.toml ./
COPY application/server/migrations ./migrations
COPY application/server/savefordidine ./savefordidine
RUN useradd --uid 10001 --no-create-home --shell /usr/sbin/nologin app && install -d -o app /data
USER app
EXPOSE 8000
HEALTHCHECK --interval=15s --timeout=5s --start-period=30s --retries=5 \
  CMD python -c "import urllib.request as u; u.urlopen('http://127.0.0.1:8000/api/v1/health', timeout=4)"
CMD ["sh", "-c", "alembic upgrade head && exec uvicorn --factory savefordidine.main:create_app --host 0.0.0.0 --port 8000 --no-server-header --no-access-log"]
