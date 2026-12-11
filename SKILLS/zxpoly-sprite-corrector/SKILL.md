---
name: zxpoly-sprite-corrector
description: Use the ZX-Poly Sprite Corrector MCP to inspect, edit, visualize, import, and export any file type supported by the editor.
---

# ZX-Poly Sprite Corrector

Use this skill when a user wants help inspecting or editing a document in the ZX-Poly
Sprite Corrector, including snapshots, memory blocks, projects, and any other format
the editor can import. Discover supported formats at runtime with `list_file_formats`;
do not assume only SNA or Z80 snapshots are supported. Import and export capabilities
are plugin-specific.

## What the editor is for

The Sprite Corrector edits ZX Spectrum graphics and memory data, then saves an
editable project or exports through a format supported by the selected plugin. It can
also prepare snapshot-based graphics for ZX-Poly display modes and SPEC256. These are
different output targets; determine the requested target before editing and verify
that the loaded document and export plugin support it.

ZX-Poly snapshot export can select among several initial video modes. In
`zxpoly_256x192`, the four ZX-Poly CPU planes combine to provide 16 colors per output
pixel. In `zxpoly_512x384`, pixels are two-color, with ZX Spectrum attribute
constraints: one attribute cell covers a 16x16 block in the doubled output image
(equivalent to the Spectrum's 8x8 cell at 256x192). Other ZX-Poly modes select an
individual CPU's 256x192 screen or apply ink/paper or flash mask behavior; use the
named `video_mode` options below.

SPEC256 is a separate extended graphics export with its own CFG flags and graphics
data. Use the `spec256_` DSL options to set per-export flags; do not assume ZX-Poly
video-mode options configure SPEC256.

If the exact desired hue is unavailable, patterned color mixing (dithering) can
create the appearance of an intermediate color by distributing available colors
across neighboring pixels. This is useful in ZX-Poly `zxpoly_256x192` and SPEC256.
It does not create a new palette entry; choose a pattern appropriate to the artwork
and viewing scale. This technique does not apply to ZX-Poly `zxpoly_512x384`, whose
colors come from Spectrum ink/paper attributes: that mode increases graphics
resolution but does not provide free per-pixel color mixing.

See [ZX-Poly Graphics Modes](ZX-POLY-GRAPHICS.md) for mode semantics and
[SPEC256 Graphics](SPEC256-GRAPHICS.md) for the SPEC256 pixel model, package
requirements, and export limitations. These companion files are included in this
skill folder so the references remain available when it is copied into an agent's
skill directory.

## Choose the right colorization target

The editor is commonly used for two kinds of work: colorizing a ZX Spectrum screen
area and colorizing game sprites stored elsewhere in memory. Inspect the document
and its mapping before painting; memory offsets are not automatically screen
coordinates.

### ZX Spectrum screen areas

When searching for screen graphics in memory, enable the editor's ZX screen
addressing option from its menu so the search/view uses Spectrum screen addressing.
For a normally mapped 48K screen, block offset 0 corresponds to address `#4000`,
the start of the bitmap; the bitmap occupies `#4000..#57FF`, followed by attributes
at `#5800..#5AFF`. In a 128K snapshot, another RAM page may hold the secondary
screen. Do not assume which page is displayed or mapped: inspect the document,
logical address range, and screen-page selection before editing or exporting.

Use the screen-addressing view to locate the intended screen, then inspect its
bitmap and attributes before colorizing. Preserve the underlying screen bytes when
the task is specifically to add a ZX-Poly overlay; the 256x192 ZX-Poly mode can
provide finer color detail than the original 8x8 Spectrum attribute cells.
For ZX-Poly 256x192 and SPEC256, treat existing Spectrum attributes as references
for the original palette, lighting, and composition, not as a two-color-per-cell
limit: use the available 16 editor colors across individual sprite and background
pixels. Build smooth-looking shading, outlines, and transitions where the artwork
calls for them instead of simply filling each original 8x8 attribute cell as a solid
block. Keep the original cell boundaries only where blocky styling is intentional.
This freedom does not apply to ZX-Poly 512x384, whose output colors remain selected
by Spectrum ink/paper attributes; that mode is for increasing graphics resolution.

### Game sprites and mask layouts

Sprites in a game commonly share the same width and height, so use repeated
dimensions and patterns as clues when locating a sprite set. Different-sized sprites
also occur, but are less common; do not assume every sprite has identical dimensions.
Adjust the editor's screen-columns control to inspect the data at the likely sprite
width, and compare nearby memory to identify sprite boundaries and repeated patterns.
Some games store sprite mask data alongside sprite pixels in alternating odd/even
columns. Toggle visibility of only the odd or even columns to distinguish the mask
from the image. Normally preserve mask columns while colorizing the visible sprite
pixels; do not recolor them unless the user specifically asks to edit the mask.

Fonts are often stored closer to the end of a game's data and commonly use one- or
two-column character graphics. Treat this as a search hint, not a rule: font width
and location vary by game, and some games use wide fonts. Inspect character
repetition and spacing while adjusting the screen-columns control rather than
rejecting a candidate because it does not match the common narrow layout.

Inspect the sprite's leading bytes and edges before painting. A sprite may contain
special information at its start, so do not assume every byte or pixel in the
displayed rectangle is ordinary artwork. Verify the result with both column
visibility settings and retain the original data for comparison.

### Use an emulator to identify ambiguous graphics

If a candidate sprite or background is unclear in the memory view, run the original
game snapshot in a ZX Spectrum emulator such as Fuse. Its command-line options and
debugging facilities can help start the game in a controlled state and inspect
gameplay, screen contents, memory, or execution while graphics are being used.
Observe the suspected data during relevant scenes, such as when a sprite appears,
the ground scrolls, or a background changes, then correlate those observations
with the editor's memory offsets and candidate graphics.

Use the emulator to understand where and when an asset appears, not as proof that
the candidate bytes are graphics: games can generate, transform, or reuse data at
runtime. Keep the original snapshot unchanged, record the state or scene being
inspected, and return to the editor to compare the candidate data before editing.
Validate the final colorized output in its intended runtime as well; a standard
Spectrum emulator may not reproduce ZX-Poly or SPEC256 rendering behavior.

### Check whether ZX-Poly is suitable

ZX-Poly changes how graphics are displayed; it does not change the game's executable
code to understand colorized graphics. Some games read back screen memory and use
those pixel or attribute values in game logic. If the four CPU screens/planes then
contain different values, CPUs can make different decisions and become
desynchronized. In that case the result may look correct but play incorrectly in
ZX-Poly mode.

For games that depend on screen readback, consider SPEC256 instead: its graphics
are additional color data while the original screen and executable remain
available to the game logic. This can avoid the specific ZX-Poly screen-data
divergence, but does not guarantee every game or export will work; verify the
resulting package in its intended runtime. See [SPEC256 Graphics](SPEC256-GRAPHICS.md)
for the editor's export-only support and limitations.

## Recommended game-colorization workflow

For a full game, use a staged workflow whether the goal is SPEC256 colorization,
ZX-Poly 256x192 colorization, or ZX-Poly 512x384 resolution enhancement:

1. **Start with the title or splash screen.** Locate the screen shown before
   gameplay, inspect its bitmap and attributes, and make a small, representative
   enhancement first. This gives a stable, visible place to check palette choices,
   screen addressing, export settings, and the target runtime before changing many
   assets.
2. **Find and adapt the font.** Search likely data areas, often toward the end of
   the game image, while remembering that fonts may be narrow or wide. Update the
   font for the selected graphics mode so menu and in-game text remains legible and
   visually consistent with the new palette or resolution. Check several different
   characters and text backgrounds, not just one glyph.
3. **Locate and process sprite sets.** Use repeated dimensions, screen-column
   settings, and odd/even visibility to identify sprite data and masks. Colorize
   related sprites consistently, then inspect individual parts and leading data
   before editing; preserve masks and non-graphic metadata.
4. **Inspect repetitive or noisy-looking graphics.** Patterns that look like noise
   in memory may be ground, terrain, or another repeating game surface. Compare
   repeated blocks and check them in the running game before treating them as
   unused data or colorizing them like character sprites. If their purpose or
   location is unclear, run the source snapshot in an emulator such as Fuse and use
   its available command-line/debug tools to inspect the relevant gameplay state.
5. **Validate in stages.** After each asset group, inspect the edited canvas and
   test the game in the intended runtime. Check title/menu text, sprites against
   backgrounds, scrolling or animated areas, and any gameplay that reads screen
   memory. Do not colorize the entire image before confirming the selected mode
   behaves correctly.

## Connect to the editor

The editor exposes MCP over stdio only when launched with `--mcp`. Configure the AI
client to start the editor process. With a prebuilt shaded JAR, configure:

```json
{
  "mcpServers": {
    "zxpoly-sprite-corrector": {
      "command": "java",
      "args": [
        "-jar",
        "/absolute/path/to/zxpoly-sprite-corrector-<version>.jar",
        "--mcp"
      ]
    }
  }
}
```

Use Java 22 or newer. The client-launched editor is a visible, separate process. The
user and agent can work in the same window and observe each other's edits. MCP cannot
attach to an editor started separately, and it does not access live emulator RAM.
Normal launches without `--mcp` do not start an MCP server or network listener. The
skill provides instructions only; the MCP server still needs to be configured in the
client.

### Build from source

If a ZX-Poly repository checkout is available, run the build from its root:

```sh
mvn -pl zxpoly-sprite-corrector -am package
```

The shaded, runnable JAR is written to:

```text
zxpoly-sprite-corrector/target/zxpoly-sprite-corrector-<version>.jar
```

Point the MCP client configuration above to that JAR. To launch the editor directly
for local development, use the Maven `mcp` profile from the repository root:

```sh
mvn -pl zxpoly-sprite-corrector -Pmcp exec:java
```

The profile passes `--mcp` to the editor. For an MCP client connection, prefer the
shaded-JAR configuration: Maven startup messages may interfere with stdio MCP
protocol traffic in clients that capture both output streams.

## Load and understand a document

1. Check that the MCP tools are available. If not, explain that the client needs MCP
   configuration; do not claim to have inspected or changed the editor.
2. Call `list_file_formats` and inspect each plugin's UID and import/export
   capabilities. Choose an import-capable plugin appropriate to the user's file.
   Recheck the live listing rather than relying on a remembered list of formats.
3. Use `open_document` or DSL `open` with the explicit path and plugin UID. If a
   container exposes multiple entries, use the listed entries and select the intended
   entry index. Replacing an already-open document requires explicit confirmation.
4. Call `inspect_document` before editing. Check the logical address range, display
   mapping, document `startAddress`, current `viewAddressOffset` and corresponding
   `viewLogicalAddress`, selection rectangle in display-pixel coordinates, and
   revision. The revision is not a saved/dirty indicator. Status reports the editor
   toggles and flags in `viewSettings`; it does not enumerate every menu action.
5. Use `inspect_editor_tools` and `inspect_pixels` to understand display mapping and
   pixel state. For a standard ZX Spectrum screen mapped at `#4000`, use
   `inspect_screen_attributes` (or DSL `attributes`) to get the 32x24 attribute grid
   with cell coordinates, raw bytes, decoded ink/paper palette indexes, bright/flash
   bits, and logical addresses. Attribute cell `(x,y)` covers pixels `x*8..x*8+7`,
   `y*8..y*8+7`. Use `read_memory` for other byte-level details: it reports base
   bytes, edit masks, and effective CPU0–CPU3 bytes. Set mask bits use the
   corresponding CPU plane; clear bits use the base byte. Reads are limited to the
   requested range; there is no complete changed-range list or unsaved-state tool.

## Edit and visualize

`run_editor_script` executes a bounded, readable DSL with one command per line and
returns text plus the current canvas as MCP `image/png` image content. MCP transports
the PNG bytes as base64 image data; image-capable clients can show it directly. The
image contains the active column area, without grid, selection, or UI overlays,
rendered with the active editor view settings; its width is the effective number of
visible columns (8 pixels per column in 256x192 mode, 16 in 512x384 mode), and its
height is 192 or 384 pixels respectively. For example, `columns=2` with
`columnMode=ALL` returns a 16-pixel-wide PNG in 256x192 mode; `ODD` or `EVEN` shows
half the configured columns. The response includes the resulting image dimensions
and view settings. `attributeMode=SHOW_BASE` displays base Spectrum attribute colors and can
obscure the colors of a ZX-Poly overlay. Set `view attributes=off` (`DONT_SHOW`) before
reviewing ZX-Poly overlay colors. There is no separate current-canvas image tool: run
a no-edit command such as `status` to get the current canvas. `copy` can return
selected-area PNG content.

```text
status
goto address=#4000
brush x=10 y=20 w=8 h=4 ink=bright_red
brush x=10 y=24 w=8 h=2 paper=blue
view grid=off mode512=off zoom=3
select x=8 y=16 w=16 h=16
copy source=zxpoly
attributes x=0 y=0 w=32 h=24
```

Available DSL commands:

- `brush`, `colorize`, `erase`, `paint`: edit pixels with Pencil, Colorizer, or
  Eraser. Brush colors can be named ZX Spectrum palette colors, such as `bright_red`,
  or numeric values 0–15. Use `ink`, `paper`, or `color` as appropriate.
- `view`: set editor lock, grid/column visibility, base inversion, ZX screen
  addressing, 512x384 mode, attribute display, column layout/count, block offset,
  zoom, and ink/paper colors. Booleans accept `on/off`, `yes/no`, or `true/false`.
- `goto address=#4000` or `goto address=16384`: scroll to a logical address within
  the loaded document's logical range. Hex accepts `#` or `0x` prefixes; decimal is
  also accepted. On a 48K SNA/Z80 snapshot, `#4000` maps to block offset 0; the
  snapshot's metadata `startAddress` is its program counter, not the RAM base. The
  MCP reports `logicalAddressRange` separately when it can map it. For ambiguous
  banked snapshots, use `view offset=N` and inspect the loaded block rather than
  assuming a physical bank mapping.
- `select`, `copy`, `paste`: select or transfer image data. `paste` accepts a quoted
  PNG path or base64 PNG data. A 256x192 PNG can set each ZX-Poly pixel to one of the
  16 palette colors in a single paste; fully transparent pixels are skipped and any
  nontransparent pixel replaces the overlay color without alpha blending.
- `action name=undo|redo|clear|copy_base_to_planes|clear_selection`: run document
  actions. Clear and copy-base-to-planes require `confirm=yes`.
- `patch`: propose byte changes; the user must accept the editor confirmation dialog.
- `memory`, `pixels`, `attributes`, `inspect`, `status`, `formats`: inspect memory,
  pixels, decoded ZX Spectrum screen attributes, document, current editor state, or
  available plugins. `attributes x=0 y=0 w=32 h=24` inspects the full attribute grid;
  its cell coordinates are 8x8 source-screen pixels.
- `open`, `new`, `save`, `export`: open any supported import format, create a
  document, save an SZE project, or export through an available plugin. `save` is
  SZE project save; use `export` for other formats. Export requires an explicit path
  and plugin ID and does not display dialogs.
- `snapshot`: set Z80 snapshot CPU start-register overrides before export.

`export` options include per-CPU metadata (`zx_name`, `type`, `cpu0_name` through
`cpu3_name`, and `cpu0_type` through `cpu3_type`). Z80-to-ZX-Poly snapshot exports
accept `video_mode` as a number 0–7 or one of `zx_256x192_cpu0` through
`zx_256x192_cpu3`, `zxpoly_256x192`, `zxpoly_512x384`,
`zxpoly_256x192_inkpaper_mask`, and `zxpoly_256x192_flash_mask`. The default is
`zxpoly_256x192`.

SPEC256 exports accept per-export `spec256_` overrides for all supported CFG flags.
Boolean values accept `on/off`, `yes/no`, or `true/false`; `spec256_up_colors_mixed`
and `spec256_down_colors_mixed` accept 0–64, while
`spec256_up_mix_chg_bright` and `spec256_down_mix_chg_bright` accept 0–100. For
example:

```text
export format=S2ZP path="/tmp/sprite.zip" spec256_gfx_screen_xor_buffered=on spec256_up_colors_mixed=24
export format=Z80S path="/tmp/sprite.zxp" video_mode=zxpoly_512x384
```

Unspecified SPEC256 settings use the current editor settings, falling back to
defaults; supplied overrides affect only that export. Check `list_file_formats` for
the actual plugin UID and whether each format supports export. Unsupported operations
and plugin errors should be reported accurately.

Scripts are limited to 100 commands and 64 KiB. Commands run sequentially, not
transactionally: if a later command fails, earlier successful edits remain. Review
the script before running it, keep changes focused, and inspect the returned image.
Each paint/colorize rectangle is limited to 64x64 pixels. Tile a full 256x192 canvas
into 12 rectangles (four columns by three rows) if a whole-screen operation is
intended. The Colorizer uses the base bitmap: ink colors set base pixels and paper
colors unset base pixels; it updates ZX-Poly plane overrides, not the base bytes or
the 768 ZX Spectrum attribute bytes.

For a 48K SNA/Z80 snapshot, the screen memory range `#4000..#5AFF` starts at block
offset 0. Set `view zx_screen=on offset=0 mode512=off` to display the screen bitmap
in normal ZX row order. The 256x192 canvas covers the 6144 bitmap bytes
`#4000..#57FF`; the following 768 attribute bytes `#5800..#5AFF` are available as a
decoded 32x24 grid through `attributes`/`inspect_screen_attributes`. The original
attribute cells are useful palette and layout clues, not a limit on ZX-Poly 256x192:
use the source PNG plus decoded cells to design pixel-level 16-color overlays. These
overlays do not rewrite the base bytes or Spectrum attributes. The Z80 snapshot's
`startAddress` reports its CPU program counter, so inspect `logicalAddressRange` and
do not treat that metadata field as the screen base. When the user has not picked a
palette, derive a coherent palette from the original attributes and state the
creative choice before editing.

## Direct MCP tools

- `inspect_document`, `read_memory`, `inspect_pixels`, `inspect_screen_attributes`:
  inspect the open document, logical address range, memory bytes/masks, pixel mapping,
  and decoded 32x24 Spectrum attribute colors when the standard screen is mapped.
- `inspect_editor_tools`, `set_view_settings`: inspect and update editor tools and
  view options. `set_view_settings` uses `viewAddressOffset` for block-offset
  navigation; the DSL `goto` command navigates by logical address.
- `propose_memory_patch`, `apply_memory_patch`: prepare up to 64 byte edits against a
  document revision, then apply them after user confirmation as an undoable edit.
  The base data is not writable through these patch tools.
- `paint_pixels`, `perform_document_action`: paint bounded areas or run editor
  actions. Destructive actions require confirmation.
- `select_area`, `copy_selection`, `paste_image`: select and transfer image data.
- `list_file_formats`, `open_document`, `create_document`, `save_project`:
  discover plugins, import supported files, create documents, and save SZE projects.
- `run_editor_script`: run the DSL and receive the rendered canvas PNG.

Import replacement and file overwrites require explicit confirmation arguments.
Some export plugins create multiple files, one per CPU plane. Respect each plugin's
capabilities and report unsupported format conversions rather than implying that an
SZE project save exported a standard snapshot.

## Important constraints

- The MCP works only on the document open in its MCP-launched editor process. The
  editor opened from an emulator operates on a snapshot copy; edits do not write into
  the running emulator's live RAM.
- Memory offsets refer to the loaded data block. Logical addresses come from document
  metadata, and are not necessarily physical bank addresses.
- The image shows rendered base/ZX-Poly pixels, not memory masks, selection borders,
  or the full UI. Use memory and pixel inspection when exact state matters.
- Byte patches edit ZX-Poly CPU planes, not base data. Accepted edits are undoable.
- Avoid broad or irreversible operations unless requested. Ask for confirmation if
  the target document or intended effect is unclear.
