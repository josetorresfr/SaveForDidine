from functools import lru_cache

from pydantic import SecretStr
from pydantic_settings import BaseSettings


class Settings(BaseSettings):
    """Read from the environment; a missing value stops the start-up with its name."""

    database_url: str
    #: public address of the realm, as written in the tokens (`iss`)
    oidc_issuer: str
    #: where the signing keys are read, inside the Docker network
    oidc_jwks_url: str
    oidc_audience: str = "savefordidine-api"
    oidc_android_client_id: str = "savefordidine-android"
    #: Keycloak inside the Docker network, and the client that changes names and passwords
    keycloak_url: str
    account_client_id: str = "savefordidine-account"
    account_client_secret: SecretStr


@lru_cache
def get_settings() -> Settings:
    return Settings()
