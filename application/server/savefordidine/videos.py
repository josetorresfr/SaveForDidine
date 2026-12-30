"""Video files: checked by content, kept unchanged, with one of their pictures for the lists."""

import logging
from dataclasses import dataclass
from pathlib import Path

import av
from av.stream import Disposition
from PIL import Image

from .errors import ApiError
from .images import THUMBNAIL

log = logging.getLogger(__name__)

MAX_BYTES = 100 * 1024 * 1024
#: 8K; checked before any picture is decoded
MAX_PIXELS = 7680 * 4320
#: the first picture is often black: the one shown is taken after a second, or after this many
MAX_DECODED = 30
#: images in the same kind of file as MP4: HEIC and AVIF
IMAGE_BRANDS = (b"avif", b"avis", b"heic", b"heix", b"heim", b"heis", b"hevc", b"hevx", b"mif1", b"msf1")


@dataclass(frozen=True)
class Details:
    mime: str
    size: int
    width: int
    height: int
    #: in seconds
    duration: float


def _format(source: Path) -> tuple[str, str] | None:
    """The type and the only reader allowed to open the file. Left to guess, FFmpeg also accepts playlists,
    which can name other files and addresses."""
    with source.open("rb") as file:
        head = file.read(64)
    if head[4:8] == b"ftyp" and head[8:12] not in IMAGE_BRANDS:
        return "video/mp4", "mov"  # the MOV files of an iPhone too: browsers play them as MP4
    if head.startswith(b"\x1a\x45\xdf\xa3") and b"webm" in head:  # not the other Matroska files
        return "video/webm", "matroska"
    return None


def read(source: Path, small: Path) -> Details:
    """Checks a video and writes its thumbnail."""
    try:
        found = _format(source)
        if found is None:
            raise ApiError(415, "VIDEO_NOT_ACCEPTED")
        mime, reader = found
        with av.open(source, format=reader) as video:
            stream = next(s for s in video.streams.video if not s.disposition & Disposition.attached_pic)
            if stream.codec_context.width * stream.codec_context.height > MAX_PIXELS:
                raise ApiError(413, "VIDEO_TOO_BIG")
            frame = None
            for number, frame in enumerate(video.decode(stream), 1):  # noqa: B007
                if number >= MAX_DECODED or (frame.time or 0) >= 1:
                    break
            if frame is None:
                raise ApiError(415, "VIDEO_NOT_ACCEPTED")
            width, height, turn = frame.width, frame.height, frame.rotation
            duration = (video.duration or 0) / av.time_base
            scale = min(1, THUMBNAIL / max(width, height))
            picture = frame.to_image(width=max(1, round(width * scale)), height=max(1, round(height * scale)))
        if turn:  # filmed with the phone upright
            picture = picture.rotate(turn, Image.Resampling.BICUBIC, expand=True)
            if turn % 180:
                width, height = height, width
        picture.save(small, "WEBP", quality=80)
    except ApiError:
        raise
    except Exception as e:  # a damaged file can fail in many ways, none of them ours
        log.info("video refused: %s", type(e).__name__)
        raise ApiError(415, "VIDEO_NOT_ACCEPTED") from e
    return Details(mime, source.stat().st_size, width, height, round(max(0.0, duration), 1))
