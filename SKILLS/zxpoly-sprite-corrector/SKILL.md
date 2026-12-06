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

See [ZX-Poly Graphics Modes](ZX-POLY-GRAPHICS.md) for mode semantics and
[SPEC256 Graphics](SPEC256-GRAPHICS.md) for the SPEC256 pixel model, package
requirements, and export limitations. These companion files are included in this
skill folder so the references remain available when it is copied into an agent's
skill directory.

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
image is the native 256x192 or 512x384 pixel canvas, without grid, selection, or UI
overlays, rendered with the active editor view settings; the response includes those
settings. `attributeMode=SHOW_BASE` displays base Spectrum attribute colors and can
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
