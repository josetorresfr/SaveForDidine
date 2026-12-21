"""Comparing texts and addresses. The Android application follows the same rules, in Texts.kt."""

import hashlib
import re
import unicodedata
from urllib.parse import urlsplit

MAX_ADDRESS = 8000
_TRACKING = re.compile(r"(utm_\w*|fbclid|gclid)(=.*)?", re.IGNORECASE)
_DEFAULT_PORT = {"http": 80, "https": 443}


def plain(text: str) -> str:
    """Without accents or capitals, for searching."""
    text = unicodedata.normalize("NFKD", text.lower().replace("œ", "oe").replace("æ", "ae"))
    return " ".join("".join(c for c in text if not unicodedata.combining(c)).split())


def normalised(address: str) -> str | None:
    """The form in which two addresses are compared; None when it is not a web address."""
    if len(address) > MAX_ADDRESS or re.search(r"[\s\x00-\x1f]", address):
        return None
    try:
        parts = urlsplit(address)
        host, port = parts.hostname, parts.port
    except ValueError:
        return None
    if parts.scheme not in _DEFAULT_PORT or not host:
        return None
    if ":" in host:
        host = f"[{host}]"
    if port and port != _DEFAULT_PORT[parts.scheme]:
        host = f"{host}:{port}"
    query = "&".join(p for p in parts.query.split("&") if p and not _TRACKING.fullmatch(p))
    return (
        f"{parts.scheme}://{host}{parts.path or '/'}"
        + (f"?{query}" if query else "")
        + (f"#{parts.fragment}" if parts.fragment else "")
    )


def address_key(address: str) -> str | None:
    form = normalised(address)
    return form and hashlib.sha256(form.encode()).hexdigest()
