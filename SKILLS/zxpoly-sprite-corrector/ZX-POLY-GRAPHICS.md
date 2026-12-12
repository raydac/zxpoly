# ZX-Poly Graphics Modes

Use this self-contained reference when editing a ZX Spectrum screen for ZX-Poly.

## Spectrum screen and palette

A standard Spectrum screen has a 256x192 bitmap and a 32x24 attribute grid.
Bitmap bit 7 is the leftmost pixel in each byte. Each attribute covers an 8x8
source-pixel cell. Attribute bits 0–2 are ink, bits 3–5 are paper, bit 6 is
BRIGHT, and bit 7 is FLASH. BRIGHT adds 8 to the 3-bit ink/paper color index.
FLASH periodically exchanges ink and paper on modes that honor flash.

The palette indices are `0` black, `1` blue, `2` red, `3` magenta, `4` green,
`5` cyan, `6` yellow, `7` white, `8` bright black, `9` bright blue, `10` bright red,
`11` bright magenta, `12` bright green, `13` bright cyan, `14` bright yellow, and
`15` bright white. Bright black renders as black.

## 256x192 16-color pixels

In ZX-Poly mode 4 (`zxpoly_256x192`), each source bitmap pixel is combined from the
four CPU bitmap planes. The resulting color index is:

```text
index = (CPU3 << 3) | (CPU0 << 2) | (CPU1 << 1) | CPU2
```

The CPU-to-index-bit mapping is:

| CPU plane | Index bit | Color component |
|-----------|----------:|-----------------|
| CPU0      |         2 | Green           |
| CPU1      |         1 | Red             |
| CPU2      |         0 | Blue            |
| CPU3      |         3 | BRIGHT          |

Thus, every pixel can independently select one of the 16 Spectrum colors. The base
Spectrum bitmap and attributes can remain unchanged while the ZX-Poly planes provide
the color overlay. Keep executable code identical across CPU planes; introduce
per-plane differences only in graphics data intended for colorization.

When creating an overlay from a normal Spectrum screen, inspect its bitmap and
attributes first. The attribute cells (8x8 source pixels) are useful color and
composition clues, not per-cell restrictions in this mode. Keep source edges and
fine detail aligned to the 256x192 canvas. Use a full-resolution PNG paste when
coloring many individual pixels; transparent pixels preserve existing plane edits.
Use all 16 editor colors as needed for sprite and background pixels. Work color
through shapes with deliberate highlights, shadows, and transitions; do not copy
the original 8x8 attribute-cell boundaries as solid color blocks unless that
blocky look is intentional.

If a needed hue is not in the 16-color palette, distribute nearby colors across
neighboring pixels to create a perceived intermediate hue (spatial dithering). This
is a visual mix, not a new palette color; consider the pattern at the intended
display scale. The editor's transparent PNG paste behavior is replacement/skip,
not alpha blending: fully transparent pixels are skipped, while any nontransparent
pixel replaces the overlay color.

## 512x384 attribute-based pixels

Mode 5 (`zxpoly_512x384`) displays the four CPUs in the four corners of each 2x2
output block. It is not a 512x384 canvas with 16 independently selectable colors:
each source bitmap pixel contributes four output pixels, one per CPU, and each
CPU's color comes from its own Spectrum ink/paper attribute. The image is doubled
in both dimensions, but color remains constrained by the Spectrum attribute
system. Each CPU's bitmap bit chooses that CPU's ink or paper; its attribute FLASH
phase can exchange those colors.

An attribute at source cell `(x,y)` covers 8x8 source pixels, corresponding to a
16x16 output region. Use this mode when four related Spectrum screens or
attribute-selected colors are intended, rather than when the artwork requires an
arbitrary 16-color value at every output pixel. The doubled resolution does not
provide independent color mixing per output pixel; colors remain limited by each
CPU screen's ink/paper attributes.

## Export video-mode names

Choose the initial video mode explicitly with `video_mode` when the export target
is Z80S. These are machine display modes, not file types:

| DSL value                             | Mode | Result                                                                                                                           |
|---------------------------------------|-----:|----------------------------------------------------------------------------------------------------------------------------------|
| `zx_256x192_cpu0` … `zx_256x192_cpu3` |  0–3 | One CPU's ordinary Spectrum screen                                                                                               |
| `zxpoly_256x192`                      |    4 | Four-plane 16-color pixels                                                                                                       |
| `zxpoly_512x384`                      |    5 | Four CPU screens in 2x2 output blocks                                                                                            |
| `zxpoly_256x192_inkpaper_mask`        |    6 | Equal module 0 ink/paper colors fill the block; otherwise it uses the four-plane 16-color index                                  |
| `zxpoly_256x192_flash_mask`           |    7 | Module 0 FLASH attributes select chess placement or four-plane 16-color cells; equal ink/paper can fill the cell with that color |

Modes 6 and 7 depend on the base screen's attributes; inspect them before editing.
The default Z80S export mode is `zxpoly_256x192` (mode 4). Modes 6 and 7 use
CPU0's attributes as control information, so preserve or intentionally edit those
attributes with their special behavior in mind.

Mode 6 reads module 0's attribute. If its resolved ink and paper colors are equal,
all four output pixels use that color and ignore the bitmaps; otherwise mode 6
uses the mode 4 16-color index.

Mode 7 reads module 0's attribute per 8x8 source cell. When FLASH is clear, the
four modules occupy the 2x2 output block using module 0's ink/paper colors without
a flash swap. When FLASH is set, the block uses mode 4, except equal ink/paper
colors fill the block with that color. In this mode, FLASH is a mode-selection flag;
it does not produce the usual periodic ink/paper flashing effect.

Example:

```text
export format=Z80S path="/tmp/title.zxp" video_mode=zxpoly_256x192
```

`Z80S` is an example format/plugin identifier only; use the exact export plugin UID
reported by the live `list_file_formats` result. Add overwrite options only when the
user has explicitly authorized replacing the destination.

In MCP, `view mode512=on` changes the editor's canvas display mapping; it does not
select the snapshot's initial video mode. Set the export's `video_mode` separately.

When reviewing a ZX-Poly overlay, use `view attributes=off` so base Spectrum
attribute rendering does not hide the overlay colors.
