"""Token checks. Keycloak signs people in; this module only verifies what it issued."""

import logging
from functools import lru_cache
from typing import Annotated

import jwt
from fastapi import Depends, Header

from .errors import ApiError
from .settings import Settings, get_settings

log = logging.getLogger(__name__)

# Fixed on purpose: the algorithm is never taken from the token itself.
ALGORITHMS = ["RS256"]
LEEWAY_SECONDS = 30


@lru_cache
def _jwks_client(url: str) -> jwt.PyJWKClient:
    return jwt.PyJWKClient(url, cache_keys=True, lifespan=3600, timeout=5)


def signing_key(token: str, settings: Settings):
    return _jwks_client(settings.oidc_jwks_url).get_signing_key_from_jwt(token).key


def verify(token: str, settings: Settings) -> dict:
    try:
        return jwt.decode(
            token,
            signing_key(token, settings),
            algorithms=ALGORITHMS,
            audience=settings.oidc_audience,
            issuer=settings.oidc_issuer,
            leeway=LEEWAY_SECONDS,
            options={"require": ["exp", "iat", "iss", "aud", "sub"]},
        )
    except jwt.PyJWKClientConnectionError as e:
        log.error("signing keys unreachable: %s", e)
        raise ApiError(503, "IDENTITY_UNAVAILABLE") from e
    except jwt.PyJWTError as e:
        # the reason only: never the token
        log.info("token refused: %s", type(e).__name__)
        raise ApiError(401, "UNAUTHENTICATED", {"WWW-Authenticate": 'Bearer error="invalid_token"'}) from e


def current_claims(
    authorization: Annotated[str | None, Header()] = None, settings: Settings = Depends(get_settings)
) -> dict:
    scheme, _, token = (authorization or "").partition(" ")
    if scheme.lower() != "bearer" or not token.strip():
        raise ApiError(401, "UNAUTHENTICATED", {"WWW-Authenticate": "Bearer"})
    return verify(token.strip(), settings)
