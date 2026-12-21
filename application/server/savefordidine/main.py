import logging
from collections.abc import AsyncIterator
from contextlib import asynccontextmanager
from typing import Annotated, Literal

from fastapi import APIRouter, Depends, FastAPI, Request
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse
from pydantic import BaseModel, ConfigDict, Field, SecretStr, StringConstraints
from sqlalchemy import text

from . import about, apk, mcp_search
from .accounts import Accounts, get_accounts
from .db import User
from .deps import Claims, CurrentUser, Db
from .errors import ApiError
from .library_api import router as library_router
from .settings import Settings, get_settings

logging.basicConfig(level=logging.INFO, format="%(levelname)s %(name)s %(message)s")
logging.getLogger("httpx").setLevel(logging.WARNING)
log = logging.getLogger(__name__)

router = APIRouter()
AccountService = Annotated[Accounts, Depends(get_accounts)]


Language = Literal["fr", "en"]
Theme = Literal["turquoise", "garden", "album"]


class ServerInfo(BaseModel):
    product: Literal["savefordidine"] = "savefordidine"
    issuer: str
    android_client_id: str


class Me(BaseModel):
    name: str | None
    language: Language | None
    theme: Theme | None


class MePatch(BaseModel):
    """Only the fields sent are changed."""

    model_config = ConfigDict(extra="forbid")
    language: Language = None
    theme: Theme = None


Name = Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=100)]


class AccountOut(BaseModel):
    username: str
    first_name: str
    last_name: str


class AccountIn(BaseModel):
    model_config = ConfigDict(extra="forbid")
    first_name: Name
    last_name: Name


class PasswordIn(BaseModel):
    model_config = ConfigDict(extra="forbid")
    current: SecretStr = Field(min_length=1, max_length=256)
    new: SecretStr = Field(min_length=1, max_length=256)


def _me(user: User, claims: dict, accounts: Accounts) -> Me:
    """The name comes from Keycloak: the one in the token can be 5 minutes old."""
    try:
        name = accounts.first_name(claims["sub"])
    except ApiError:
        name = claims.get("given_name")
    return Me(name=name or claims.get("preferred_username"), language=user.language, theme=user.theme)


@router.get("/health", include_in_schema=False)
def health(db: Db) -> dict[str, str]:
    db.execute(text("SELECT 1"))
    return {"status": "ok"}


@router.get("/server")
def server(settings: Settings = Depends(get_settings)) -> ServerInfo:
    """Public: lets the Android application check the address typed by the user."""
    return ServerInfo(issuer=settings.oidc_issuer, android_client_id=settings.oidc_android_client_id)


@router.get("/me")
def get_me(user: CurrentUser, claims: Claims, accounts: AccountService) -> Me:
    return _me(user, claims, accounts)


@router.patch("/me")
def patch_me(body: MePatch, user: CurrentUser, claims: Claims, accounts: AccountService) -> Me:
    for field, value in body.model_dump(exclude_unset=True).items():
        setattr(user, field, value)
    return _me(user, claims, accounts)


@router.get("/me/account")
def get_account(claims: Claims, accounts: AccountService) -> AccountOut:
    return AccountOut(**vars(accounts.get(claims["sub"])))


@router.put("/me/account")
def put_account(body: AccountIn, claims: Claims, accounts: AccountService) -> AccountOut:
    accounts.rename(claims["sub"], body.first_name, body.last_name)
    return AccountOut(**vars(accounts.get(claims["sub"])))


@router.put("/me/password", status_code=204)
def put_password(body: PasswordIn, claims: Claims, accounts: AccountService) -> None:
    accounts.change_password(claims["sub"], body.current.get_secret_value(), body.new.get_secret_value())
    log.info("password changed")


def _api_error(_: Request, e: ApiError) -> JSONResponse:
    return JSONResponse({"code": e.code}, e.status, e.headers)


def _invalid_request(_: Request, e: RequestValidationError) -> JSONResponse:
    # the default answer repeats the input, which may be a password
    return JSONResponse(
        {"code": "INVALID_REQUEST", "fields": [".".join(map(str, x["loc"])) for x in e.errors()]}, 422
    )


def create_app() -> FastAPI:
    settings = get_settings()  # fail now, not at the first request
    search = mcp_search.build(settings) if settings.mcp_enabled else None

    @asynccontextmanager
    async def lifespan(_: FastAPI) -> AsyncIterator[None]:
        # The start-up code of a mounted application does not run: the MCP sessions are started here
        if search is None:
            yield
            return
        async with search.session_manager.run():
            yield

    app = FastAPI(title="SaveForDidine", openapi_url="/api/openapi.json", docs_url=None, redoc_url=None)
    app.router.lifespan_context = lifespan
    app.add_exception_handler(ApiError, _api_error)
    app.add_exception_handler(RequestValidationError, _invalid_request)
    app.include_router(router, prefix="/api/v1")
    app.include_router(library_router, prefix="/api/v1")
    app.include_router(apk.router, prefix="/api/v1")
    app.include_router(about.router, prefix="/api/v1")
    if search is not None:  # while off, /mcp is "not found" like any unknown address
        app.mount("/", mcp_search.http_app(search, settings))
        log.info("search by AI assistants is on")
    return app
