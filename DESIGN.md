# SaveForDidine: look and feel

One application, three themes. Each person chooses theirs on the "My account" page; it is kept on the server, so the website and the phone show the same one. Turquoise is the default, and the only one used by the sign-in page.

This file applies to the website and to Android. The values live in [`web/src/index.css`](application/web/src/index.css) and [`Theme.kt`](application/android/app/src/main/java/com/savefordidine/app/ui/Theme.kt); a test on each side checks their contrast.

## Where it comes from

Didine's pictures: the turquoise of the icon, the pink of her top, the gold of her hair and necklace, the garden, the navy of her sunglasses.

| Theme | Idea | Library |
|---|---|---|
| **Turquoise** | The icon: deep turquoise bar, golden yellow for "you are here", raspberry for the main action | Even grid of pictures |
| **Garden** | Calm and green, few contrasts, many items at once | List with small pictures |
| **Photo album** | Prints laid on pink paper, navy ink | Pictures of different heights |

## Colours

| Role | Turquoise | Garden | Photo album | Used for |
|---|---|---|---|---|
| page | `#EAF7F6` | `#F3F6EE` | `#F0B9C3` | Background |
| surface | `#FFFFFF` | `#FFFFFF` | `#FFFFFF` | Cards, fields, dialogs |
| ink | `#12343B` | `#1F3628` | `#1D2B53` | Text |
| muted | `#48656B` | `#52665A` | `#3F4A70` | Secondary text, field borders |
| line | `#C3DCDC` | `#CDDAC6` | `#D98D9C` | Decorative separators only |
| bar, bar ink | `#0C5C6B`, `#E4F6F5` | `#F3F6EE`, `#23402F` | `#F0B9C3`, `#1D2B53` | Top bar and list of groups |
| brand | `#B8324F` | `#B23A5A` | `#1D2B53` | Main action, one per screen |
| select, select ink | `#F5C542`, `#12343B` | `#DCE9D3`, `#1F3628` | `#1D2B53`, `#FFFFFF` | Current group, current choice |
| danger | `#A3262A` | `#A3262A` | `#8A1526` | Deleting, errors |

Rules:

- Text contrast is at least 4.5:1 (WCAG 2.2 AA); the edges of fields and selections at least 3:1.
- A state is never shown by colour alone: a check mark, a word or an outline goes with it.
- No colour outside this table.
- There is no dark theme in version 1.

## Type

| | Turquoise | Garden | Photo album |
|---|---|---|---|
| Family | Figtree | Nunito Sans | Outfit |

All three are under the SIL Open Font License and served by our own server: no request goes to a font provider. One family per theme, for everything. Sizes: 24 (page title), 20 (section), 16 (text), 14 (details). Weights: 400, 500, 600.

## Shape and spacing

| | Turquoise | Garden | Photo album |
|---|---|---|---|
| Buttons, fields | 9 px | fully round | 6 px |
| Cards | 12 px | 8 px | 3 px, with the white edge of a print |

- Spacing in multiples of 4 px; 16 px between cards on PC, 12 px on a phone.
- Everything that can be tapped is at least 44 px high.
- Photo album is the only theme whose cards cast a shadow.

## Motion

- 150 to 200 ms, only to show a change of state. Nothing moves when a page opens.
- "Reduce motion" of the system is respected.

## Words

- French first, then English; short sentences, no jargon. French uses "vous".
- A button says what it does: "Supprimer 3 éléments", not "OK".
- An error says what happened and what to do.

## Pictures of Didine

| Picture | Where |
|---|---|
| `didine-favicon` | Application icon, favicon, top bar |
| `didine-portrait` | Sign-in pages |
| `didine` | Empty library |

`application/didine-pictures/resize.py` makes the sizes the website needs. The drawings are never recoloured or cropped, except in a circle on small screens.

## Components

Native elements first (`<dialog>`, `<select>`, checkboxes), styled with the roles above, and Lucide icons, except the Google Play logo on the buttons that lead to the Android application. shadcn/ui and Motion, recommended at first, are not used: the few components needed are simpler without them.
