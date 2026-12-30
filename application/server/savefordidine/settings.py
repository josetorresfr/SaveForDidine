from functools import lru_cache
from pathlib import Path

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
    #: images, videos and thumbnails
    data_dir: Path = Path("/data")
    #: address of the website, as people type it; the MCP address is built from it
    public_url: str = ""
    #: search by an AI assistant (AI-3): off until the administrator turns it on
    mcp_enabled: bool = False
    #: the released application and its version.json
    apk_dir: Path = Path("/app/apk")
    #: images of the components, from compose.yaml, for the About window
    keycloak_image: str = ""
    oauth2_proxy_image: str = ""


@lru_cache
def get_settings() -> Settings:
    return Settings()
