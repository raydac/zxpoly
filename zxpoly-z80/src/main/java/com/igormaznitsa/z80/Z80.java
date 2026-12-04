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

import java.util.Locale;

/**
 * One Z80 CPU. Opcode tables and some flag algorithms were adapted from
 * <a href="https://github.com/anotherlin/z80emu">z80emu</a>; the decode shape
 * follows <a href="http://www.z80.info/decoding.htm">z80.info</a>.
 *
 * <p>Registers are held as {@code int} and masked to 8 or 16 bits at the
 * boundary. {@link #REG_A} through {@link #REG_L} are also the ids accepted by
 * the pair methods: a pair id is the id of its high byte, so
 * {@link #REGPAIR_BC} is {@link #REG_B}. The alternate bank is selected with
 * the {@code alt} argument and holds A', F', and B' through L'. {@code IX},
 * {@code IY}, {@code SP}, {@code PC}, {@code I} and {@code R} have no
 * alternate. {@link #getMemPtr()} is the internal WZ register.
 *
 * <p>Input pins are active low. A bit in the mask passed to {@link #step} is
 * clear when that pin is asserted and set when it is idle.
 * {@link #SIGNAL_IN_ALL_INACTIVE} is the idle mask. Output pins reported by
 * {@link #getState()} use the same convention: {@link #SIGNAL_OUT_nM1} is
 * clear during an opcode fetch and {@link #SIGNAL_OUT_nHALT} is clear while
 * halted. {@code R} keeps its top bit and increments only the low 7 bits on
 * an opcode fetch.
 *
 * <p>Each {@link #step} starts a new T-state count, returned by
 * {@link #getStepTstates()}. The nominal length of a cycle is added after the
 * {@link Z80CPUBus} call. The bus may insert extra waits during the call with
 * {@link #addTstates(int)}, which is how ULA contention is applied. A taken
 * interrupt is part of the same step, so its acknowledge T-states are
 * included in that count.
 *
 * <p>A maskable interrupt is sampled when the previous instruction allowed
 * it. If it is already pending, the acknowledge replaces the next opcode
 * fetch. {@code EI} suppresses that sample for one instruction, and the
 * interrupt is then accepted at the end of the instruction that follows.
 * An NMI is edge triggered. Reset is level triggered and advances one of
 * three internal phases per step while the pin stays asserted.
 *
 * <p>{@link #setGfxMode(boolean)} turns on the eight Spec256 lanes owned by
 * this CPU. The lanes share PC, SP, I, R, the flags other than the lane
 * carry, and this bus. Each lane has its own A–L, alternate set, IX, IY and
 * carry. Graphics memory is reached through {@link Z80CPUBus#readGfxMemory}
 * and {@link Z80CPUBus#writeGfxMemory}.
 */
public final class Z80 {

  /**
   * Register id used when an operand is not a named register.
   */
  public static final int REG_UNKNOWN = -1;
  public static final int REG_A = 0;
  public static final int REG_F = 1;
  public static final int REG_B = 2;
  public static final int REG_C = 3;
  public static final int REG_D = 4;
  public static final int REG_E = 5;
  public static final int REG_H = 6;
  public static final int REG_L = 7;
  public static final int REG_IX = 8;
  public static final int REG_IY = 9;
  public static final int REG_SP = 10;
  public static final int REG_PC = 11;
  public static final int REG_I = 12;
  public static final int REG_R = 13;
  public static final int REGPAIR_AF = REG_A;
  public static final int REGPAIR_BC = REG_B;
  public static final int REGPAIR_DE = REG_D;
  public static final int REGPAIR_HL = REG_H;
  /** Active-low maskable interrupt. Clear in a {@link #step} mask while asserted. */
  public static final int SIGNAL_IN_nINT = 1;
  public static final int SIGNAL_IN_nNMI = 2;
  public static final int SIGNAL_IN_nRESET = 4;
  public static final int SIGNAL_IN_nWAIT = 8;
  /** Input mask with INT, NMI, RESET and WAIT all released. */
  public static final int SIGNAL_IN_ALL_INACTIVE =
      SIGNAL_IN_nINT | SIGNAL_IN_nNMI | SIGNAL_IN_nRESET | SIGNAL_IN_nWAIT;
  public static final int SIGNAL_OUT_nM1 = 1;
  public static final int SIGNAL_OUT_nHALT = 2;
  public static final int SIGNAL_OUT_ALL_INACTIVE = SIGNAL_OUT_nHALT | SIGNAL_OUT_nM1;

  private static final byte[] FTABLE_SZYX;
  private static final byte[] FTABLE_SZYXP;
  private static final int FLAG_S_SHIFT = 7;
  /** Sign, bit 7 of {@code F}. The other flag constants are the remaining bits of {@code F}. */
  public static final int FLAG_S = 1 << FLAG_S_SHIFT;
  private static final int FLAG_Z_SHIFT = 6;
  public static final int FLAG_Z = 1 << FLAG_Z_SHIFT;
  private static final int FLAG_SZ = FLAG_S | FLAG_Z;
  private static final int FLAG_Y_SHIFT = 5;
  public static final int FLAG_Y = 1 << FLAG_Y_SHIFT;
  private static final int FLAG_H_SHIFT = 4;
  public static final int FLAG_H = 1 << FLAG_H_SHIFT;
  private static final int FLAG_X_SHIFT = 3;
  public static final int FLAG_X = 1 << FLAG_X_SHIFT;
  private static final int FLAG_XY = FLAG_X | FLAG_Y;
  private static final int FLAG_SYX = FLAG_S | FLAG_X | FLAG_Y;
  private static final int FLAG_PV_SHIFT = 2;
  public static final int FLAG_PV = 1 << FLAG_PV_SHIFT;
  private static final int FLAG_SZPV = FLAG_S | FLAG_Z | FLAG_PV;
  private static final byte[] FTABLE_OVERFLOW = new byte[] {
      0, (byte) FLAG_PV, (byte) FLAG_PV, 0
  };
  private static final int FLAG_N_SHIFT = 1;
  public static final int FLAG_N = 1 << FLAG_N_SHIFT;
  private static final int FLAG_C_SHIFT = 0;
  public static final int FLAG_C = 1 << FLAG_C_SHIFT;
  private static final int FLAG_SZC = FLAG_SZ | FLAG_C;
  private static final int FLAG_HC = FLAG_H | FLAG_C;

  static {
    // fill tables SZYX and SZYXP
    FTABLE_SZYX = new byte[0x100];
    FTABLE_SZYXP = new byte[0x100];
    for (int i = 0; i < 256; i++) {
      final int szyx = i & (FLAG_X | FLAG_Y | FLAG_S);

      FTABLE_SZYX[i] = (byte) szyx;

      int j = i;
      int parity = 0;
      for (int k = 0; k < 8; k++) {
        parity ^= (j & 1);
        j >>>= 1;
      }

      FTABLE_SZYXP[i] = (byte) (szyx | (parity != 0 ? 0 : FLAG_PV));
    }
    FTABLE_SZYX[0] |= FLAG_Z;
    FTABLE_SZYXP[0] |= FLAG_Z;
  }

  private final Z80CPUBus bus;
  private final Z80Gfx gfx = new Z80Gfx();
  private boolean gfxMode;
  private int regA;
  private int regF;
  private int regB;
  private int regC;
  private int regD;
  private int regE;
  private int regH;
  private int regL;
  private int altA;
  private int altF;
  private int altB;
  private int altC;
  private int altD;
  private int altE;
  private int altH;
  private int altL;
  private int memptr;
  private boolean iff1;
  private boolean iff2;
  private int im;
  private int regIX;
  private int regIY;
  private int regSP;
  private int regPC;
  private int regI;
  private int regR;
  private int tiStates;
  private int lastM1InstructionByte = -1;
  private int lastInstructionByte = -1;
  private int cbDisplacementByte = -1;
  private int lastAccessedAddress;
  private int prefix;
  private int outSignals = 0xFFFFFFFF;
  private int prevInSignals = 0xFFFFFFFF;
  private boolean stepAllowsInterruption;
  private boolean nmiTrigger;
  private int resetCycle = 0;

  private int internalRegQ;
  private int internalRegLastQ;

  /**
   * CPU bound to {@code bus}, then reset.
   *
   * <p>The reset runs the same three phases as {@link #doReset()}, and the
   * step T-state counter is then cleared. PC, SP, I and R are 0, A, F and their
   * alternates are {@code 0xFF}, interrupts are disabled and the mode is 0.
   * The remaining general registers are 0 only because a new object starts
   * that way; {@link #doReset()} does not clear them.
   *
   * @param bus memory, ports and interrupt data for this CPU; not {@code null}
   * @throws NullPointerException if {@code bus} is {@code null}
   */
  public Z80(final Z80CPUBus bus) {
    if (bus == null) {
      throw new NullPointerException("The CPU BUS must not be null");
    }
    this.bus = bus;
    _reset(0);
    _reset(1);
    _reset(2);
    this.tiStates = 0;
  }

  /**
   * Copy of {@code cpu} that shares its {@link Z80CPUBus}.
   *
   * <p>Registers, the alternate bank, WZ, both IFF flags, the interrupt mode,
   * the prefix still in progress, the Q latch, graphics mode and the graphics
   * lanes are copied. The bus object is shared, not cloned.
   *
   * @param cpu source CPU, not {@code null}
   */
  public Z80(final Z80 cpu) {
    this.memptr = cpu.memptr;
    this.prefix = cpu.prefix;
    this.internalRegQ = cpu.internalRegQ;
    this.internalRegLastQ = cpu.internalRegLastQ;
    this.resetCycle = cpu.resetCycle;
    this.iff1 = cpu.iff1;
    this.iff2 = cpu.iff2;
    this.im = cpu.im;
    this.regI = cpu.regI;
    this.regIX = cpu.regIX;
    this.regIY = cpu.regIY;
    this.regPC = cpu.regPC;
    this.regR = cpu.regR;
    this.regSP = cpu.regSP;
    this.copyGpRegistersFrom(cpu);
    this.lastM1InstructionByte = cpu.lastM1InstructionByte;
    this.lastInstructionByte = cpu.lastInstructionByte;
    this.tiStates = cpu.tiStates;
    this.cbDisplacementByte = cpu.cbDisplacementByte;
    this.outSignals = cpu.outSignals;
    this.prevInSignals = cpu.prevInSignals;
    this.stepAllowsInterruption = cpu.stepAllowsInterruption;
    this.nmiTrigger = cpu.nmiTrigger;
    this.gfxMode = cpu.gfxMode;
    this.gfx.copyFrom(cpu.gfx);
    this.bus = cpu.bus;
  }

  private static boolean isHiLoFront(final int oldValue, final int newValue, final int mask) {
    final int xored = oldValue ^ newValue;
    return (xored & mask) == mask && (oldValue & mask) == mask;
  }

  /**
   * Copies the architectural state of {@code sourceCpu} into this CPU.
   *
   * <p>The bus stays the one this CPU was constructed with. The Q latch is
   * left unchanged. Graphics lanes are copied when the source has them.
   *
   * @param sourceCpu state to copy, not {@code null}
   * @return this CPU
   */
  public Z80 fillByState(final Z80 sourceCpu) {
    this.memptr = sourceCpu.memptr;
    this.prefix = sourceCpu.prefix;
    this.resetCycle = sourceCpu.resetCycle;
    this.iff1 = sourceCpu.iff1;
    this.iff2 = sourceCpu.iff2;
    this.im = sourceCpu.im;
    this.regI = sourceCpu.regI;
    this.regIX = sourceCpu.regIX;
    this.regIY = sourceCpu.regIY;
    this.regPC = sourceCpu.regPC;
    this.regR = sourceCpu.regR;
    this.regSP = sourceCpu.regSP;
    this.copyGpRegistersFrom(sourceCpu);
    this.lastM1InstructionByte = sourceCpu.lastM1InstructionByte;
    this.lastInstructionByte = sourceCpu.lastInstructionByte;
    this.tiStates = sourceCpu.tiStates;
    this.cbDisplacementByte = sourceCpu.cbDisplacementByte;
    this.outSignals = sourceCpu.outSignals;
    this.prevInSignals = sourceCpu.prevInSignals;
    this.stepAllowsInterruption = sourceCpu.stepAllowsInterruption;
    this.nmiTrigger = sourceCpu.nmiTrigger;
    this.gfxMode = sourceCpu.gfxMode;
    this.gfx.copyFrom(sourceCpu.gfx);
    return this;
  }

  public boolean isGfxMode() {
    return this.gfxMode;
  }

  /**
   * Enables or disables the eight Spec256 lanes.
   *
   * <p>Turning the mode on copies this CPU's current registers into every
   * lane. Turning it off leaves the lane values in place but the CPU stops
   * reading and writing them.
   *
   * @param enabled {@code true} to execute with per-lane registers and graphics memory
   */
  public void setGfxMode(final boolean enabled) {
    this.gfxMode = enabled;
    if (enabled) {
      this.gfx.syncFromMain(this);
    }
  }

  /**
   * Copies this CPU's registers into all eight graphics lanes.
   * Has no effect on execution while graphics mode is off.
   */
  public void syncGfxStateFromMain() {
    this.gfx.syncFromMain(this);
  }

  public boolean isGfxLeveledXor() {
    return this.gfx.isLeveledXor();
  }

  public boolean isGfxLeveledOr() {
    return this.gfx.isLeveledOr();
  }

  public boolean isGfxLeveledAnd() {
    return this.gfx.isLeveledAnd();
  }

  /**
   * Selects which logical operations on A use the Spec256 per-lane form.
   * A flag left clear keeps that operation on the main accumulator only.
   *
   * @param xor {@code XOR} is evaluated per lane
   * @param or {@code OR} is evaluated per lane
   * @param and {@code AND} is evaluated per lane
   */
  public void setGfxLeveledLogicalOps(final boolean xor, final boolean or, final boolean and) {
    this.gfx.setLeveledLogicalOps(xor, or, and);
  }

  /**
   * Enables the Spec256 screen-XOR buffer, which restores the previous
   * graphics byte when the same screen {@code XOR} is repeated.
   *
   * @param enabled {@code true} to record and restore those XOR pairs
   */
  public void setGfxScreenXorBuffered(final boolean enabled) {
    this.gfx.setScreenXorBuffered(enabled);
  }

  public void clearGfxScreenXorBuffer() {
    this.gfx.clearScreenXorBuffer();
  }

  public int getGfxRegister(final int plane, final int reg) {
    return this.getGfxRegister(plane, reg, false);
  }

  /**
   * One graphics-lane register.
   *
   * @param plane lane 0–7; lane {@code p} lives in byte {@code p} of the packed word
   * @param reg a {@code REG_*} id
   * @param alt {@code true} for the alternate register bank
   * @return the register value, 0–255
   */
  public int getGfxRegister(final int plane, final int reg, final boolean alt) {
    return this.gfx.getRegister(plane, reg, alt, this);
  }

  public void setGfxRegister(final int plane, final int reg, final int value) {
    this.setGfxRegister(plane, reg, value, false);
  }

  public void setGfxRegister(final int plane, final int reg, final int value, final boolean alt) {
    this.gfx.setRegister(plane, reg, value, alt);
  }

  public int getGfxRegisterPair(final int plane, final int regPair) {
    return this.getGfxRegisterPair(plane, regPair, false);
  }

  public int getGfxRegisterPair(final int plane, final int regPair, final boolean alt) {
    return this.gfx.getRegisterPair(plane, regPair, alt, this);
  }

  public void setGfxRegisterPair(final int plane, final int regPair, final int value) {
    this.setGfxRegisterPair(plane, regPair, value, false);
  }

  public void setGfxRegisterPair(
      final int plane,
      final int regPair,
      final int value,
      final boolean alt
  ) {
    this.gfx.setRegisterPair(plane, regPair, value, alt);
  }

  /** Internal WZ register, including the value left by the last instruction that updates it. */
  public int getMemPtr() {
    return this.memptr;
  }

  public void setMemPtr(final int value) {
    this.memptr = value & 0xFFFF;
  }

  public int getIM() {
    return this.im;
  }

  /**
   * Sets the interrupt mode. Only the low two bits are stored, so the value
   * is {@code 0}, {@code 1} or {@code 2}.
   *
   * @param im interrupt mode
   */
  public void setIM(final int im) {
    this.im = im & 3;
  }

  public boolean isIFF1() {
    return this.iff1;
  }

  public boolean isIFF2() {
    return this.iff2;
  }

  /**
   * Prefix of an instruction that {@link #step} has not finished.
   * Zero when the CPU is between instructions. {@code 0xDD} and {@code 0xFD}
   * may be combined with {@code 0xCB} in the high byte.
   *
   * @return the prefix bytes still in progress, or 0
   */
  public int getPrefixInProcessing() {
    return this.prefix;
  }

  /**
   * Address of the instruction {@link #step} has not finished.
   * Same as {@link #getPC()} when the CPU is between instructions.
   *
   * @return instruction address, masked to 16 bits
   */
  public int getInstructionAddress() {
    return (this.regPC - this.bytesFetchedForCurrentInstruction()) & 0xFFFF;
  }

  private int bytesFetchedForCurrentInstruction() {
    if (this.prefix == 0) {
      return 0;
    }
    final int prefixBytes = this.prefix > 0xFF ? 2 : 1;
    return this.hasFetchedIndexedCbDisplacement() ? prefixBytes + 1 : prefixBytes;
  }

  private boolean hasFetchedIndexedCbDisplacement() {
    return this.prefix > 0xFF && this.cbDisplacementByte >= 0;
  }

  public int getPrevInSignals() {
    return this.prevInSignals;
  }

  public int getPC() {
    return this.regPC;
  }

  /**
   * Sets the two interrupt flip-flops directly.
   * {@code IFF1} gates maskable interrupts. {@code IFF2} is the copy restored
   * by {@code RETN} and reported by {@code LD A,I} and {@code LD A,R}.
   *
   * @param iff1 maskable interrupts enabled
   * @param iff2 latched copy of the enable flag
   */
  public void setIFF(final boolean iff1, final boolean iff2) {
    this.iff1 = iff1;
    this.iff2 = iff2;
  }

  public void setRegisterPair(final int regPair, final int value) {
    this.setRegisterPair(regPair, value, false);
  }

  public void setRegisterPair(final int regPair, final int value, final boolean alt) {
    final int hi = (value >>> 8) & 0xFF;
    final int lo = value & 0xFF;
    if (alt) {
      switch (regPair) {
        case REGPAIR_AF:
          this.altA = hi;
          this.altF = lo;
          return;
        case REGPAIR_BC:
          this.altB = hi;
          this.altC = lo;
          return;
        case REGPAIR_DE:
          this.altD = hi;
          this.altE = lo;
          return;
        case REGPAIR_HL:
          this.altH = hi;
          this.altL = lo;
          return;
        default:
          throw new Error("Unexpected register pair [" + regPair + ']');
      }
    }
    switch (regPair) {
      case REGPAIR_AF:
        this.regA = hi;
        this.regF = lo;
        return;
      case REGPAIR_BC:
        this.regB = hi;
        this.regC = lo;
        return;
      case REGPAIR_DE:
        this.regD = hi;
        this.regE = lo;
        return;
      case REGPAIR_HL:
        this.regH = hi;
        this.regL = lo;
        return;
      default:
        throw new Error("Unexpected register pair [" + regPair + ']');
    }
  }

  public int getRegisterPair(final int regPair) {
    return this.getRegisterPair(regPair, false);
  }

  public int getRegisterPair(final int regPair, final boolean alt) {
    if (alt) {
      return switch (regPair) {
        case REGPAIR_AF -> (this.altA << 8) | this.altF;
        case REGPAIR_BC -> (this.altB << 8) | this.altC;
        case REGPAIR_DE -> (this.altD << 8) | this.altE;
        case REGPAIR_HL -> (this.altH << 8) | this.altL;
        default -> throw new Error("Unexpected register pair [" + regPair + ']');
      };
    }
    return switch (regPair) {
      case REGPAIR_AF -> (this.regA << 8) | this.regF;
      case REGPAIR_BC -> (this.regB << 8) | this.regC;
      case REGPAIR_DE -> (this.regD << 8) | this.regE;
      case REGPAIR_HL -> (this.regH << 8) | this.regL;
      default -> throw new Error("Unexpected register pair [" + regPair + ']');
    };
  }

  public void setRegister(final int reg, final int value) {
    this.setRegister(reg, value, false);
  }

  public void setRegister(final int reg, final int value, final boolean alt) {
    switch (reg) {
      case REG_IX:
        this.regIX = value & 0xFFFF;
        break;
      case REG_IY:
        this.regIY = value & 0xFFFF;
        break;
      case REG_PC:
        this.regPC = value & 0xFFFF;
        break;
      case REG_SP:
        this.regSP = value & 0xFFFF;
        break;
      case REG_I:
        this.regI = value & 0xFF;
        break;
      case REG_R:
        this.regR = value & 0xFF;
        break;
      default:
        this.writeGp8(alt, reg, value);
        break;
    }
  }

  public int getRegister(final int reg) {
    return this.getRegister(reg, false);
  }

  public int getRegister(final int reg, final boolean alt) {
    return switch (reg) {
      case REG_IX -> this.regIX;
      case REG_IY -> this.regIY;
      case REG_PC -> this.regPC;
      case REG_SP -> this.regSP;
      case REG_I -> this.regI;
      case REG_R -> this.regR;
      default -> this.readGp8(alt, reg);
    };
  }


  private void copyGpRegistersFrom(final Z80 src) {
    this.regA = src.regA;
    this.regF = src.regF;
    this.regB = src.regB;
    this.regC = src.regC;
    this.regD = src.regD;
    this.regE = src.regE;
    this.regH = src.regH;
    this.regL = src.regL;
    this.altA = src.altA;
    this.altF = src.altF;
    this.altB = src.altB;
    this.altC = src.altC;
    this.altD = src.altD;
    this.altE = src.altE;
    this.altH = src.altH;
    this.altL = src.altL;
  }

  private int readGp8(final boolean alt, final int reg) {
    if (alt) {
      return switch (reg) {
        case REG_A -> this.altA;
        case REG_F -> this.altF;
        case REG_B -> this.altB;
        case REG_C -> this.altC;
        case REG_D -> this.altD;
        case REG_E -> this.altE;
        case REG_H -> this.altH;
        case REG_L -> this.altL;
        default -> throw new Error("Unexpected register [" + reg + ']');
      };
    }
    return switch (reg) {
      case REG_A -> this.regA;
      case REG_F -> this.regF;
      case REG_B -> this.regB;
      case REG_C -> this.regC;
      case REG_D -> this.regD;
      case REG_E -> this.regE;
      case REG_H -> this.regH;
      case REG_L -> this.regL;
      default -> throw new Error("Unexpected register [" + reg + ']');
    };
  }

  private void writeGp8(final boolean alt, final int reg, final int value) {
    final int masked = value & 0xFF;
    if (alt) {
      switch (reg) {
        case REG_A:
          this.altA = masked;
          return;
        case REG_F:
          this.altF = masked;
          return;
        case REG_B:
          this.altB = masked;
          return;
        case REG_C:
          this.altC = masked;
          return;
        case REG_D:
          this.altD = masked;
          return;
        case REG_E:
          this.altE = masked;
          return;
        case REG_H:
          this.altH = masked;
          return;
        case REG_L:
          this.altL = masked;
          return;
        default:
          throw new Error("Unexpected register [" + reg + ']');
      }
    }
    switch (reg) {
      case REG_A:
        this.regA = masked;
        return;
      case REG_F:
        this.regF = masked;
        return;
      case REG_B:
        this.regB = masked;
        return;
      case REG_C:
        this.regC = masked;
        return;
      case REG_D:
        this.regD = masked;
        return;
      case REG_E:
        this.regE = masked;
        return;
      case REG_H:
        this.regH = masked;
        return;
      case REG_L:
        this.regL = masked;
        return;
      default:
        throw new Error("Unexpected register [" + reg + ']');
    }
  }

  /**
   * Active-low output pins. Test bits with {@link #SIGNAL_OUT_nM1} and
   * {@link #SIGNAL_OUT_nHALT}; a clear bit means that pin is asserted.
   *
   * @return the output-pin mask
   */
  public int getState() {
    return this.outSignals;
  }

  public Z80CPUBus getBus() {
    return this.bus;
  }

  /**
   * Replaces the T-state count of the step in progress.
   * A negative value is stored as zero. This does not change the nominal
   * timing of later cycles; it overwrites the count accumulated so far.
   *
   * @param tiStates new step count, negative values become 0
   */
  public void setTstates(final int tiStates) {
    this.tiStates = Math.max(0, tiStates);
  }

  /**
   * Adds T-states to the step in progress.
   * The bus uses this to insert ULA waits during a memory, I/O or
   * {@link Z80CPUBus#contendNoMreq} call. The CPU then adds the nominal
   * T-states of that cycle on top.
   *
   * @param tiStates number of T-states to add; may be zero
   */
  public void addTstates(final int tiStates) {
    this.tiStates += tiStates;
  }

  /**
   * T-states accumulated since the current {@link #step} began, including
   * waits inserted by the bus. Zero at the start of every step.
   *
   * @return T-states spent in this step
   */
  public int getStepTstates() {
    return this.tiStates;
  }

  private void _reset(final int cycle) {
    switch (cycle % 3) {
      case 0: {
        this.internalRegQ = 0;
        this.internalRegLastQ = 0;
        this.iff1 = false;
        this.iff2 = false;
        this.regI = 0;
        this.regR = 0;
      }
      break;
      case 1: {
        this.regPC = 0;
        this.regSP = 0;
      }
      break;
      case 2: {
        this.regA = 0xFF;
        this.regF = 0xFF;
        this.altA = 0xFF;
        this.altF = 0xFF;
        this.gfx.resetAccumulatorAndCarry();
      }
      break;
      default: {
        throw new Error("Unexpected call");
      }
    }

    this.im = 0;
    this.cbDisplacementByte = -1;

    this.stepAllowsInterruption = false;

    this.prefix = 0;
    this.outSignals = SIGNAL_OUT_ALL_INACTIVE;

    this.tiStates += 3;
  }

  private void _resetHalt() {
    if ((this.outSignals & SIGNAL_OUT_nHALT) == 0) {
      this.outSignals |= SIGNAL_OUT_nHALT;
      this.regPC = (this.regPC + 1) & 0xFFFF;
    }
  }

  private void _int(final int ctx) {
    _resetHalt();

    this.iff1 = false;
    this.iff2 = false;

    this.bus.onInterrupt(this, ctx, false);

    switch (this.im) {
      case 0: {
        _step(ctx, this.bus.onCPURequestDataLines(this, ctx) & 0xFF, true);
      }
      break;
      case 1: {
        _step(ctx, 0xFF, true);
      }
      break;
      case 2: {
        final int vector = ((this.regI & 0xFF) << 8)
            | (this.bus.onCPURequestDataLines(this, ctx) & 0xFF);
        final int address = this._readmem16(ctx, vector);
        this.setMemPtr(address);
        this._call(ctx, address);
        this.tiStates++;
      }
      break;
      default:
        throw new Error("Unexpected IM mode [" + this.im + ']');
    }

    this.tiStates += 6;
  }

  private void _incR() {
    this.regR = (this.regR & 0x80) | ((this.regR + 1) & 0x7F);
  }

  public int getSP() {
    return this.regSP;
  }

  private void _nmi(final int ctx) {
    this.bus.onInterrupt(this, ctx, true);

    this._resetHalt();
    this.iff1 = false;
    this.nmiTrigger = false;
    this._call(ctx, 0x66);
    this.tiStates += 5;
  }

  private void _writemem8(final int ctx, final int address, final byte value) {
    this.bus.writeMemory(this, ctx, address & 0xFFFF, value);
    this.tiStates += 3;
  }

  private void _writemem8Gfx(
      final int ctx,
      final int address,
      final int mainValue,
      final long gfxValue
  ) {
    final int maskedAddress = address & 0xFFFF;
    this.bus.writeMemory(this, ctx, maskedAddress, (byte) mainValue);
    if (this.gfxMode) {
      this.bus.writeGfxMemory(
          this,
          ctx,
          maskedAddress,
          this.gfx.consumeScreenXor(maskedAddress, gfxValue));
    }
    this.tiStates += 3;
  }

  private int _readNextPcAddressedWord(final int ctx) {
    return this.readInstrOrPrefix(ctx, false) | (this.readInstrOrPrefix(ctx, false) << 8);
  }

  private void _writemem16(final int ctx, final int address, final int value) {
    this._writemem8(ctx, address, (byte) value);
    this._writemem8(ctx, address + 1, (byte) (value >> 8));
  }

  private void _call(final int ctx, final int address) {
    final int sp = (this.regSP - 2) & 0xFFFF;
    final int pcLo = this.regPC & 0xFF;
    final int pcHi = (this.regPC >>> 8) & 0xFF;
    if (this.gfxMode) {
      this._writemem8Gfx(ctx, sp, pcLo, Z80Gfx.broadcastByte(pcLo));
      this._writemem8Gfx(ctx, sp + 1, pcHi, Z80Gfx.broadcastByte(pcHi));
    } else {
      this._writemem8(ctx, sp, (byte) pcLo);
      this._writemem8(ctx, sp + 1, (byte) pcHi);
    }
    this.regPC = address;
    this.regSP = sp;
  }

  private int _readport(final int ctx, final int port) {
    final int result = this.bus.readPort(this, ctx, port & 0xFFFF) & 0xFF;
    this.tiStates += 4;
    return result;
  }

  private void _writeport(final int ctx, final int port, final int value) {
    this.bus.writePort(this, ctx, port & 0xFFFF, (byte) value);
    this.tiStates += 4;
  }

  private int _readmem8(final int ctx, final int address) {
    final int masked = address & 0xFFFF;
    this.lastAccessedAddress = masked;
    final int result = this.bus.readMemory(this, ctx, masked, false, false) & 0xFF;
    this.tiStates += 3;
    return result;
  }

  private void spendNoMreq(final int ctx, final int address, final int cycles) {
    final int masked = address & 0xFFFF;
    for (int cycle = 0; cycle < cycles; cycle++) {
      this.bus.contendNoMreq(this, ctx, masked);
      this.tiStates++;
    }
  }

  private int readIndexedDisplacement(final int ctx) {
    if (this.cbDisplacementByte >= 0) {
      return this.cbDisplacementByte;
    }
    final int displacementAddress = this.regPC;
    final int displacement = this.readInstrOrPrefix(ctx, false);
    this.spendNoMreq(ctx, displacementAddress, 5);
    return displacement;
  }

  private int _readmem8Gfx(final int ctx, final int address) {
    final int maskedAddress = address & 0xFFFF;
    this.lastAccessedAddress = maskedAddress;
    final int result = this.bus.readMemory(this, ctx, maskedAddress, false, false) & 0xFF;
    if (this.gfxMode) {
      this.gfx.latchOperand(
          this.bus.readGfxMemory(this, ctx, maskedAddress, result, 0L, 0L, false));
    }
    this.tiStates += 3;
    return result;
  }

  private int _readmem8GfxIndexed(
      final int ctx,
      final int address,
      final long gfxHigh,
      final long gfxLow
  ) {
    final int maskedAddress = address & 0xFFFF;
    this.lastAccessedAddress = maskedAddress;
    final int result = this.bus.readMemory(this, ctx, maskedAddress, false, false) & 0xFF;
    if (this.gfxMode) {
      this.gfx.latchOperand(
          this.bus.readGfxMemory(this, ctx, maskedAddress, result, gfxHigh, gfxLow, true));
    }
    this.tiStates += 3;
    return result;
  }

  private int _readmem16(final int ctx, final int address) {
    return this._readmem8(ctx, address) | (this._readmem8(ctx, address + 1) << 8);
  }

  private int readInstrOrPrefix(final int ctx, final boolean m1) {
    final boolean nonDisplacementByte = (this.prefix & 0xFF00) == 0;

    final int pc = this.regPC;
    this.regPC = (this.regPC + 1) & 0xFFFF;
    this.outSignals =
        (m1 ? this.outSignals & (~SIGNAL_OUT_nM1) : this.outSignals | SIGNAL_OUT_nM1) & 0xFF;
    final int result = this.bus.readMemory(this, ctx, pc, m1 && nonDisplacementByte, true) & 0xFF;
    this.outSignals = this.outSignals | SIGNAL_OUT_nM1;

    this.tiStates += m1 ? 4 : 3;

    if (m1) {
      this.lastM1InstructionByte = result;
      if (nonDisplacementByte) {
        _incR();
      }
    }

    this.lastInstructionByte = result;

    return result;
  }

  private int normalizedPrefix() {
    return (this.prefix & 0xFF) == 0xCB ? this.prefix >>> 8 : this.prefix;
  }

  private boolean checkCondition(final int cc) {
    final boolean result;
    final int flags = this.regF;
    switch (cc) {
      case 0: // NZ
        result = (flags & FLAG_Z) == 0;
        break;
      case 1: // Z
        result = (flags & FLAG_Z) != 0;
        break;
      case 2: // NC
        result = (flags & FLAG_C) == 0;
        break;
      case 3: // C
        result = (flags & FLAG_C) != 0;
        break;
      case 4: // PO
        result = (flags & FLAG_PV) == 0;
        break;
      case 5: // PE
        result = (flags & FLAG_PV) != 0;
        break;
      case 6: // P
        result = (flags & FLAG_S) == 0;
        break;
      case 7: // M
        result = (flags & FLAG_S) != 0;
        break;
      default:
        throw new Error("Unexpected condition");
    }
    return result;
  }

  private int readReg8(final int ctx, final int r) {
    switch (r) {
      case 0:
        if (this.gfxMode) {
          this.gfx.latchOperand(this.gfx.getRegB());
        }
        return this.regB;
      case 1:
        if (this.gfxMode) {
          this.gfx.latchOperand(this.gfx.getRegC());
        }
        return this.regC;
      case 2:
        if (this.gfxMode) {
          this.gfx.latchOperand(this.gfx.getRegD());
        }
        return this.regD;
      case 3:
        if (this.gfxMode) {
          this.gfx.latchOperand(this.gfx.getRegE());
        }
        return this.regE;
      case 4: {
        final int pref = this.normalizedPrefix();
        if (this.gfxMode) {
          this.gfx.latchOperand(this.gfx.readReg8ByOpcodeIndex(4, pref));
        }
        switch (pref) {
          case 0x00:
            return this.regH;
          case 0xDD:
            return (this.regIX >> 8) & 0xFF;
          case 0xFD:
            return (this.regIY >> 8) & 0xFF;
        }
      }
      break;
      case 5: {
        final int pref = this.normalizedPrefix();
        if (this.gfxMode) {
          this.gfx.latchOperand(this.gfx.readReg8ByOpcodeIndex(5, pref));
        }
        switch (pref) {
          case 0x00:
            return this.regL;
          case 0xDD:
            return this.regIX & 0xFF;
          case 0xFD:
            return this.regIY & 0xFF;
        }
      }
      break;
      case 6: {
        switch (this.normalizedPrefix()) {
          case 0x00: {
            final int address = this.getRegisterPair(REGPAIR_HL);
            return this._readmem8GfxIndexed(ctx, address, this.gfx.getRegH(), this.gfx.getRegL());
          }
          case 0xDD: {
            final int address = this.regIX + (byte) this.readIndexedDisplacement(ctx);
            this.setMemPtr(address);
            return this._readmem8Gfx(ctx, address);
          }
          case 0xFD: {
            final int address = this.regIY + (byte) this.readIndexedDisplacement(ctx);
            this.setMemPtr(address);
            return this._readmem8Gfx(ctx, address);
          }
        }
      }
      break;
      case 7:
        if (this.gfxMode) {
          this.gfx.latchOperand(this.gfx.getRegA());
        }
        return this.regA;
    }
    throw new Error("Unexpected prefix or R index [" + this.prefix + ':' + r + ']');
  }

  private void writeReg16(final int p, final int value) {
    switch (p) {
      case 0:
        this.regB = (value >>> 8) & 0xFF;
        this.regC = value & 0xFF;
        return;
      case 1:
        this.regD = (value >>> 8) & 0xFF;
        this.regE = value & 0xFF;
        return;
      case 2: {
        switch (this.normalizedPrefix()) {
          case 0x00:
            this.regH = (value >>> 8) & 0xFF;
            this.regL = value & 0xFF;
            return;
          case 0xDD:
            this.regIX = value & 0xFFFF;
            return;
          case 0xFD:
            this.regIY = value & 0xFFFF;
            return;
        }
      }
      break;
      case 3:
        this.regSP = value & 0xFFFF;
        return;
    }
    throw new Error("unexpected P index or prefix [" + this.prefix + ':' + p + ']');
  }

  private void writeReg16_2(final int p, final int value) {
    switch (p) {
      case 0:
        this.regB = (value >>> 8) & 0xFF;
        this.regC = value & 0xFF;
        return;
      case 1:
        this.regD = (value >>> 8) & 0xFF;
        this.regE = value & 0xFF;
        return;
      case 2: {
        switch (this.normalizedPrefix()) {
          case 0x00:
            this.regH = (value >>> 8) & 0xFF;
            this.regL = value & 0xFF;
            return;
          case 0xDD:
            this.regIX = value & 0xFFFF;
            return;
          case 0xFD:
            this.regIY = value & 0xFFFF;
            return;
        }
      }
      break;
      case 3:
        this.regA = (value >>> 8) & 0xFF;
        this.regF = value & 0xFF;
        return;
    }
    throw new Error("unexpected P index or prefix [" + this.prefix + ':' + p + ']');
  }

  private int readHlPtr() {
    switch (this.normalizedPrefix()) {
      case 0x00:
        return (this.regH << 8) | this.regL;
      case 0xDD:
        return this.regIX;
      case 0xFD:
        return this.regIY;
    }
    throw new Error("Unexpected prefix:" + this.prefix);
  }

  private int readReg16(final int p) {
    switch (p) {
      case 0:
        return (this.regB << 8) | this.regC;
      case 1:
        return (this.regD << 8) | this.regE;
      case 2: {
        switch (this.normalizedPrefix()) {
          case 0x00:
            return (this.regH << 8) | this.regL;
          case 0xDD:
            return this.regIX;
          case 0xFD:
            return this.regIY;
        }
      }
      break;
      case 3:
        return this.regSP;
    }
    throw new Error("Unexpected P index or prefix [" + this.prefix + ':' + p + ']');
  }

  private int readReg16_2(final int p) {
    switch (p) {
      case 0:
        return (this.regB << 8) | this.regC;
      case 1:
        return (this.regD << 8) | this.regE;
      case 2: {
        switch (this.normalizedPrefix()) {
          case 0x00:
            return (this.regH << 8) | this.regL;
          case 0xDD:
            return this.regIX;
          case 0xFD:
            return this.regIY;
        }
      }
      break;
      case 3:
        return (this.regA << 8) | this.regF;
    }
    throw new Error("Unexpected P index or prefix [" + this.prefix + ':' + p + ']');
  }

  private void writeReg8(final int ctx, final int r, final int value, final long gfxValue) {
    switch (r) {
      case 0:
        this.regB = value & 0xFF;
        if (this.gfxMode) {
          this.gfx.writeReg8ByOpcodeIndex(0, 0x00, false, gfxValue);
        }
        return;
      case 1:
        this.regC = value & 0xFF;
        if (this.gfxMode) {
          this.gfx.writeReg8ByOpcodeIndex(1, 0x00, false, gfxValue);
        }
        return;
      case 2:
        this.regD = value & 0xFF;
        if (this.gfxMode) {
          this.gfx.writeReg8ByOpcodeIndex(2, 0x00, false, gfxValue);
        }
        return;
      case 3:
        this.regE = value & 0xFF;
        if (this.gfxMode) {
          this.gfx.writeReg8ByOpcodeIndex(3, 0x00, false, gfxValue);
        }
        return;
      case 4: {
        final int pref = this.normalizedPrefix();
        if (this.cbDisplacementByte < 0) {
          switch (pref) {
            case 0x00:
              this.regH = value & 0xFF;
              break;
            case 0xDD: {
              this.regIX = (this.regIX & 0xFF) | ((value & 0xFF) << 8);
            }
            break;
            case 0xFD: {
              this.regIY = (this.regIY & 0xFF) | ((value & 0xFF) << 8);
            }
            break;
          }
        } else {
          this.regH = value & 0xFF;
        }
        if (this.gfxMode) {
          this.gfx.writeReg8ByOpcodeIndex(4, pref, this.cbDisplacementByte >= 0, gfxValue);
        }
        return;
      }
      case 5: {
        final int pref = this.normalizedPrefix();
        if (this.cbDisplacementByte < 0) {
          switch (pref) {
            case 0x00:
              this.regL = value & 0xFF;
              break;
            case 0xDD: {
              this.regIX = (this.regIX & 0xFF00) | (value & 0xFF);
            }
            break;
            case 0xFD: {
              this.regIY = (this.regIY & 0xFF00) | (value & 0xFF);
            }
            break;
          }
        } else {
          this.regL = value & 0xFF;
        }
        if (this.gfxMode) {
          this.gfx.writeReg8ByOpcodeIndex(5, pref, this.cbDisplacementByte >= 0, gfxValue);
        }
        return;
      }
      case 6: {
        switch (this.normalizedPrefix()) {
          case 0x00: {
            final int address = this.getRegisterPair(REGPAIR_HL);
            this._writemem8Gfx(ctx, address, value, gfxValue);
            return;
          }
          case 0xDD: {
            final int address = this.regIX + (byte) value;
            final int immediateAddress = this.regPC;
            final int imm = this.readInstrOrPrefix(ctx, false);
            this.spendNoMreq(ctx, immediateAddress, 2);
            this._writemem8Gfx(ctx, address, imm, this.gfxMode ? Z80Gfx.broadcastByte(imm) : 0L);
            this.setMemPtr(address);
            return;
          }
          case 0xFD: {
            final int address = this.regIY + (byte) value;
            final int immediateAddress = this.regPC;
            final int imm = this.readInstrOrPrefix(ctx, false);
            this.spendNoMreq(ctx, immediateAddress, 2);
            this._writemem8Gfx(ctx, address, imm, this.gfxMode ? Z80Gfx.broadcastByte(imm) : 0L);
            this.setMemPtr(address);
            return;
          }
        }
      }
      break;
      case 7:
        this.regA = value & 0xFF;
        if (this.gfxMode) {
          this.gfx.setRegA(gfxValue);
        }
        return;
    }
    throw new Error("unexpected P index or prefix [" + this.prefix + ':' + r + ']');
  }

  /**
   * Opcode byte of the last M1 fetch, already masked to 0–255.
   * Spec256 uses it to recognise a following graphics-table operation.
   * The value is {@code -1} until the first opcode fetch.
   *
   * @return the last opcode fetched with M1
   */
  public int getLastM1InstructionByte() {
    return this.lastM1InstructionByte;
  }

  /** Last byte fetched, whether or not the fetch was an M1 cycle. */
  public int getLastInstructionByte() {
    return this.lastInstructionByte;
  }

  /**
   * Runs one instruction, or one repetition of a block instruction, and
   * returns the T-states it consumed.
   *
   * <p>A prefixed instruction takes several internal steps. The signals are
   * sampled on the first of those steps only; the remaining prefix bytes are
   * fetched with the pins idle. {@code LDIR} and the other repeating
   * instructions return after a single repetition, so the caller invokes this
   * again while the PC still points at the instruction. {@code true} on
   * {@code signalNT} asserts the maskable interrupt for that first step.
   * The active-low encoding is applied internally.
   *
   * @param ctx value forwarded to every {@link Z80CPUBus} call
   * @param signalRESET {@code true} to assert RESET
   * @param signalNMI {@code true} to assert NMI
   * @param signalNT {@code true} to assert the maskable interrupt
   * @return T-states spent, including waits inserted by the bus and any
   * interrupt acknowledge taken in this call
   */
  public int nextInstruction(final int ctx, final boolean signalRESET, final boolean signalNMI,
                             final boolean signalNT) {
    int flag = (signalNT ? 0 : SIGNAL_IN_nINT) | (signalNMI ? 0 : SIGNAL_IN_nNMI)
        | (signalRESET ? 0 : SIGNAL_IN_nRESET) | SIGNAL_IN_nWAIT;

    int spentTstates = 0;
    while (step(ctx, flag)) {
      flag = SIGNAL_IN_ALL_INACTIVE;
      spentTstates += this.getStepTstates();
    }
    spentTstates += this.getStepTstates();
    return spentTstates;
  }

  /**
   * Advances the CPU by one machine step and clears the step T-state count
   * first.
   *
   * <p>The input mask is active low: a clear {@link #SIGNAL_IN_nINT},
   * {@link #SIGNAL_IN_nNMI}, {@link #SIGNAL_IN_nRESET} or
   * {@link #SIGNAL_IN_nWAIT} bit asserts that pin. {@code WAIT} spends one
   * T-state and does not fetch. {@code RESET} advances one reset phase and
   * spends 3 T-states. Otherwise the CPU either accepts a pending interrupt
   * or fetches the next opcode byte.
   *
   * <p>A prefix that does not finish the instruction returns {@code true},
   * and {@link #getPrefixInProcessing()} is non-zero. The caller repeats
   * {@code step} to fetch the rest. Returning {@code false} means the step
   * completed an instruction, an interrupt acknowledge, a reset phase, or an
   * idle wait. When an interrupt is accepted, its acknowledge cycles are
   * included in {@link #getStepTstates()} before the return.
   *
   * @param ctx value forwarded to every {@link Z80CPUBus} call
   * @param incomingSignals active-low input pins; {@link #SIGNAL_IN_ALL_INACTIVE} when all are released
   * @return {@code true} when a prefix is still in progress
   */
  public boolean step(final int ctx, final int incomingSignals) {
    this.nmiTrigger =
        this.nmiTrigger || isHiLoFront(this.prevInSignals, incomingSignals, SIGNAL_IN_nNMI);

    this.tiStates = 0;
    try {
      if ((incomingSignals & SIGNAL_IN_nWAIT) == 0) {
        this.tiStates++;
        return this.prefix != 0;
      }
      if ((incomingSignals & SIGNAL_IN_nRESET) == 0) {
        _reset(this.resetCycle++);
        return false;
      }

      final boolean interruptWaiting =
          this.nmiTrigger || (this.iff1 && (incomingSignals & SIGNAL_IN_nINT) == 0);
      if (this.prefix == 0 && this.stepAllowsInterruption && interruptWaiting) {
        this.stepAllowsInterruption = true;
        if (this.nmiTrigger) {
          this.nmiTrigger = false;
          this._nmi(ctx);
        } else {
          this._int(ctx);
        }
        return false;
      }

      this.internalRegLastQ = this.internalRegQ;
      this.internalRegQ = 0;
      this.stepAllowsInterruption = true;

      if (!this._step(ctx, this.readInstrOrPrefix(ctx, true), interruptWaiting)) {
        return true;
      }
      this.prefix = 0;
      if (this.stepAllowsInterruption
          && (this.nmiTrigger || (this.iff1 && (incomingSignals & SIGNAL_IN_nINT) == 0))) {
        if (this.nmiTrigger) {
          this.nmiTrigger = false;
          this._nmi(ctx);
        } else {
          this._int(ctx);
        }
      }
      return false;
    } finally {
      this.prevInSignals = incomingSignals;
    }
  }

  private boolean _step(final int ctx, final int commandByte, final boolean incommingInterrupt) {
    if (this.gfxMode && (this.prefix != 0 || commandByte != 0x77)) {
      this.gfx.disarmScreenXor();
    }
    this.lastInstructionByte = commandByte;

    switch (this.prefix) {
      case 0xDD:
      case 0xFD:
      case 0x00:
        return this.decodeUnprefixed(ctx, commandByte);
      case 0xFDCB:
      case 0xDDCB:
        return this.decodeIndexedCB(ctx, commandByte);
      case 0xCB:
        this.decodeCB(ctx, commandByte);
        return true;
      case 0xED:
        return this.decodeED(ctx, commandByte, incommingInterrupt);
      default:
        throw new Error("Illegal prefix state [0x"
            + Integer.toHexString(this.prefix).toUpperCase(Locale.ENGLISH) + ']');
    }
  }

  private boolean decodeUnprefixed(final int ctx, final int op) {
    switch (op) {
      case 0x00:
        this.doNOP();
        return true;
      case 0x01:
        this.doLDRegPairByNextWord(ctx, 0);
        return true;
      case 0x02:
        this.doLD_mBC_A(ctx);
        return true;
      case 0x03:
        this.doINCRegPair(0);
        return true;
      case 0x04:
        this.doINCReg(ctx, 0);
        return true;
      case 0x05:
        this.doDECReg(ctx, 0);
        return true;
      case 0x06:
        this.doLD_Reg_ByValue(ctx, 0);
        return true;
      case 0x07:
        this.doRLCA();
        return true;
      case 0x08:
        this.doEX_AF_AF();
        return true;
      case 0x09:
        this.doADD_HL_RegPair(0);
        return true;
      case 0x0A:
        this.doLD_A_mBC(ctx);
        return true;
      case 0x0B:
        this.doDECRegPair(0);
        return true;
      case 0x0C:
        this.doINCReg(ctx, 1);
        return true;
      case 0x0D:
        this.doDECReg(ctx, 1);
        return true;
      case 0x0E:
        this.doLD_Reg_ByValue(ctx, 1);
        return true;
      case 0x0F:
        this.doRRCA();
        return true;
      case 0x10:
        this.doDJNZ(ctx);
        return true;
      case 0x11:
        this.doLDRegPairByNextWord(ctx, 1);
        return true;
      case 0x12:
        this.doLD_mDE_A(ctx);
        return true;
      case 0x13:
        this.doINCRegPair(1);
        return true;
      case 0x14:
        this.doINCReg(ctx, 2);
        return true;
      case 0x15:
        this.doDECReg(ctx, 2);
        return true;
      case 0x16:
        this.doLD_Reg_ByValue(ctx, 2);
        return true;
      case 0x17:
        this.doRLA();
        return true;
      case 0x18:
        this.doJR(ctx);
        return true;
      case 0x19:
        this.doADD_HL_RegPair(1);
        return true;
      case 0x1A:
        this.doLD_A_mDE(ctx);
        return true;
      case 0x1B:
        this.doDECRegPair(1);
        return true;
      case 0x1C:
        this.doINCReg(ctx, 3);
        return true;
      case 0x1D:
        this.doDECReg(ctx, 3);
        return true;
      case 0x1E:
        this.doLD_Reg_ByValue(ctx, 3);
        return true;
      case 0x1F:
        this.doRRA();
        return true;
      case 0x20:
        this.doJR(ctx, 0);
        return true;
      case 0x21:
        this.doLDRegPairByNextWord(ctx, 2);
        return true;
      case 0x22:
        this.doLD_mNN_HL(ctx);
        return true;
      case 0x23:
        this.doINCRegPair(2);
        return true;
      case 0x24:
        this.doINCReg(ctx, 4);
        return true;
      case 0x25:
        this.doDECReg(ctx, 4);
        return true;
      case 0x26:
        this.doLD_Reg_ByValue(ctx, 4);
        return true;
      case 0x27:
        this.doDAA();
        return true;
      case 0x28:
        this.doJR(ctx, 1);
        return true;
      case 0x29:
        this.doADD_HL_RegPair(2);
        return true;
      case 0x2A:
        this.doLD_HL_mem(ctx);
        return true;
      case 0x2B:
        this.doDECRegPair(2);
        return true;
      case 0x2C:
        this.doINCReg(ctx, 5);
        return true;
      case 0x2D:
        this.doDECReg(ctx, 5);
        return true;
      case 0x2E:
        this.doLD_Reg_ByValue(ctx, 5);
        return true;
      case 0x2F:
        this.doCPL();
        return true;
      case 0x30:
        this.doJR(ctx, 2);
        return true;
      case 0x31:
        this.doLDRegPairByNextWord(ctx, 3);
        return true;
      case 0x32:
        this.doLD_mNN_A(ctx);
        return true;
      case 0x33:
        this.doINCRegPair(3);
        return true;
      case 0x34:
        this.doINCReg(ctx, 6);
        return true;
      case 0x35:
        this.doDECReg(ctx, 6);
        return true;
      case 0x36:
        this.doLD_Reg_ByValue(ctx, 6);
        return true;
      case 0x37:
        this.doSCF();
        return true;
      case 0x38:
        this.doJR(ctx, 3);
        return true;
      case 0x39:
        this.doADD_HL_RegPair(3);
        return true;
      case 0x3A:
        this.doLD_A_mem(ctx);
        return true;
      case 0x3B:
        this.doDECRegPair(3);
        return true;
      case 0x3C:
        this.doINCReg(ctx, 7);
        return true;
      case 0x3D:
        this.doDECReg(ctx, 7);
        return true;
      case 0x3E:
        this.doLD_Reg_ByValue(ctx, 7);
        return true;
      case 0x3F:
        this.doCCF();
        return true;
      case 0x40:
        this.doLDRegByReg(ctx, 0, 0);
        return true;
      case 0x41:
        this.doLDRegByReg(ctx, 0, 1);
        return true;
      case 0x42:
        this.doLDRegByReg(ctx, 0, 2);
        return true;
      case 0x43:
        this.doLDRegByReg(ctx, 0, 3);
        return true;
      case 0x44:
        this.doLDRegByReg(ctx, 0, 4);
        return true;
      case 0x45:
        this.doLDRegByReg(ctx, 0, 5);
        return true;
      case 0x46:
        this.doLDRegByReg(ctx, 0, 6);
        return true;
      case 0x47:
        this.doLDRegByReg(ctx, 0, 7);
        return true;
      case 0x48:
        this.doLDRegByReg(ctx, 1, 0);
        return true;
      case 0x49:
        this.doLDRegByReg(ctx, 1, 1);
        return true;
      case 0x4A:
        this.doLDRegByReg(ctx, 1, 2);
        return true;
      case 0x4B:
        this.doLDRegByReg(ctx, 1, 3);
        return true;
      case 0x4C:
        this.doLDRegByReg(ctx, 1, 4);
        return true;
      case 0x4D:
        this.doLDRegByReg(ctx, 1, 5);
        return true;
      case 0x4E:
        this.doLDRegByReg(ctx, 1, 6);
        return true;
      case 0x4F:
        this.doLDRegByReg(ctx, 1, 7);
        return true;
      case 0x50:
        this.doLDRegByReg(ctx, 2, 0);
        return true;
      case 0x51:
        this.doLDRegByReg(ctx, 2, 1);
        return true;
      case 0x52:
        this.doLDRegByReg(ctx, 2, 2);
        return true;
      case 0x53:
        this.doLDRegByReg(ctx, 2, 3);
        return true;
      case 0x54:
        this.doLDRegByReg(ctx, 2, 4);
        return true;
      case 0x55:
        this.doLDRegByReg(ctx, 2, 5);
        return true;
      case 0x56:
        this.doLDRegByReg(ctx, 2, 6);
        return true;
      case 0x57:
        this.doLDRegByReg(ctx, 2, 7);
        return true;
      case 0x58:
        this.doLDRegByReg(ctx, 3, 0);
        return true;
      case 0x59:
        this.doLDRegByReg(ctx, 3, 1);
        return true;
      case 0x5A:
        this.doLDRegByReg(ctx, 3, 2);
        return true;
      case 0x5B:
        this.doLDRegByReg(ctx, 3, 3);
        return true;
      case 0x5C:
        this.doLDRegByReg(ctx, 3, 4);
        return true;
      case 0x5D:
        this.doLDRegByReg(ctx, 3, 5);
        return true;
      case 0x5E:
        this.doLDRegByReg(ctx, 3, 6);
        return true;
      case 0x5F:
        this.doLDRegByReg(ctx, 3, 7);
        return true;
      case 0x60:
        this.doLDRegByReg(ctx, 4, 0);
        return true;
      case 0x61:
        this.doLDRegByReg(ctx, 4, 1);
        return true;
      case 0x62:
        this.doLDRegByReg(ctx, 4, 2);
        return true;
      case 0x63:
        this.doLDRegByReg(ctx, 4, 3);
        return true;
      case 0x64:
        this.doLDRegByReg(ctx, 4, 4);
        return true;
      case 0x65:
        this.doLDRegByReg(ctx, 4, 5);
        return true;
      case 0x66:
        this.doLDRegByReg(ctx, 4, 6);
        return true;
      case 0x67:
        this.doLDRegByReg(ctx, 4, 7);
        return true;
      case 0x68:
        this.doLDRegByReg(ctx, 5, 0);
        return true;
      case 0x69:
        this.doLDRegByReg(ctx, 5, 1);
        return true;
      case 0x6A:
        this.doLDRegByReg(ctx, 5, 2);
        return true;
      case 0x6B:
        this.doLDRegByReg(ctx, 5, 3);
        return true;
      case 0x6C:
        this.doLDRegByReg(ctx, 5, 4);
        return true;
      case 0x6D:
        this.doLDRegByReg(ctx, 5, 5);
        return true;
      case 0x6E:
        this.doLDRegByReg(ctx, 5, 6);
        return true;
      case 0x6F:
        this.doLDRegByReg(ctx, 5, 7);
        return true;
      case 0x70:
        this.doLDRegByReg(ctx, 6, 0);
        return true;
      case 0x71:
        this.doLDRegByReg(ctx, 6, 1);
        return true;
      case 0x72:
        this.doLDRegByReg(ctx, 6, 2);
        return true;
      case 0x73:
        this.doLDRegByReg(ctx, 6, 3);
        return true;
      case 0x74:
        this.doLDRegByReg(ctx, 6, 4);
        return true;
      case 0x75:
        this.doLDRegByReg(ctx, 6, 5);
        return true;
      case 0x76:
        this.doHalt();
        return true;
      case 0x77:
        this.doLDRegByReg(ctx, 6, 7);
        return true;
      case 0x78:
        this.doLDRegByReg(ctx, 7, 0);
        return true;
      case 0x79:
        this.doLDRegByReg(ctx, 7, 1);
        return true;
      case 0x7A:
        this.doLDRegByReg(ctx, 7, 2);
        return true;
      case 0x7B:
        this.doLDRegByReg(ctx, 7, 3);
        return true;
      case 0x7C:
        this.doLDRegByReg(ctx, 7, 4);
        return true;
      case 0x7D:
        this.doLDRegByReg(ctx, 7, 5);
        return true;
      case 0x7E:
        this.doLDRegByReg(ctx, 7, 6);
        return true;
      case 0x7F:
        this.doLDRegByReg(ctx, 7, 7);
        return true;
      case 0x80:
        this.doALU_A_Reg(ctx, 0, 0);
        return true;
      case 0x81:
        this.doALU_A_Reg(ctx, 0, 1);
        return true;
      case 0x82:
        this.doALU_A_Reg(ctx, 0, 2);
        return true;
      case 0x83:
        this.doALU_A_Reg(ctx, 0, 3);
        return true;
      case 0x84:
        this.doALU_A_Reg(ctx, 0, 4);
        return true;
      case 0x85:
        this.doALU_A_Reg(ctx, 0, 5);
        return true;
      case 0x86:
        this.doALU_A_Reg(ctx, 0, 6);
        return true;
      case 0x87:
        this.doALU_A_Reg(ctx, 0, 7);
        return true;
      case 0x88:
        this.doALU_A_Reg(ctx, 1, 0);
        return true;
      case 0x89:
        this.doALU_A_Reg(ctx, 1, 1);
        return true;
      case 0x8A:
        this.doALU_A_Reg(ctx, 1, 2);
        return true;
      case 0x8B:
        this.doALU_A_Reg(ctx, 1, 3);
        return true;
      case 0x8C:
        this.doALU_A_Reg(ctx, 1, 4);
        return true;
      case 0x8D:
        this.doALU_A_Reg(ctx, 1, 5);
        return true;
      case 0x8E:
        this.doALU_A_Reg(ctx, 1, 6);
        return true;
      case 0x8F:
        this.doALU_A_Reg(ctx, 1, 7);
        return true;
      case 0x90:
        this.doALU_A_Reg(ctx, 2, 0);
        return true;
      case 0x91:
        this.doALU_A_Reg(ctx, 2, 1);
        return true;
      case 0x92:
        this.doALU_A_Reg(ctx, 2, 2);
        return true;
      case 0x93:
        this.doALU_A_Reg(ctx, 2, 3);
        return true;
      case 0x94:
        this.doALU_A_Reg(ctx, 2, 4);
        return true;
      case 0x95:
        this.doALU_A_Reg(ctx, 2, 5);
        return true;
      case 0x96:
        this.doALU_A_Reg(ctx, 2, 6);
        return true;
      case 0x97:
        this.doALU_A_Reg(ctx, 2, 7);
        return true;
      case 0x98:
        this.doALU_A_Reg(ctx, 3, 0);
        return true;
      case 0x99:
        this.doALU_A_Reg(ctx, 3, 1);
        return true;
      case 0x9A:
        this.doALU_A_Reg(ctx, 3, 2);
        return true;
      case 0x9B:
        this.doALU_A_Reg(ctx, 3, 3);
        return true;
      case 0x9C:
        this.doALU_A_Reg(ctx, 3, 4);
        return true;
      case 0x9D:
        this.doALU_A_Reg(ctx, 3, 5);
        return true;
      case 0x9E:
        this.doALU_A_Reg(ctx, 3, 6);
        return true;
      case 0x9F:
        this.doALU_A_Reg(ctx, 3, 7);
        return true;
      case 0xA0:
        this.doALU_A_Reg(ctx, 4, 0);
        return true;
      case 0xA1:
        this.doALU_A_Reg(ctx, 4, 1);
        return true;
      case 0xA2:
        this.doALU_A_Reg(ctx, 4, 2);
        return true;
      case 0xA3:
        this.doALU_A_Reg(ctx, 4, 3);
        return true;
      case 0xA4:
        this.doALU_A_Reg(ctx, 4, 4);
        return true;
      case 0xA5:
        this.doALU_A_Reg(ctx, 4, 5);
        return true;
      case 0xA6:
        this.doALU_A_Reg(ctx, 4, 6);
        return true;
      case 0xA7:
        this.doALU_A_Reg(ctx, 4, 7);
        return true;
      case 0xA8:
        this.doALU_A_Reg(ctx, 5, 0);
        return true;
      case 0xA9:
        this.doALU_A_Reg(ctx, 5, 1);
        return true;
      case 0xAA:
        this.doALU_A_Reg(ctx, 5, 2);
        return true;
      case 0xAB:
        this.doALU_A_Reg(ctx, 5, 3);
        return true;
      case 0xAC:
        this.doALU_A_Reg(ctx, 5, 4);
        return true;
      case 0xAD:
        this.doALU_A_Reg(ctx, 5, 5);
        return true;
      case 0xAE:
        this.doALU_A_Reg(ctx, 5, 6);
        return true;
      case 0xAF:
        this.doALU_A_Reg(ctx, 5, 7);
        return true;
      case 0xB0:
        this.doALU_A_Reg(ctx, 6, 0);
        return true;
      case 0xB1:
        this.doALU_A_Reg(ctx, 6, 1);
        return true;
      case 0xB2:
        this.doALU_A_Reg(ctx, 6, 2);
        return true;
      case 0xB3:
        this.doALU_A_Reg(ctx, 6, 3);
        return true;
      case 0xB4:
        this.doALU_A_Reg(ctx, 6, 4);
        return true;
      case 0xB5:
        this.doALU_A_Reg(ctx, 6, 5);
        return true;
      case 0xB6:
        this.doALU_A_Reg(ctx, 6, 6);
        return true;
      case 0xB7:
        this.doALU_A_Reg(ctx, 6, 7);
        return true;
      case 0xB8:
        this.doALU_A_Reg(ctx, 7, 0);
        return true;
      case 0xB9:
        this.doALU_A_Reg(ctx, 7, 1);
        return true;
      case 0xBA:
        this.doALU_A_Reg(ctx, 7, 2);
        return true;
      case 0xBB:
        this.doALU_A_Reg(ctx, 7, 3);
        return true;
      case 0xBC:
        this.doALU_A_Reg(ctx, 7, 4);
        return true;
      case 0xBD:
        this.doALU_A_Reg(ctx, 7, 5);
        return true;
      case 0xBE:
        this.doALU_A_Reg(ctx, 7, 6);
        return true;
      case 0xBF:
        this.doALU_A_Reg(ctx, 7, 7);
        return true;
      case 0xC0:
        this.doRETByFlag(ctx, 0);
        return true;
      case 0xC1:
        this.doPOPRegPair(ctx, 0);
        return true;
      case 0xC2:
        this.doJP_cc(ctx, 0);
        return true;
      case 0xC3:
        this.doJP(ctx);
        return true;
      case 0xC4:
        this.doCALL(ctx, 0);
        return true;
      case 0xC5:
        this.doPUSH(ctx, 0);
        return true;
      case 0xC6:
        this.doALU_A_n(ctx, 0);
        return true;
      case 0xC7:
        this.doRST(ctx, 0);
        return true;
      case 0xC8:
        this.doRETByFlag(ctx, 1);
        return true;
      case 0xC9:
        this.doRET(ctx);
        return true;
      case 0xCA:
        this.doJP_cc(ctx, 1);
        return true;
      case 0xCB:
        this.prefix = (this.prefix << 8) | 0xCB;
        this.cbDisplacementByte = -1;
        return false;
      case 0xCC:
        this.doCALL(ctx, 1);
        return true;
      case 0xCD:
        this.doCALL(ctx);
        return true;
      case 0xCE:
        this.doALU_A_n(ctx, 1);
        return true;
      case 0xCF:
        this.doRST(ctx, 8);
        return true;
      case 0xD0:
        this.doRETByFlag(ctx, 2);
        return true;
      case 0xD1:
        this.doPOPRegPair(ctx, 1);
        return true;
      case 0xD2:
        this.doJP_cc(ctx, 2);
        return true;
      case 0xD3:
        this.doOUTnA(ctx);
        return true;
      case 0xD4:
        this.doCALL(ctx, 2);
        return true;
      case 0xD5:
        this.doPUSH(ctx, 1);
        return true;
      case 0xD6:
        this.doALU_A_n(ctx, 2);
        return true;
      case 0xD7:
        this.doRST(ctx, 16);
        return true;
      case 0xD8:
        this.doRETByFlag(ctx, 3);
        return true;
      case 0xD9:
        this.doEXX();
        return true;
      case 0xDA:
        this.doJP_cc(ctx, 3);
        return true;
      case 0xDB:
        this.doIN_A_n(ctx);
        return true;
      case 0xDC:
        this.doCALL(ctx, 3);
        return true;
      case 0xDD:
        this.prefix = 0xDD;
        return false;
      case 0xDE:
        this.doALU_A_n(ctx, 3);
        return true;
      case 0xDF:
        this.doRST(ctx, 24);
        return true;
      case 0xE0:
        this.doRETByFlag(ctx, 4);
        return true;
      case 0xE1:
        this.doPOPRegPair(ctx, 2);
        return true;
      case 0xE2:
        this.doJP_cc(ctx, 4);
        return true;
      case 0xE3:
        this.doEX_mSP_HL(ctx);
        return true;
      case 0xE4:
        this.doCALL(ctx, 4);
        return true;
      case 0xE5:
        this.doPUSH(ctx, 2);
        return true;
      case 0xE6:
        this.doALU_A_n(ctx, 4);
        return true;
      case 0xE7:
        this.doRST(ctx, 32);
        return true;
      case 0xE8:
        this.doRETByFlag(ctx, 5);
        return true;
      case 0xE9:
        this.doJP_HL(ctx);
        return true;
      case 0xEA:
        this.doJP_cc(ctx, 5);
        return true;
      case 0xEB:
        this.doEX_DE_HL();
        return true;
      case 0xEC:
        this.doCALL(ctx, 5);
        return true;
      case 0xED:
        this.prefix = 0xED;
        return false;
      case 0xEE:
        this.doALU_A_n(ctx, 5);
        return true;
      case 0xEF:
        this.doRST(ctx, 40);
        return true;
      case 0xF0:
        this.doRETByFlag(ctx, 6);
        return true;
      case 0xF1:
        this.doPOPRegPair(ctx, 3);
        return true;
      case 0xF2:
        this.doJP_cc(ctx, 6);
        return true;
      case 0xF3:
        this.doDI();
        return true;
      case 0xF4:
        this.doCALL(ctx, 6);
        return true;
      case 0xF5:
        this.doPUSH(ctx, 3);
        return true;
      case 0xF6:
        this.doALU_A_n(ctx, 6);
        return true;
      case 0xF7:
        this.doRST(ctx, 48);
        return true;
      case 0xF8:
        this.doRETByFlag(ctx, 7);
        return true;
      case 0xF9:
        this.doLD_SP_HL(ctx);
        return true;
      case 0xFA:
        this.doJP_cc(ctx, 7);
        return true;
      case 0xFB:
        this.doEI();
        return true;
      case 0xFC:
        this.doCALL(ctx, 7);
        return true;
      case 0xFD:
        this.prefix = 0xFD;
        return false;
      case 0xFE:
        this.doALU_A_n(ctx, 7);
        return true;
      case 0xFF:
        this.doRST(ctx, 56);
        return true;
      default:
        throw new Error("Unexpected opcode");
    }
  }

  private void decodeCB(final int ctx, final int op) {
    switch (op) {
      case 0x00:
        this.doRollShift(ctx, 0, 0);
        break;
      case 0x01:
        this.doRollShift(ctx, 0, 1);
        break;
      case 0x02:
        this.doRollShift(ctx, 0, 2);
        break;
      case 0x03:
        this.doRollShift(ctx, 0, 3);
        break;
      case 0x04:
        this.doRollShift(ctx, 0, 4);
        break;
      case 0x05:
        this.doRollShift(ctx, 0, 5);
        break;
      case 0x06:
        this.doRollShift(ctx, 0, 6);
        break;
      case 0x07:
        this.doRollShift(ctx, 0, 7);
        break;
      case 0x08:
        this.doRollShift(ctx, 1, 0);
        break;
      case 0x09:
        this.doRollShift(ctx, 1, 1);
        break;
      case 0x0A:
        this.doRollShift(ctx, 1, 2);
        break;
      case 0x0B:
        this.doRollShift(ctx, 1, 3);
        break;
      case 0x0C:
        this.doRollShift(ctx, 1, 4);
        break;
      case 0x0D:
        this.doRollShift(ctx, 1, 5);
        break;
      case 0x0E:
        this.doRollShift(ctx, 1, 6);
        break;
      case 0x0F:
        this.doRollShift(ctx, 1, 7);
        break;
      case 0x10:
        this.doRollShift(ctx, 2, 0);
        break;
      case 0x11:
        this.doRollShift(ctx, 2, 1);
        break;
      case 0x12:
        this.doRollShift(ctx, 2, 2);
        break;
      case 0x13:
        this.doRollShift(ctx, 2, 3);
        break;
      case 0x14:
        this.doRollShift(ctx, 2, 4);
        break;
      case 0x15:
        this.doRollShift(ctx, 2, 5);
        break;
      case 0x16:
        this.doRollShift(ctx, 2, 6);
        break;
      case 0x17:
        this.doRollShift(ctx, 2, 7);
        break;
      case 0x18:
        this.doRollShift(ctx, 3, 0);
        break;
      case 0x19:
        this.doRollShift(ctx, 3, 1);
        break;
      case 0x1A:
        this.doRollShift(ctx, 3, 2);
        break;
      case 0x1B:
        this.doRollShift(ctx, 3, 3);
        break;
      case 0x1C:
        this.doRollShift(ctx, 3, 4);
        break;
      case 0x1D:
        this.doRollShift(ctx, 3, 5);
        break;
      case 0x1E:
        this.doRollShift(ctx, 3, 6);
        break;
      case 0x1F:
        this.doRollShift(ctx, 3, 7);
        break;
      case 0x20:
        this.doRollShift(ctx, 4, 0);
        break;
      case 0x21:
        this.doRollShift(ctx, 4, 1);
        break;
      case 0x22:
        this.doRollShift(ctx, 4, 2);
        break;
      case 0x23:
        this.doRollShift(ctx, 4, 3);
        break;
      case 0x24:
        this.doRollShift(ctx, 4, 4);
        break;
      case 0x25:
        this.doRollShift(ctx, 4, 5);
        break;
      case 0x26:
        this.doRollShift(ctx, 4, 6);
        break;
      case 0x27:
        this.doRollShift(ctx, 4, 7);
        break;
      case 0x28:
        this.doRollShift(ctx, 5, 0);
        break;
      case 0x29:
        this.doRollShift(ctx, 5, 1);
        break;
      case 0x2A:
        this.doRollShift(ctx, 5, 2);
        break;
      case 0x2B:
        this.doRollShift(ctx, 5, 3);
        break;
      case 0x2C:
        this.doRollShift(ctx, 5, 4);
        break;
      case 0x2D:
        this.doRollShift(ctx, 5, 5);
        break;
      case 0x2E:
        this.doRollShift(ctx, 5, 6);
        break;
      case 0x2F:
        this.doRollShift(ctx, 5, 7);
        break;
      case 0x30:
        this.doRollShift(ctx, 6, 0);
        break;
      case 0x31:
        this.doRollShift(ctx, 6, 1);
        break;
      case 0x32:
        this.doRollShift(ctx, 6, 2);
        break;
      case 0x33:
        this.doRollShift(ctx, 6, 3);
        break;
      case 0x34:
        this.doRollShift(ctx, 6, 4);
        break;
      case 0x35:
        this.doRollShift(ctx, 6, 5);
        break;
      case 0x36:
        this.doRollShift(ctx, 6, 6);
        break;
      case 0x37:
        this.doRollShift(ctx, 6, 7);
        break;
      case 0x38:
        this.doRollShift(ctx, 7, 0);
        break;
      case 0x39:
        this.doRollShift(ctx, 7, 1);
        break;
      case 0x3A:
        this.doRollShift(ctx, 7, 2);
        break;
      case 0x3B:
        this.doRollShift(ctx, 7, 3);
        break;
      case 0x3C:
        this.doRollShift(ctx, 7, 4);
        break;
      case 0x3D:
        this.doRollShift(ctx, 7, 5);
        break;
      case 0x3E:
        this.doRollShift(ctx, 7, 6);
        break;
      case 0x3F:
        this.doRollShift(ctx, 7, 7);
        break;
      case 0x40:
        this.doBIT(ctx, 0, 0);
        break;
      case 0x41:
        this.doBIT(ctx, 0, 1);
        break;
      case 0x42:
        this.doBIT(ctx, 0, 2);
        break;
      case 0x43:
        this.doBIT(ctx, 0, 3);
        break;
      case 0x44:
        this.doBIT(ctx, 0, 4);
        break;
      case 0x45:
        this.doBIT(ctx, 0, 5);
        break;
      case 0x46:
        this.doBIT(ctx, 0, 6);
        break;
      case 0x47:
        this.doBIT(ctx, 0, 7);
        break;
      case 0x48:
        this.doBIT(ctx, 1, 0);
        break;
      case 0x49:
        this.doBIT(ctx, 1, 1);
        break;
      case 0x4A:
        this.doBIT(ctx, 1, 2);
        break;
      case 0x4B:
        this.doBIT(ctx, 1, 3);
        break;
      case 0x4C:
        this.doBIT(ctx, 1, 4);
        break;
      case 0x4D:
        this.doBIT(ctx, 1, 5);
        break;
      case 0x4E:
        this.doBIT(ctx, 1, 6);
        break;
      case 0x4F:
        this.doBIT(ctx, 1, 7);
        break;
      case 0x50:
        this.doBIT(ctx, 2, 0);
        break;
      case 0x51:
        this.doBIT(ctx, 2, 1);
        break;
      case 0x52:
        this.doBIT(ctx, 2, 2);
        break;
      case 0x53:
        this.doBIT(ctx, 2, 3);
        break;
      case 0x54:
        this.doBIT(ctx, 2, 4);
        break;
      case 0x55:
        this.doBIT(ctx, 2, 5);
        break;
      case 0x56:
        this.doBIT(ctx, 2, 6);
        break;
      case 0x57:
        this.doBIT(ctx, 2, 7);
        break;
      case 0x58:
        this.doBIT(ctx, 3, 0);
        break;
      case 0x59:
        this.doBIT(ctx, 3, 1);
        break;
      case 0x5A:
        this.doBIT(ctx, 3, 2);
        break;
      case 0x5B:
        this.doBIT(ctx, 3, 3);
        break;
      case 0x5C:
        this.doBIT(ctx, 3, 4);
        break;
      case 0x5D:
        this.doBIT(ctx, 3, 5);
        break;
      case 0x5E:
        this.doBIT(ctx, 3, 6);
        break;
      case 0x5F:
        this.doBIT(ctx, 3, 7);
        break;
      case 0x60:
        this.doBIT(ctx, 4, 0);
        break;
      case 0x61:
        this.doBIT(ctx, 4, 1);
        break;
      case 0x62:
        this.doBIT(ctx, 4, 2);
        break;
      case 0x63:
        this.doBIT(ctx, 4, 3);
        break;
      case 0x64:
        this.doBIT(ctx, 4, 4);
        break;
      case 0x65:
        this.doBIT(ctx, 4, 5);
        break;
      case 0x66:
        this.doBIT(ctx, 4, 6);
        break;
      case 0x67:
        this.doBIT(ctx, 4, 7);
        break;
      case 0x68:
        this.doBIT(ctx, 5, 0);
        break;
      case 0x69:
        this.doBIT(ctx, 5, 1);
        break;
      case 0x6A:
        this.doBIT(ctx, 5, 2);
        break;
      case 0x6B:
        this.doBIT(ctx, 5, 3);
        break;
      case 0x6C:
        this.doBIT(ctx, 5, 4);
        break;
      case 0x6D:
        this.doBIT(ctx, 5, 5);
        break;
      case 0x6E:
        this.doBIT(ctx, 5, 6);
        break;
      case 0x6F:
        this.doBIT(ctx, 5, 7);
        break;
      case 0x70:
        this.doBIT(ctx, 6, 0);
        break;
      case 0x71:
        this.doBIT(ctx, 6, 1);
        break;
      case 0x72:
        this.doBIT(ctx, 6, 2);
        break;
      case 0x73:
        this.doBIT(ctx, 6, 3);
        break;
      case 0x74:
        this.doBIT(ctx, 6, 4);
        break;
      case 0x75:
        this.doBIT(ctx, 6, 5);
        break;
      case 0x76:
        this.doBIT(ctx, 6, 6);
        break;
      case 0x77:
        this.doBIT(ctx, 6, 7);
        break;
      case 0x78:
        this.doBIT(ctx, 7, 0);
        break;
      case 0x79:
        this.doBIT(ctx, 7, 1);
        break;
      case 0x7A:
        this.doBIT(ctx, 7, 2);
        break;
      case 0x7B:
        this.doBIT(ctx, 7, 3);
        break;
      case 0x7C:
        this.doBIT(ctx, 7, 4);
        break;
      case 0x7D:
        this.doBIT(ctx, 7, 5);
        break;
      case 0x7E:
        this.doBIT(ctx, 7, 6);
        break;
      case 0x7F:
        this.doBIT(ctx, 7, 7);
        break;
      case 0x80:
        this.doRES(ctx, 0, 0);
        break;
      case 0x81:
        this.doRES(ctx, 0, 1);
        break;
      case 0x82:
        this.doRES(ctx, 0, 2);
        break;
      case 0x83:
        this.doRES(ctx, 0, 3);
        break;
      case 0x84:
        this.doRES(ctx, 0, 4);
        break;
      case 0x85:
        this.doRES(ctx, 0, 5);
        break;
      case 0x86:
        this.doRES(ctx, 0, 6);
        break;
      case 0x87:
        this.doRES(ctx, 0, 7);
        break;
      case 0x88:
        this.doRES(ctx, 1, 0);
        break;
      case 0x89:
        this.doRES(ctx, 1, 1);
        break;
      case 0x8A:
        this.doRES(ctx, 1, 2);
        break;
      case 0x8B:
        this.doRES(ctx, 1, 3);
        break;
      case 0x8C:
        this.doRES(ctx, 1, 4);
        break;
      case 0x8D:
        this.doRES(ctx, 1, 5);
        break;
      case 0x8E:
        this.doRES(ctx, 1, 6);
        break;
      case 0x8F:
        this.doRES(ctx, 1, 7);
        break;
      case 0x90:
        this.doRES(ctx, 2, 0);
        break;
      case 0x91:
        this.doRES(ctx, 2, 1);
        break;
      case 0x92:
        this.doRES(ctx, 2, 2);
        break;
      case 0x93:
        this.doRES(ctx, 2, 3);
        break;
      case 0x94:
        this.doRES(ctx, 2, 4);
        break;
      case 0x95:
        this.doRES(ctx, 2, 5);
        break;
      case 0x96:
        this.doRES(ctx, 2, 6);
        break;
      case 0x97:
        this.doRES(ctx, 2, 7);
        break;
      case 0x98:
        this.doRES(ctx, 3, 0);
        break;
      case 0x99:
        this.doRES(ctx, 3, 1);
        break;
      case 0x9A:
        this.doRES(ctx, 3, 2);
        break;
      case 0x9B:
        this.doRES(ctx, 3, 3);
        break;
      case 0x9C:
        this.doRES(ctx, 3, 4);
        break;
      case 0x9D:
        this.doRES(ctx, 3, 5);
        break;
      case 0x9E:
        this.doRES(ctx, 3, 6);
        break;
      case 0x9F:
        this.doRES(ctx, 3, 7);
        break;
      case 0xA0:
        this.doRES(ctx, 4, 0);
        break;
      case 0xA1:
        this.doRES(ctx, 4, 1);
        break;
      case 0xA2:
        this.doRES(ctx, 4, 2);
        break;
      case 0xA3:
        this.doRES(ctx, 4, 3);
        break;
      case 0xA4:
        this.doRES(ctx, 4, 4);
        break;
      case 0xA5:
        this.doRES(ctx, 4, 5);
        break;
      case 0xA6:
        this.doRES(ctx, 4, 6);
        break;
      case 0xA7:
        this.doRES(ctx, 4, 7);
        break;
      case 0xA8:
        this.doRES(ctx, 5, 0);
        break;
      case 0xA9:
        this.doRES(ctx, 5, 1);
        break;
      case 0xAA:
        this.doRES(ctx, 5, 2);
        break;
      case 0xAB:
        this.doRES(ctx, 5, 3);
        break;
      case 0xAC:
        this.doRES(ctx, 5, 4);
        break;
      case 0xAD:
        this.doRES(ctx, 5, 5);
        break;
      case 0xAE:
        this.doRES(ctx, 5, 6);
        break;
      case 0xAF:
        this.doRES(ctx, 5, 7);
        break;
      case 0xB0:
        this.doRES(ctx, 6, 0);
        break;
      case 0xB1:
        this.doRES(ctx, 6, 1);
        break;
      case 0xB2:
        this.doRES(ctx, 6, 2);
        break;
      case 0xB3:
        this.doRES(ctx, 6, 3);
        break;
      case 0xB4:
        this.doRES(ctx, 6, 4);
        break;
      case 0xB5:
        this.doRES(ctx, 6, 5);
        break;
      case 0xB6:
        this.doRES(ctx, 6, 6);
        break;
      case 0xB7:
        this.doRES(ctx, 6, 7);
        break;
      case 0xB8:
        this.doRES(ctx, 7, 0);
        break;
      case 0xB9:
        this.doRES(ctx, 7, 1);
        break;
      case 0xBA:
        this.doRES(ctx, 7, 2);
        break;
      case 0xBB:
        this.doRES(ctx, 7, 3);
        break;
      case 0xBC:
        this.doRES(ctx, 7, 4);
        break;
      case 0xBD:
        this.doRES(ctx, 7, 5);
        break;
      case 0xBE:
        this.doRES(ctx, 7, 6);
        break;
      case 0xBF:
        this.doRES(ctx, 7, 7);
        break;
      case 0xC0:
        this.doSET(ctx, 0, 0);
        break;
      case 0xC1:
        this.doSET(ctx, 0, 1);
        break;
      case 0xC2:
        this.doSET(ctx, 0, 2);
        break;
      case 0xC3:
        this.doSET(ctx, 0, 3);
        break;
      case 0xC4:
        this.doSET(ctx, 0, 4);
        break;
      case 0xC5:
        this.doSET(ctx, 0, 5);
        break;
      case 0xC6:
        this.doSET(ctx, 0, 6);
        break;
      case 0xC7:
        this.doSET(ctx, 0, 7);
        break;
      case 0xC8:
        this.doSET(ctx, 1, 0);
        break;
      case 0xC9:
        this.doSET(ctx, 1, 1);
        break;
      case 0xCA:
        this.doSET(ctx, 1, 2);
        break;
      case 0xCB:
        this.doSET(ctx, 1, 3);
        break;
      case 0xCC:
        this.doSET(ctx, 1, 4);
        break;
      case 0xCD:
        this.doSET(ctx, 1, 5);
        break;
      case 0xCE:
        this.doSET(ctx, 1, 6);
        break;
      case 0xCF:
        this.doSET(ctx, 1, 7);
        break;
      case 0xD0:
        this.doSET(ctx, 2, 0);
        break;
      case 0xD1:
        this.doSET(ctx, 2, 1);
        break;
      case 0xD2:
        this.doSET(ctx, 2, 2);
        break;
      case 0xD3:
        this.doSET(ctx, 2, 3);
        break;
      case 0xD4:
        this.doSET(ctx, 2, 4);
        break;
      case 0xD5:
        this.doSET(ctx, 2, 5);
        break;
      case 0xD6:
        this.doSET(ctx, 2, 6);
        break;
      case 0xD7:
        this.doSET(ctx, 2, 7);
        break;
      case 0xD8:
        this.doSET(ctx, 3, 0);
        break;
      case 0xD9:
        this.doSET(ctx, 3, 1);
        break;
      case 0xDA:
        this.doSET(ctx, 3, 2);
        break;
      case 0xDB:
        this.doSET(ctx, 3, 3);
        break;
      case 0xDC:
        this.doSET(ctx, 3, 4);
        break;
      case 0xDD:
        this.doSET(ctx, 3, 5);
        break;
      case 0xDE:
        this.doSET(ctx, 3, 6);
        break;
      case 0xDF:
        this.doSET(ctx, 3, 7);
        break;
      case 0xE0:
        this.doSET(ctx, 4, 0);
        break;
      case 0xE1:
        this.doSET(ctx, 4, 1);
        break;
      case 0xE2:
        this.doSET(ctx, 4, 2);
        break;
      case 0xE3:
        this.doSET(ctx, 4, 3);
        break;
      case 0xE4:
        this.doSET(ctx, 4, 4);
        break;
      case 0xE5:
        this.doSET(ctx, 4, 5);
        break;
      case 0xE6:
        this.doSET(ctx, 4, 6);
        break;
      case 0xE7:
        this.doSET(ctx, 4, 7);
        break;
      case 0xE8:
        this.doSET(ctx, 5, 0);
        break;
      case 0xE9:
        this.doSET(ctx, 5, 1);
        break;
      case 0xEA:
        this.doSET(ctx, 5, 2);
        break;
      case 0xEB:
        this.doSET(ctx, 5, 3);
        break;
      case 0xEC:
        this.doSET(ctx, 5, 4);
        break;
      case 0xED:
        this.doSET(ctx, 5, 5);
        break;
      case 0xEE:
        this.doSET(ctx, 5, 6);
        break;
      case 0xEF:
        this.doSET(ctx, 5, 7);
        break;
      case 0xF0:
        this.doSET(ctx, 6, 0);
        break;
      case 0xF1:
        this.doSET(ctx, 6, 1);
        break;
      case 0xF2:
        this.doSET(ctx, 6, 2);
        break;
      case 0xF3:
        this.doSET(ctx, 6, 3);
        break;
      case 0xF4:
        this.doSET(ctx, 6, 4);
        break;
      case 0xF5:
        this.doSET(ctx, 6, 5);
        break;
      case 0xF6:
        this.doSET(ctx, 6, 6);
        break;
      case 0xF7:
        this.doSET(ctx, 6, 7);
        break;
      case 0xF8:
        this.doSET(ctx, 7, 0);
        break;
      case 0xF9:
        this.doSET(ctx, 7, 1);
        break;
      case 0xFA:
        this.doSET(ctx, 7, 2);
        break;
      case 0xFB:
        this.doSET(ctx, 7, 3);
        break;
      case 0xFC:
        this.doSET(ctx, 7, 4);
        break;
      case 0xFD:
        this.doSET(ctx, 7, 5);
        break;
      case 0xFE:
        this.doSET(ctx, 7, 6);
        break;
      case 0xFF:
        this.doSET(ctx, 7, 7);
        break;
      default:
        throw new Error("Unexpected CB opcode");
    }
    this.prefix = 0;
  }

  private boolean decodeED(final int ctx, final int op, final boolean incomingInterrupt) {
    this.prefix = 0;

    switch (op) {
      case 0x40:
        this.doIN_C(ctx, 0);
        return true;
      case 0x41:
        this.doOUT_C(ctx, 0);
        return true;
      case 0x42:
        this.doSBC_HL_RegPair(0);
        return true;
      case 0x43:
        this.doLD_mNN_RegP(ctx, 0);
        return true;
      case 0x44:
        this.doNEG();
        return true;
      case 0x45:
        this.doRETN(ctx);
        return true;
      case 0x46:
        this.doIM(0);
        return true;
      case 0x47:
        this.doLD_I_A();
        return true;
      case 0x48:
        this.doIN_C(ctx, 1);
        return true;
      case 0x49:
        this.doOUT_C(ctx, 1);
        return true;
      case 0x4A:
        this.doADC_HL_RegPair(0);
        return true;
      case 0x4B:
        this.doLD_RegP_mNN(ctx, 0);
        return true;
      case 0x4C:
        this.doNEG();
        return true;
      case 0x4D:
        this.doRETI(ctx);
        return true;
      case 0x4E:
        this.doIM(1);
        return true;
      case 0x4F:
        this.doLD_R_A();
        return true;
      case 0x50:
        this.doIN_C(ctx, 2);
        return true;
      case 0x51:
        this.doOUT_C(ctx, 2);
        return true;
      case 0x52:
        this.doSBC_HL_RegPair(1);
        return true;
      case 0x53:
        this.doLD_mNN_RegP(ctx, 1);
        return true;
      case 0x54:
        this.doNEG();
        return true;
      case 0x55:
        this.doRETN(ctx);
        return true;
      case 0x56:
        this.doIM(2);
        return true;
      case 0x57:
        this.doLD_A_I(incomingInterrupt);
        return true;
      case 0x58:
        this.doIN_C(ctx, 3);
        return true;
      case 0x59:
        this.doOUT_C(ctx, 3);
        return true;
      case 0x5A:
        this.doADC_HL_RegPair(1);
        return true;
      case 0x5B:
        this.doLD_RegP_mNN(ctx, 1);
        return true;
      case 0x5C:
        this.doNEG();
        return true;
      case 0x5D:
        this.doRETN(ctx);
        return true;
      case 0x5E:
        this.doIM(3);
        return true;
      case 0x5F:
        this.doLD_A_R(incomingInterrupt);
        return true;
      case 0x60:
        this.doIN_C(ctx, 4);
        return true;
      case 0x61:
        this.doOUT_C(ctx, 4);
        return true;
      case 0x62:
        this.doSBC_HL_RegPair(2);
        return true;
      case 0x63:
        this.doLD_mNN_RegP(ctx, 2);
        return true;
      case 0x64:
        this.doNEG();
        return true;
      case 0x65:
        this.doRETN(ctx);
        return true;
      case 0x66:
        this.doIM(4);
        return true;
      case 0x67:
        this.doRRD(ctx);
        return true;
      case 0x68:
        this.doIN_C(ctx, 5);
        return true;
      case 0x69:
        this.doOUT_C(ctx, 5);
        return true;
      case 0x6A:
        this.doADC_HL_RegPair(2);
        return true;
      case 0x6B:
        this.doLD_RegP_mNN(ctx, 2);
        return true;
      case 0x6C:
        this.doNEG();
        return true;
      case 0x6D:
        this.doRETN(ctx);
        return true;
      case 0x6E:
        this.doIM(5);
        return true;
      case 0x6F:
        this.doRLD(ctx);
        return true;
      case 0x70:
        this.doIN_C(ctx);
        return true;
      case 0x71:
        this.doOUT_C(ctx);
        return true;
      case 0x72:
        this.doSBC_HL_RegPair(3);
        return true;
      case 0x73:
        this.doLD_mNN_RegP(ctx, 3);
        return true;
      case 0x74:
        this.doNEG();
        return true;
      case 0x75:
        this.doRETN(ctx);
        return true;
      case 0x76:
        this.doIM(6);
        return true;
      case 0x77:
        this.doNOP();
        return true;
      case 0x78:
        this.doIN_C(ctx, 7);
        return true;
      case 0x79:
        this.doOUT_C(ctx, 7);
        return true;
      case 0x7A:
        this.doADC_HL_RegPair(3);
        return true;
      case 0x7B:
        this.doLD_RegP_mNN(ctx, 3);
        return true;
      case 0x7C:
        this.doNEG();
        return true;
      case 0x7D:
        this.doRETN(ctx);
        return true;
      case 0x7E:
        this.doIM(7);
        return true;
      case 0x7F:
        this.doNOP();
        return true;
      case 0xA0:
        this.doBLI(ctx, 4, 0, incomingInterrupt);
        return true;
      case 0xA1:
        this.doBLI(ctx, 4, 1, incomingInterrupt);
        return true;
      case 0xA2:
        this.doBLI(ctx, 4, 2, incomingInterrupt);
        return true;
      case 0xA3:
        this.doBLI(ctx, 4, 3, incomingInterrupt);
        return true;
      case 0xA8:
        this.doBLI(ctx, 5, 0, incomingInterrupt);
        return true;
      case 0xA9:
        this.doBLI(ctx, 5, 1, incomingInterrupt);
        return true;
      case 0xAA:
        this.doBLI(ctx, 5, 2, incomingInterrupt);
        return true;
      case 0xAB:
        this.doBLI(ctx, 5, 3, incomingInterrupt);
        return true;
      case 0xB0:
        this.doBLI(ctx, 6, 0, incomingInterrupt);
        return true;
      case 0xB1:
        this.doBLI(ctx, 6, 1, incomingInterrupt);
        return true;
      case 0xB2:
        this.doBLI(ctx, 6, 2, incomingInterrupt);
        return true;
      case 0xB3:
        this.doBLI(ctx, 6, 3, incomingInterrupt);
        return true;
      case 0xB8:
        this.doBLI(ctx, 7, 0, incomingInterrupt);
        return true;
      case 0xB9:
        this.doBLI(ctx, 7, 1, incomingInterrupt);
        return true;
      case 0xBA:
        this.doBLI(ctx, 7, 2, incomingInterrupt);
        return true;
      case 0xBB:
        this.doBLI(ctx, 7, 3, incomingInterrupt);
        return true;
      default:
        this.doNONI();
        return true;
    }
  }

  private boolean decodeIndexedCB(final int ctx, final int op) {
    if (this.cbDisplacementByte < 0) {
      this.cbDisplacementByte = op;
      return false;
    }
    switch (op) {
      case 0x00:
        this.doROTmem_LDreg(ctx, 0, 0);
        break;
      case 0x01:
        this.doROTmem_LDreg(ctx, 1, 0);
        break;
      case 0x02:
        this.doROTmem_LDreg(ctx, 2, 0);
        break;
      case 0x03:
        this.doROTmem_LDreg(ctx, 3, 0);
        break;
      case 0x04:
        this.doROTmem_LDreg(ctx, 4, 0);
        break;
      case 0x05:
        this.doROTmem_LDreg(ctx, 5, 0);
        break;
      case 0x06:
        this.doRollShift(ctx, 0, 6);
        break;
      case 0x07:
        this.doROTmem_LDreg(ctx, 7, 0);
        break;
      case 0x08:
        this.doROTmem_LDreg(ctx, 0, 1);
        break;
      case 0x09:
        this.doROTmem_LDreg(ctx, 1, 1);
        break;
      case 0x0A:
        this.doROTmem_LDreg(ctx, 2, 1);
        break;
      case 0x0B:
        this.doROTmem_LDreg(ctx, 3, 1);
        break;
      case 0x0C:
        this.doROTmem_LDreg(ctx, 4, 1);
        break;
      case 0x0D:
        this.doROTmem_LDreg(ctx, 5, 1);
        break;
      case 0x0E:
        this.doRollShift(ctx, 1, 6);
        break;
      case 0x0F:
        this.doROTmem_LDreg(ctx, 7, 1);
        break;
      case 0x10:
        this.doROTmem_LDreg(ctx, 0, 2);
        break;
      case 0x11:
        this.doROTmem_LDreg(ctx, 1, 2);
        break;
      case 0x12:
        this.doROTmem_LDreg(ctx, 2, 2);
        break;
      case 0x13:
        this.doROTmem_LDreg(ctx, 3, 2);
        break;
      case 0x14:
        this.doROTmem_LDreg(ctx, 4, 2);
        break;
      case 0x15:
        this.doROTmem_LDreg(ctx, 5, 2);
        break;
      case 0x16:
        this.doRollShift(ctx, 2, 6);
        break;
      case 0x17:
        this.doROTmem_LDreg(ctx, 7, 2);
        break;
      case 0x18:
        this.doROTmem_LDreg(ctx, 0, 3);
        break;
      case 0x19:
        this.doROTmem_LDreg(ctx, 1, 3);
        break;
      case 0x1A:
        this.doROTmem_LDreg(ctx, 2, 3);
        break;
      case 0x1B:
        this.doROTmem_LDreg(ctx, 3, 3);
        break;
      case 0x1C:
        this.doROTmem_LDreg(ctx, 4, 3);
        break;
      case 0x1D:
        this.doROTmem_LDreg(ctx, 5, 3);
        break;
      case 0x1E:
        this.doRollShift(ctx, 3, 6);
        break;
      case 0x1F:
        this.doROTmem_LDreg(ctx, 7, 3);
        break;
      case 0x20:
        this.doROTmem_LDreg(ctx, 0, 4);
        break;
      case 0x21:
        this.doROTmem_LDreg(ctx, 1, 4);
        break;
      case 0x22:
        this.doROTmem_LDreg(ctx, 2, 4);
        break;
      case 0x23:
        this.doROTmem_LDreg(ctx, 3, 4);
        break;
      case 0x24:
        this.doROTmem_LDreg(ctx, 4, 4);
        break;
      case 0x25:
        this.doROTmem_LDreg(ctx, 5, 4);
        break;
      case 0x26:
        this.doRollShift(ctx, 4, 6);
        break;
      case 0x27:
        this.doROTmem_LDreg(ctx, 7, 4);
        break;
      case 0x28:
        this.doROTmem_LDreg(ctx, 0, 5);
        break;
      case 0x29:
        this.doROTmem_LDreg(ctx, 1, 5);
        break;
      case 0x2A:
        this.doROTmem_LDreg(ctx, 2, 5);
        break;
      case 0x2B:
        this.doROTmem_LDreg(ctx, 3, 5);
        break;
      case 0x2C:
        this.doROTmem_LDreg(ctx, 4, 5);
        break;
      case 0x2D:
        this.doROTmem_LDreg(ctx, 5, 5);
        break;
      case 0x2E:
        this.doRollShift(ctx, 5, 6);
        break;
      case 0x2F:
        this.doROTmem_LDreg(ctx, 7, 5);
        break;
      case 0x30:
        this.doROTmem_LDreg(ctx, 0, 6);
        break;
      case 0x31:
        this.doROTmem_LDreg(ctx, 1, 6);
        break;
      case 0x32:
        this.doROTmem_LDreg(ctx, 2, 6);
        break;
      case 0x33:
        this.doROTmem_LDreg(ctx, 3, 6);
        break;
      case 0x34:
        this.doROTmem_LDreg(ctx, 4, 6);
        break;
      case 0x35:
        this.doROTmem_LDreg(ctx, 5, 6);
        break;
      case 0x36:
        this.doRollShift(ctx, 6, 6);
        break;
      case 0x37:
        this.doROTmem_LDreg(ctx, 7, 6);
        break;
      case 0x38:
        this.doROTmem_LDreg(ctx, 0, 7);
        break;
      case 0x39:
        this.doROTmem_LDreg(ctx, 1, 7);
        break;
      case 0x3A:
        this.doROTmem_LDreg(ctx, 2, 7);
        break;
      case 0x3B:
        this.doROTmem_LDreg(ctx, 3, 7);
        break;
      case 0x3C:
        this.doROTmem_LDreg(ctx, 4, 7);
        break;
      case 0x3D:
        this.doROTmem_LDreg(ctx, 5, 7);
        break;
      case 0x3E:
        this.doRollShift(ctx, 7, 6);
        break;
      case 0x3F:
        this.doROTmem_LDreg(ctx, 7, 7);
        break;
      case 0x40:
        this.doBIT(ctx, 0, 6);
        break;
      case 0x41:
        this.doBIT(ctx, 0, 6);
        break;
      case 0x42:
        this.doBIT(ctx, 0, 6);
        break;
      case 0x43:
        this.doBIT(ctx, 0, 6);
        break;
      case 0x44:
        this.doBIT(ctx, 0, 6);
        break;
      case 0x45:
        this.doBIT(ctx, 0, 6);
        break;
      case 0x46:
        this.doBIT(ctx, 0, 6);
        break;
      case 0x47:
        this.doBIT(ctx, 0, 6);
        break;
      case 0x48:
        this.doBIT(ctx, 1, 6);
        break;
      case 0x49:
        this.doBIT(ctx, 1, 6);
        break;
      case 0x4A:
        this.doBIT(ctx, 1, 6);
        break;
      case 0x4B:
        this.doBIT(ctx, 1, 6);
        break;
      case 0x4C:
        this.doBIT(ctx, 1, 6);
        break;
      case 0x4D:
        this.doBIT(ctx, 1, 6);
        break;
      case 0x4E:
        this.doBIT(ctx, 1, 6);
        break;
      case 0x4F:
        this.doBIT(ctx, 1, 6);
        break;
      case 0x50:
        this.doBIT(ctx, 2, 6);
        break;
      case 0x51:
        this.doBIT(ctx, 2, 6);
        break;
      case 0x52:
        this.doBIT(ctx, 2, 6);
        break;
      case 0x53:
        this.doBIT(ctx, 2, 6);
        break;
      case 0x54:
        this.doBIT(ctx, 2, 6);
        break;
      case 0x55:
        this.doBIT(ctx, 2, 6);
        break;
      case 0x56:
        this.doBIT(ctx, 2, 6);
        break;
      case 0x57:
        this.doBIT(ctx, 2, 6);
        break;
      case 0x58:
        this.doBIT(ctx, 3, 6);
        break;
      case 0x59:
        this.doBIT(ctx, 3, 6);
        break;
      case 0x5A:
        this.doBIT(ctx, 3, 6);
        break;
      case 0x5B:
        this.doBIT(ctx, 3, 6);
        break;
      case 0x5C:
        this.doBIT(ctx, 3, 6);
        break;
      case 0x5D:
        this.doBIT(ctx, 3, 6);
        break;
      case 0x5E:
        this.doBIT(ctx, 3, 6);
        break;
      case 0x5F:
        this.doBIT(ctx, 3, 6);
        break;
      case 0x60:
        this.doBIT(ctx, 4, 6);
        break;
      case 0x61:
        this.doBIT(ctx, 4, 6);
        break;
      case 0x62:
        this.doBIT(ctx, 4, 6);
        break;
      case 0x63:
        this.doBIT(ctx, 4, 6);
        break;
      case 0x64:
        this.doBIT(ctx, 4, 6);
        break;
      case 0x65:
        this.doBIT(ctx, 4, 6);
        break;
      case 0x66:
        this.doBIT(ctx, 4, 6);
        break;
      case 0x67:
        this.doBIT(ctx, 4, 6);
        break;
      case 0x68:
        this.doBIT(ctx, 5, 6);
        break;
      case 0x69:
        this.doBIT(ctx, 5, 6);
        break;
      case 0x6A:
        this.doBIT(ctx, 5, 6);
        break;
      case 0x6B:
        this.doBIT(ctx, 5, 6);
        break;
      case 0x6C:
        this.doBIT(ctx, 5, 6);
        break;
      case 0x6D:
        this.doBIT(ctx, 5, 6);
        break;
      case 0x6E:
        this.doBIT(ctx, 5, 6);
        break;
      case 0x6F:
        this.doBIT(ctx, 5, 6);
        break;
      case 0x70:
        this.doBIT(ctx, 6, 6);
        break;
      case 0x71:
        this.doBIT(ctx, 6, 6);
        break;
      case 0x72:
        this.doBIT(ctx, 6, 6);
        break;
      case 0x73:
        this.doBIT(ctx, 6, 6);
        break;
      case 0x74:
        this.doBIT(ctx, 6, 6);
        break;
      case 0x75:
        this.doBIT(ctx, 6, 6);
        break;
      case 0x76:
        this.doBIT(ctx, 6, 6);
        break;
      case 0x77:
        this.doBIT(ctx, 6, 6);
        break;
      case 0x78:
        this.doBIT(ctx, 7, 6);
        break;
      case 0x79:
        this.doBIT(ctx, 7, 6);
        break;
      case 0x7A:
        this.doBIT(ctx, 7, 6);
        break;
      case 0x7B:
        this.doBIT(ctx, 7, 6);
        break;
      case 0x7C:
        this.doBIT(ctx, 7, 6);
        break;
      case 0x7D:
        this.doBIT(ctx, 7, 6);
        break;
      case 0x7E:
        this.doBIT(ctx, 7, 6);
        break;
      case 0x7F:
        this.doBIT(ctx, 7, 6);
        break;
      case 0x80:
        this.doRESmem_LDreg(ctx, 0, 0);
        break;
      case 0x81:
        this.doRESmem_LDreg(ctx, 1, 0);
        break;
      case 0x82:
        this.doRESmem_LDreg(ctx, 2, 0);
        break;
      case 0x83:
        this.doRESmem_LDreg(ctx, 3, 0);
        break;
      case 0x84:
        this.doRESmem_LDreg(ctx, 4, 0);
        break;
      case 0x85:
        this.doRESmem_LDreg(ctx, 5, 0);
        break;
      case 0x86:
        this.doRES(ctx, 0, 6);
        break;
      case 0x87:
        this.doRESmem_LDreg(ctx, 7, 0);
        break;
      case 0x88:
        this.doRESmem_LDreg(ctx, 0, 1);
        break;
      case 0x89:
        this.doRESmem_LDreg(ctx, 1, 1);
        break;
      case 0x8A:
        this.doRESmem_LDreg(ctx, 2, 1);
        break;
      case 0x8B:
        this.doRESmem_LDreg(ctx, 3, 1);
        break;
      case 0x8C:
        this.doRESmem_LDreg(ctx, 4, 1);
        break;
      case 0x8D:
        this.doRESmem_LDreg(ctx, 5, 1);
        break;
      case 0x8E:
        this.doRES(ctx, 1, 6);
        break;
      case 0x8F:
        this.doRESmem_LDreg(ctx, 7, 1);
        break;
      case 0x90:
        this.doRESmem_LDreg(ctx, 0, 2);
        break;
      case 0x91:
        this.doRESmem_LDreg(ctx, 1, 2);
        break;
      case 0x92:
        this.doRESmem_LDreg(ctx, 2, 2);
        break;
      case 0x93:
        this.doRESmem_LDreg(ctx, 3, 2);
        break;
      case 0x94:
        this.doRESmem_LDreg(ctx, 4, 2);
        break;
      case 0x95:
        this.doRESmem_LDreg(ctx, 5, 2);
        break;
      case 0x96:
        this.doRES(ctx, 2, 6);
        break;
      case 0x97:
        this.doRESmem_LDreg(ctx, 7, 2);
        break;
      case 0x98:
        this.doRESmem_LDreg(ctx, 0, 3);
        break;
      case 0x99:
        this.doRESmem_LDreg(ctx, 1, 3);
        break;
      case 0x9A:
        this.doRESmem_LDreg(ctx, 2, 3);
        break;
      case 0x9B:
        this.doRESmem_LDreg(ctx, 3, 3);
        break;
      case 0x9C:
        this.doRESmem_LDreg(ctx, 4, 3);
        break;
      case 0x9D:
        this.doRESmem_LDreg(ctx, 5, 3);
        break;
      case 0x9E:
        this.doRES(ctx, 3, 6);
        break;
      case 0x9F:
        this.doRESmem_LDreg(ctx, 7, 3);
        break;
      case 0xA0:
        this.doRESmem_LDreg(ctx, 0, 4);
        break;
      case 0xA1:
        this.doRESmem_LDreg(ctx, 1, 4);
        break;
      case 0xA2:
        this.doRESmem_LDreg(ctx, 2, 4);
        break;
      case 0xA3:
        this.doRESmem_LDreg(ctx, 3, 4);
        break;
      case 0xA4:
        this.doRESmem_LDreg(ctx, 4, 4);
        break;
      case 0xA5:
        this.doRESmem_LDreg(ctx, 5, 4);
        break;
      case 0xA6:
        this.doRES(ctx, 4, 6);
        break;
      case 0xA7:
        this.doRESmem_LDreg(ctx, 7, 4);
        break;
      case 0xA8:
        this.doRESmem_LDreg(ctx, 0, 5);
        break;
      case 0xA9:
        this.doRESmem_LDreg(ctx, 1, 5);
        break;
      case 0xAA:
        this.doRESmem_LDreg(ctx, 2, 5);
        break;
      case 0xAB:
        this.doRESmem_LDreg(ctx, 3, 5);
        break;
      case 0xAC:
        this.doRESmem_LDreg(ctx, 4, 5);
        break;
      case 0xAD:
        this.doRESmem_LDreg(ctx, 5, 5);
        break;
      case 0xAE:
        this.doRES(ctx, 5, 6);
        break;
      case 0xAF:
        this.doRESmem_LDreg(ctx, 7, 5);
        break;
      case 0xB0:
        this.doRESmem_LDreg(ctx, 0, 6);
        break;
      case 0xB1:
        this.doRESmem_LDreg(ctx, 1, 6);
        break;
      case 0xB2:
        this.doRESmem_LDreg(ctx, 2, 6);
        break;
      case 0xB3:
        this.doRESmem_LDreg(ctx, 3, 6);
        break;
      case 0xB4:
        this.doRESmem_LDreg(ctx, 4, 6);
        break;
      case 0xB5:
        this.doRESmem_LDreg(ctx, 5, 6);
        break;
      case 0xB6:
        this.doRES(ctx, 6, 6);
        break;
      case 0xB7:
        this.doRESmem_LDreg(ctx, 7, 6);
        break;
      case 0xB8:
        this.doRESmem_LDreg(ctx, 0, 7);
        break;
      case 0xB9:
        this.doRESmem_LDreg(ctx, 1, 7);
        break;
      case 0xBA:
        this.doRESmem_LDreg(ctx, 2, 7);
        break;
      case 0xBB:
        this.doRESmem_LDreg(ctx, 3, 7);
        break;
      case 0xBC:
        this.doRESmem_LDreg(ctx, 4, 7);
        break;
      case 0xBD:
        this.doRESmem_LDreg(ctx, 5, 7);
        break;
      case 0xBE:
        this.doRES(ctx, 7, 6);
        break;
      case 0xBF:
        this.doRESmem_LDreg(ctx, 7, 7);
        break;
      case 0xC0:
        this.doSETmem_LDreg(ctx, 0, 0);
        break;
      case 0xC1:
        this.doSETmem_LDreg(ctx, 1, 0);
        break;
      case 0xC2:
        this.doSETmem_LDreg(ctx, 2, 0);
        break;
      case 0xC3:
        this.doSETmem_LDreg(ctx, 3, 0);
        break;
      case 0xC4:
        this.doSETmem_LDreg(ctx, 4, 0);
        break;
      case 0xC5:
        this.doSETmem_LDreg(ctx, 5, 0);
        break;
      case 0xC6:
        this.doSET(ctx, 0, 6);
        break;
      case 0xC7:
        this.doSETmem_LDreg(ctx, 7, 0);
        break;
      case 0xC8:
        this.doSETmem_LDreg(ctx, 0, 1);
        break;
      case 0xC9:
        this.doSETmem_LDreg(ctx, 1, 1);
        break;
      case 0xCA:
        this.doSETmem_LDreg(ctx, 2, 1);
        break;
      case 0xCB:
        this.doSETmem_LDreg(ctx, 3, 1);
        break;
      case 0xCC:
        this.doSETmem_LDreg(ctx, 4, 1);
        break;
      case 0xCD:
        this.doSETmem_LDreg(ctx, 5, 1);
        break;
      case 0xCE:
        this.doSET(ctx, 1, 6);
        break;
      case 0xCF:
        this.doSETmem_LDreg(ctx, 7, 1);
        break;
      case 0xD0:
        this.doSETmem_LDreg(ctx, 0, 2);
        break;
      case 0xD1:
        this.doSETmem_LDreg(ctx, 1, 2);
        break;
      case 0xD2:
        this.doSETmem_LDreg(ctx, 2, 2);
        break;
      case 0xD3:
        this.doSETmem_LDreg(ctx, 3, 2);
        break;
      case 0xD4:
        this.doSETmem_LDreg(ctx, 4, 2);
        break;
      case 0xD5:
        this.doSETmem_LDreg(ctx, 5, 2);
        break;
      case 0xD6:
        this.doSET(ctx, 2, 6);
        break;
      case 0xD7:
        this.doSETmem_LDreg(ctx, 7, 2);
        break;
      case 0xD8:
        this.doSETmem_LDreg(ctx, 0, 3);
        break;
      case 0xD9:
        this.doSETmem_LDreg(ctx, 1, 3);
        break;
      case 0xDA:
        this.doSETmem_LDreg(ctx, 2, 3);
        break;
      case 0xDB:
        this.doSETmem_LDreg(ctx, 3, 3);
        break;
      case 0xDC:
        this.doSETmem_LDreg(ctx, 4, 3);
        break;
      case 0xDD:
        this.doSETmem_LDreg(ctx, 5, 3);
        break;
      case 0xDE:
        this.doSET(ctx, 3, 6);
        break;
      case 0xDF:
        this.doSETmem_LDreg(ctx, 7, 3);
        break;
      case 0xE0:
        this.doSETmem_LDreg(ctx, 0, 4);
        break;
      case 0xE1:
        this.doSETmem_LDreg(ctx, 1, 4);
        break;
      case 0xE2:
        this.doSETmem_LDreg(ctx, 2, 4);
        break;
      case 0xE3:
        this.doSETmem_LDreg(ctx, 3, 4);
        break;
      case 0xE4:
        this.doSETmem_LDreg(ctx, 4, 4);
        break;
      case 0xE5:
        this.doSETmem_LDreg(ctx, 5, 4);
        break;
      case 0xE6:
        this.doSET(ctx, 4, 6);
        break;
      case 0xE7:
        this.doSETmem_LDreg(ctx, 7, 4);
        break;
      case 0xE8:
        this.doSETmem_LDreg(ctx, 0, 5);
        break;
      case 0xE9:
        this.doSETmem_LDreg(ctx, 1, 5);
        break;
      case 0xEA:
        this.doSETmem_LDreg(ctx, 2, 5);
        break;
      case 0xEB:
        this.doSETmem_LDreg(ctx, 3, 5);
        break;
      case 0xEC:
        this.doSETmem_LDreg(ctx, 4, 5);
        break;
      case 0xED:
        this.doSETmem_LDreg(ctx, 5, 5);
        break;
      case 0xEE:
        this.doSET(ctx, 5, 6);
        break;
      case 0xEF:
        this.doSETmem_LDreg(ctx, 7, 5);
        break;
      case 0xF0:
        this.doSETmem_LDreg(ctx, 0, 6);
        break;
      case 0xF1:
        this.doSETmem_LDreg(ctx, 1, 6);
        break;
      case 0xF2:
        this.doSETmem_LDreg(ctx, 2, 6);
        break;
      case 0xF3:
        this.doSETmem_LDreg(ctx, 3, 6);
        break;
      case 0xF4:
        this.doSETmem_LDreg(ctx, 4, 6);
        break;
      case 0xF5:
        this.doSETmem_LDreg(ctx, 5, 6);
        break;
      case 0xF6:
        this.doSET(ctx, 6, 6);
        break;
      case 0xF7:
        this.doSETmem_LDreg(ctx, 7, 6);
        break;
      case 0xF8:
        this.doSETmem_LDreg(ctx, 0, 7);
        break;
      case 0xF9:
        this.doSETmem_LDreg(ctx, 1, 7);
        break;
      case 0xFA:
        this.doSETmem_LDreg(ctx, 2, 7);
        break;
      case 0xFB:
        this.doSETmem_LDreg(ctx, 3, 7);
        break;
      case 0xFC:
        this.doSETmem_LDreg(ctx, 4, 7);
        break;
      case 0xFD:
        this.doSETmem_LDreg(ctx, 5, 7);
        break;
      case 0xFE:
        this.doSET(ctx, 7, 6);
        break;
      case 0xFF:
        this.doSETmem_LDreg(ctx, 7, 7);
        break;
      default:
        throw new Error("Unexpected DDCB opcode");
    }
    this.prefix = 0;
    this.cbDisplacementByte = -1;
    return true;
  }

  private void doNONI() {
    this.prefix = 0;
    this.stepAllowsInterruption = false;
  }

  private void doHalt() {
    this.outSignals &= (~SIGNAL_OUT_nHALT & 0xFF);
    this.regPC--;
  }

  private void doNOP() {
  }

  private void doEX_AF_AF() {
    int temp = this.regA;
    this.regA = this.altA;
    this.altA = temp;
    temp = this.regF;
    this.regF = this.altF;
    this.altF = temp;
    if (this.gfxMode) {
      this.gfx.exchangeAf();
    }
  }

  private void doDJNZ(final int ctx) {
    final int displacementAddress = this.regPC;
    final int offset = (byte) this.readInstrOrPrefix(ctx, false);
    this.tiStates++;
    int b = this.regB & 0xFF;
    final int address = (this.regPC + offset) & 0xFFFF;
    if (--b != 0) {
      this.regPC = address;
      this.setMemPtr(address);
      this.spendNoMreq(ctx, displacementAddress, 5);
    }
    this.regB = b & 0xFF;
    if (this.gfxMode) {
      this.gfx.setRegB(Z80Gfx.dec8(this.gfx.getRegB()));
    }
  }

  private void doJR(final int ctx, final int cc) {
    final int displacementAddress = this.regPC;
    final int offset = (byte) this.readInstrOrPrefix(ctx, false);
    if (this.checkCondition(cc)) {
      final int address = (this.regPC + offset) & 0xFFFF;
      this.setMemPtr(address);
      this.regPC = address;
      this.spendNoMreq(ctx, displacementAddress, 5);
    }
  }

  private void doJR(final int ctx) {
    final int displacementAddress = this.regPC;
    final int offset = (byte) this.readInstrOrPrefix(ctx, false);
    final int address = (this.regPC + offset) & 0xFFFF;
    this.regPC = address;
    this.setMemPtr(address);
    this.spendNoMreq(ctx, displacementAddress, 5);
  }

  private void doLDRegPairByNextWord(final int ctx, final int p) {
    final int value = this._readNextPcAddressedWord(ctx);
    this.writeReg16(p, value);
    if (this.gfxMode) {
      this.gfx.writePair(
          p,
          this.normalizedPrefix(),
          Z80Gfx.broadcastByte(value >>> 8),
          Z80Gfx.broadcastByte(value));
    }
  }

  private void doADD_HL_RegPair(final int p) {
    final int reg = this.readReg16(2);
    final int value = this.readReg16(p);
    final int result = reg + value;
    this.writeReg16(2, result);
    if (this.gfxMode) {
      this.gfx.addHlPair(p, this.normalizedPrefix(), this.regSP);
    }

    final int c = reg ^ value ^ result;
    final int f = (byte) ((this.regF & FLAG_SZPV)
        | ((result >>> 8) & FLAG_XY)
        | ((c >>> 8) & FLAG_H) | ((c >>> (16 - FLAG_C_SHIFT))));
    this.internalRegQ = f;
    this.regF = f & 0xFF;

    this.setMemPtr(reg + 1);

    this.tiStates += 7;
  }

  private void doADC_HL_RegPair(final int p) {
    final int x = this.readReg16(2);
    final int y = this.readReg16(p);

    final int z = x + y + (this.regF & FLAG_C);

    int c = x ^ y ^ z;
    int f = (z & 0xffff) != 0 ? (z >> 8) & FLAG_SYX : FLAG_Z;

    f |= (c >>> 8) & FLAG_H;
    f |= FTABLE_OVERFLOW[c >>> 15];
    f |= z >>> (16 - FLAG_C_SHIFT);

    this.internalRegQ = f;
    this.regF = f & 0xFF;
    this.writeReg16(2, z);
    if (this.gfxMode) {
      this.gfx.adcHlPair(p, this.regSP);
    }

    this.setMemPtr(x + 1);

    this.tiStates += 7;
  }

  private void doSBC_HL_RegPair(final int p) {
    final int x = this.readReg16(2);
    final int y = this.readReg16(p);

    final int z = x - y - (this.regF & FLAG_C);
    int c = x ^ y ^ z;

    int f = FLAG_N;
    f |= (z & 0xffff) != 0 ? (z >>> 8) & FLAG_SYX : FLAG_Z;

    f |= (c >>> 8) & FLAG_H;
    c &= 0x018000;
    f |= FTABLE_OVERFLOW[c >>> 15];
    f |= c >>> (16 - FLAG_C_SHIFT);

    this.writeReg16(2, z);
    if (this.gfxMode) {
      this.gfx.sbcHlPair(p, this.regSP);
    }
    this.internalRegQ = f;
    this.regF = f & 0xFF;

    this.setMemPtr(x + 1);

    this.tiStates += 7;
  }

  private void writeReg8_forLdReg8Instruction(
      final int ctx,
      final int r,
      final int value,
      final long gfxValue
  ) {
    switch (r) {
      case 0:
        this.regB = value & 0xFF;
        if (this.gfxMode) {
          this.gfx.writeReg8ByOpcodeIndex(0, 0x00, false, gfxValue);
        }
        return;
      case 1:
        this.regC = value & 0xFF;
        if (this.gfxMode) {
          this.gfx.writeReg8ByOpcodeIndex(1, 0x00, false, gfxValue);
        }
        return;
      case 2:
        this.regD = value & 0xFF;
        if (this.gfxMode) {
          this.gfx.writeReg8ByOpcodeIndex(2, 0x00, false, gfxValue);
        }
        return;
      case 3:
        this.regE = value & 0xFF;
        if (this.gfxMode) {
          this.gfx.writeReg8ByOpcodeIndex(3, 0x00, false, gfxValue);
        }
        return;
      case 4: {
        final int pref = this.normalizedPrefix();
        if (this.gfxMode) {
          this.gfx.writeReg8ByOpcodeIndex(4, pref, false, gfxValue);
        }
        switch (pref) {
          case 0x00:
            this.regH = value & 0xFF;
            return;
          case 0xDD:
            this.regIX = ((value & 0xFF) << 8) | (this.regIX & 0x00FF);
            return;
          case 0xFD:
            this.regIY = ((value & 0xFF) << 8) | (this.regIY & 0x00FF);
            return;
        }
      }
      break;
      case 5: {
        final int pref = this.normalizedPrefix();
        if (this.gfxMode) {
          this.gfx.writeReg8ByOpcodeIndex(5, pref, false, gfxValue);
        }
        switch (pref) {
          case 0x00:
            this.regL = value & 0xFF;
            return;
          case 0xDD:
            this.regIX = (this.regIX & 0xFF00) | (value & 0xFF);
            return;
          case 0xFD:
            this.regIY = (this.regIY & 0xFF00) | (value & 0xFF);
            return;
        }
      }
      break;
      case 6: {
        switch (this.normalizedPrefix()) {
          case 0x00:
            this._writemem8Gfx(ctx, this.getRegisterPair(REGPAIR_HL), value, gfxValue);
            return;
          case 0xDD: {
            final int displacementAddress = this.regPC;
            final int address = this.regIX + (byte) this.readInstrOrPrefix(ctx, false);
            this.spendNoMreq(ctx, displacementAddress, 5);
            this._writemem8Gfx(ctx, address, value, gfxValue);
            this.setMemPtr(address);
            return;
          }
          case 0xFD: {
            final int displacementAddress = this.regPC;
            final int address = this.regIY + (byte) this.readInstrOrPrefix(ctx, false);
            this.spendNoMreq(ctx, displacementAddress, 5);
            this._writemem8Gfx(ctx, address, value, gfxValue);
            this.setMemPtr(address);
            return;
          }
        }
      }
      break;
      case 7:
        this.regA = value & 0xFF;
        if (this.gfxMode) {
          this.gfx.setRegA(gfxValue);
        }
        return;
    }
    throw new Error("unexpected P index or prefix [" + this.prefix + ':' + r + ']');
  }

  private void writeReg8_UseCachedInstructionByte(
      final int ctx,
      final int r,
      final int value,
      final long gfxValue
  ) {
    switch (r) {
      case 0:
        this.regB = value & 0xFF;
        if (this.gfxMode) {
          this.gfx.writeReg8ByOpcodeIndex(0, 0x00, false, gfxValue);
        }
        return;
      case 1:
        this.regC = value & 0xFF;
        if (this.gfxMode) {
          this.gfx.writeReg8ByOpcodeIndex(1, 0x00, false, gfxValue);
        }
        return;
      case 2:
        this.regD = value & 0xFF;
        if (this.gfxMode) {
          this.gfx.writeReg8ByOpcodeIndex(2, 0x00, false, gfxValue);
        }
        return;
      case 3:
        this.regE = value & 0xFF;
        if (this.gfxMode) {
          this.gfx.writeReg8ByOpcodeIndex(3, 0x00, false, gfxValue);
        }
        return;
      case 4: {
        final int pref = this.normalizedPrefix();
        if (this.cbDisplacementByte < 0) {
          switch (pref) {
            case 0x00:
              this.regH = value & 0xFF;
              break;
            case 0xDD: {
              this.regIX = (this.regIX & 0xFF) | ((value & 0xFF) << 8);
            }
            break;
            case 0xFD: {
              this.regIY = (this.regIY & 0xFF) | ((value & 0xFF) << 8);
            }
            break;
          }
        } else {
          this.regH = value & 0xFF;
        }
        if (this.gfxMode) {
          this.gfx.writeReg8ByOpcodeIndex(4, pref, this.cbDisplacementByte >= 0, gfxValue);
        }
        return;
      }
      case 5: {
        final int pref = this.normalizedPrefix();
        if (this.cbDisplacementByte < 0) {
          switch (pref) {
            case 0x00:
              this.regL = value & 0xFF;
              break;
            case 0xDD: {
              this.regIX = (this.regIX & 0xFF00) | (value & 0xFF);
            }
            break;
            case 0xFD: {
              this.regIY = (this.regIY & 0xFF00) | (value & 0xFF);
            }
            break;
          }
        } else {
          this.regL = value & 0xFF;
        }
        if (this.gfxMode) {
          this.gfx.writeReg8ByOpcodeIndex(5, pref, this.cbDisplacementByte >= 0, gfxValue);
        }
        return;
      }
      case 6: {
        final int address = switch (this.normalizedPrefix()) {
          case 0xDD -> this.regIX + (byte) (this.cbDisplacementByte < 0
              ? this.lastInstructionByte
              : this.cbDisplacementByte);
          case 0xFD -> this.regIY + (byte) (this.cbDisplacementByte < 0
              ? this.lastInstructionByte
              : this.cbDisplacementByte);
          default -> this.getRegisterPair(REGPAIR_HL);
        };
        this.spendNoMreq(ctx, address, 1);
        this._writemem8Gfx(ctx, address, value, gfxValue);
        return;
      }
      case 7:
        this.regA = value & 0xFF;
        if (this.gfxMode) {
          this.gfx.setRegA(gfxValue);
        }
        return;
    }
    throw new Error("unexpected P index or prefix [" + this.prefix + ':' + r + ']');
  }

  private void doLD_mNN_HL(final int ctx) {
    this.doLD_mNN_RegP(ctx, 2);
  }

  private void doLD_mNN_A(final int ctx) {
    final int address = this._readNextPcAddressedWord(ctx);
    final int a = this.regA;
    this.setMemPtr((a << 8) | ((address + 1) & 0xFF));
    this._writemem8Gfx(ctx, address, a, this.gfx.getRegA());
  }

  private void doLD_mBC_A(final int ctx) {
    final int address = this.getRegisterPair(REGPAIR_BC);
    final int a = this.regA;
    this._writemem8Gfx(ctx, address, a, this.gfx.getRegA());
    this.setMemPtr((a << 8) | ((address + 1) & 0xFF));
  }

  private void doLD_mDE_A(final int ctx) {
    final int address = this.getRegisterPair(REGPAIR_DE);
    final int a = this.regA;
    this._writemem8Gfx(ctx, address, a, this.gfx.getRegA());
    this.setMemPtr((a << 8) | ((address + 1) & 0xFF));
  }

  private void doLD_HL_mem(final int ctx) {
    this.doLD_RegP_mNN(ctx, 2);
  }

  private void doLD_A_mem(final int ctx) {
    final int address = this._readNextPcAddressedWord(ctx);
    this.regA = this._readmem8Gfx(ctx, address);
    if (this.gfxMode) {
      this.gfx.setRegA(this.gfx.getOperand());
    }
    this.setMemPtr(address + 1);
  }

  private void doINCRegPair(final int p) {
    this.writeReg16(p, this.readReg16(p) + 1);
    if (this.gfxMode) {
      this.gfx.incPair(p, this.normalizedPrefix());
    }
    this.tiStates += 2;
  }

  private void doDECRegPair(final int p) {
    this.writeReg16(p, this.readReg16(p) - 1);
    if (this.gfxMode) {
      this.gfx.decPair(p, this.normalizedPrefix());
    }
    this.tiStates += 2;
  }

  private void doINCReg(final int ctx, final int y) {
    final int x = this.readReg8(ctx, y);
    final long gfxRes = this.gfxMode ? Z80Gfx.inc8(this.gfx.getOperand()) : 0L;

    int z = x + 1;
    int c = x ^ z;

    int f = this.regF & FLAG_C;
    f |= (c & FLAG_H);
    f |= FTABLE_SZYX[z & 0xff];
    f |= FTABLE_OVERFLOW[(c >>> 7) & 0x03];

    this.writeReg8_UseCachedInstructionByte(ctx, y, z, gfxRes);
    this.internalRegQ = f;
    this.regF = f & 0xFF;
  }

  private void doDECReg(final int ctx, final int y) {
    final int x = this.readReg8(ctx, y);
    final long gfxRes = this.gfxMode ? Z80Gfx.dec8(this.gfx.getOperand()) : 0L;

    final int z = x - 1;
    final int c = x ^ z;

    this.writeReg8_UseCachedInstructionByte(ctx, y, z, gfxRes);

    int f = FLAG_N | (this.regF & FLAG_C);
    f |= (c & FLAG_H);
    f |= FTABLE_SZYX[z & 0xff];
    f |= FTABLE_OVERFLOW[(c >>> 7) & 0x03];

    this.internalRegQ = f;
    this.regF = f & 0xFF;
  }

  private void doLD_Reg_ByValue(final int ctx, final int y) {
    final int imm = this.readInstrOrPrefix(ctx, false);
    this.writeReg8(ctx, y, imm, this.gfxMode ? Z80Gfx.broadcastByte(imm) : 0L);
  }

  private void doRLCA() {
    int a = this.regA & 0xFF;
    a = (a << 1) | (a >>> 7);
    final int f = ((this.regF & FLAG_SZPV) | (a & (FLAG_XY | FLAG_C)));
    this.internalRegQ = f;
    this.regF = f & 0xFF;
    this.regA = a & 0xFF;
    if (this.gfxMode) {
      this.gfx.doRlca();
    }
  }

  private void doRRCA() {
    int a = this.regA & 0xFF;
    int f = (this.regF & (FLAG_SZPV)) | (a & FLAG_C);
    a = (a >>> 1) | (a << 7);
    f |= (a & FLAG_XY);
    this.internalRegQ = f;
    this.regF = f & 0xFF;
    this.regA = a & 0xFF;
    if (this.gfxMode) {
      this.gfx.doRrca();
    }
  }

  private void doRLA() {
    final int A = this.regA & 0xFF;
    final int a = A << 1;
    int f = (this.regF & FLAG_SZPV) | (a & FLAG_XY) | (A >>> 7);
    this.internalRegQ = f;
    this.regA = (a | (this.regF & FLAG_C)) & 0xFF;
    this.regF = f & 0xFF;
    if (this.gfxMode) {
      this.gfx.doRla();
    }
  }

  private void doRRA() {
    int A = this.regA & 0xFF;
    int c;
    c = A & 0x01;
    A = (A >> 1) | ((this.regF & FLAG_C) << 7);
    final int f = ((this.regF & FLAG_SZPV) | (A & FLAG_XY) | c);
    this.internalRegQ = f;
    this.regF = f & 0xFF;
    this.regA = A & 0xFF;
    if (this.gfxMode) {
      this.gfx.doRra();
    }
  }

  private void doDAA() {
    int a = this.regA & 0xFF;
    int flags = this.regF;
    final int c;
    int d;
    if (a > 0x99 || (flags & FLAG_C) != 0) {
      c = FLAG_C;
      d = 0x60;
    } else {
      c = d = 0;
    }
    if ((a & 0x0f) > 0x09 || (flags & FLAG_H) != 0) {
      d += 0x06;
    }
    final int newa = (a + ((flags & FLAG_N) == 0 ? +d : -d)) & 0xFF;
    this.regA = newa & 0xFF;
    final int f = (FTABLE_SZYXP[newa] | ((newa ^ a) & FLAG_H) | (this.regF & FLAG_N) | c);
    this.internalRegQ = f;
    this.regF = f & 0xFF;
    if (this.gfxMode) {
      this.gfx.doDaa(flags);
    }
  }

  private void doCPL() {
    int A = this.regA & 0xFF;
    A = ~A;
    this.regA = A & 0xFF;
    final int f = ((this.regF & (FLAG_SZPV | FLAG_C)) | (A & FLAG_XY) | FLAG_H | FLAG_N);
    this.regF = f & 0xFF;
    this.internalRegQ = f;
    if (this.gfxMode) {
      this.gfx.doCpl();
    }
  }

  private void doSCF() {
    int a = this.regA;
    int f = this.regF;
    f = (f & FLAG_SZPV) | (((this.internalRegLastQ ^ f) | a) & FLAG_XY) | FLAG_C;
    this.regF = f & 0xFF;
    this.internalRegQ = f;
    if (this.gfxMode) {
      this.gfx.doScf();
    }
  }

  private void doCCF() {
    int a = this.regA;
    int f = this.regF & 0xFF;
    f = (f & FLAG_SZPV)
        | ((f & FLAG_C) == 0 ? FLAG_C : FLAG_H)
        | (((this.internalRegLastQ ^ f) | a) & FLAG_XY);
    this.regF = f & 0xFF;
    this.internalRegQ = f;
    if (this.gfxMode) {
      this.gfx.doCcf();
    }
  }

  private void doLDRegByReg(final int ctx, final int y, final int z) {
    if (z == 6 || y == 6) {
      if (y == 6) {
        final int oldPrefix = this.prefix;
        this.prefix = 0;
        final int value = this.readReg8(ctx, z);
        final long gfxVal = this.gfx.getOperand();
        this.prefix = oldPrefix;
        this.writeReg8_forLdReg8Instruction(ctx, y, value, gfxVal);
      } else {
        final int value = this.readReg8(ctx, z);
        final long gfxVal = this.gfx.getOperand();
        this.prefix = 0;
        this.writeReg8_forLdReg8Instruction(ctx, y, value, gfxVal);
      }
    } else {
      final int value = this.readReg8(ctx, z);
      this.writeReg8_forLdReg8Instruction(ctx, y, value, this.gfx.getOperand());
    }
  }

  private void doRETByFlag(final int ctx, final int y) {
    if (this.checkCondition(y)) {
      final int sp = this.getSP();
      int sp1 = sp + 1;
      final int address = this._readmem8(ctx, sp) | (this._readmem8(ctx, sp1++) << 8);
      this.setMemPtr(address);
      this.regPC = address;
      this.regSP = sp1 & 0xFFFF;
    }
    this.tiStates++;
  }

  private void doRET(final int ctx) {
    final int sp = this.getSP();
    int sp1 = sp + 1;
    final int address = this._readmem8(ctx, sp) | (this._readmem8(ctx, sp1++) << 8);
    this.regPC = address;
    this.setMemPtr(address);
    this.regSP = sp1 & 0xFFFF;
  }

  private void doPOPRegPair(final int ctx, final int p) {
    final int address = this.getSP();
    final int lo = this._readmem8Gfx(ctx, address);
    final long gfxLo = this.gfx.getOperand();
    final int hi = this._readmem8Gfx(ctx, address + 1);
    final long gfxHi = this.gfx.getOperand();
    this.writeReg16_2(p, (hi << 8) | lo);
    if (this.gfxMode) {
      this.gfx.writeStackPair(p, this.normalizedPrefix(), gfxHi, gfxLo);
    }
    this.setRegister(REG_SP, address + 2);
  }

  private void doEXX() {
    int temp = this.regB;
    this.regB = this.altB;
    this.altB = temp;
    temp = this.regC;
    this.regC = this.altC;
    this.altC = temp;
    temp = this.regD;
    this.regD = this.altD;
    this.altD = temp;
    temp = this.regE;
    this.regE = this.altE;
    this.altE = temp;
    temp = this.regH;
    this.regH = this.altH;
    this.altH = temp;
    temp = this.regL;
    this.regL = this.altL;
    this.altL = temp;
    if (this.gfxMode) {
      this.gfx.exchangeAllGp();
    }
  }

  private void doJP_HL(final int ctx) {
    this.regPC = this.readHlPtr();
  }

  private void doLD_SP_HL(final int ctx) {
    this.tiStates += 2;
    this.setRegister(REG_SP, this.readHlPtr());
  }

  private void doJP_cc(final int ctx, final int cc) {
    final int address = this._readNextPcAddressedWord(ctx);
    this.setMemPtr(address);
    if (this.checkCondition(cc)) {
      this.regPC = address;
    }
  }

  private void doJP(final int ctx) {
    final int address = this._readNextPcAddressedWord(ctx);
    this.regPC = address;
    this.setMemPtr(address);
  }

  private void doOUTnA(final int ctx) {
    final int n = this.readInstrOrPrefix(ctx, false);
    final int a = this.regA & 0xFF;
    final int port = (a << 8) | n;
    this.setMemPtr((a << 8) | ((port + 1) & 0xFF));
    this._writeport(ctx, port, a);
  }

  private void doIN_A_n(final int ctx) {
    final int address = ((this.regA & 0xFF) << 8) | this.readInstrOrPrefix(ctx, false);
    this.setMemPtr(address + 1);
    final int value = this._readport(ctx, address) & 0xFF;
    this.regA = value;
    if (this.gfxMode) {
      this.gfx.setRegA(Z80Gfx.broadcastByte(value));
    }
  }

  private void doEX_mSP_HL(final int ctx) {
    final int stackTop = this.getSP();
    final int hl = this.readReg16(2);
    final int pref = this.normalizedPrefix();
    final long oldGfxLo = this.gfxMode ? this.gfx.readPairLow(2, pref, 0) : 0L;
    final long oldGfxHi = this.gfxMode ? this.gfx.readPairHigh(2, pref, 0) : 0L;
    final int lo = this._readmem8Gfx(ctx, stackTop);
    final long newGfxLo = this.gfx.getOperand();
    final int hi = this._readmem8Gfx(ctx, stackTop + 1);
    final long newGfxHi = this.gfx.getOperand();
    final int value = lo | (hi << 8);
    this.writeReg16(2, value);
    if (this.gfxMode) {
      this.gfx.writePair(2, pref, newGfxHi, newGfxLo);
    }
    this._writemem8Gfx(ctx, stackTop, hl, oldGfxLo);
    this._writemem8Gfx(ctx, stackTop + 1, hl >> 8, oldGfxHi);

    this.setMemPtr(value);

    this.spendNoMreq(ctx, stackTop + 1, 2);
    this.tiStates++;
  }

  private void doEX_DE_HL() {
    int tmp = this.regD;
    this.regD = this.regH;
    this.regH = tmp;
    tmp = this.regE;
    this.regE = this.regL;
    this.regL = tmp;
    if (this.gfxMode) {
      this.gfx.exchangeDeHl();
    }
  }

  private void doDI() {
    this.iff1 = false;
    this.iff2 = false;
    this.stepAllowsInterruption = false;
  }

  private void doEI() {
    this.iff1 = true;
    this.iff2 = true;
    this.stepAllowsInterruption = false;
  }

  private void doCALL(final int ctx, final int y) {
    final int address = this._readNextPcAddressedWord(ctx);
    this.setMemPtr(address);
    if (this.checkCondition(y)) {
      this.spendNoMreq(ctx, (this.regPC - 1) & 0xFFFF, 1);
      this._call(ctx, address);
    }
  }

  private void doCALL(final int ctx) {
    final int address = this._readNextPcAddressedWord(ctx);
    this.setMemPtr(address);
    this.spendNoMreq(ctx, (this.regPC - 1) & 0xFFFF, 1);
    this._call(ctx, address);
  }

  private void doPUSH(final int ctx, final int p) {
    final int address = (this.getSP() - 2) & 0xFFFF;
    final int value = this.readReg16_2(p);
    if (this.gfxMode) {
      final int pref = this.normalizedPrefix();
      this._writemem8Gfx(ctx, address, value, this.gfx.readStackPairLow(p, pref, this.regF));
      this._writemem8Gfx(ctx, address + 1, value >> 8, this.gfx.readStackPairHigh(p, pref));
    } else {
      this._writemem16(ctx, address, value);
    }
    this.setRegister(REG_SP, address);
    this.tiStates++;
  }

  private void doALU_A_Reg(final int ctx, final int op, final int reg) {
    final int val = this.readReg8(ctx, reg);
    this._aluAccumulatorOp(op, reg, val, this.gfx.getOperand());
  }

  private void doALU_A_n(final int ctx, final int op) {
    final int val = this.readInstrOrPrefix(ctx, false);
    this._aluAccumulatorOp(op, REG_UNKNOWN, val, this.gfxMode ? Z80Gfx.broadcastByte(val) : 0L);
  }

  private void _aluAccumulatorOp(
      final int op,
      final int regIndex,
      final int value,
      final long gfxValue
  ) {
    final int a = this.regA & 0xFF;
    final int flagC = this.regF & FLAG_C;

    final int result;

    int f;

    switch (op) {
      case 0: {
        int z = a + value;
        int c = a ^ value ^ z;
        f = c & FLAG_H;
        f |= FTABLE_SZYX[z & 0xff];
        f |= FTABLE_OVERFLOW[c >>> 7];
        f |= z >>> (8 - FLAG_C_SHIFT);
        result = z;
      }
      break;
      case 1: {
        int z = a + value + flagC;
        int c = a ^ value ^ z;
        f = c & FLAG_H;
        f |= FTABLE_SZYX[z & 0xff];
        f |= FTABLE_OVERFLOW[c >>> 7];
        f |= z >>> (8 - FLAG_C_SHIFT);
        result = z;
      }
      break;
      case 2: {
        int z = a - value;
        int c = a ^ value ^ z;
        f = FLAG_N | (c & FLAG_H);
        f |= FTABLE_SZYX[z & 0xff];
        c &= 0x0180;
        f |= FTABLE_OVERFLOW[c >>> 7];
        f |= c >>> (8 - FLAG_C_SHIFT);
        result = z;
      }
      break;
      case 3: {
        int z = a - value - flagC;
        int c = a ^ value ^ z;
        f = FLAG_N | (c & FLAG_H);
        f |= FTABLE_SZYX[z & 0xff];
        c &= 0x0180;
        f |= FTABLE_OVERFLOW[c >>> 7];
        f |= c >>> (8 - FLAG_C_SHIFT);
        result = z;
      }
      break;
      case 4: {
        result = a & value;
        f = FTABLE_SZYXP[result] | FLAG_H;
      }
      break;
      case 5: {
        result = a ^ value;
        f = FTABLE_SZYXP[result];
      }
      break;
      case 6: {
        result = a | value;
        f = FTABLE_SZYXP[result];
      }
      break;
      case 7: {
        int z = a - value;

        int c = a ^ value ^ z;
        f = FLAG_N | (c & FLAG_H);
        f |= FTABLE_SZYX[z & 0xff] & FLAG_SZ;
        f |= value & FLAG_XY;
        c &= 0x0180;
        f |= FTABLE_OVERFLOW[c >>> 7];
        f |= c >>> (8 - FLAG_C_SHIFT);

        result = a;
      }
      break;
      default:
        throw new Error("Detected unexpected ALU operation [" + op + ']');
    }
    this.regA = result & 0xFF;
    this.internalRegQ = f;
    this.regF = f & 0xFF;
    if (this.gfxMode) {
      if (op == 5 && regIndex == 6 && this.normalizedPrefix() == 0) {
        this.gfx.armScreenXor(this.getRegisterPair(REGPAIR_HL) & 0xFFFF, gfxValue);
      }
      this.gfx.doAluAccumulator(op, regIndex, gfxValue);
    }
  }

  private void doRST(final int ctx, final int address) {
    this._call(ctx, address & 0xFF);
    this.setMemPtr(address);
    this.tiStates++;
  }

  private int doRollShift(final int ctx, final int op, final int reg) {
    int x = this.readReg8(ctx, reg);
    final long gfxResult = this.gfxMode ? this.gfx.doRollShift(op, this.gfx.getOperand()) : 0L;
    this.gfx.latchOperand(gfxResult);

    final int prevC = this.regF & FLAG_C;
    final int c;
    switch (op) {
      case 0: {
        c = (x >>> 7) & FLAG_C;
        x = (x << 1) | c;
      }
      break;
      case 1: {
        c = x & 0x01;
        x = (x >>> 1) | (c << 7);
      }
      break;
      case 2: {
        c = x >>> 7;
        x = (x << 1) | prevC;
      }
      break;
      case 3: {
        c = x & 0x01;
        x = (x >>> 1) | (prevC << 7);
      }
      break;
      case 4: {
        c = x >>> 7;
        x <<= 1;
      }
      break;
      case 5: {
        c = x & 0x01;
        x = (x & 0x80) | (x >>> 1);
      }
      break;
      case 6: {
        c = x >>> 7;
        x = (x << 1) | 0x01;
      }
      break;
      case 7: {
        c = x & 0x01;
        x >>>= 1;
      }
      break;
      default:
        throw new Error("Unexpected operation index [" + op + ']');
    }
    this.writeReg8_UseCachedInstructionByte(ctx, reg, x, gfxResult);
    final int f = (FTABLE_SZYXP[x & 0xFF] | c);
    this.internalRegQ = f;
    this.regF = f & 0xFF;
    return x;
  }

  private void doROTmem_LDreg(final int ctx, final int reg, final int op) {
    final int value = this.doRollShift(ctx, op, 6);
    this.writeReg8(ctx, reg, value, this.gfx.getOperand());
  }

  private void doBIT(final int ctx, final int bit, final int reg) {
    final int val = this.readReg8(ctx, reg);
    final int result = val & (1 << bit);

    final int h;
    if (reg == 6) {
      this.spendNoMreq(ctx, this.lastAccessedAddress, 1);
      h = this.memptr >> 8;
    } else {
      h = val;
    }

    int f = this.regF;
    f = (f & FLAG_C) | FLAG_H | (h & FLAG_XY);

    if (result == 0) {
      f |= FLAG_PV | FLAG_Z;
    }

    if (bit == 7 && (val & 0x80) != 0) {
      f |= FLAG_S;
    }
    this.internalRegQ = f;
    this.regF = f & 0xFF;
  }

  private int doRES(final int ctx, final int bit, final int reg) {
    final int value = this.readReg8(ctx, reg) & ~(1 << bit);
    final long gfxResult = this.gfxMode ? Z80Gfx.doRes(bit, this.gfx.getOperand()) : 0L;
    this.gfx.latchOperand(gfxResult);
    this.writeReg8_UseCachedInstructionByte(ctx, reg, value, gfxResult);
    return value;
  }

  private int doSET(final int ctx, final int bit, final int reg) {
    final int value = this.readReg8(ctx, reg) | (1 << bit);
    final long gfxResult = this.gfxMode ? Z80Gfx.doSet(bit, this.gfx.getOperand()) : 0L;
    this.gfx.latchOperand(gfxResult);
    this.writeReg8_UseCachedInstructionByte(ctx, reg, value, gfxResult);
    return value;
  }

  private void doRESmem_LDreg(final int ctx, final int reg, final int bit) {
    final int value = this.doRES(ctx, bit, 6);
    this.writeReg8(ctx, reg, value, this.gfx.getOperand());
  }

  private void doSETmem_LDreg(final int ctx, final int reg, final int bit) {
    final int value = this.doSET(ctx, bit, 6);
    this.writeReg8(ctx, reg, value, this.gfx.getOperand());
  }

  private void doIN_C(final int ctx) {
    final int port = this.getRegisterPair(REGPAIR_BC);
    this.setMemPtr(port + 1);
    final int value = this._readport(ctx, port);
    final int f = (FTABLE_SZYXP[value] | (this.regF & FLAG_C));
    this.internalRegQ = f;
    this.regF = f & 0xFF;
  }

  private void doIN_C(final int ctx, final int y) {
    final int port = this.getRegisterPair(REGPAIR_BC);
    this.setMemPtr(port + 1);
    final int value = this._readport(ctx, port) & 0xFF;
    this.writeReg8(ctx, y, value, this.gfxMode ? Z80Gfx.broadcastByte(value) : 0L);

    final int f = (FTABLE_SZYXP[value] | (this.regF & FLAG_C));
    this.internalRegQ = f;
    this.regF = f & 0xFF;
  }

  private void doOUT_C(final int ctx) {
    final int port = this.getRegisterPair(REGPAIR_BC);
    this.setMemPtr(port + 1);
    this._writeport(ctx, port, 0);
  }

  private void doOUT_C(final int ctx, final int y) {
    final int port = this.getRegisterPair(REGPAIR_BC);
    this._writeport(ctx, port, this.readReg8(ctx, y));
    this.setMemPtr(port + 1);
  }

  private void doLD_mNN_RegP(final int ctx, final int p) {
    final int address = this._readNextPcAddressedWord(ctx);
    final int value = this.readReg16(p);
    if (this.gfxMode) {
      final int pref = this.normalizedPrefix();
      this._writemem8Gfx(ctx, address, value, this.gfx.readPairLow(p, pref, this.regSP));
      this._writemem8Gfx(ctx, address + 1, value >> 8, this.gfx.readPairHigh(p, pref, this.regSP));
    } else {
      this._writemem16(ctx, address, value);
    }
    this.setMemPtr(address + 1);
  }

  private void doLD_RegP_mNN(final int ctx, final int p) {
    final int addressSource = this._readNextPcAddressedWord(ctx);
    final int lo = this._readmem8Gfx(ctx, addressSource);
    final long gfxLo = this.gfx.getOperand();
    final int hi = this._readmem8Gfx(ctx, addressSource + 1);
    final long gfxHi = this.gfx.getOperand();
    this.writeReg16(p, lo | (hi << 8));
    if (this.gfxMode) {
      this.gfx.writePair(p, this.normalizedPrefix(), gfxHi, gfxLo);
    }
    this.setMemPtr(addressSource + 1);
  }

  private void doNEG() {
    int a = this.regA & 0xFF;
    int z = -a;
    int c = a ^ z;
    int f = FLAG_N | (c & FLAG_H);
    z &= 0xFF;
    f |= FTABLE_SZYX[z];
    c &= 0x0180;
    f |= FTABLE_OVERFLOW[c >>> 7];
    f |= c >>> (8 - FLAG_C_SHIFT);
    this.internalRegQ = f;
    this.regA = z & 0xFF;
    this.regF = f & 0xFF;
    if (this.gfxMode) {
      this.gfx.doNeg();
    }
  }

  private void doRETI(final int ctx) {
    doRET(ctx);
    this.bus.onRETI(this, ctx);
  }

  private void doRETN(final int ctx) {
    this.iff1 = this.iff2;
    this.nmiTrigger = false;
    doRET(ctx);
  }

  private void doIM(final int y) {
    switch (y) {
      case 4:
      case 0:
      case 5:
      case 1:
        this.im = 0;
        return;
      case 6:
      case 2:
        this.im = 1;
        return;
      case 7:
      case 3:
        this.im = 2;
        return;
    }
    throw new Error("unexpected IM index [" + y + ']');
  }

  private void doLD_I_A() {
    this.regI = this.regA;
    this.tiStates++;
  }

  private void doLD_R_A() {
    this.regR = this.regA;
    this.tiStates++;
  }

  private void doLD_A_I(final boolean signalIntActive) {
    final int value = this.regI;
    this.regA = value;
    if (this.gfxMode) {
      this.gfx.setRegA(Z80Gfx.broadcastByte(value));
    }

    final int f = (FTABLE_SZYX[value]
        | (this.iff2 && !(signalIntActive || this.nmiTrigger) ? FLAG_PV : 0)
        | (this.regF & FLAG_C));
    this.internalRegQ = f;
    this.regF = f & 0xFF;

    this.tiStates++;
  }

  private void doLD_A_R(final boolean signalIntActive) {
    final int value = this.regR;
    this.regA = value;
    if (this.gfxMode) {
      this.gfx.setRegA(Z80Gfx.broadcastByte(value));
    }

    final int f = (FTABLE_SZYX[value]
        | (this.iff2 && !(signalIntActive || this.nmiTrigger) ? FLAG_PV : 0)
        | (this.regF & FLAG_C));
    this.internalRegQ = f;
    this.regF = f & 0xFF;

    this.tiStates++;
  }

  private void doRRD(final int ctx) {
    int hl = this.getRegisterPair(REGPAIR_HL);
    final int a = this.regA & 0xFF;
    int x = this._readmem8GfxIndexed(ctx, hl, this.gfx.getRegH(), this.gfx.getRegL());
    final long gfxMem = this.gfxMode ? this.gfx.doRrd(this.gfx.getOperand()) : 0L;
    this.spendNoMreq(ctx, hl, 4);
    int y = (a & 0xf0) << 8;
    y |= ((x & 0x0f) << 8) | ((a & 0x0f) << 4) | (x >> 4);
    this._writemem8Gfx(ctx, hl, y, gfxMem);
    y >>>= 8;
    this.regA = y & 0xFF;
    final int f = (FTABLE_SZYXP[y] | (this.regF & FLAG_C));
    this.internalRegQ = f;
    this.regF = f & 0xFF;

    this.setMemPtr(hl + 1);
  }

  private void doRLD(final int ctx) {
    int hl = this.getRegisterPair(REGPAIR_HL);
    final int A = this.regA & 0xFF;
    int x = this._readmem8GfxIndexed(ctx, hl, this.gfx.getRegH(), this.gfx.getRegL());
    final long gfxMem = this.gfxMode ? this.gfx.doRld(this.gfx.getOperand()) : 0L;
    this.spendNoMreq(ctx, hl, 4);
    int y = (A & 0xf0) << 8;
    y |= (x << 4) | (A & 0x0f);
    this._writemem8Gfx(ctx, hl, y, gfxMem);
    y >>>= 8;
    this.regA = y & 0xFF;
    final int f = (FTABLE_SZYXP[y] | (this.regF & FLAG_C));
    this.regF = f & 0xFF;
    this.internalRegQ = f;

    this.setMemPtr(hl + 1);
  }

  private boolean doBLI(final int ctx, final int y, final int z, final boolean incomingInterrupt) {
    boolean insideLoop = false;
    switch (y) {
      case 4: {
        switch (z) {
          case 0:
            doLDI(ctx);
            break;
          case 1:
            doCPI(ctx);
            break;
          case 2:
            doINI_IND(ctx, true);
            break;
          case 3:
            doOUTI_OUTD(ctx, true);
            break;
          default:
            throw new Error("Unexpected Z index [" + z + ']');
        }
      }
      break;
      case 5: {
        switch (z) {
          case 0:
            doLDD(ctx);
            break;
          case 1:
            doCPD(ctx);
            break;
          case 2:
            doINI_IND(ctx, false);
            break;
          case 3:
            doOUTI_OUTD(ctx, false);
            break;
          default:
            throw new Error("Unexpected Z index [" + z + ']');
        }
      }
      break;
      case 6: {
        switch (z) {
          case 0:
            insideLoop = doLDIR(ctx);
            break;
          case 1:
            insideLoop = doCPIR(ctx);
            break;
          case 2:
            insideLoop = doINIR(ctx);
            break;
          case 3:
            insideLoop = doOTIR(ctx);
            break;
          default:
            throw new Error("Unexpected Z index [" + z + ']');
        }
      }
      break;
      case 7: {
        switch (z) {
          case 0:
            insideLoop = doLDDR(ctx);
            break;
          case 1:
            insideLoop = doCPDR(ctx);
            break;
          case 2:
            insideLoop = doINDR(ctx);
            break;
          case 3:
            insideLoop = doOTDR(ctx);
            break;
          default:
            throw new Error("Unexpected Z index [" + z + ']');
        }
      }
      break;
    }
    return insideLoop;
  }

  private void doLD_A_mBC(final int ctx) {
    final int regValue = this.getRegisterPair(REGPAIR_BC);
    this.regA = this._readmem8GfxIndexed(ctx, regValue, this.gfx.getRegB(), this.gfx.getRegC());
    if (this.gfxMode) {
      this.gfx.setRegA(this.gfx.getOperand());
    }
    this.setMemPtr(regValue + 1);
  }

  private boolean doLDIR(final int ctx) {
    final int destination = this.getRegisterPair(REGPAIR_DE);
    this.doLDI(ctx);
    final boolean continueRepeat = (this.regF & FLAG_PV) != 0;
    if (continueRepeat) {
      this.applyBlockRepeatExtraCycle(ctx, destination);
    }
    return continueRepeat;
  }

  private void applyBlockRepeatExtraCycle(final int ctx, final int address) {
    final int instructionAddress = (this.regPC - 2) & 0xFFFF;
    this.regPC = instructionAddress;
    this.setMemPtr(instructionAddress + 1);
    this.spendNoMreq(ctx, address, 5);
    this.updateBlockOperationFlagXY();
  }

  private void updateBlockOperationFlagXY() {
    final int f = ((this.regF & ~FLAG_XY) | ((this.regPC >> 8) & FLAG_XY)) & 0xFF;
    this.regF = f;
    this.internalRegQ = f;
  }

  private void doLD_A_mDE(final int ctx) {
    final int regValue = this.getRegisterPair(REGPAIR_DE);
    this.regA = this._readmem8GfxIndexed(ctx, regValue, this.gfx.getRegD(), this.gfx.getRegE());
    if (this.gfxMode) {
      this.gfx.setRegA(this.gfx.getOperand());
    }
    this.setMemPtr(regValue + 1);
  }

  private boolean doCPIR(final int ctx) {
    final int source = this.getRegisterPair(REGPAIR_HL);
    this.doCPI(ctx);
    final boolean continueRepeat = (this.regF & (FLAG_Z | FLAG_PV)) == FLAG_PV;
    if (continueRepeat) {
      this.applyBlockRepeatExtraCycle(ctx, source);
    }
    return continueRepeat;
  }

  private int doINI_IND(final int ctx, final boolean ini) {
    final int delta = ini ? 1 : -1;

    int hl = this.getRegisterPair(REGPAIR_HL);
    final int bc = this.getRegisterPair(REGPAIR_BC);
    final int data = this._readport(ctx, bc);
    this._writemem8Gfx(ctx, hl, data, this.gfxMode ? Z80Gfx.broadcastByte(data) : 0L);
    hl += delta;
    final int b = ((bc >>> 8) - 1) & 0xFF;
    this.regB = b & 0xFF;
    this.setRegisterPair(REGPAIR_HL, hl);
    if (this.gfxMode) {
      this.gfx.doIniInd(data, ini);
    }

    final int initemp2 = (data + (bc & 0xFF) + delta) & 0xff;
    final int f = ((data & 0x80) == 0 ? 0 : FLAG_N)
        | (initemp2 < data ? FLAG_HC : 0)
        | (FTABLE_SZYXP[(initemp2 & 0x07) ^ b] & FLAG_PV)
        | FTABLE_SZYX[b];
    this.regF = f & 0xFF;
    this.internalRegQ = f;

    this.setMemPtr(bc + delta);

    this.tiStates++;

    return data;
  }

  private void updateFlags_INxR_OTxR(final int data) {
    final int regB = this.regB & 0xFF;
    int flagP = this.regF & FLAG_PV;
    int flagH = this.regF & FLAG_H;

    final int regF = this.regF & 0xFF;

    if ((regF & FLAG_C) == 0) {
      flagP = flagP ^ (FTABLE_SZYXP[regB & 0x07] & FLAG_PV) ^ FLAG_PV;
    } else {
      if ((data & 0x80) == 0) {
        flagP = flagP ^ (FTABLE_SZYXP[(regB + 1) & 0x07] & FLAG_PV) ^ FLAG_PV;
        flagH = (regB & 0x0F) == 0x0F ? FLAG_H : 0;
      } else {
        flagP = flagP ^ (FTABLE_SZYXP[(regB - 1) & 0x07] & FLAG_PV) ^ FLAG_PV;
        flagH = (regB & 0x0F) == 0x00 ? FLAG_H : 0;
      }
    }

    final int f = ((regF & ~(FLAG_PV | FLAG_H)) | flagP | flagH) & 0xFF;
    this.regF = f;
    this.internalRegQ = f;
  }

  private boolean doINIR(final int ctx) {
    final int source = this.getRegisterPair(REGPAIR_HL);
    final int data = this.doINI_IND(ctx, true);
    final boolean continueRepeat = (this.regF & FLAG_Z) == 0;
    if (continueRepeat) {
      this.applyBlockRepeatExtraCycle(ctx, source);
      this.updateFlags_INxR_OTxR(data);
    }
    return continueRepeat;
  }

  private boolean doINDR(final int ctx) {
    final int source = this.getRegisterPair(REGPAIR_HL);
    final int data = this.doINI_IND(ctx, false);
    final boolean continueRepeat = (this.regF & FLAG_Z) == 0;
    if (continueRepeat) {
      this.applyBlockRepeatExtraCycle(ctx, source);
      this.updateFlags_INxR_OTxR(data);
    }
    return continueRepeat;
  }

  private void doLDI(final int ctx) {
    int hl = this.getRegisterPair(REGPAIR_HL);
    int de = this.getRegisterPair(REGPAIR_DE);
    final int destination = de;

    int value = this._readmem8GfxIndexed(ctx, hl++, this.gfx.getRegH(), this.gfx.getRegL());
    this._writemem8Gfx(ctx, de++, value, this.gfx.getOperand());

    this.setRegisterPair(REGPAIR_HL, hl);
    this.setRegisterPair(REGPAIR_DE, de);

    final int bc = (this.getRegisterPair(REGPAIR_BC) - 1) & 0xFFFF;
    this.setRegisterPair(REGPAIR_BC, bc);
    if (this.gfxMode) {
      this.gfx.incPair(2, 0x00);
      this.gfx.incPair(1, 0x00);
      this.gfx.decPair(0, 0x00);
    }

    int f = this.regF & FLAG_SZC;
    f |= bc == 0 ? 0 : FLAG_PV;
    value += this.regA & 0xFF;
    f |= value & FLAG_X;
    f |= (value << (FLAG_Y_SHIFT - 1)) & FLAG_Y;
    this.regF = f & 0xFF;
    this.internalRegQ = f;

    this.spendNoMreq(ctx, destination, 2);
  }

  private boolean doOTIR(final int ctx) {
    final int source = this.getRegisterPair(REGPAIR_HL);
    final int data = this.doOUTI_OUTD(ctx, true);
    final boolean continueRepeat = (this.regF & FLAG_Z) == 0;
    if (continueRepeat) {
      this.applyBlockRepeatExtraCycle(ctx, source);
      this.updateFlags_INxR_OTxR(data);
    }
    return continueRepeat;
  }

  private void doCPI(final int ctx) {
    int hl = this.getRegisterPair(REGPAIR_HL);
    final int source = hl;
    int n = this._readmem8(ctx, hl++);

    final int a = this.regA;
    final int z = a - n;
    this.setRegisterPair(REGPAIR_HL, hl);
    final int bc = (this.getRegisterPair(REGPAIR_BC) - 1) & 0xFFFF;
    this.setRegisterPair(REGPAIR_BC, bc);
    if (this.gfxMode) {
      this.gfx.incPair(2, 0x00);
      this.gfx.decPair(0, 0x00);
    }

    int f = (a ^ n ^ z) & FLAG_H;
    n = z - (f >>> FLAG_H_SHIFT);
    f |= (n << (FLAG_Y_SHIFT - 1)) & FLAG_Y;
    f |= n & FLAG_X;
    f |= FTABLE_SZYX[z & 0xff] & FLAG_SZ;
    f |= bc != 0 ? FLAG_PV : 0;
    f |= (f | FLAG_N | (this.regF & FLAG_C));
    this.regF = f & 0xFF;

    this.internalRegQ = f;

    this.setMemPtr(this.getMemPtr() + 1);

    this.spendNoMreq(ctx, source, 5);
  }

  private boolean doOTDR(final int ctx) {
    final int source = this.getRegisterPair(REGPAIR_HL);
    final int data = this.doOUTI_OUTD(ctx, false);
    final boolean continueRepeat = (this.regF & FLAG_Z) == 0;
    if (continueRepeat) {
      this.applyBlockRepeatExtraCycle(ctx, source);
      this.updateFlags_INxR_OTxR(data);
    }
    return continueRepeat;
  }

  private boolean doLDDR(final int ctx) {
    final int destination = this.getRegisterPair(REGPAIR_DE);
    this.doLDD(ctx);
    final boolean continueRepeat = this.getRegisterPair(REGPAIR_BC) != 0;
    if (continueRepeat) {
      this.applyBlockRepeatExtraCycle(ctx, destination);
    }
    return continueRepeat;
  }

  private int doOUTI_OUTD(final int ctx, final boolean inc) {
    final int delta = inc ? 1 : -1;

    final int bc = this.getRegisterPair(REGPAIR_BC);
    int hl = this.getRegisterPair(REGPAIR_HL);
    final int data = this._readmem8GfxIndexed(ctx, hl, this.gfx.getRegH(), this.gfx.getRegL());
    final long gfxData = this.gfx.getOperand();
    final int b = ((bc >>> 8) - 1) & 0xFF;
    this._writeport(ctx, (b << 8) | (bc & 0xFF), data);
    this.regB = b & 0xFF;

    hl += delta;
    this.setRegisterPair(REGPAIR_HL, hl);
    if (this.gfxMode) {
      this.gfx.doOutiOutd(gfxData, inc);
    }

    final int outitemp2 = (data + (hl & 0xFF)) & 0xFF;
    final int f = ((data & 0x80) == 0 ? 0 : FLAG_N)
        | (outitemp2 < data ? FLAG_HC : 0)
        | (FTABLE_SZYXP[(outitemp2 & 0x07) ^ b] & FLAG_PV)
        | FTABLE_SZYX[b];
    this.internalRegQ = f;
    this.regF = f & 0xFF;

    this.setMemPtr(((b << 8) | (bc & 0xFF)) + delta);

    this.tiStates++;

    return data;
  }

  private boolean doCPDR(final int ctx) {
    final int source = this.getRegisterPair(REGPAIR_HL);
    this.doCPD(ctx);
    final boolean continueRepeat = (this.regF & (FLAG_Z | FLAG_PV)) == FLAG_PV;
    if (continueRepeat) {
      this.applyBlockRepeatExtraCycle(ctx, source);
    }
    return continueRepeat;
  }

  public String getStateAsString() {
    String result = "PC=" + Utils.toHex(this.getRegister(Z80.REG_PC)) + ',' +
        "SP=" + Utils.toHex(this.getRegister(Z80.REG_SP)) + ',' +
        "IX=" + Utils.toHex(this.getRegister(Z80.REG_IX)) + ',' +
        "IY=" + Utils.toHex(this.getRegister(Z80.REG_IY)) + ',' +
        "AF=" + Utils.toHex(this.getRegisterPair(Z80.REGPAIR_AF)) + ',' +
        "BC=" + Utils.toHex(this.getRegisterPair(Z80.REGPAIR_BC)) + ',' +
        "DE=" + Utils.toHex(this.getRegisterPair(Z80.REGPAIR_DE)) + ',' +
        "HL=" + Utils.toHex(this.getRegisterPair(Z80.REGPAIR_HL)) + ',' +
        "AF'=" + Utils.toHex(this.getRegisterPair(Z80.REGPAIR_AF, true)) +
        ',' +
        "BC'=" + Utils.toHex(this.getRegisterPair(Z80.REGPAIR_BC, true)) +
        ',' +
        "DE'=" + Utils.toHex(this.getRegisterPair(Z80.REGPAIR_DE, true)) +
        ',' +
        "HL'=" + Utils.toHex(this.getRegisterPair(Z80.REGPAIR_HL, true)) +
        ',' +
        "R=" + Utils.toHex(this.getRegister(Z80.REG_R)) + ',' +
        "I=" + Utils.toHex(this.getRegister(Z80.REG_I)) + ',' +
        "IM=" + this.getIM() + ',' +
        "IFF1=" + this.iff1 + ',' +
        "IFF2=" + this.iff2 + ',' +
        "M1ExeByte=" + this.lastM1InstructionByte + ',' +
        "lastExeByte=" + this.lastInstructionByte;
    return result;
  }

  /**
   * Runs the three reset phases in one call.
   * Each phase adds 3 T-states to the current step count, 9 in total, and
   * the graphics XOR buffer is cleared. Unlike construction, the step count
   * is not zeroed afterwards.
   */
  public void doReset() {
    this._reset(0);
    this._reset(1);
    this._reset(2);
    this.gfx.clearScreenXorBuffer();
  }

  /**
   * Compares the programmer-visible registers of two CPUs.
   *
   * <p>Both register banks, PC, SP, IX, IY, I, R, the interrupt mode and both
   * IFF flags are compared. WZ, the prefix still in progress, the Q latch and
   * the graphics lanes are not. When {@code compareExe} is set, the last M1
   * opcode and the last instruction byte are compared as well.
   *
   * @param other the other CPU, not {@code null}
   * @param compareExe also compare the last fetched instruction bytes
   * @return {@code true} when the compared fields are equal
   */
  public boolean compareState(final Z80 other, final boolean compareExe) {
    if (this.regA != other.regA || this.regF != other.regF
        || this.regB != other.regB || this.regC != other.regC
        || this.regD != other.regD || this.regE != other.regE
        || this.regH != other.regH || this.regL != other.regL) {
      return false;
    }
    if (this.altA != other.altA || this.altF != other.altF
        || this.altB != other.altB || this.altC != other.altC
        || this.altD != other.altD || this.altE != other.altE
        || this.altH != other.altH || this.altL != other.altL) {
      return false;
    }
    if (this.im != other.im) {
      return false;
    }
    if (this.iff1 != other.iff1) {
      return false;
    }
    if (this.iff2 != other.iff2) {
      return false;
    }
    if (this.regI != other.regI) {
      return false;
    }
    if (this.regIX != other.regIX) {
      return false;
    }
    if (this.regIY != other.regIY) {
      return false;
    }
    if (this.regPC != other.regPC) {
      return false;
    }
    if (this.regR != other.regR) {
      return false;
    }
    if (compareExe && (this.lastM1InstructionByte != other.lastM1InstructionByte ||
        this.lastInstructionByte != other.lastInstructionByte)) {
      return false;
    }

    return this.regSP == other.regSP;
  }

  private void doLDD(final int ctx) {
    int hl = this.getRegisterPair(REGPAIR_HL);
    int de = this.getRegisterPair(REGPAIR_DE);
    final int destination = de;

    int x = this._readmem8GfxIndexed(ctx, hl--, this.gfx.getRegH(), this.gfx.getRegL());
    this._writemem8Gfx(ctx, de--, x, this.gfx.getOperand());

    this.setRegisterPair(REGPAIR_HL, hl);
    this.setRegisterPair(REGPAIR_DE, de);

    final int bc = (this.getRegisterPair(REGPAIR_BC) - 1) & 0xFFFF;
    this.setRegisterPair(REGPAIR_BC, bc);
    if (this.gfxMode) {
      this.gfx.decPair(2, 0x00);
      this.gfx.decPair(1, 0x00);
      this.gfx.decPair(0, 0x00);
    }

    int f = this.regF & FLAG_SZC;
    f |= bc != 0 ? FLAG_PV : 0;
    x += this.regA & 0xFF;
    f |= x & FLAG_X;
    f |= (x << (FLAG_Y_SHIFT - 1)) & FLAG_Y;
    this.regF = f & 0xFF;
    this.internalRegQ = f;

    this.spendNoMreq(ctx, destination, 2);
  }

  private void doCPD(final int ctx) {
    int hl = this.getRegisterPair(REGPAIR_HL);
    final int source = hl;
    int n = this._readmem8(ctx, hl--);
    final int a = this.regA;
    final int z = a - n;
    this.setRegisterPair(REGPAIR_HL, hl);
    final int bc = (this.getRegisterPair(REGPAIR_BC) - 1) & 0xFFFF;
    this.setRegisterPair(REGPAIR_BC, bc);
    if (this.gfxMode) {
      this.gfx.decPair(2, 0x00);
      this.gfx.decPair(0, 0x00);
    }

    int f = (a ^ n ^ z) & FLAG_H;
    n = z - (f >>> FLAG_H_SHIFT);
    f |= (n << (FLAG_Y_SHIFT - 1)) & FLAG_Y;
    f |= n & FLAG_X;
    f |= FTABLE_SZYX[z & 0xff] & FLAG_SZ;
    f |= bc != 0 ? FLAG_PV : 0;
    f |= FLAG_N | (this.regF & FLAG_C);
    this.internalRegQ = f;
    this.regF = f & 0xFF;

    this.setMemPtr(this.getMemPtr() - 1);

    this.spendNoMreq(ctx, source, 5);
  }

}