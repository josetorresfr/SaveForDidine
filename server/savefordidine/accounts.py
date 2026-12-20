"""One's own name and password, changed in Keycloak on behalf of the signed-in person.

Keycloak has no API for a person to change their own password, so the server does it with a client allowed
to manage the accounts of the realm. Two rules keep that power harmless:
- the account is always the one of the verified token, never one named by the caller;
- the current password is checked by Keycloak first, so its protection against repeated failures applies.
Passwords are passed on, never stored or logged.
"""

import logging
import threading
import time
from dataclasses import dataclass
from functools import lru_cache

import httpx

from .errors import ApiError
from .settings import Settings, get_settings

log = logging.getLogger(__name__)


@dataclass(frozen=True)
class Account:
    username: str
    first_name: str
    last_name: str


class Accounts:
    def __init__(self, settings: Settings, transport: httpx.BaseTransport | None = None) -> None:
        realm = settings.oidc_issuer.rsplit("/", 1)[1]
        self._oidc = f"/realms/{realm}/protocol/openid-connect"
        self._users = f"/admin/realms/{realm}/users"
        self._client = {
            "client_id": settings.account_client_id,
            "client_secret": settings.account_client_secret.get_secret_value(),
        }
        self._http = httpx.Client(base_url=settings.keycloak_url, timeout=10, transport=transport)
        self._lock = threading.Lock()
        self._token, self._token_end = "", 0.0

    def _send(self, method: str, path: str, **kwargs) -> httpx.Response:
        try:
            return self._http.request(method, path, **kwargs)
        except httpx.HTTPError as e:
            log.error("Keycloak unreachable: %s", type(e).__name__)
            raise ApiError(503, "IDENTITY_UNAVAILABLE") from e

    def _admin_token(self) -> str:
        with self._lock:
            if time.monotonic() >= self._token_end:
                form = self._client | {"grant_type": "client_credentials"}
                r = self._send("POST", f"{self._oidc}/token", data=form)
                if r.status_code != 200:
                    log.error("account client refused by Keycloak (%s): run keycloak-setup", r.status_code)
                    raise ApiError(503, "IDENTITY_UNAVAILABLE")
                body = r.json()
                self._token, self._token_end = (
                    body["access_token"],
                    time.monotonic() + body["expires_in"] - 30,
                )
            return self._token

    def _admin(self, method: str, sub: str, path: str = "", **kwargs) -> httpx.Response:
        """A request about one account. Answers 400 to the caller to interpret, other failures are ours."""
        headers = {"Authorization": f"Bearer {self._admin_token()}"}
        r = self._send(method, f"{self._users}/{sub}{path}", headers=headers, **kwargs)
        if r.status_code == 401:
            self._token_end = 0.0  # the next request asks for a new one
        if r.status_code >= 300 and r.status_code != 400:
            log.error("Keycloak answered %s to %s users%s", r.status_code, method, path)
            raise ApiError(503, "IDENTITY_UNAVAILABLE")
        return r

    def get(self, sub: str) -> Account:
        user = self._admin("GET", sub).json()
        return Account(
            username=user["username"],
            first_name=user.get("firstName") or "",
            last_name=user.get("lastName") or "",
        )

    def first_name(self, sub: str) -> str | None:
        return self._admin("GET", sub).json().get("firstName")

    def rename(self, sub: str, first_name: str, last_name: str) -> None:
        # the whole account is sent back: Keycloak may clear what is missing
        user = self._admin("GET", sub).json() | {"firstName": first_name, "lastName": last_name}
        if self._admin("PUT", sub, json=user).status_code == 400:
            raise ApiError(400, "NAME_REFUSED")

    def change_password(self, sub: str, current: str, new: str) -> None:
        username = self._admin("GET", sub).json()["username"]
        self._check_password(username, current)
        body = {"type": "password", "value": new, "temporary": False}
        r = self._admin("PUT", sub, "/reset-password", json=body)
        if r.status_code == 400:
            raise ApiError(400, "PASSWORD_REFUSED")

    def _check_password(self, username: str, password: str) -> None:
        form = self._client | {"grant_type": "password", "username": username, "password": password}
        r = self._send("POST", f"{self._oidc}/token", data=form)
        if r.status_code in (400, 401) and r.json().get("error") == "invalid_grant":
            raise ApiError(400, "CURRENT_PASSWORD_REFUSED")
        if r.status_code != 200:
            log.error("password check answered %s", r.status_code)
            raise ApiError(503, "IDENTITY_UNAVAILABLE")
        # the check opened a session: close it
        self._send(
            "POST", f"{self._oidc}/logout", data=self._client | {"refresh_token": r.json()["refresh_token"]}
        )


@lru_cache
def get_accounts() -> Accounts:
    return Accounts(get_settings())
