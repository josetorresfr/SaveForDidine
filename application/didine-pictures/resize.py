"""Makes the sizes used by the website and the sign-in page. Run it again after changing a picture.

pip install pillow && python application/didine-pictures/resize.py
"""

from pathlib import Path

from PIL import Image

here = Path(__file__).parent
web = here.parent / "web/src/pictures"
keycloak = here.parent / "keycloak/themes/savefordidine/login/resources/img"
for folder in (web, keycloak):
    folder.mkdir(parents=True, exist_ok=True)


def resized(name: str, width: int) -> Image.Image:
    image = Image.open(here / name).convert("RGB")
    return image.resize((width, round(image.height * width / image.width)), Image.Resampling.LANCZOS)


# twice the displayed size, for dense screens
resized("didine-favicon.webp", 96).save(web / "icon.webp", quality=85)
resized("didine-portrait.webp", 576).save(web / "portrait.webp", quality=80)
resized("didine.webp", 448).save(web / "garden.webp", quality=80)
resized("didine-portrait.webp", 800).save(keycloak / "portrait.webp", quality=80)
resized("didine-favicon.webp", 48).save(keycloak / "favicon.ico", sizes=[(16, 16), (32, 32), (48, 48)])
