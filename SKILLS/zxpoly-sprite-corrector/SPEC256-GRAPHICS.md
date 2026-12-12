# SPEC256 Graphics

Use this reference when a user specifically wants a SPEC256 package. SPEC256 is a
separate extended graphics format and runtime mode, not a ZX-Poly video-mode option.
The notes below are intended to be sufficient when this skill folder is copied
without the rest of the project.

## Pixel model

SPEC256 retains the ordinary Spectrum bitmap, screen attributes, and game code. It
adds graphic data in which each Spectrum bitmap byte has eight color indices, one
per pixel. Bit 7 is the leftmost screen pixel. The indices address a 256-entry RGB
palette; Spectrum ink, paper, BRIGHT, and FLASH attributes still participate in
rendering.

This differs from ZX-Poly's 16-color CPU-plane encoding. The Sprite Corrector
SPEC256 exporter converts the current ZX-Poly plane colors to the nearest entries
in the SPEC256 palette. Editing the normal screen through the editor's 16-color
palette therefore does not provide direct selection of all 256 SPEC256 entries. The
editor's 16 colors are the available painting colors; the exporter performs the
SPEC256 palette mapping.

When colorizing for SPEC256, use the original Spectrum attributes as visual
references rather than treating each 8x8 cell as a hard two-color limit. The
Sprite Corrector lets you place its 16 available colors across individual pixels;
shape highlights, shadows, and transitions smoothly instead of automatically
creating solid attribute-sized color blocks. When an exact hue is unavailable in the
editor palette, a spatial pattern of nearby colors can create a perceived
intermediate hue in the resulting image. This is dithering, not creation of a new
palette entry; inspect the pattern at the intended display scale and verify the
exported result in the SPEC256 runtime.

In the SPEC256 graphic data, each Spectrum bitmap-byte address has eight consecutive
color indices, ordered by bitmap bit from bit 0 (rightmost pixel) through bit 7 (leftmost pixel). The runtime combines
these colors with the original screen bitmap
and attribute behavior; index 0 and 255 can represent paper and ink depending on the
`Paper00InkFF` setting. Do not reverse this order when preparing or interpreting
per-pixel graphics data.

## Package and editor support

The runtime package is a ZIP containing a required SNA and `.gfx` data, with optional
`.gf0`–`.gf7`, ROM graphic pages, `.bnn` backgrounds, and `.cfg` settings. The main
`.gfx` holds data for three RAM pages. Backgrounds are separate raw 320x200
palette-index images; the centered 256x192 screen area begins at `(32,4)` in the
background. This is a separate background canvas, not a 320x200 Spectrum screen.

In Sprite Corrector MCP, discover the exact live plugin UID with `list_file_formats`.
The SPEC256 ZIP plugin is export-only and accepts an imported Z80 snapshot as its
source. It is not a general-purpose importer for an existing SPEC256 ZIP. If the user
supplies an existing SPEC256 archive, do not claim that opening it in the Sprite
Corrector is supported; preserve or edit it with an appropriate archive workflow.

Use `export` with the SPEC256 plugin UID and an explicit destination. Available
`spec256_` DSL overrides apply to that export only; omitted values use editor
settings or documented defaults. They configure SPEC256 rendering and game graphic
operations, not ZX-Poly's initial video mode. Do not set `video_mode` as a substitute
for SPEC256 export settings.

```text
export format=<SPEC256-plugin-uid> path="/tmp/title.zip" spec256_up_colors_mixed=24
```

Always inspect the format listing and report the resulting package type accurately.
Do not label a Z80S `.zxp` as SPEC256 or suggest that selecting a ZX-Poly `video_mode`
creates a SPEC256 archive. Keep the source snapshot and any existing package
unchanged; export to a separate destination unless overwrite was explicitly approved.

## Useful `.CFG` groups

The exporter accepts the following `spec256_` DSL overrides. Boolean values are
`on/off`, `yes/no`, or `true/false`. Overrides apply to this export and do not
change the saved editor settings.

| DSL override | Accepted values | Purpose |
|---|---|---|
| `spec256_paper00_ink_ff` | Boolean | Map palette indices 0 and 255 to Spectrum paper and ink |
| `spec256_hide_same_ink_paper` | Boolean | Hide graphic color when ink and paper resolve to the same color |
| `spec256_bk_over_ff` | Boolean | Control background replacement for indices 0 and 255 |
| `spec256_up_colors_mixed`, `spec256_down_colors_mixed` | Integer 0–64 | Select upper/lower palette-index ranges to mix with attributes |
| `spec256_up_mix_paper`, `spec256_down_mix_paper` | Boolean | Use paper rather than ink as the mix color |
| `spec256_use_bright_in_mix` | Boolean | Include the BRIGHT attribute in mix colors |
| `spec256_up_mix_chg_bright`, `spec256_down_mix_chg_bright` | Integer 0–100 | Blend the mix toward the bright shade |
| `spec256_bk_mixed`, `spec256_bk_mix_bk_attr` | Boolean | Enable background mixing and choose paper for its attribute color |
| `spec256_gfx_leveled_and`, `spec256_gfx_leveled_or`, `spec256_gfx_leveled_xor` | Boolean | Use palette-index comparison behavior for the matching game graphic operation |
| `spec256_gfx_screen_xor_buffered` | Boolean | Enable the supported buffered screen-XOR operation |
| `spec256_gfx_colors16` | Boolean | Exporter accepts this legacy flag; do not assume the runtime uses it |

When omitted, values come from the current editor configuration or SPEC256 defaults.
Important defaults include `HideSameInkPaper=1`, `BkOverFF=1`,
`UpColorsMixed=64`, `DownColorsMixed=0`, and disabled mix/graphic-operation flags.
`Paper00InkFF` is configuration- and package-dependent: a `.bnn` background or
some known game names can make its default 0; otherwise it defaults to 1. An
explicit override takes precedence.

Do not change several CFG options at once merely to experiment. Keep the existing
settings as the baseline, change only the option relevant to the observed visual
problem, export a test package, and compare it in the intended SPEC256 runtime. This
makes it possible to tell which setting caused a change. Treat `spec256_gfx_colors16`
as a legacy compatibility flag, not as a promise of 16-color runtime behavior.

Background files use the `.bnn` convention and contain raw palette indices for a
320x200 image. The visible 256x192 Spectrum area is centered at x=32, y=4.
Background visibility, flash, and the index 0/255 rules interact; use the explicit
flags above rather than assuming a background simply replaces all pixels.
