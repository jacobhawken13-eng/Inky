# Inky ClickGUI design system: "Redline"

Source of truth for the Modern ClickGUI (`ModernGuiScreen`). Everything is drawn in
design units by the in-game toolkit (`Draw`, `Icons`, `Anim`, `Palette`). Colours always come
from `Palette` roles, so every theme still works; the values below are the Carbon theme, which
is the near-black + red look.

Inputs: the screenshot of the old Modern GUI, the UI UX Pro Max database (dark OLED style,
"premium dark + action red" and "cinema dark + play red" palettes, contrast and motion rules),
and the Frontend Design guidance (one bold idea, structure that carries information, no
decoration for its own sake).

## Three directions considered

| | Direction | Idea | Verdict |
|---|---|---|---|
| A | **Redline** (instrument cluster) | Charcoal slabs; red is a *signal*, never decoration. It lights only what is live: enabled modules, the open page, the control being touched, a key waiting to be bound. Everything idle is greyscale. | **Chosen.** Fits a tool you flip things on and off in, reads at a glance, stays cheap to draw. |
| B | Obsidian glass | Translucent layers over the blurred world, red halos and sheens, large 14+ radii. | Rejected: glow everywhere is the gamer cliché, glass loses contrast over bright worlds, and soft halos per card cost draw calls. |
| C | Forge plate | Square plates, 2px radii, heavy borders, stencilled caps, Minecraft-ish rivets. | Rejected: fights the Inter type, all-caps labels read as template chrome, and it looks dated next to the HUD. |

Review against the brief: "near-black with one red accent" is a common default, but here the
brief asks for it, so what makes it ours is the rule for *where* red goes. Red appears only
for state (on, open, active, armed). It is not used for headings, separators or decoration.

## Colour (Carbon theme)

| Role | Value | Use |
|---|---|---|
| `WINDOW` | `#0B0B0D` (F7) | Window body |
| `SURFACE` | `#131316` | Sheet, cards at rest |
| `SURFACE_2` | `#1A1A1E` | Groups, hovered cards, inputs |
| `SURFACE_3` | `#24242A` | Keycaps, chips, off-switch track |
| `HOVER` | `#2C2C33` | Pressed / hovered controls |
| `BORDER` / `BORDER_HI` | `#232329` / `#34343C` | Card edge at rest / on hover |
| `TEXT_HI` / `MID` / `LO` | `#F3F3F5` / `#A6A6AF` / `#7C7C86` | 17:1 / 8:1 / 4.6:1 on `WINDOW` |
| `accent` | `#E5484D` | Signal red, 5:1 on `WINDOW` |
| `accent2` | `#FF6369` | Brighter red: hover and pressed red |

Derived from the accent (so a custom accent keeps working): `accentSoft` (accent at 12% over
the surface, for armed and selected fills) and `accentLine` (accent at 40%, for lit borders).

## Type

Inter, the client's bundled face, at a fixed scale (design units):

| Face | Size | Use |
|---|---|---|
| `DISPLAY` | Bold 13 | Sheet title |
| `BOLD_LG` | Bold 10 | Page title, wordmark |
| `BOLD` | Bold 8 | Card names, active tab |
| `BASE` | 8 | Labels, body |
| `BOLD_SM` | Bold 7 | Group headings, keycaps, value readouts |
| `SM` | 7 | Descriptions, hints |

Sentence case everywhere. No all-caps labels, no eyebrows above headings.

## Space and shape

4-unit rhythm: 4, 8, 12, 16, 20, 24. Radii follow hierarchy, not one value for everything:
window 14, groups 10, cards 8, chips and keycaps 5, and capsules for switches, sliders and
segmented controls.

## Layout

```
+------------------------------------------------------------------------+
| (o) inky   Combat  Movement [Render]  Player  HUD  Misc  ...   [search] |
|                               ====                                      |  <- red underline slides
| Render                                    3 on   18 modules             |
| +------------------+ +------------------+ +------------------+          |
| || ESP        [R]  | | Chams            | | Fullbright       |          |  <- lit edge = enabled
| |  Draws boxes  (o)| |  See entity  ( ) | |  Removes     ( ) |          |
| +------------------+ +------------------+ +------------------+          |
|                                              +--------------------------+
|                                              | Render                 x |
|                                              | ESP                      |
|                                              | Draws boxes around ...   |
|                                              | Activation               |
|                                              | +----------------------+ |
|                                              | | Enabled          (o) | |
|                                              | | Keybind      [ R ] x | |
|                                              | | Only while held  ( ) | |
|                                              | +----------------------+ |
|                                              | Options / Values / ...   |
+------------------------------------------------------------------------+
| [Click] settings  [Right click] on/off  [Middle click] bind     v4.0.0 |
+------------------------------------------------------------------------+
```

Left aligned throughout; numbers and controls right aligned in their row.

## Components

- **Module card** (54 tall, radius 8): name in bold, keycap if bound, one-line description,
  switch. Enabled: a 2-unit red bar on the left edge, a faint red wash and a red border.
  Hover lifts to `SURFACE_2` with `BORDER_HI`. Open: a red ring.
- **Switch** (28x16): the knob stretches while it travels and the track fills with red; a
  soft red glow sits under it when on.
- **Segmented control** (enums of up to 4 short options): a sunken capsule with a red thumb
  that slides between options.
- **Dropdown** (longer enums): a field with the value and a chevron; opens a floating list
  with the current option ticked. Right click on the field still steps backwards.
- **Slider**: 4-unit track, red fill, white knob that grows on hover and gets a red halo
  while dragged; the value sits in a readout chip.
- **Colour**: swatch with the hex code; expands to a saturation/brightness square, rounded
  hue and opacity bars, and a row of preset swatches.
- **Keybind**: a keycap. Waiting for a key it turns red and pulses; a small clear button sits
  beside a bound key.
- **Groups**: settings sit in rounded group panels with hairline dividers between rows,
  split into Options (switches, modes), Values (sliders) and Colours.

## Motion

- Hover and toggles: `Anim.FAST` (about 100ms to settle).
- Tab underline, segmented thumb, sheet, scrolling: `Anim.MEDIUM`.
- Page change: the one orchestrated moment. Cards fade and slide in from the side you moved
  toward, staggered 14ms each, 180ms per card, capped so a long page is done in 0.4s.
- Nothing loops except the caret, the armed keycap pulse and the delete-confirm state.

## Rules

1. Red means live. If something is red, it is on, open, being changed or waiting for input.
2. Every control has a hover state and a visible change on click.
3. Text on the window never goes below `TEXT_LO` (4.5:1).
4. Shapes keep their roundness under every theme in this screen (`roundFixed`).
