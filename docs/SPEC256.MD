# Spec256 in ZX-Poly

Spec256 (Íñigo Ayo and David Goti, 1997–1999) is a ZX Spectrum emulator that keeps the original game code and, beside
it, runs the same instructions over eight colour planes. A painted byte is eight palette indices, one per pixel of the
ordinary Spectrum byte. ZX-Poly loads that as a `.zip` and runs it in board mode `SPEC256`.

This note describes the emulator as it is now: one Z80 with an integrated graphic data path, the zip it loads, and the
`.CFG` keys that change drawing and a few ALU operations.

## 1. How it runs

### One CPU, eight lanes

Only module 0 is used. `BoardMode.SPEC256` calls `Z80.setGfxMode(true)` on that module. There is no second processor and
no extra Z80 per plane.

The ordinary Z80 owns control flow and the machine the game sees:

- `PC`, `SP`, `I`, `R`, `WZ`
- interrupts, `IFF`, interrupt mode, `HALT`
- every port read and write
- flags `S`, `Z`, `Y`, `H`, `X`, `P/V`, `N`

`Z80Gfx` keeps eight lanes packed into 64-bit values (SWAR). Plane `p` lives in byte `p`. Each lane has its own `A`–`L`,
the alternate set `A'`–`L'`, `IX`, `IY`, and its own carry (`C` and `C'`). When a flags byte is stored or restored
(`PUSH AF`, `POP AF`), the other flag bits are the main CPU’s and only carry is the lane’s.

The same instruction runs on the main registers and on all eight lanes. Branches, `DJNZ`, block repeats, and the length
of an instruction are decided only by the main CPU, so a lane whose graphic data would have set `Z` or `S` cannot wander
off the program. Shifts, `RL`/`RR`, `ADC`/`SBC`, and `DAA` use each lane’s own carry, which is what sprite scrolling
needs.

At the end of loading, `syncGfxStateFromMain()` copies the SNA registers into every lane, so all eight start equal to
the game CPU.

### What each lane reads and writes

Opcodes, prefixes, and immediate operands (`LD A,n`, `AND n`, `LD HL,nn`, …) are read from ordinary ROM or RAM and
broadcast: every lane sees the same byte.

A port read is broadcast the same way. Only the main CPU performs the I/O.

A memory write uses the main CPU’s address. The eight plane bytes are stored together as one 64-bit word. Writes below
`0x4000` are ignored, so graphic ROM is not modified at run time. `CALL`, `RST`, and an interrupt push the return
address as that same byte on every plane.

A data read depends on the addressing mode:

- `(IX+d)`, `(IY+d)`, and any access that is not through `HL` / `BC` / `DE` use the main address and the 64-bit word
  stored there.
- `(HL)`, `(BC)`, and `(DE)` normally do the same. They switch to a per-lane address only inside a 256-byte RAM page
  that the emulator has recognised as an uncoloured bit-shift or bit-reverse table (the tables games use to mirror a
  sprite). The word at the main address must be the main RAM byte repeated on all eight planes, and the eight lane
  addresses must not all be identical. Each lane then indexes that page with its own low byte (and its own high byte
  when the high bytes differ). Outside those pages a per-lane address is not used: a pointer or a coordinate that
  happens to differ between planes would otherwise read the wrong byte.
- The page is classified once and cached. The cache is dropped when that RAM is written. A page qualifies when its first
  byte is `0x00` or `0xFF`, each single-bit input maps to a value with at most one bit set (after XOR with the base
  byte), at least one such bit is used, and every one of the 256 entries is the XOR of those basis bits. Base `0x00` is
  a normal shift/reverse table. Base `0xFF` is an inverted table.
- On an inverted table, `AND (HL)` (`0xA6`) does not take the per-lane read. That is the background-mask use of the
  table. `XOR (HL)` (`0xAE`) whose next opcode byte is `NOP` (`0x00`) inverts both the main byte and the graphic word.
  That is the Knight Lore v1.2 patch.

Banking follows the 128K map, including in a 48K snapshot (the top page is bank 0 and `#7FFD` is locked):

| CPU address | Graphic page                                                                              |
|-------------|-------------------------------------------------------------------------------------------|
| `0000–3FFF` | ROM selected by `#7FFD` bit 4. An active TR-DOS ROM is the plain ROM byte on every plane. |
| `4000–7FFF` | RAM 5                                                                                     |
| `8000–BFFF` | RAM 2                                                                                     |
| `C000–FFFF` | RAM bank `#7FFD & 7`                                                                      |

Graphic RAM is eight 16K pages, each stored as `0x4000 × 8` bytes (1 MB). Graphic ROM is two 16K pages in the same
layout (256 KB).

### Pixels on screen

The display is still the ordinary Spectrum bitmap and its attributes. For each bitmap byte the video controller rebuilds
eight palette indices from the eight plane bytes (bit 7 of the Spectrum byte is the left pixel) and looks them up in the
built-in palette `spec256.raw.pal` (256 RGB entries). Ink, paper, bright, and flash still come from the attribute byte
in ordinary RAM. The screen bit of `#7FFD` selects RAM 5 or RAM 7, as on a 128K machine.

A loaded background replaces some of those indices. Section 3 is the exact order of that decision.

### 48K and 128K snapshots

A SNA with the 128K extension block selects Spec256 128: `#7FFD`, `PC`, and the TR-DOS flag come from that block. A 48K
SNA selects Spec256 48: paging is locked with `#7FFD = 0x30` (48K ROM, bank 0, lock), and `PC` is popped from `SP`. If
`SP` is below `0x4000`, those two bytes are taken from the active ROM image.

### Saving

A Spec256 snapshot can be written only after one was loaded in this session. The save rewrites the `.sna`, the
three-page `.gfx` (banks 5, 2, and the bank currently paged at `C000`), and any `.gf0`–`.gf7` entries, packed back into
the on-disk pixel order. `.cfg`, backgrounds, ROM planes, and every other zip entry are copied through unchanged. The
`.xor` member is not updated.

## 2. File format

The file the emulator opens is a zip (`FormatSpec256`, extension `.zip`). Names are matched case-insensitively, and `\`
is treated as `/`. One `.sna` is required. One `.gfx` of the size below is required.

### `.sna`

A normal 48K SNA, or a 128K SNA with the extension block. The RAM dump is the machine the game executes. It is not the
colour data.

### Graphic pages (`.gfx`, `.gf0`–`.gf7`, `.gfa`, `.gfb`)

One 16K bank on disk is `0x4000 × 8 = 131072` bytes. At file offset `a × 8` there are eight bytes: the palette index of
each pixel of Spectrum address `a` in that bank. Byte `k` is the pixel of bit `k`. Bit 0 is the rightmost pixel, bit 7
the leftmost.

On load, each group of eight colour bytes is transposed into eight plane bytes. Plane `p`, bit `i` is bit `p` of colour
byte `i`. In memory those eight bytes are one little-endian 64-bit word, plane `p` in byte `p`. An uncoloured byte `b`
is stored as `b` on every plane. Saving performs the inverse transpose (`packGfxData`).

| Member                 | Size                             | Meaning                                                                                                                                          |
|------------------------|----------------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------|
| `.gfx`                 | `131072 × 3 = 393216`            | Three banks, in order: RAM 5, RAM 2, then the bank that was paged at `C000` when the snapshot was taken. On a 48K SNA that third bank is bank 0. |
| `.gf0` … `.gf7`        | 131072                           | RAM bank `n`. If bank 5, 2, or the top bank is present both as `.gfx` and as `.gfn`, the `.gfn` member is the one that is used.                  |
| `.gfa`, `.gfb`         | 131072, shorter files are padded | ROM plane page. `.gfa` is ROM 0, `.gfb` is ROM 1.                                                                                                |
| `rom0.gfx`, `rom1.gfx` | same                             | Alternate ROM names. `rom0.gfx` is loaded as ROM page 1 and `rom1.gfx` as ROM page 0.                                                            |

A 128K bank that has no graphic file is filled from the SNA: each RAM byte is copied onto all eight planes, so it
displays as a normal Spectrum picture.

ROM planes start as a copy of the emulator ROM, each byte broadcast across the eight planes. A ROM graphic file then
overwrites that. An all-zero group of eight bytes is left as the ROM byte. That is how a sparse `.gfb` can colour the
font and leave the rest of the ROM uncoloured. A `.gfb` that is entirely zero does not colour anything; it is not
treated as a background.

### `.bnn` background

`nn` is two digits (`00`–`99`). The file is a raw list of palette indices. The loader treats it as 320×200. The Spectrum
picture is the centre 256×192: 32 pixels in from the left and 4 pixels down from the top.

If several backgrounds are present, only the one with the lowest index is installed. The others are parsed and not
shown. Which background is visible does not change while the game runs: lines such as `00: addr=20h` in the `.cfg` are
not applied.

### `.pal` and `.pnn`

A `.pal`, or `.p00`–`.p99`, is read into the archive object. The picture does not use it. Colour 0–255 always comes from
the built-in `spec256.raw.pal`.

### `.xor`

A `.xor` member is read and kept on the archive object. It is not restored into the screen-XOR buffer and it is not
written back on save. The buffered XOR described under `GFXScreenXORBuffered` is filled only while the game runs.

### `.cfg`

A Java properties file. Keys are matched without regard to case (`GFXScreenXORbuffered` and `GFXScreenXORBuffered` are
the same key). A boolean key is on for any value other than the string `0`. A missing numeric key uses the default in
the table below; a value that is not an integer also falls back to that default.

`zxpAlignRegs` is ignored. The old per-game register-alignment list is not used; lane addresses are decided by the table
detector above. `GFXColors16` and `OrderPaletteSignedBytes` are not read.

## 3. Flags

Defaults are the values used when the key is absent.

### Drawing

| Key                | Default   | Effect                                                                                                                                                                                                                                                                                                        |
|--------------------|-----------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `HideSameInkPaper` | `1`       | When ink and paper resolve to the same RGB colour, the graphic pixel is not shown. With no background the attribute ink colour is drawn. With a background, the background pixel is drawn, except where `Paper00InkFF` forces index `0` or `0xFF`.                                                            |
| `Paper00InkFF`     | see below | Palette index `0` is drawn as the attribute paper colour. Index `0xFF` is drawn as the attribute ink colour, including bright and flash. Other indices stay palette colours, or the background when the background rules say so.                                                                              |
| `BkOverFF`         | `1`       | Used only when a background is loaded and `Paper00InkFF` is off. Index `0` shows the background. Index `0xFF` shows the background as well, except where the attribute ink is 7 (white, bright or not). White ink keeps the palette colour so a white graphic pixel is not replaced by the picture behind it. |
| `UpColorsMixed`    | `64`      | How many indices at the top of the palette are mixed with the attribute. Index `i` is in the upper bank when `i > 255 − up`.                                                                                                                                                                                  |
| `DownColorsMixed`  | `0`       | How many indices at the bottom are mixed. Index `i` is in the lower bank when `i < down`.                                                                                                                                                                                                                     |
| `UpMixPaper`       | `0`       | Upper-bank mix uses paper. When `0`, it uses ink.                                                                                                                                                                                                                                                             |
| `DownMixPaper`     | `0`       | Same for the lower bank.                                                                                                                                                                                                                                                                                      |
| `UseBrightInMix`   | `0`       | When `1`, the attribute colour in the mix includes the bright bit. When `0`, the mix starts from the dim ink or paper.                                                                                                                                                                                        |
| `UpMixChgBright`   | `0`       | 0–100. Percentage of the upper-bank mix that is pulled toward the bright shade of that ink or paper. `0` leaves the first average. `100` uses the bright shade entirely.                                                                                                                                      |
| `DownMixChgBright` | `0`       | Same for the lower bank.                                                                                                                                                                                                                                                                                      |
| `BkMixed`          | `0`       | When a background pixel is what actually gets drawn, and that background index falls in the upper or lower mix bank, mix it the same way as a graphic pixel.                                                                                                                                                  |
| `BkMixBkAttr`      | `0`       | The background mix uses paper instead of ink. One switch for both banks. The bright percentage still follows whichever bank the background index is in.                                                                                                                                                       |

`up` and `down` are capped so that `down` is at most 128 and `up + down` is at most 128. If both are large, `up` is
reduced.

A mixed colour is the channel-wise average of the palette RGB and the chosen attribute RGB. `UpMixChgBright` /
`DownMixChgBright` then blend that average toward the same average computed with the bright shade.

`Paper00InkFF`, when the key is absent:

1. `0` if the zip contains any `.bnn` (a `.gfb` is not a background).
2. Otherwise `0` when the SNA file name contains `booty`, `cybernoid_ii`, or `cybernoidii`, or starts with `eaglesn` or
   `rene` (Renegade, Eagle’s Nest, and the same titles under those spellings).
3. Otherwise `1`.

An explicit value in the `.cfg` always wins over that rule.

Flash is independent of those keys. If the attribute flash bit is set and the flash phase is on, a loaded background is
shown for that cell, except that `Paper00InkFF` still forces index `0` to paper and index `0xFF` to ink.

The decision for one pixel is:

1. No background. If `HideSameInkPaper` and ink equals paper, draw that ink colour and do not mix it, so nothing of the
   picture shows. Otherwise, if `Paper00InkFF`, index `0` is paper and `0xFF` is ink. Anything left is the palette
   colour.
   If the index is in a mix bank, replace that colour with the mix.
2. Background and `Paper00InkFF`. Index `0` is paper and `0xFF` is ink. Any other index is the palette colour, unless
   flash or `HideSameInkPaper` selects the background. A palette colour that falls in a mix bank is mixed.
3. Background and `Paper00InkFF` off. The background is shown when flash or `HideSameInkPaper` says so, or when
   `BkOverFF` covers this index (index `0`, or index `0xFF` with ink other than 7). Otherwise the palette colour is
   shown, and mixed if it is in a mix bank. A background pixel that is shown is mixed only when `BkMixed` is on and the
   background’s own index is in a mix bank.

### Graphic ALU

These change the lane operation. The main CPU still executes a normal `AND` / `OR` / `XOR`, and its flags are unchanged.
All three default to `0`.

| Key                    | Effect                                                                                                                            |
|------------------------|-----------------------------------------------------------------------------------------------------------------------------------|
| `GFXLeveledAND`        | `AND` on a lane takes the lesser palette index of the two pixels, instead of the bitwise and. Carry is cleared.                   |
| `GFXLeveledOR`         | `OR` takes the greater palette index. Carry is cleared.                                                                           |
| `GFXLeveledXOR`        | `XOR` takes the greater palette index. `XOR A` (the accumulator with itself) still clears the lane accumulator. Carry is cleared. |
| `GFXScreenXORBuffered` | See below.                                                                                                                        |

The comparison is numeric on the 8-bit index. Plane 7 is the high bit, so it is the same order as the palette.

`GFXScreenXORBuffered` recognises one pair: unprefixed `XOR (HL)` (`0xAE`) immediately followed by unprefixed
`LD (HL),A` (`0x77`), with `HL` in `0x4000–0x57FF` (the bitmap, not the attributes). Any other opcode between them
cancels the pair.

For each plane of that cell the emulator remembers the graphic byte from before the XOR and the lane accumulator that
was the XOR key. The same key on a later pair writes the remembered byte back (the XOR is undone). A different key
writes the XOR result and becomes the new remembered value. The `.xor` file in the zip is not part of this.
