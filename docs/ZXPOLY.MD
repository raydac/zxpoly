# ZX-Poly platform

ZX-Poly is four ZX Spectrum 128 modules on one clock. Each module has its own Z80, its own `#7FFD`, and its own
registers `R0`–`R3`. The modules share a 512 KB RAM heap, one ROM, one video controller, and one set of peripherals.
CPU0 is the master: only it writes the common control port `#3D00`.

This is the platform. Sections 4 to 9 are the access rules: how a CPU reads and writes memory and ports, when `/WAIT`
holds it, and how INT and NMI are sent. An earlier wiki page describes the same machine and differs where section 15
says so.

## 1. Modules

Each module:

- Z80 at 3.5 MHz
- 128 KB in the common heap, seen through the usual Spectrum map
- its own `#7FFD`
- registers `R0`, `R1`, `R2`, `R3`
- its own TR-DOS flag

Shared:

- 512 KB RAM
- ROM: 128 BASIC, 48 BASIC, and TR-DOS
- port `#3D00`
- border, beeper, and tape through `#FE`
- one AY-8910
- Kempston joystick and Kempston mouse
- one Beta Disk controller (VG93)

All four CPUs run together from the same clock. `/WAIT` holds a CPU while the others continue.

## 2. Reset

**System reset** clears every module. `#7FFD` becomes 0, TR-DOS turns off, `R0` becomes `moduleIndex × 2`, and `R1`–`R3`
become 0. The three register bytes are not fetched as opcodes. `#3D00` becomes 0:

- bit 0 clear, so CPU1–CPU3 are held in `/WAIT`
- video mode 0 (module 0, ordinary Spectrum picture)
- no I/O mapping
- the port is not locked

CPU0 is not held by bit 0, so after reset only CPU0 runs until it sets that bit.

**Local reset** is bit 1 of `#3D00` (all four CPUs) or bit 5 of a module's `R0` (that CPU). The CPU starts from address
0, and the first three bytes it reads are `R1`, then `R2`, then `R3`. Those three registers are cleared as the third
byte is taken. While those bytes are being read, CPU1–CPU3 do not accept an interrupt.

## 3. Memory

`R0` bits 0–2 select the module's window in the 512 KB heap, in steps of 64 KB:

```text
base = (R0 & 7) × 64 KB
```

After reset the bases are 0, 2, 4, and 6. The four 128 KB windows then sit at 0, 128 KB, 256 KB, and 384 KB and do not
overlap. Bases that differ by 1 overlap by 64 KB.

Inside the window the map is a Spectrum 128:

| CPU address | Memory                                          |
|-------------|-------------------------------------------------|
| `0000–3FFF` | bank 0 when `#7FFD` bit 6 is set, otherwise ROM |
| `4000–7FFF` | bank 5                                          |
| `8000–BFFF` | bank 2                                          |
| `C000–FFFF` | bank `#7FFD & 7`                                |

Bank 0 and the RAM that replaces ROM are the same cells. The screen is bank 5 when `#7FFD` bit 3 is clear and bank 7
when it is set, taken from that module's own `#7FFD`. Bitmap and attributes use the ordinary Spectrum layout.

ROM, when bit 6 is clear:

- the TR-DOS page, if this CPU is in TR-DOS
- otherwise 48 BASIC (`#7FFD` bit 4 set) or 128 BASIC (bit 4 clear)

Bit 6 selects bank 0 even during TR-DOS. The cell in the heap is

```text
base = (R0 & 7) × 64 KB
bank = 0,            when the address is 0000–3FFF
       5,            when the address is 4000–7FFF
       2,            when the address is 8000–BFFF
       #7FFD & 7,    when the address is C000–FFFF
cell = base + bank × 16 KB + (address & 0x3FFF)
```

The three ROM pages, seen by the CPU at `0000–3FFF`, are 128 BASIC, 48 BASIC, and TR-DOS, in that order. The video
controller reads the screen by the same heap formula, using bank 5 or bank 7 of each module. It does not go through that
CPU's `IN` or `OUT`.

## 4. Memory read

Every read uses the module that executes it. On an instruction fetch (M1) three things happen before the byte is chosen:

1. The address is stored for a later read of `R0`.
2. This CPU's TR-DOS flag is updated from that address. If it is already in TR-DOS, it stays while the high byte is
   below `0x40`. Otherwise it enters TR-DOS when 48 BASIC is selected and the high byte is `0x3D`.
3. If `#3D00` is unlocked and a local reset is not currently supplying `R1`–`R3`, the address is compared with the stop
   address `(R3 << 8) | R2`. Address 0 is never a stop. A match puts this CPU into `/WAIT` (section 8).

The byte itself is then chosen in this order:

1. If a local reset still owes this CPU its three bytes, and this fetch is an M1 at address 0, those bytes start. The
   same read returns `R1`. The next memory read returns `R2`, and the one after that returns `R3`. `R1`, `R2`, and `R3`
   are cleared as `R3` is returned. These reads do not touch RAM or ROM.
2. Otherwise, if the address is below `0x4000` and `#7FFD` bit 6 is set, the byte is bank 0 of this module's heap
   window.
3. Otherwise, if the address is below `0x4000` and this CPU is in TR-DOS, the byte is the TR-DOS ROM.
4. Otherwise, if the address is below `0x4000`, the byte is 48 BASIC or 128 BASIC, from `#7FFD` bit 4.
5. Otherwise the byte is the heap cell from the formula above.

## 5. Memory write

A write uses the same heap formula and the module that executes it.

1. If `R0` bit 3 is set, the write is discarded.
2. If the address is below `0x4000`, the write lands in bank 0 only when `#7FFD` bit 6 is set and `#3D00` is unlocked. A
   locked `#7FFD` does not block it. ROM is never written.
3. From `0x4000` upward, the write lands in the heap cell from the formula.

## 6. Port write

An `OUT` is handled by the CPU that executes it.

1. If `R0` bit 4 is set and the port is not exactly `#7FFD`, the `OUT` is discarded.
2. If the port is exactly `#7FFD`:
    - CPU0, with I/O mapping on and its own `R1` bit 5 set, writes the byte into the mapped module's memory at the paged
      address equal to the port, and sends that module one local NMI. CPU0's own `#7FFD` does not change.
    - Every other `#7FFD` write updates the `#7FFD` of the CPU that executes it. A `#7FFD` that is already locked
      ignores the write.
3. Any other port from CPU0:
    - `#3D00` updates the control register, unless bit 7 has locked it. Bit 1 also starts a local reset of all four
      CPUs. Bits 2–4 select the video mode at once. This write is accepted from TR-DOS, and it is accepted while I/O
      mapping is on.
    - With I/O mapping aimed at module 1, 2, or 3, every remaining `OUT` writes that module's paged memory at the port
      address and sends it one local NMI. The peripherals are not written.
    - With mapping off, the `OUT` is offered to the peripherals and to the module registers.
4. Any other port from CPU1, CPU2, or CPU3 is offered to the peripherals and to the module registers. A slave cannot
   write `#3D00`, and a slave's `OUT` is not turned into a mapped memory write.

A module register takes the value when all of these are true: `#3D00` is unlocked, the writer is not in TR-DOS, the
writer's index is less than or equal to the target's, and the address is that module's `R0`, `R1`, `R2`, or `R3`.
Writing `R0` with bit 5, 6, or 7 set also requests one local reset, one local NMI, or one local INT. The bit stays in
the register, but the request is made once per write. Writing the register again with the bit clear does not send
another request.

On the shared bus, a CPU in TR-DOS drives the disk ports and not `#FE` or the AY. A CPU outside TR-DOS drives `#FE` and
the AY and not the disk.

## 7. Port read

An `IN` is handled by the CPU that executes it.

1. If the port is exactly `#3D00` and this is CPU0 with I/O mapping on, the read is a mapped memory read, as in step 3.
   It is not the status byte.
2. If the port is exactly `#3D00` in every other case, the CPU receives its own status byte: module index, whether OUT
   is disabled, whether memory writes are disabled, whether this module is the map target, and the heap base. No
   peripheral answers.
3. If this is CPU0 with I/O mapping on, every other `IN` reads the mapped module's paged memory at the port address and
   sends that module one local INT. The peripherals do not answer, so CPU0 sees neither the keyboard, nor the AY, nor
   the disk, nor a module's `R0`.
4. Every remaining `IN` asks the peripherals and the module registers. Where more than one of them answers, the CPU
   receives the bitwise OR of those bytes.

A module places its `R0` status on the bus when the address is that module's `#m0FF`, the reader is not in TR-DOS, and
the module itself is not in TR-DOS. `R1`, `R2`, and `R3` never answer an `IN`.

While mapping selects module 1, 2, or 3, a read by a different CPU also returns the byte at that module's heap base plus
the port address, and sends the module one local INT. That byte is the flat 64 KB at the heap base, not the paged
Spectrum address, and it is OR-combined with any peripheral that also answers. CPU0 does not use this path: its mapped
read is the paged one in step 3. A reader that is in TR-DOS does not receive `R0` and does not raise this interrupt. The
disk still answers that reader.

## 8. Wait

`/WAIT` freezes one CPU. The others keep running.

A CPU is held when either condition is true:

- it is CPU1, CPU2, or CPU3, and `#3D00` bit 0 is 0
- its stop address matched on an M1 fetch

Bit 0 is a level. Setting it releases CPU1–CPU3 on the next cycle, unless a stop address is also holding them. CPU0
ignores bit 0.

The stop compare runs only on an M1 fetch, and only while `#3D00` is unlocked and the three local-reset bytes are not
being supplied. A matched CPU does not fetch again, so it does not make a later compare, and the hold remains. The held
state is visible as bit 1 of that module's `R0`.

## 9. Notifications

A local INT and a local NMI are single requests. The frame interrupt is the ordinary Spectrum interrupt, once per frame.
NMI is taken ahead of a maskable interrupt. A CPU in `/WAIT` or in reset does not execute either request at that moment.
An NMI edge is remembered and runs when the CPU is next able to. A maskable interrupt is a pulse: if the CPU is still in
`/WAIT` when the pulse ends, that interrupt is not taken.

### Who may accept an INT

CPU0 accepts the frame interrupt and a local INT. While both `#3D00` and `#7FFD` are unlocked, `#7FFD` bit 7 suppresses
both. If either port is locked, bit 7 has no effect.

CPU1–CPU3 accept the frame interrupt only while `#3D00` is locked. They accept a local INT whether or not it is locked.
They accept neither while a local reset is still supplying `R1`–`R3`.

### Who may accept an NMI

The common NMI always reaches the CPU. A local NMI is discarded when that CPU's `R1` bit 4 is set.

### What sends a local request

- Writing `R0` bit 7 sends one INT to that module. Bit 6 sends one NMI.
- When a CPU enters `HALT`, and `#3D00` is not locked, that CPU's `R1` notifies the modules marked in its bits 0–3. Bit
  6 sends them an INT. Bit 7 sends them an NMI. Both bits may be set. Leaving `HALT`, or staying in it, does not send
  another notification. A locked `#3D00` sends none.
- A mapped memory read sends one INT to the mapped module. A mapped memory write sends one NMI to it. The rules are in
  sections 6 and 7. `R1` bit 4 of the target can still discard that NMI.

## 10. Port `#7FFD`

Each module has its own port, at the exact address `0x7FFD`. An `OUT` updates the module that executes it, except the
mapped write in section 6.

| Bit | Effect                                                                                              |
|----:|-----------------------------------------------------------------------------------------------------|
| 0–2 | RAM bank at `C000–FFFF`                                                                             |
|   3 | screen bank: 0 = bank 5, 1 = bank 7                                                                 |
|   4 | ROM: 0 = 128 BASIC, 1 = 48 BASIC                                                                    |
|   5 | lock this module's `#7FFD`                                                                          |
|   6 | place bank 0 at `0000–3FFF`                                                                         |
|   7 | on CPU0 only, suppress the maskable interrupt, and only while both `#7FFD` and `#3D00` are unlocked |

`OUT (0x7FFD)` is still accepted when `R0` bit 4 has disabled every other output.

## 11. Port `#3D00`

One register for the whole machine. Only CPU0 writes it, and only at `0x3D00`. A write is ignored once bit 7 is set,
until a system reset clears the lock. `OUT (0x3D00)` stays this register when I/O mapping is on, including while CPU0 is
in TR-DOS.

### Write

| Bit | Name                  | Effect                                                                       |
|----:|-----------------------|------------------------------------------------------------------------------|
|   0 | `/WAIT` for CPU1–CPU3 | 0 holds them. This is the state after reset. CPU0 is not held                |
|   1 | local reset           | 1 resets all four CPUs and supplies `R1`–`R3` as their first three bytes     |
| 2–4 | video mode            | section 13                                                                   |
| 5–6 | I/O map               | 0 = CPU0 uses the real ports. 1–3 = that module's memory is CPU0's I/O space |
|   7 | lock                  | freezes this register and rejects writes of `R0`–`R3`. Does not lock `#7FFD` |

Bit 7 also changes who receives the frame interrupt (section 9). It does not change NMI by itself.

### Read

A read returns the status of the module that executes the `IN`, not a copy of the write value. While bits 5–6 are
non-zero, CPU0's read of `#3D00` is a mapped memory read instead (section 7).

| Bit | Value                                      |
|----:|--------------------------------------------|
| 0–1 | this module's index, 0–3                   |
|   2 | 1 if `R0` bit 4 has disabled OUT           |
|   3 | 1 if `R0` bit 3 has disabled memory writes |
|   4 | 1 if this module is the I/O-map target     |
| 5–7 | `R0 & 7`, the heap base                    |

## 12. Module registers

The address is `(module << 12) | (register << 8) | 0xFF`:

|    |    CPU0 |    CPU1 |    CPU2 |    CPU3 |
|----|--------:|--------:|--------:|--------:|
| R0 | `#00FF` | `#10FF` | `#20FF` | `#30FF` |
| R1 | `#01FF` | `#11FF` | `#21FF` | `#31FF` |
| R2 | `#02FF` | `#12FF` | `#22FF` | `#32FF` |
| R3 | `#03FF` | `#13FF` | `#23FF` | `#33FF` |

A write is accepted when `#3D00` is unlocked, the writer is not in TR-DOS, and the writer's index is less than or equal
to the target's. CPU0 can write every module, CPU1 can write CPU1–CPU3, and so on. `R1`, `R2`, and `R3` have no read
port. Their values appear only as the three bytes fetched after a local reset.

### `R0` write

| Bit | Effect                                                      |
|----:|-------------------------------------------------------------|
| 0–2 | heap base, in 64 KB pages. Reset value is `moduleIndex × 2` |
|   3 | 1 disables memory writes for this CPU                       |
|   4 | 1 disables OUT for this CPU, except `OUT (0x7FFD)`          |
|   5 | 1 locally resets this CPU                                   |
|   6 | 1 sends a local NMI                                         |
|   7 | 1 sends a local INT                                         |

### `R0` read

Any CPU that is not in TR-DOS can read a module's `R0` at `#m0FF`.

| Bit | Value                      |
|----:|----------------------------|
|   0 | 1 if that CPU is in `HALT` |
|   1 | 1 if `/WAIT` is active     |
|   2 | A1 of the last M1 address  |
|   3 | A2                         |
|   4 | A7                         |
|   5 | A11                        |
|   6 | A14                        |
|   7 | A14                        |

### `R1` write

| Bit | Effect                                                                                                  |
|----:|---------------------------------------------------------------------------------------------------------|
| 0–3 | which of CPU0–CPU3 to notify when this CPU enters `HALT`                                                |
|   4 | 1 blocks a local NMI on this CPU. The common NMI is not blocked                                         |
|   5 | on CPU0, during I/O mapping: 1 sends `OUT (0x7FFD)` to the mapped memory instead of CPU0's banking port |
|   6 | the HALT notification is an INT                                                                         |
|   7 | the HALT notification is an NMI                                                                         |

Bits 6 and 7 may both be set. The notification is sent only when `#3D00` is unlocked, and only on the transition into
`HALT`.

### `R2` and `R3`

`R2` is the low byte and `R3` the high byte of a stop address. On each M1, when `#3D00` is unlocked and a local reset is
not feeding `R1`–`R3`, the CPU compares the address with `(R3 << 8) | R2`. Address 0 is never a stop. A match asserts
`/WAIT` on that CPU, which is how the modules are lined up with each other.

## 13. Video

Bits 2–4 of `#3D00` select the mode. The border colour is bits 0–2 of the shared `#FE` latch. `FLASH` swaps ink and
paper on the Spectrum flash phase, except where a mode below ignores that phase.

| Mode | Picture                                                                                                                                                                                                                                                                             |
|-----:|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
|  0–3 | 256×192 attributed screen of that module                                                                                                                                                                                                                                            |
|    4 | 256×192, 16 colours, no attributes                                                                                                                                                                                                                                                  |
|    5 | 512×384. The four screens are interleaved in chess order, and each pixel uses its own module's attribute, including `FLASH`                                                                                                                                                         |
|    6 | 256×192. A cell whose ink and paper are the same colour is filled with that colour. Every other cell is the 16-colour picture. `FLASH` does not change which of the two is used                                                                                                     |
|    7 | Decided per cell from module 0's attribute. `FLASH` clear: the same chess as mode 5, coloured only by module 0, with the flash phase ignored. `FLASH` set and ink equal to paper: the cell is filled with that ink. `FLASH` set and ink different from paper: the 16-colour picture |

Chess order, used by mode 5 and by mode 7 when `FLASH` is clear: on an even row the pixels alternate CPU0, CPU1; on an
odd row they alternate CPU2, CPU3.

The 16-colour value uses ZX attribute bit order:

| Bit | Plane | Colour |
|----:|-------|--------|
|   0 | CPU2  | blue   |
|   1 | CPU1  | red    |
|   2 | CPU0  | green  |
|   3 | CPU3  | bright |

A normal red ink bit (attribute bit 1) is a set pixel on CPU1 only. The colours are the Spectrum palette, normal and
bright. Bright black is black.

## 14. Peripherals

A CPU that is in TR-DOS sees the disk ports and not the others. CPU0 with I/O mapping on sees the mapped memory instead
of these ports.

| Port                          | Decode                                  | Function                                                                                 |
|-------------------------------|-----------------------------------------|------------------------------------------------------------------------------------------|
| `#xxFE`                       | low byte `0xFE`                         | keyboard on `IN` (the high byte selects the row); border, tape out, and speaker on `OUT` |
| `#xx1F`                       | low byte `0x1F`                         | Kempston joystick                                                                        |
| `#FADF` `#FBDF` `#FFDF`       | full address                            | Kempston mouse buttons, X, Y                                                             |
| `#FFFD` `#BFFD`               | same partial decode as the Spectrum 128 | the AY-8910                                                                              |
| `#1F` `#3F` `#5F` `#7F` `#FF` | low byte, and only in TR-DOS            | VG93 command, track, sector, data, and system register                                   |

## 15. Where the earlier description differs

The platform above is the one to follow. The older wiki page differs in these points:

1. The colour planes are CPU0 green, CPU1 red, CPU2 blue, CPU3 bright.
2. Mode 7 with `FLASH` clear is the 512×384 chess coloured by module 0, not a standard Spectrum picture.
3. A write to bank 0 at `0000–3FFF` needs `#3D00` unlocked. It does not need `#7FFD` unlocked.
4. `#7FFD` bit 7 suppresses CPU0's interrupt only while both ports are unlocked.
5. Locking `#3D00` freezes `#3D00` and `R0`–`R3`. It does not freeze `#7FFD`. It stops HALT notification and lets
   CPU1–CPU3 take the frame interrupt. Local NMI is gated by `R1` bit 4.
6. A read of `R0` returns M1 bits A1, A2, A7, A11, A14, A14.
7. `R1`–`R3` are not returned by `IN`. They are the three bytes after a local reset, and they are then cleared. System
   reset does not feed them in.
8. I/O mapping leaves `OUT (0x3D00)` as the control port. `OUT (0x7FFD)` is mapped only when `R1` bit 5 is set. Reads of
   those ports are mapped.
9. `#FE`, the Kempston joystick, and `#7FFD` use the full decode in the tables above.
