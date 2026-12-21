# Didine's pictures

The original illustrations, which set the tone of the whole application.

| File | Used for |
|---|---|
| `didine-favicon.webp` | Icon of the website and of the Android application |
| `didine-portrait.webp` | Website, sign-in page and sign-in screen of the Android application, and the README |
| `didine.webp` | Website (the garden picture and the About window), and the README |
| `resize.py` | Makes the sizes the website (`web/src/pictures`) and the sign-in page (`keycloak/themes`) need, and copies the whole pictures for the About window and the Android application |

After changing a picture, from the root of the repository:

```bash
pip install pillow && python application/didine-pictures/resize.py
```

The drawings are never recoloured or cropped, except in a circle on small screens ([`DESIGN.md`](../../DESIGN.md)).
