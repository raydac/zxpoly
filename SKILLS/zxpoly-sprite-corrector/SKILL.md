---
name: zxpoly-sprite-corrector
description: Use the ZX-Poly Sprite Corrector MCP to inspect, locate, colorize, visualize, import, and export files supported by the editor. Includes scripts/z80_tools.py to decode a 48K Z80, disassemble, trace executed addresses, and render sprites so colorization does not rewrite game code. Includes scripts/sprite_sheet.py to pack those sprites into one sheet the editor can paint and to read the painted sheet back.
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

## Z80 tools

Do not write a snapshot decoder, disassembler, or instruction tracer. Use
`scripts/z80_tools.py` in this skill folder (`z80dasm` must be on `PATH` for
`disasm`).

```text
python3 scripts/z80_tools.py decode SNAP.z80 -o ram.bin
python3 scripts/z80_tools.py disasm ram.bin --org 0x878A --length 64
python3 scripts/z80_tools.py trace ram.bin --root 0x81BC --root 0x8141 --ignore-call 0xC000 -o executed.txt
python3 scripts/z80_tools.py pointers ram.bin --root 0x81BC --range 0xC000:0xE000
python3 scripts/z80_tools.py render ram.bin --address 0xC000 --layout sprite16x16 --count 16 -o sheet.png
```

`decode` writes a 64K image with 48K RAM at `#4000` (v2/v3, hardware byte 0).
`trace` is a recursive descent from `--root`. Every address in `executed.txt` is
fetched as an instruction: do not paint it. `--ignore-call` skips a `CALL` whose
target is another RAM bank (typical sequence: `OUT (C),#7FFD` then `CALL`).
`pointers` lists traced immediates in a range. A `LD BC/DE/HL,nn` used by the
next `IN`/`OUT (C)` is a port number and is omitted. Render layouts are
`sprite16x16` (32 bytes, column of 16 then the next column), `sprite32x16`
(64 bytes, four columns of 16), `tile8` (8 linear bytes), and `zx-third`
(2048 bytes in Spectrum third order).

## Colorization scenario

Do these steps in order. Do not paint the game until the user has accepted the colors.

1. Start the game in the emulator and save screenshots of play, not only the title.
2. Move the main character, including turning, so its frames are visible. That is how the character and its sprites are
   identified.
3. Color the main character completely first, every frame of that one item, before other objects.
4. When the sprite blocks are known, render them as one PNG contact sheet (`scripts/z80_tools.py render`) and make a
   first coloring of that sheet.
5. Ask the user to check the sheet and to edit the colors in a graphics editor. Across the top of that sheet, draw the
   16 ZX-Poly colors in index order 0–15 as a horizontal row of 2×2 squares, using the exact RGB values from the fast
   path, so the user picks colors from those squares. The same edit can be done in the sprite corrector.
   `scripts/sprite_sheet.py prepare` packs the chosen sprites into a row-major picture and writes a plan JSON plus a
   byte file. The plan records mode `256x192` and linear addressing. Give the editor that memory, at most 64KB, with the
   mask and four CPU planes already filled. Call `edit_sprite_sheet` with the plan's address, columns, rows, mode, and
   zxScreen. The session opens in the requested 256x192 or 512x384 mode. Addressing and mode stay fixed. A sheet taller
   than one screen scrolls through the rest of that memory. File → Done returns the whole area as a PNG, and File →
   Cancel closes it. `scripts/sprite_sheet.py overlay` reads that PNG with the same plan and writes the game-memory
   overlay. Use one plan for both commands; do not invent a second layout.
6. Paint the game sprites from the sheet the user agreed to. Keep every frame of one item on the colors agreed for that
   item.

## Colorization fast path

- If the sprite-corrector namespace is not connected, launch
  `java -jar <shaded-jar> --mcp` and speak JSON-RPC `2024-11-05`, one object per
  line: `initialize`, `notifications/initialized`, then `tools/call`. Drain stderr.
  Do not search for an MCP config or rebuild the editor when that JAR is present.
- Plugin `Z80S` imports `.z80` and exports `.zxp`. Plugin `SZEP` opens a project.
  Resume the existing `.sze`; do not re-import the snapshot.
- On a fresh import only, run `action name=copy_base_to_planes confirm=yes` once.
- Paint with one PNG in the editor's column map. Use these exact RGB values so
  the nearest palette index is exact: `0 (0,0,0), 1 (0,0,190), 2 (190,0,0),
  3 (190,0,190), 4 (0,190,0), 5 (0,190,190), 6 (190,190,0), 7 (190,190,190),
  8 (16,16,16), 9 (0,0,255), 10 (255,0,0), 11 (255,0,255), 12 (0,255,0),
  13 (0,255,255), 14 (255,255,0), 15 (255,255,255)`. Alpha 0 leaves a pixel unchanged.
- Screen: `view zx_screen=on mode512=off attributes=off column_count=32` then
  `goto address=#4000`. Linear graphics: `zx_screen=off` and `column_count` equal
  to the bytes per row, then `goto` the first byte. View height is 192 rows.
- Read the blit before choosing which bits are the picture. Some games draw a
  set bit (`LD (screen),A`, `OR (HL)`, `BIT n` then `JR Z` skips). Other games
  draw a reset bit (`AND` a mask, or `BIT n` then `JR NZ` skips). Color only the
  polarity that reaches the screen. A mask byte must stay identical on CPU0–CPU3.
  Do not paint preshift tables or any address from `trace`.
- Export `format=Z80S video_mode=zxpoly_256x192`. The file starts `C0 BA 01 00`
  and offset 8 is `91` (mode 4). Keep the source snapshot unchanged.
- Group sprites into game items before painting. Frames of one item are stored
  one after another, including the mirrored direction. Check a real game screen,
  or a screenshot the user provides, and color every sprite and tile that builds
  one visible object with the same color. A floor made of several tile shapes is
  still one object.
- Use one bright flat color for that object. A white or gray fill looks uncolored
  in the running game, and a light pixel on every top edge turns a 16-pixel
  sprite white. Indexes 0 and 8 both render black, so a set pixel painted with
  either one disappears.
- Trace every root you can reach, including a routine that falls through into a
  graphic block. A conditional jump into that block does not stop the following
  bytes from being code. Leave those addresses unpainted.

## Agent operating rules

1. **Establish the task scope and target first.** Distinguish inspection from editing,
   and a single screen/sprite from a whole-game colorization. Identify the intended
   output: ZX-Poly 256x192, ZX-Poly 512x384, another ZX-Poly video mode, or SPEC256.
   These targets are not interchangeable. If the requested output mode is genuinely
   ambiguous and would change the editing strategy, ask one focused question rather
   than silently choosing.
2. **Preserve the source.** Keep the original snapshot or memory file unchanged. Use
   an `.sze` project as the editable working master and export to a separate output
   path. Do not overwrite an existing source, project, or export unless the user has
   explicitly authorized that overwrite.
3. **Identify an asset before editing it.** A visually plausible block in a memory
   view is only a candidate. Correlate its address, dimensions, repeated structure,
   mask layout, and appearance in the running game where possible. If the evidence is
   incomplete, record the uncertainty and do not describe the asset as confirmed.
4. **Work incrementally.** Make a small representative edit first, inspect the
   resulting canvas, and check nearby data before continuing to a large sprite set or
   full screen. Scripts are not transactional: commands that succeeded before a later
   failure remain applied.
5. **Keep a factual work log.** For multi-step game projects, use the project layout
   and resume protocol in [Project organization and resumable work](#project-organization-and-resumable-work).
   Record asset locations, decisions, edits, exports, and validation results in
   `colorization_progress.md`. Do not put private reasoning or speculative claims in the log.
6. **Report only what was verified.** Distinguish an inspected canvas from a tested
   game, an export call from a verified output file, and a plausible asset location
   from one confirmed in gameplay. Do not claim whole-game coverage after editing
   only selected screens or sprite groups.
7. **Do not change executable code.** Plane overrides belong on graphic bytes the
   blit reads. Skip every address from `scripts/z80_tools.py trace`. Leave mask
   bytes and lookup tables identical on CPU0–CPU3.

## Choose the right colorization target

The main choices have different graphics limits and export paths:

| Target                            | Graphics behavior                                                                                            | Choose it when                                                                                                       |
|-----------------------------------|--------------------------------------------------------------------------------------------------------------|----------------------------------------------------------------------------------------------------------------------|
| ZX-Poly `zxpoly_256x192` (mode 4) | Four CPU bitmap planes form a 16-color index for each 256x192 pixel.                                         | The artwork needs pixel-level color overlays while retaining the original screen layout and resolution.              |
| ZX-Poly `zxpoly_512x384` (mode 5) | Four CPU screens form a doubled 512x384 image; colors remain constrained by each CPU's ink/paper attributes. | The intended effect is higher apparent resolution or a four-screen chess arrangement, not arbitrary 16-color pixels. |
| ZX-Poly modes 6 and 7             | Mode 4-style colors are combined with special behavior controlled by CPU0 attributes.                        | The game needs the documented ink/paper or FLASH-mask behavior; inspect CPU0 attributes before choosing these modes. |
| SPEC256                           | Adds separate extended color data and is exported as a SPEC256 package.                                      | The requested target/runtime is SPEC256 or preserving the original screen data is important for game logic.          |

For details, see the two companion references. Do not infer the export mode from the
editor's zoom or canvas view settings. In particular, `view mode512=on` changes the
editor's view mapping; the exported Z80S snapshot needs its own `video_mode` setting.
SPEC256 uses its own export plugin and `spec256_` options, not `video_mode`.

## Choose the right colorization target in memory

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

When a user asks to colorize a displayed screen, verify that the active view is the
intended screen page and covers the complete 256x192 bitmap. Do not mistake a partial
column view or an arbitrary memory block for the full Spectrum screen. Inspect the
attribute grid separately; it is not part of the 6144-byte bitmap canvas.

### Game sprites and mask layouts

Sprites in a game commonly share the same width and height, so use repeated
dimensions and patterns as clues when locating a sprite set. Different-sized sprites
also occur, but are less common; do not assume every sprite has identical dimensions.
Adjust the editor's screen-columns control to inspect the data at the likely sprite
width, and compare nearby memory to identify sprite boundaries and repeated patterns.
Some games store sprite mask data alongside sprite pixels in alternating odd/even
columns. Toggle visibility of only the odd or even columns to distinguish the mask
from the image. The rendered polarity is not the same in every game: a set bit is
the picture in some blits, and a reset bit is the picture in others. Disassemble
the plot (`AND` / `OR` / `BIT` / a plain copy) and color only the bits that are
written to the screen. Keep the mask itself identical on CPU0–CPU3. Do not recolor
mask columns unless the user specifically asks to edit the mask.

Do not assume the number of visible columns is the sprite's true width. Try a few
plausible column counts and compare multiple neighboring records. Check whether the
candidate is a single frame, a sequence of animation frames, a mirrored/shared image,
or a mask-plus-image pair. A change to a shared or mirrored sprite may affect more
than one character direction or animation state; inspect those uses before deciding
the edit is safe.

Before editing a sprite set, keep a compact asset inventory in the progress log:

- candidate name or visual description;
- block offset and logical address, when available;
- dimensions/column count and suspected frame stride;
- whether a mask or other leading/trailing metadata is present;
- evidence that links the memory block to an in-game object;
- confidence level and any unresolved uncertainty.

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
The Sprite Corrector MCP does not access live emulator RAM. Emulator inspection is
therefore a separate investigation step; do not imply that the editor and emulator
are sharing a live memory image.

Validate the final colorized output in its intended runtime as well; a standard
Spectrum emulator may not reproduce ZX-Poly or SPEC256 rendering behavior. If no
suitable emulator/runtime is available, state that runtime validation remains
unverified rather than treating an editor preview as proof of gameplay correctness.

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

## Project organization and resumable work

For a multi-step game conversion, keep one clearly identified project root for the
source game. The root should be separate from the original input and should contain
the working project, a concise progress ledger, optional references, and generated
exports. Avoid scattering `.sze` files, screenshots, and exports across the source
game folder.

A practical layout is:

```text
<GameName>-colorization/
  colorization_progress.md
  working/
    <GameName>.sze
  references/                 # optional; keep only useful comparison material
  exports/
    zxpoly-256x192/
    zxpoly-512x384/
    spec256/
```

Create only the directories that are needed. Keep the original snapshot or memory
file at its original location and treat it as read-only; record its path in the
progress file instead of making another copy just for tidiness. Create a `source/`
copy only when the user explicitly requests one or the workflow genuinely requires
a separate, preserved input copy. Keep the editable `.sze` in `working/` and use it
as the single working master. Treat files under `exports/` as generated outputs, not
as the next editing source. Store screenshots, palette references, or intermediate
PNGs in `references/` only when they help later comparison or resumption; do not save
every inspection image or temporary artifact.

Normally use one project root and one canonical `.sze` for a game. If the user asks
for separate colorization variants that require different underlying edits, create
clearly named variant projects rather than silently replacing the master. For example,
`working/<GameName>-zxpoly.sze` and
`working/<GameName>-spec256.sze` are appropriate only when the actual edits diverge;
do not fork projects merely because the exports use different formats.

### Progress file: concise state, not a transcript

Use `colorization_progress.md` as the handover document between agent sessions. Keep
it short enough to scan before every editing session. It should answer: what is the
source, what is the intended output, which project is authoritative, what has already
been inspected or changed, what remains, and what was actually validated?

A useful structure is:

```markdown
# <GameName> colorization progress

## Project
- Source: <path and source format; original is read-only>
- Target: <ZX-Poly mode or SPEC256>
- Working project: <path to canonical .sze>
- Export/runtime notes: <plugin, intended runtime, known limitations>
- Current focus: <next concrete task>

## Asset ledger
| ID | Asset | Location and layout | Evidence | Status | Notes |
|---|---|---|---|---|---|
| SCR-TITLE | Title screen | #4000; 256x192 bitmap | Seen at game startup | runtime-tested | Palette reference |
| SPR-PLAYER | Player sprites | offset/address; width x height; frame stride | Appears during gameplay | confirmed | Mask in even columns |

## Recent work
- <date>: <asset ID/area> — <change or inspection>; <saved project/export>; <validation result>

## Pending / blocked
- <next task or unresolved question>
```

The rows above are examples only; replace them with observations from the current
game. Use stable asset IDs such as `SCR-TITLE`, `FONT-MAIN`, `SPR-PLAYER`, and
`BG-GROUND` so the same asset can be recognized across sessions and log entries.
Do not assign a new ID to an asset just because it is being revisited. Record the
logical address and block offset separately when both are known; never substitute
one for the other. Include dimensions, frame stride, mask placement, and related
in-game uses when they matter to identifying or safely editing the asset.

Use these status values consistently:

- `uninspected` — not yet examined;
- `candidate` — a possible asset, not yet confirmed;
- `confirmed` — evidence links the memory region to the intended asset;
- `in-progress` — editing has started but is not yet reviewed;
- `edited` — changes were made and saved to the working project;
- `reviewed` — the edited region was visually inspected in the editor;
- `exported` — an export operation completed; this alone does not mean the file was independently checked or
  runtime-tested;
- `runtime-tested` — the exported result was actually opened and checked in the intended runtime;
- `blocked` — progress depends on missing evidence, unsupported functionality, or a user decision.

Do not promote an item to `confirmed` merely because its memory pattern looks sprite-like.
Do not use `edited`, `reviewed`, `exported`, and `runtime-tested` interchangeably.
A title-screen test does not mean all sprites or levels are validated.

### Resume protocol: inspect before repeating

At the start of every session, and after any interrupted or failed operation:

1. Read the progress file and identify the canonical `.sze`, source file, selected
   target, current focus, and last completed asset IDs. Do not start a fresh import
   just because a new agent session has begun.
2. Open the recorded working `.sze` and inspect the current document before editing.
   Check the relevant addresses, pixels, masks, and view mapping against the ledger.
   The log is a handover aid, not proof that the current document still contains the
   recorded edits.
3. Reconcile discrepancies before proceeding. The open document is the authority
   for its current editable state; the log is the authority for recorded intent and
   history. If they disagree, inspect the affected region, preserve existing work,
   and add a short correction to the log. Do not blindly replay a logged command.
4. Identify the exact asset ID and region for the next operation. Check whether the
   intended change is already present. If it is, inspect and validate it instead of
   repainting it. If the current state is ambiguous, make a backup/save milestone
   before a potentially destructive edit and ask the user when intent cannot be
   established safely.
5. After a meaningful edit group, inspect the affected region, save the `.sze`, and
   update the asset status and recent-work entry. Record what changed, where it
   changed, and what was actually checked. If a script fails part-way through, inspect
   the document because earlier commands may already have taken effect; do not rerun
   the entire script without checking for partial application.
6. Before exporting, check the intended output path using available file/workspace
   access. Do not overwrite an existing export unless the user authorized it. Prefer
   a new versioned filename or a separate variant directory. After export, distinguish
   a successful export response from independent file verification and runtime
   testing; record each separately.

Keep the log factual and compact. Record decisions and outcomes, not private chain-of-
thought, long speculative analysis, or a chronological transcript of every tool call.
Use short milestone entries and update existing asset rows instead of appending the
same discovery repeatedly. If an asset is revisited, amend its existing row and add a
new recent-work entry only for a meaningful new change or validation result.

## Recommended game-colorization workflow

For a full game, use a staged workflow whether the goal is SPEC256 colorization,
ZX-Poly 256x192 colorization, or ZX-Poly 512x384 resolution enhancement:

1. **Confirm scope and output target.** Establish whether the user wants a screen,
   selected sprites, or a broader game conversion. Choose the correct ZX-Poly mode or
   SPEC256 package path before making edits. If two targets remain equally plausible,
   ask rather than silently committing to one.
2. **Resume the project before editing.** Locate the game's dedicated colorization
   project root and read `colorization_progress.md` if it exists. Follow the resume
   protocol above: identify the canonical `.sze`, inspect its actual state, and check
   completed asset IDs before repeating any operation. If no progress file exists,
   inspect the available files and create a concise ledger only when the work is
   substantial enough to benefit from resumption.
3. **Open or create the working project.** If continuing, open the recorded `.sze`
   rather than restarting from the original snapshot. If starting fresh, import the
   source with a plugin that supports it, then create the project root and save the
   `.sze` under `working/`. Keep exports under the target-specific `exports/` folders.
   Do not overwrite an existing project without explicit authorization.
4. **Inspect before initializing planes.** Determine whether the open document is a
   fresh imported base snapshot or already contains intentional per-plane edits. For a
   fresh base snapshot, initialize all four CPU planes as described below. Do not repeat
   this action on an already-customized project because it could discard intentional
   work.
5. **Start with a representative screen.** Locate the title or splash screen shown
   before gameplay, inspect its bitmap and attributes, and make a small enhancement
   first. Use it to check palette choices, screen addressing, export settings, and the
   target runtime before changing many assets. If the user has not specified a palette,
   derive a coherent one from the original attributes and state the creative choice.
6. **Find and adapt the font.** Search likely data areas, often toward the end of
   the game image, while remembering that fonts may be narrow or wide. Update the
   font for the selected graphics mode so menu and in-game text remains legible and
   visually consistent with the new palette or resolution. Check several different
   characters and text backgrounds, not just one glyph.
7. **Locate and process sprite sets.** Use repeated dimensions, screen-column
   settings, and odd/even visibility to identify sprite data and masks. Record the
   candidate layout before editing. Colorize related sprites consistently, then
   inspect individual parts and leading data; preserve masks and non-graphic metadata.
8. **Inspect repetitive or noisy-looking graphics.** Patterns that look like noise
   in memory may be ground, terrain, or another repeating game surface. Compare
   repeated blocks and check them in the running game before treating them as
   unused data or colorizing them like character sprites. If their purpose or
   location is unclear, run the source snapshot in an emulator such as Fuse and use
   its available command-line/debug tools to inspect the relevant gameplay state.
9. **Validate in stages and save milestones.** After each asset group, inspect the
   edited canvas and test the game in the intended runtime where possible. Check
   title/menu text, sprites against backgrounds, scrolling or animated areas, and any
   gameplay that reads screen memory. Save the SZE and update the progress log after
   meaningful milestones. Do not colorize the entire image before confirming the
   selected mode behaves correctly.
10. **Export and report precisely.** Discover the live export plugin UID, use an
    explicit destination, and select the target-specific settings. Keep exports
    separate from the source and working SZE. State which areas were edited, which
    files were exported, and whether the result was actually launched and tested in
    the intended runtime.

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
skill provides instructions only; the MCP server still needs to be configured in
the client.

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
3. Check whether the editor already has a document open. If the requested file differs,
   replacing the open document requires explicit user authorization; do not discard an
   unsaved or customized session silently. Use `open_document` or DSL `open` with the
   explicit path and plugin UID. If a container exposes multiple entries, use the
   listed entries and select the intended entry index.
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
6. Before the first graphics edit to a fresh imported game snapshot, initialize all
   four ZX-Poly CPU planes from the base data with
   `action name=copy_base_to_planes confirm=yes`. ZX-Poly CPUs execute synchronously
   in an SIMD-like arrangement, so keep executable code identical in CPU0–CPU3;
   introduce plane differences only in graphics data intended for colorization.
   Check for an already-customized editor document before copying so intentional
   per-plane work is not discarded. For SPEC256 preparation, this copy is also a
   useful preferred first step when starting from a base snapshot, but it does not
   replace SPEC256's distinct export and graphics-data requirements.
7. Before a large edit, save a working `.sze` project if one has not yet been created.
   Keep the source file untouched and use separate paths for project and exports.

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
and view settings. The returned PNG may therefore be only a partial-width view of the
memory block; check its dimensions and current column settings before treating it as
a complete screen or sprite sheet.

`attributeMode=SHOW_BASE` displays base Spectrum attribute colors and can obscure
the colors of a ZX-Poly overlay. Set `view attributes=off` (`DONT_SHOW`) before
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
  nontransparent pixel replaces the overlay color without alpha blending. Use exact
  target dimensions and fully transparent pixels where existing overlay values must
  be preserved; partial alpha is not a blending instruction.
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
Boolean values accept `on/off`, `yes/no`, or `true/false`;
`spec256_up_colors_mixed` and `spec256_down_colors_mixed` accept 0–64, while
`spec256_up_mix_chg_bright` and `spec256_down_mix_chg_bright` accept 0–100. For
example:

```text
export format=S2ZP path="/tmp/sprite.zip" spec256_gfx_screen_xor_buffered=on spec256_up_colors_mixed=24
export format=Z80S path="/tmp/sprite.zxp" video_mode=zxpoly_512x384
```

The format names in these examples are illustrative: use the exact plugin UID
reported by the current `list_file_formats` result. Unspecified SPEC256 settings use
the current editor settings, falling back to defaults; supplied overrides affect only
that export. Check `list_file_formats` for the actual plugin UID and whether each
format supports export. Unsupported operations and plugin errors should be reported
accurately.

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

Use the actual tool schemas exposed by the connected MCP server; do not invent tool
names, parameter names, or capabilities from the DSL examples. Import replacement
and file overwrites require explicit confirmation arguments. Some export plugins
create multiple files, one per CPU plane. Respect each plugin's capabilities and
report unsupported format conversions rather than implying that an SZE project save
exported a standard snapshot.

## Important constraints

- The MCP works only on the document open in its MCP-launched editor process. The
  editor opened from an emulator operates on a snapshot copy; edits do not write into
  the running emulator's live RAM.
- Memory offsets refer to the loaded data block. Logical addresses come from document
  metadata, and are not necessarily physical bank addresses.
- The image shows rendered base/ZX-Poly pixels, not memory masks, selection borders,
  or the full UI. Use memory and pixel inspection when exact state matters.
- Byte patches edit ZX-Poly CPU planes, not base data. Accepted edits are undoable.
- Do not infer that a successful canvas preview proves that the game remains playable.
  Runtime testing is a separate step and must use the intended ZX-Poly or SPEC256 mode.
- Avoid broad or irreversible operations unless requested. Ask for confirmation if
  the target document, intended effect, or overwrite behavior is unclear.
