/*
 * Copyright (C) 2014-2019 Igor Maznitsa
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package com.igormaznitsa.z80;

/**
 * Memory, ports and interrupt lines of one {@link Z80}.
 *
 * <p>The CPU owns the nominal instruction timing. Every call here is one
 * machine cycle, except {@link #contendNoMreq} which is one T-state of an
 * internal cycle. After the call returns, the CPU adds the nominal length of
 * that cycle: 4 for an M1 fetch, 3 for any other memory access, 4 for an I/O
 * cycle, and 1 for each {@code contendNoMreq}. An implementation must not add
 * those nominal T-states itself.
 *
 * <p>A bus that models ULA contention inserts only the extra WAIT states, and
 * it inserts them during the call, before it returns the data or performs the
 * side effect. The wait is the delay for the T-state at which the cycle
 * starts, which is {@code Z80#getStepTstates()} at entry (the frame counter
 * plus that value when the machine has a frame clock). {@link Z80#addTstates}
 * is the way to insert the wait: the following nominal T-states are then
 * counted from after the wait. A bus with no contention adds nothing.
 * {@link #readGfxMemory}, {@link #writeGfxMemory}, {@link #onCPURequestDataLines},
 * {@link #onRETI} and {@link #onInterrupt} never add T-states.
 *
 * <p>{@code ctx} is the opaque value passed to {@link Z80#step} or
 * {@link Z80#nextInstruction} and forwarded unchanged. The emulator uses the
 * module index. Addresses and ports are 16-bit; the CPU masks them before the
 * call. Memory and port reads are returned as a Java {@code byte}; the CPU
 * masks the result with {@code 0xFF}.
 *
 * <p>ZX-Poly has one bus per CPU. The four CPUs share a timing profile, but
 * paging and contention belong to the bus that serves the CPU making the
 * access. The default methods are a complete bus for a test that has no ULA
 * and no Spec256 planes: internal cycles cost their nominal T-states, and a
 * graphics read repeats the ordinary byte on every plane.
 */
public interface Z80CPUBus {

  /**
   * Reads one byte from the CPU address space.
   *
   * <p>{@code m1} is set only for a true opcode fetch (M1), including prefix
   * bytes. It is clear for an immediate operand, a displacement byte, and
   * every data read. The 128K ULA uses it to hold an M1 that would otherwise
   * start on an odd T-state; a bus without that rule ignores it.
   *
   * <p>{@code cmdOrPrefix} is set when the byte is part of the instruction
   * stream (opcode, prefix, or operand fetched through the program counter).
   * It is clear for a data operand such as {@code (HL)}, a stack slot, or an
   * interrupt vector. Spec256 uses the pair of flags to decide whether a
   * graphics-table read is inverted; a plain memory bus ignores
   * {@code cmdOrPrefix}.
   *
   * @param cpu         the CPU performing the fetch; its step T-state is the cycle start
   * @param ctx         caller context forwarded from {@link Z80#step}
   * @param address     16-bit address
   * @param m1          {@code true} when this cycle is an opcode fetch
   * @param cmdOrPrefix {@code true} when the byte belongs to the instruction stream
   * @return the byte at {@code address}, sign-extended to a Java {@code byte}
   */
  byte readMemory(
      Z80 cpu,
      int ctx,
      int address,
      boolean m1,
      boolean cmdOrPrefix);

  /**
   * Writes one byte into the CPU address space.
   *
   * <p>This is the write cycle of {@code LD (HL),A} and of every other store.
   * Contention, when the address is contended at this T-state, is added before
   * the store becomes visible. The CPU then adds the nominal 3 T-states.
   *
   * @param cpu     the CPU performing the store; its step T-state is the cycle start
   * @param ctx     caller context forwarded from {@link Z80#step}
   * @param address 16-bit address
   * @param data    byte to store; only the low 8 bits are significant
   */
  void writeMemory(Z80 cpu, int ctx, int address, byte data);

  /**
   * One internal T-state that places {@code address} on the bus without a
   * memory request.
   *
   * <p>The Z80 spends these T-states inside an instruction, between the real
   * memory cycles. Each one is contended separately when {@code address} falls
   * in contended RAM, because the ULA still samples the address bus. The CPU
   * calls this once per such T-state and then adds the nominal 1 T itself, so
   * the implementation adds only the WAIT for that T-state.
   *
   * <p>The address is the one the hardware presents for that cycle, not
   * necessarily the address of the memory operand: the displacement address
   * for the five T-states of a taken {@code JR} or {@code DJNZ} and for
   * {@code (IX+d)}; {@code HL} for the extra T of {@code INC (HL)},
   * {@code BIT n,(HL)} and {@code RLD}; the destination for the two T-states
   * after {@code LDI}; the source or destination for the five T-states of a
   * repeating block instruction. A lumped opcode tail such as the seven
   * T-states of {@code ADD HL,} is not reported here.
   *
   * <p>The default adds no wait, which is the correct bus for Pentagon and for
   * any test that does not model a ULA.
   *
   * @param cpu the CPU in the internal cycle; its step T-state is this T-state
   * @param ctx caller context forwarded from {@link Z80#step}
   * @param address 16-bit address visible on the bus for this T-state
   */
  default void contendNoMreq(final Z80 cpu, final int ctx, final int address) {
  }

  /**
   * Reads the Spec256 graphics word for an address whose ordinary byte was
   * just returned by {@link #readMemory}.
   *
   * <p>Eight lanes are packed into the result, lane {@code p} in byte
   * {@code p} (bits {@code p * 8} through {@code p * 8 + 7}). {@code mainByte}
   * is that ordinary byte, already masked to 0–255. When {@code indexedByPair}
   * is set, {@code gfxAddressHigh} and {@code gfxAddressLow} are the per-lane
   * high and low address bytes (an {@code (HL)} read whose HL differs between
   * lanes). When it is clear, both address words are ignored and every lane
   * uses {@code address}.
   *
   * <p>Called only while graphics mode is on, and only as a companion of a
   * memory read that has already taken its wait and will take its nominal
   * T-states. This call must not add T-states. The default repeats
   * {@code mainByte} on every lane, which is the whole graphics memory of a
   * machine that has none.
   *
   * @param cpu the CPU performing the read
   * @param ctx caller context forwarded from {@link Z80#step}
   * @param address 16-bit address of the ordinary byte
   * @param mainByte ordinary byte returned for {@code address}, 0–255
   * @param gfxAddressHigh per-lane high address bytes, meaningful when {@code indexedByPair} is set
   * @param gfxAddressLow per-lane low address bytes, meaningful when {@code indexedByPair} is set
   * @param indexedByPair {@code true} when each lane has its own address pair
   * @return eight lane bytes packed little-endian into a {@code long}
   */
  default long readGfxMemory(
      final Z80 cpu,
      final int ctx,
      final int address,
      final int mainByte,
      final long gfxAddressHigh,
      final long gfxAddressLow,
      final boolean indexedByPair
  ) {
    return Z80Gfx.broadcastByte(mainByte);
  }

  /**
   * Writes the Spec256 graphics word that accompanies {@link #writeMemory}.
   *
   * <p>Lane {@code p} is stored from byte {@code p} of {@code data}. Called
   * only in graphics mode, immediately after the ordinary store, and must not
   * add T-states: the ordinary write already carried the contention and the
   * CPU adds the nominal 3 T-states after both calls. The default discards
   * the word.
   *
   * @param cpu the CPU performing the store
   * @param ctx caller context forwarded from {@link Z80#step}
   * @param address 16-bit address of the ordinary store
   * @param data eight lane bytes packed little-endian into a {@code long}
   */
  default void writeGfxMemory(final Z80 cpu, final int ctx, final int address, final long data) {
  }

  /**
   * Reads one I/O port.
   *
   * <p>{@code port} is the full 16-bit address the instruction placed on the
   * bus ({@code A * 256 + n} for {@code IN A,(n)}, {@code BC} for
   * {@code IN r,(C)}). The call is the start of the 4 T-state I/O cycle, after
   * any early contention wait has been added and before the CPU adds the
   * nominal 4. A ULA port therefore contributes its late wait inside this
   * call. The byte is sampled at this T-state, which is also when a floating
   * bus returns the screen byte the ULA is fetching.
   *
   * @param cpu the CPU performing the read; its step T-state is the cycle start
   * @param ctx caller context forwarded from {@link Z80#step}
   * @param port 16-bit port address
   * @return the byte read from the port, sign-extended to a Java {@code byte}
   */
  byte readPort(Z80 cpu, int ctx, int port);

  /**
   * Writes one I/O port.
   *
   * <p>The timing is the same as {@link #readPort}: this call is the first
   * T-state of the I/O cycle, after the contention waits and before the
   * nominal 4 T-states. A side effect that is visible to the video (the border
   * colour, a memory page) happens at this moment. The display then decides
   * which pixel cell shows it. On a Sinclair profile that cell is the next
   * 4 T-state paper byte; on Pentagon the colour changes on the following
   * T-state.
   *
   * @param cpu the CPU performing the write; its step T-state is the cycle start
   * @param ctx caller context forwarded from {@link Z80#step}
   * @param port 16-bit port address
   * @param data byte to write; only the low 8 bits are significant
   */
  void writePort(Z80 cpu, int ctx, int port, byte data);

  /**
   * Byte on the data bus when the CPU is not driving it.
   *
   * <p>Used as the opcode executed by an IM 0 acknowledge, and as the low byte
   * of the IM 2 vector ({@code I} supplies the high byte). A bus with no device
   * on the line returns {@code (byte) 0xFF}. A Spectrum floating bus may
   * return the bitmap or attribute byte the ULA is reading at this T-state.
   * Must not add T-states.
   *
   * @param cpu the CPU sampling the bus
   * @param ctx caller context forwarded from {@link Z80#step}
   * @return the undriven data-bus byte, sign-extended to a Java {@code byte}
   */
  byte onCPURequestDataLines(Z80 cpu, int ctx);

  /**
   * The CPU has completed {@code RETI}.
   *
   * <p>Devices that clear an in-service interrupt on {@code RETI} do it here.
   * The return address has already been popped. Must not add T-states.
   *
   * @param cpu the CPU that executed {@code RETI}
   * @param ctx caller context forwarded from {@link Z80#step}
   */
  void onRETI(Z80 cpu, int ctx);

  /**
   * The CPU has accepted an interrupt and is about to run the acknowledge.
   *
   * <p>For a maskable interrupt, {@code HALT} has already been left and both
   * {@code IFF1} and {@code IFF2} are already clear. For an NMI the
   * notification is earlier: {@code IFF1} is cleared and {@code HALT} is left
   * after this call returns. The acknowledge T-states are counted by the CPU
   * after the call, so the bus must not add any.
   *
   * @param cpu the CPU accepting the interrupt
   * @param ctx caller context forwarded from {@link Z80#step}
   * @param nmi {@code true} for NMI, {@code false} for a maskable interrupt
   */
  void onInterrupt(Z80 cpu, int ctx, boolean nmi);
}
