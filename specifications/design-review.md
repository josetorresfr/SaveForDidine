# SaveForDidine: design review

| | |
|---|---|
| Date | 2026-12-20 |
| Asked by | [Functional specification](functional-specification.md), section 8.2, and acceptance point 12 |
| Follows | [`DESIGN.md`](../DESIGN.md) |

The screens were checked against the two checklists that section 8.2 names: **Impeccable**, for the audit of the web
and Android screens, and **Taste Skill**, for the website at 1440, 768 and 390 pixels wide. Severity follows
Impeccable: **P0** blocks a task, **P1** hurts a task or accessibility, **P2** is visible but does not block, **P3** is
polish.

"Major findings" in acceptance point 12 means P0 and P1. **All of them are fixed.**

## What was looked at

| Where | How |
|---|---|
| Website, the three themes | Library at 1440, 768 and 390 pixels; at 390, groups, Trash, "My account", an empty search and the add dialog. Header also at 1024 and 820 |
| Website, every page | Width of the page at the three sizes: nothing scrolls sideways |
| Website, accessibility | The automatic axe checks of the end-to-end tests, on every page and in the three themes. They passed before and after the fixes |
| Android, the three themes | Screenshots from lots 4 to 6: library, viewer, sharing, the new-version notice |
| Android, large text | The phone's text size at 130 %: library and "My account" |

## Findings

| # | Severity | Where | Finding | State |
|---|---|---|---|---|
| 1 | P1 | Website, 768 to 1024 pixels | The search box covered the product name in the header ("SaveForDi") | **Fixed:** the name keeps its width, the search box shrinks |
| 2 | P1 | Android, Turquoise, large text | Cards had a fixed height: at 130 % the line under the title was cut in half | **Fixed:** the card grows with the text; at normal size nothing changes |
| 3 | P2 | Website, "Groups" page on a phone | A long group name was cut ("Cuisine et dess…"), on the page made to manage the names | **Fixed:** the name goes onto a second line |
| 4 | P3 | Website and Android, phones | The groups bar is cut at the right edge | Kept: it scrolls sideways, and the cut shows that there is more |
| 5 | P3 | Website, add dialog | The browser writes its own file button, and shortens "Aucun fichier sélectionné" in the middle | Kept: the browser's own control is the one screen readers know best |
| 6 | P3 | Library | Images saved without a title all read "Image du 20 déc. 2026" | Kept: the date is the most useful default; a title can be added with the pencil |

## Checklist points met

- **Targets:** buttons and links are at least 44 pixels high on the website and 44 dp on Android
- **Contrast and focus:** axe finds no contrast issue in any theme; on the website, every control shows a visible focus ring
- **Motion:** only the loading placeholder moves, and it stops when the system asks for reduced motion
- **Layouts:** three themes with three real layouts (grid, list, album), not one layout in three colors. No violet, no
  gradient, no decoration without a purpose, in line with Taste Skill
- **Reading load:** one main action per screen ("Ajouter"), short labels, both languages
- **Personas:** Didine on her phone, saving in one tap and finding with the search; José on the PC, sorting into groups

## Still to check by a person

- The look on Didine's own phone, with her own text size
- The smoothness of the list with 10,000 items, on a real phone (see the lot 5 notes in the
  [progress file](rollout-plan-progess.md))
- Approval of `DESIGN.md` by José
