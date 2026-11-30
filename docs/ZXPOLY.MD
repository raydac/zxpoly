# ZX-Poly platform

ZX-Poly is four ZX Spectrum 128 modules on one clock. Each module has its own Z80, its own `#7FFD`, and its own
registers `R0`–`R3`. The modules share a 512 KB RAM heap, one ROM, one video controller, and one set of peripherals.
CPU0 is the master: only it writes the common control port `#3D00`.

This is the platform, written so it can be built from a ZX Spectrum 128. Section 3 is the memory manager: the physical
heap, the address adder, the ROM, the video port, and contention. Sections 4 to 10 are the access rules. Section 8 is
the bridge that turns CPU0's I/O cycle into another module's RAM, and the registers that steer it. Section 14 is the
video combiner. An earlier wiki page differs where section 16 says so.

A Spectrum 128 is one Z80, one `#7FFD`, 128 KB in eight banks of 16 KB, a ULA that paints bank 5 or bank 7, two BASIC
ROMs, `#FE` for the keyboard, border, and beeper, and an AY. ZX-Poly keeps that machine and adds three more copies of
the CPU, the paging latch, and the 128 KB window. The four windows sit in one 512 KB RAM. The ROM, the keyboard, the
border, the beeper, the AY, and the disk stay single. The new logic is `#3D00`, the four sets of `R0`–`R3`, the
I/O-to-RAM
bridge on CPU0, the `/WAIT` and interrupt routing, and a combiner that reads all four screens.

Two decodes change from the 128. `#7FFD` is the exact address `0x7FFD`, and it gains bit 6 (RAM in place of ROM) and bit
7 (CPU0 interrupt mask). `#FE` matches when `A7–A0` are `0xFE`, not merely when `A0` is low.

The formulae use `¬` for not, `∧` for and, and `∨` for or. A bit is written `3D00.7` or `7FFD.6`. `LO` means the address
is below `0x4000`. `M1` is an instruction fetch. `cpu0` is module 0. `slave` is module 1, 2, or 3.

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

### Physical heap

The heap is one byte array, 512 KB, addresses `0x00000`–`0x7FFFF`. A cell is 8 bits. Each CPU has its own address bus
and data bus; the heap is where they meet. A 16-bit CPU access is two byte cycles, low address first.

`R0` bits 2–0 select a 64 KB slot, 0 to 7. The eight banks of a module occupy that slot and the next one. Banks 0–3 are
in slot `s`. Banks 4–7 are in slot `s+1`. Bank 5, which the CPU sees at `4000–7FFF`, is in slot `s+1`. So is bank 7.

```text
bank = 0            when A[15:14] = 00
       5            when A[15:14] = 01
       2            when A[15:14] = 10
       7FFD[2:0]    when A[15:14] = 11
sum  = (R0[2:0] << 16) + (bank << 14) + A[13:0]
hit  = (sum[19] = 0)
phys = sum[18:0]
```

`bank << 14` carries into the next slot when the bank is 4, 5, 6, or 7. The carry is bit 2 of the bank number, so the
slot used is `s + bank[2]`.

Slot 7 has no following slot. Banks 4–7 of base 7 produce `sum[19] = 1`, addresses `0x80000`–`0x8FFFF`. Those cells are
not in the heap. The sum is not truncated to 19 bits: that would alias them onto bases 0 and 1. A cycle with `sum[19]`
set selects no RAM. Reset bases 0, 2, 4, and 6 never generate it. Base 7 still contains banks 0–3, so `8000–BFFF`
(bank 2) is present. Its screen is absent, because the screen is bank 5 or bank 7.

After reset the windows are slots (0, 1), (2, 3), (4, 5), and (6, 7). No slot is shared.

Bases that differ by 1 share the upper slot of the lower base. Base `s` and base `s+1` share slot `s+1`:

| Bank of base `s` | Bank of base `s+1` | Seen from base `s`                                            | Seen from base `s+1`                     |
|------------------|--------------------|---------------------------------------------------------------|------------------------------------------|
| 4                | 0                  | `C000–FFFF` while its `#7FFD` bank is 4                       | `0000–3FFF` when RAM is there, or bank 0 |
| 5                | 1                  | `4000–7FFF`, the screen while its `#7FFD` bit 3 is 0          | `C000–FFFF` while its `#7FFD` bank is 1  |
| 6                | 2                  | `C000–FFFF` while its `#7FFD` bank is 6                       | `8000–BFFF`, or bank 2                   |
| 7                | 3                  | `C000–FFFF` while its `#7FFD` bank is 7; screen if bit 3 is 1 | `C000–FFFF` while its `#7FFD` bank is 3  |

The screen of base `s+1` is that base's banks 5 and 7, in slot `s+2`, outside base `s`.

### Chip selects

The ROM is one 48 KB device, three pages of 16 KB, and it is not in the heap. Page 0 is 128 BASIC, page 1 is 48 BASIC,
page 2 is TR-DOS. All four CPUs read this device. Each CPU selects its own page.

On an M1 the TR-DOS flag is updated before the page mux, in the same cycle. An entry fetch at `3Dxx`, with 48 BASIC
selected and `#7FFD` bit 6 clear, already reads the TR-DOS page. An exit fetch has its high byte at `0x40` or above,
so that byte comes from the heap; the cleared flag selects BASIC on the next read below `0x4000`. `INJ` is true only
while the three local-reset bytes are on the data bus. `FEED` in section 4 is wider: it is true from the reset
request until those bytes have been returned, and it blocks the stop compare. Between the request and the M1 at
address 0, reads still come from ROM or RAM.

```text
DOS'  = M1 ? (DOS ∧ (A[15:8] < 0x40) ∨ ¬DOS ∧ 7FFD.4 ∧ (A[15:8] = 0x3D)) : DOS
romPg = DOS' ? 2 : 7FFD.4
romCS = RD ∧ LO ∧ ¬7FFD.6 ∧ ¬INJ
ramRD = RD ∧ ¬INJ ∧ (¬LO ∨ 7FFD.6) ∧ hit
ramWR = WR ∧ ¬R0.3 ∧ (¬LO ∨ (7FFD.6 ∧ ¬3D00.7)) ∧ hit
```

`romCS` reads `romPg × 16 KB + A[13:0]`. `ramRD` and `ramWR` use `phys`. A write with `ramWR` clear leaves the cell
unchanged, and the CPU still spends the cycle. ROM has no write strobe. `INJ` returns `R1`, then `R2`, then `R3`, and
both chip selects stay off. A write during those reads still follows `ramWR`.

Four CPUs may read four different ROM pages in one T-state. Those reads do not add a wait.

### Video port

The combiner reads the heap and does not write it. The address is not the CPU window:

```text
vbank = 7FFD.3 ? 7 : 5
vsum  = (R0[2:0] << 16) + (vbank << 14) + ulaOff
```

Bank 5 and bank 7 both sit in slot `s+1`, so base 7 has no video cell. `ulaOff` is the Spectrum offset inside the
bank. For source line `y` (0–191) and byte column `c` (0–31):

```text
pix  = ((y & 0xC0) << 5) | ((y & 7) << 8) | ((y & 0x38) << 2) | c
attr = 0x1800 + ((y >> 3) << 5) | c
```

`pix` runs `0x0000`–`0x17FF` and `attr` runs `0x1800`–`0x1AFF`. Bit 7 of a bitmap byte is the left pixel. `#7FFD` bit 3
is live, so the next fetch uses the bank selected now. A store is visible to the next fetch of that cell. Modes 0–3
fetch one module. Modes 4–7 fetch the four bitmap bytes, plus the attributes named in section 14, each from that
module's own screen bank.

### One T-state

A write is the value seen by a later read from any CPU and by the video port. The four CPU cycles and the video reads
of one T-state all complete. The only extra wait on a CPU memory cycle is the contention below. An overlapping window
does not add one.

Two writes of the same cell in the same T-state have no defined winner and do not raise a wait. Complete the four
cycles in a fixed order inside the T-state. A write that has completed is the value every later read sees.

System reset does not store into the heap. Bytes at power-up are undefined. ZX-Poly has no RAM beyond this heap. The
bit-plane store of Spec256 mode is not part of the machine.

### Contention

This `/WAIT` lasts a few T-states on the CPU that is in a memory cycle. It is separate from the freeze `/WAIT` of
section 9. It is a pattern of the frame time, gated by the address. It is not a busy flag from the RAM, and a video
read of bank 5 or bank 7 does not lengthen it. Another CPU does not lengthen it either.

It applies to a CPU memory read and a CPU memory write, including a write that `ramWR` suppresses and a read whose
byte comes from `INJ`. The address is the one the CPU drives, and `#7FFD` is that CPU's latch:

```text
cont = (A[15:14] = 01) ∨ (A[15:14] = 11 ∧ 7FFD.0)
```

`0000–3FFF` and `8000–BFFF` are outside `cont`, including bank 0 in place of ROM and bank 2. On a paged CPU cycle the
same test is "the 16 KB page is odd" (banks 1, 3, 5, 7). The two tests agree across an overlap, because the shared
slot keeps the parity: bank 5 of base `s` is bank 1 of base `s+1`.

The delay is taken from the one frame counter shared by all four CPUs, at the T-state of the access. Spectrum 128
timing uses `6, 5, 4, 3, 2, 1, 0, 0` on the paper and 0 on every other T-state. Pentagon timing is 0 throughout.

A bridge cycle and a flat read do not use `cont`. The CPU that executes the `IN` or `OUT` takes that port's I/O delay,
from its own `#7FFD` and the port address. The target's screen being an odd page does not add a memory delay on top.

The port delay is sampled from the same frame pattern. When the port address is in `cont`, add the pattern at the
access T-state. A ULA port, `A0` low, then adds the pattern one T-state later. Any other contended port adds three
further samples, each taken one T-state after the delay just inserted. A port outside `cont` that is not a ULA port
adds nothing. Pentagon timing makes every sample 0.

### Bridge address and flat address

The bridge in section 8 uses the target's adder: the target's `R0`, the target's `#7FFD`, and the 16-bit port in place
of the CPU address, including `hit`. Port addresses `0000–3FFF` are bank 0 RAM even when the target's `#7FFD` bit 6 is
clear. The target's `ramWR` is not the strobe. `R0` bit 3 and `#3D00` bit 7 do not block a bridge write.

A flat read is not paged:

```text
fsum = (target R0[2:0] << 16) + port[15:0]
```

The port is 16 bits, so the byte stays in slot `s`, banks 0–3. Port `4000` is bank 1, not bank 5. The screen is not
on this path. There is no flat write.

## 4. Memory read

Every read uses the module that executes it. On an instruction fetch (M1) three things happen before the byte is chosen:

1. The address is stored for a later read of `R0`.
2. This CPU's TR-DOS flag is updated from that address. If it is already in TR-DOS, it stays while the high byte is
   below `0x40`. Otherwise it enters TR-DOS when 48 BASIC is selected and the high byte is `0x3D`.
3. If `#3D00` is unlocked and a local reset is not currently supplying `R1`–`R3`, the address is compared with the stop
   address `(R3 << 8) | R2`. Address 0 is never a stop. A match puts this CPU into `/WAIT` (section 9).

The byte itself is then chosen in this order:

1. If a local reset still owes this CPU its three bytes, and this fetch is an M1 at address 0, those bytes start. The
   same read returns `R1`. The next memory read returns `R2`, and the one after that returns `R3`. `R1`, `R2`, and `R3`
   are cleared as `R3` is returned. These reads do not touch RAM or ROM.
2. Otherwise, if the address is below `0x4000` and `#7FFD` bit 6 is set, the byte is bank 0 of this module's heap
   window.
3. Otherwise, if the address is below `0x4000` and this CPU is in TR-DOS, the byte is the TR-DOS ROM.
4. Otherwise, if the address is below `0x4000`, the byte is 48 BASIC or 128 BASIC, from `#7FFD` bit 4.
5. Otherwise the byte is the heap cell from the formula above.

On an M1 the TR-DOS flag and the stop latch update as

```text
DOS'   = M1 ? (DOS ∧ (A[15:8] < 0x40) ∨ ¬DOS ∧ 7FFD.4 ∧ (A[15:8] = 0x3D)) : DOS
sample = M1 ∧ ¬3D00.7 ∧ ¬FEED
STOP'  = sample ? ((A ≠ 0) ∧ (A = (R3<<8)|R2)) : STOP
```

`FEED` is true while the three local-reset bytes are still owed. `STOP` is the latched stop. The byte source, once a
reset injection is not in progress, is

```text
bank0  = LO ∧ 7FFD.6
trdos  = LO ∧ ¬7FFD.6 ∧ DOS
basic  = LO ∧ ¬7FFD.6 ∧ ¬DOS
ram    = ¬LO
```

## 5. Memory write

A write uses the same heap formula and the module that executes it.

1. If `R0` bit 3 is set, the write is discarded.
2. If the address is below `0x4000`, the write lands in bank 0 only when `#7FFD` bit 6 is set and `#3D00` is unlocked. A
   locked `#7FFD` does not block it. ROM is never written.
3. From `0x4000` upward, the write lands in the heap cell from the formula.

```text
writeEn = ¬R0.3 ∧ (¬LO ∨ (7FFD.6 ∧ ¬3D00.7))
```

`R0.3` is this CPU's write protect. A write below `0x4000` that passes `writeEn` stores bank 0. ROM has no write enable.
A write that fails `writeEn` leaves the cell unchanged and still takes the contention delay of section 3 when `cont`
is true. The address is the CPU address, so a discarded write below `0x4000` takes no delay.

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

```text
dropOut = R0.4 ∧ (port ≠ 7FFD)
MAP     = (3D00[6:5] ≠ 0)
bridgeW = cpu0 ∧ MAP ∧ ¬dropOut ∧ WR ∧ (port ≠ 3D00) ∧ ((port ≠ 7FFD) ∨ R1.5)
own7FFD = ¬dropOut ∧ (port = 7FFD) ∧ ¬(cpu0 ∧ MAP ∧ R1.5) ∧ ¬7FFD.5
regWr   = ¬3D00.7 ∧ ¬DOS ∧ (writer ≤ target) ∧ portIsRegister
```

`bridgeW` is a mapped RAM write and a local NMI. `own7FFD` updates this CPU's paging latch. `regWr` is one module
accepting `R0`–`R3`. `R0.5`, `R0.6`, and `R0.7` in the written byte are the one-shot reset, NMI, and INT.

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

```text
bridgeR = cpu0 ∧ MAP ∧ RD
status  = (port = 3D00) ∧ ¬bridgeR
flatR   = MAP ∧ ¬cpu0 ∧ ¬DOS ∧ (reader ≠ target)
```

`bridgeR` is the paged RAM read and a local INT, and it suppresses every peripheral. `status` is this module's `#3D00`
byte. `flatR` is an `IN` by a CPU other than CPU0 and other than the target; `DOS` there is the reader's TR-DOS flag.
The byte is `heapBase + port`, OR-combined with any peripheral, and the target gets a local INT.

## 8. Mapping a module's RAM onto CPU0 I/O

`#3D00` bits 6–5 choose the bridge. Zero leaves CPU0's I/O cycle as a normal Spectrum I/O cycle. A value of 1, 2, or 3
turns that cycle into a RAM cycle of that module. CPU1–CPU3 do not get this paged bridge on their own `OUT`.

The address is the 16-bit value the Z80 drives during the I/O cycle. It is split like a CPU address, but the cycle
always uses RAM. ROM, `#7FFD` bit 6, the target's write-protect bit, and the target CPU itself are not in the path.

```text
base       = (target R0 bits 2–0) × 64 KB
A15–A14 00 → bank 0          (RAM, not ROM)
A15–A14 01 → bank 5          (the screen bank, whatever #7FFD bit 3 says)
A15–A14 10 → bank 2
A15–A14 11 → bank (target #7FFD bits 2–0)
cell       = base + bank × 16 KB + (address bits 13–0)
MAP        = (3D00[6:5] ≠ 0)
bridge     = cpu0 ∧ MAP
bridgeR    = bridge ∧ RD
bridgeW    = bridge ∧ WR ∧ (port ≠ 3D00) ∧ ((port ≠ 7FFD) ∨ R1.5)
```

`bridgeR` sets the target's local INT. `bridgeW` sets its local NMI. Neither term includes `R0.3` or `7FFD.6`. The
address is the target adder in section 3, and `sum[19]` set selects no cell. The cycle takes the port delay of the CPU
that executes it, not `cont` of the target page.

A read places that RAM byte on CPU0's data bus and sets the target's local INT request. A write stores CPU0's data bus
into that cell and sets the target's local NMI request. The request is one flag, not a count: further reads or writes
before the target accepts it leave the same request pending. The next one after it has been accepted requests another.
Delivery still follows section 10. In particular the target's `R1` bit 4 drops the NMI, and a maskable INT whose pulse
ends while the target is in `/WAIT` is not taken. An NMI is remembered until the target can run.

Two writes from CPU0 do not enter the bridge:

| Cycle          | Where it goes                                                                                                                              |
|----------------|--------------------------------------------------------------------------------------------------------------------------------------------|
| `OUT (0x3D00)` | the control register, even from TR-DOS and even while the bridge is on. No NMI                                                             |
| `OUT (0x7FFD)` | CPU0's own paging latch, unless CPU0's `R1` bit 5 is set. With that bit set, this `OUT` is a bridge write and CPU0's latch does not change |

Every `IN`, including `IN (0x3D00)` and `IN (0x7FFD)`, is a bridge read while the bridge is on. CPU0 cannot see the
keyboard, the AY, the disk, or the `#3D00` status byte until bits 6–5 are written back to zero.

The registers that steer the bridge:

| Register                | What it tunes                                                                                      |
|-------------------------|----------------------------------------------------------------------------------------------------|
| `#3D00` bits 6–5        | 0 off, or module 1, 2, or 3                                                                        |
| `#3D00` bit 7           | freezes bits 6–5, and also freezes every `R0`–`R3`                                                 |
| `#3D00` bit 0           | 0 holds the target in `/WAIT` while CPU0 fills its RAM. The NMI is kept until this bit is set      |
| target `R0` bits 2–0    | which 128 KB window in the 512 KB RAM                                                              |
| target `#7FFD` bits 2–0 | which bank is seen by port addresses `C000–FFFF`. The target sets this with its own `OUT (0x7FFD)` |
| CPU0 `R1` bit 5         | 0 keeps `OUT (0x7FFD)` on CPU0. 1 sends that `OUT` across the bridge                               |
| target `R1` bit 4       | 1 makes the target ignore the NMI from a bridge write                                              |
| target `R0` bit 3       | write-protect for that CPU's own memory cycles. Bridge writes ignore it                            |

Port addresses `4000–7FFF` always land in bank 5, so CPU0 can paint the target's main screen without changing the
target's `#7FFD`. Addresses `0000–3FFF` always land in bank 0 RAM. Addresses `8000–BFFF` always land in bank 2.

While bits 6–5 select module 1, 2, or 3, an `IN` by some other CPU also reads one byte of that module and sets its local
INT. That byte is the flat cell at the module's heap base plus the port address, not the paged address above, and it is
combined by OR with any peripheral that also answers. A reader in TR-DOS does not do this. This is separate from CPU0's
bridge.

## 9. Wait

`/WAIT` freezes one CPU. The others keep running.

A CPU is held when either condition is true:

- it is CPU1, CPU2, or CPU3, and `#3D00` bit 0 is 0
- its stop address matched on an M1 fetch

Bit 0 is a level. Setting it releases CPU1–CPU3 on the next cycle, unless a stop address is also holding them. CPU0
ignores bit 0.

The stop compare runs only on an M1 fetch, and only while `#3D00` is unlocked and the three local-reset bytes are not
being supplied. A matched CPU does not fetch again, so it does not make a later compare, and the hold remains. The held
state is visible as bit 1 of that module's `R0`.

```text
WAIT = (slave ∧ ¬3D00.0) ∨ STOP
```

`3D00.0` is a level. `STOP` is the latch from section 4, so clearing `R2` and `R3` does not clear `WAIT` until a later
M1 samples them, and a waited CPU does not fetch.

## 10. Notifications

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

```text
mask7    = ¬3D00.7 ∧ ¬7FFD.5 ∧ 7FFD.7
INT(0)   = (FRAME ∨ LINT(0)) ∧ ¬mask7
INT(k)   = ¬FEED ∧ ((3D00.7 ∧ FRAME) ∨ LINT(k))     for k ∈ {1,2,3}
NMI(k)   = CNMI ∨ (LNMI(k) ∧ ¬R1(k).4)
haltN(j) = enterHALT(j) ∧ ¬3D00.7
LINT(k)  = R0wr(k).7 ∨ (∨ⱼ haltN(j) ∧ R1(j).6 ∧ R1(j).k) ∨ ((bridgeR ∨ flatR) ∧ k = target)
LNMI(k)  = R0wr(k).6 ∨ (∨ⱼ haltN(j) ∧ R1(j).7 ∧ R1(j).k) ∨ (bridgeW ∧ k = target)
take(k)  = ¬WAIT(k) ∧ ¬RESET(k) ∧ (NMI(k) ∨ (INT(k) ∧ IFF1(k)))
```

`FRAME` is the screen interrupt. `CNMI` is the common NMI. `R0wr(k).6` and `R0wr(k).7` are the bits of one write to
that module's `R0`. `R1(j).k` is module j's select bit for CPU k. The `∨ⱼ` term is true if any module that has just
entered `HALT` selects k. `take` is the Z80 accepting a request: NMI wins over INT, and a CPU in `/WAIT` or reset
accepts neither on that cycle. `NMI` stays pending across `/WAIT`. `INT` does not.

## 11. Port `#7FFD`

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

## 12. Port `#3D00`

One register for the whole machine. Only CPU0 writes it, and only at `0x3D00`. A write is ignored once bit 7 is set,
until a system reset clears the lock. `OUT (0x3D00)` stays this register when I/O mapping is on, including while CPU0 is
in TR-DOS.

### Write

| Bit | Name                  | Effect                                                                       |
|----:|-----------------------|------------------------------------------------------------------------------|
|   0 | `/WAIT` for CPU1–CPU3 | 0 holds them. This is the state after reset. CPU0 is not held                |
|   1 | local reset           | 1 resets all four CPUs and supplies `R1`–`R3` as their first three bytes     |
| 2–4 | video mode            | section 14                                                                   |
| 5–6 | I/O map               | 0 = CPU0 uses the real ports. 1–3 = that module's memory is CPU0's I/O space |
|   7 | lock                  | freezes this register and rejects writes of `R0`–`R3`. Does not lock `#7FFD` |

Bit 7 also changes who receives the frame interrupt (section 10). It does not change NMI by itself.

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

## 13. Module registers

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

## 14. Video

`#3D00` bits 4–2 select the mode. The combiner reads four ordinary Spectrum screens and scans the paper as 512×384.
A 256×192 mode repeats each source pixel as a 2×2 block. Mode 5, and the chess cells of mode 7, put a different module
in each corner of that block.

Each module's screen is the usual bitmap and attributes in the bank selected by that module's own `#7FFD` bit 3:
0 is bank 5, 1 is bank 7. The bitmap layout, the attribute layout, and the rule that bit 7 of a byte is the left pixel
are unchanged from the 128. One attribute byte covers an 8×8 source cell: bits 2–0 ink, bits 5–3 paper, bit 6 bright,
bit 7 flash. Inside the colour bits, bit 0 is blue, bit 1 is red, and bit 2 is green.

The border is not combined. It is one latch, `#FE` bits 2–0, in the eight normal Spectrum colours, around every mode.

The palette is the Spectrum palette. A normal component is `0x00` or `0xBE`. A bright component is `0x00` or `0xFF`.
Bright black is the same black as normal black. Bright adds 8 to the palette index.

| Index | Colour  | Index | Colour         |
|------:|---------|------:|----------------|
|     0 | black   |     8 | black          |
|     1 | blue    |     9 | bright blue    |
|     2 | red     |    10 | bright red     |
|     3 | magenta |    11 | bright magenta |
|     4 | green   |    12 | bright green   |
|     5 | cyan    |    13 | bright cyan    |
|     6 | yellow  |    14 | bright yellow  |
|     7 | white   |    15 | bright white   |

For one source pixel, take that module's bitmap bit (1 when the bit is set) and form

```text
index = (CPU3 << 3) | (CPU0 << 2) | (CPU1 << 1) | CPU2
```

CPU0 is green, CPU1 is red, CPU2 is blue, CPU3 is bright. A lone red pixel is CPU1 set and the other three clear,
which is index 2.

Ink and paper of an attribute are `palette[(colour bits) | (bright ? 8 : 0)]`. When the attribute's flash bit is set
and the global flash phase is in its swapped half, ink and paper are exchanged. The phase is the Spectrum flash. A
mode that says the phase is ignored still looks at the flash bit when the mode table says so, but does not exchange
the colours.

Name the four pixels of the 2×2 block, for source pixel `(x, y)`, as

| Output pixel | Position                    |
|--------------|-----------------------------|
| A            | `(2x, 2y)` top left         |
| B            | `(2x+1, 2y)` top right      |
| C            | `(2x, 2y+1)` bottom left    |
| D            | `(2x+1, 2y+1)` bottom right |

`S(n)` is module n's bitmap bit. `ink(n)` and `paper(n)` are that module's colours for this cell.

| Mode | What the 2×2 block shows                                                                                                                                                                                                                                                                                                  |
|-----:|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
|  0–3 | All four pixels are module `mode`'s ink when `S(mode)` is 1, otherwise its paper. Flash phase applies                                                                                                                                                                                                                     |
|    4 | All four pixels are palette index `(S3<<3)\|(S0<<2)\|(S1<<1)\|S2`. Attributes are not read                                                                                                                                                                                                                                |
|    5 | A is module 0, B is module 1, C is module 2, D is module 3. Each is that module's own ink or paper. Flash phase applies per module                                                                                                                                                                                        |
|    6 | Read module 0's attribute. If its ink and paper are the same palette colour, all four pixels are that colour and the bitmaps are ignored. Otherwise the block is mode 4. The flash phase does not change the comparison, because exchanging two equal colours leaves them equal                                           |
|    7 | Read module 0's attribute, per cell. Flash bit clear: the mode 5 placement, but every pixel uses module 0's ink and paper, and the flash phase does not exchange them. Flash bit set and ink equal to paper: all four pixels are that ink, phase ignored. Flash bit set and ink different from paper: the block is mode 4 |

Mode 7 therefore changes inside the frame. The flash bit is constant for an 8×8 source cell, so the choice is constant
across that cell's 16×16 output pixels. Neighbouring cells on the same scan can be chess and 16-colour at once. A
circuit can fetch all four bitmap bytes and module 0's attribute for the cell, then fill each 2×2 block from the table.

```text
mode    = 3D00[4:2]
screen  = 7FFD.3 ? 7 : 5
index   = (S3 << 3) | (S0 << 2) | (S1 << 1) | S2
same    = (ink(0) = paper(0))
swap    = flash ∧ phase
shownI  = swap ? paper : ink
shownP  = swap ? ink : paper
bit(n)  = S(n) ? shownI(n) : shownP(n)
```

`S(n)` is module n's bitmap bit. `phase` is the half of the flash cycle that exchanges ink and paper. `same` does not
depend on `phase`. The 2×2 block is then

```text
mode ∈ {0,1,2,3}              →  A = B = C = D = bit(mode)
mode = 4 ∨ (mode = 6 ∧ ¬same)
        ∨ (mode = 7 ∧ flash ∧ ¬same)  →  A = B = C = D = palette[index]
mode = 5                      →  A = bit(0), B = bit(1), C = bit(2), D = bit(3)
mode = 6 ∧ same               →  A = B = C = D = ink(0)
mode = 7 ∧ ¬flash             →  A = raw(0), B = raw(1), C = raw(2), D = raw(3)
mode = 7 ∧ flash ∧ same       →  A = B = C = D = ink(0)
```

`raw(n)` is module n's bitmap bit coloured by module 0's ink and paper with `phase` forced false. `flash` in the mode 7
lines is module 0's attribute bit 7.

## 15. Peripherals

A CPU that is in TR-DOS sees the disk ports and not the others. CPU0 with I/O mapping on sees the mapped memory instead
of these ports.

| Port                          | Decode                                  | Function                                                                                 |
|-------------------------------|-----------------------------------------|------------------------------------------------------------------------------------------|
| `#xxFE`                       | low byte `0xFE`                         | keyboard on `IN` (the high byte selects the row); border, tape out, and speaker on `OUT` |
| `#xx1F`                       | low byte `0x1F`                         | Kempston joystick                                                                        |
| `#FADF` `#FBDF` `#FFDF`       | full address                            | Kempston mouse buttons, X, Y                                                             |
| `#FFFD` `#BFFD`               | same partial decode as the Spectrum 128 | the AY-8910                                                                              |
| `#1F` `#3F` `#5F` `#7F` `#FF` | low byte, and only in TR-DOS            | VG93 command, track, sector, data, and system register                                   |

## 16. Where the earlier description differs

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
