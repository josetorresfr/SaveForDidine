"""Image files: checked by content, kept unchanged, with a small copy for the lists."""

import logging
import os
import uuid
from dataclasses import dataclass
from pathlib import Path

from PIL import Image, ImageOps

from .errors import ApiError
from .settings import get_settings

log = logging.getLogger(__name__)

MAX_BYTES = 20 * 1024 * 1024
#: JPEG is read at a reduced size, so even the largest phone photos need little memory
MAX_PIXELS = {"JPEG": 250_000_000}
MAX_PIXELS_OTHERS = 60_000_000
THUMBNAIL = 640
ORIENTATION = 0x0112
TYPES = {name: f"image/{name.lower()}" for name in ("JPEG", "PNG", "WEBP", "GIF", "AVIF")}

# our own limits replace this one; they are checked before any pixel is read
Image.MAX_IMAGE_PIXELS = None


@dataclass(frozen=True)
class Details:
    mime: str
    size: int
    width: int
    height: int


def folder(name: str = "images") -> Path:
    path = get_settings().data_dir / name
    path.mkdir(parents=True, exist_ok=True)
    return path


def original(item: uuid.UUID) -> Path:
    return folder() / str(item)


def thumbnail(item: uuid.UUID) -> Path:
    return folder() / f"{item}.webp"


def temporary() -> Path:
    return folder("incoming") / uuid.uuid4().hex


def read(source: Path, small: Path) -> Details:
    """Checks an image and writes its thumbnail, without metadata."""
    try:
        with Image.open(source, formats=list(TYPES)) as image:
            kind = image.format
            if image.width * image.height > MAX_PIXELS.get(kind, MAX_PIXELS_OTHERS):
                raise ApiError(413, "IMAGE_TOO_BIG")
            width, height = image.size
            if image.getexif().get(ORIENTATION, 1) >= 5:  # taken with the phone upright
                width, height = height, width
            image.draft("RGB", (THUMBNAIL, THUMBNAIL))
            image.thumbnail((THUMBNAIL, THUMBNAIL))
            ImageOps.exif_transpose(image, in_place=True)
            colours = image.info.get("icc_profile") if image.mode in ("RGB", "RGBA") else None
            copy = image.convert("RGBA" if image.has_transparency_data else "RGB")
            copy.save(small, "WEBP", quality=80, exif=b"", xmp=b"", icc_profile=colours)
    except ApiError:
        raise
    except Exception as e:  # a damaged file can fail in many ways, none of them ours
        log.info("image refused: %s", type(e).__name__)
        raise ApiError(415, "IMAGE_NOT_ACCEPTED") from e
    return Details(TYPES[kind], source.stat().st_size, width, height)


def keep(source: Path, small: Path, item: uuid.UUID) -> None:
    os.replace(small, thumbnail(item))
    os.replace(source, original(item))
