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


#: A site's icon in the middle of a card: the cards fill their box with the thumbnail, cut to its shape
CARD = (640, 400)
ICON = 160
MAX_ICON_PIXELS = 4_000_000


def icon(source: Path, small: Path) -> None:
    """Draws a site's icon, sharp, in the middle of a card-shaped thumbnail."""
    try:
        with Image.open(source, formats=["PNG", "ICO", "WEBP", "JPEG", "GIF"]) as image:
            if image.width * image.height > MAX_ICON_PIXELS:
                raise ApiError(413, "IMAGE_TOO_BIG")
            picture = image.convert("RGBA")  # an ICO opens at its largest size
        if min(picture.size) < 16:
            raise ApiError(415, "IMAGE_NOT_ACCEPTED")
        side = max(picture.size)
        if side > ICON:
            picture.thumbnail((ICON, ICON), Image.Resampling.LANCZOS)
        else:
            # A small icon grows by whole steps, with its pixels kept square: blurred, it would look broken
            times = max(1, min(4, ICON // side))
            picture = picture.resize(
                (picture.width * times, picture.height * times), Image.Resampling.NEAREST
            )
        # An icon on a plain tile goes on a card of that colour; any other, such as a logo made of
        # several colours that reach its corners, on white
        right, bottom = picture.width - 1, picture.height - 1
        corners = {picture.getpixel(at) for at in ((0, 0), (right, 0), (0, bottom), (right, bottom))}
        corner = corners.pop()
        background = corner[:3] if not corners and corner[3] == 255 else (255, 255, 255)
        card = Image.new("RGB", CARD, background)
        card.paste(picture, ((CARD[0] - picture.width) // 2, (CARD[1] - picture.height) // 2), picture)
        card.save(small, "WEBP", quality=85)
    except ApiError:
        raise
    except Exception as e:
        log.info("icon refused: %s", type(e).__name__)
        raise ApiError(415, "IMAGE_NOT_ACCEPTED") from e


def keep(source: Path, small: Path, item: uuid.UUID) -> None:
    os.replace(small, thumbnail(item))
    os.replace(source, original(item))
