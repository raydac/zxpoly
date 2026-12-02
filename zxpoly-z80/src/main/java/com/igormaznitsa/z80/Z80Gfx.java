/*
 * Copyright (C) 2014-2026 Igor Maznitsa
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

import static java.util.Objects.checkIndex;
import static java.util.Objects.requireNonNull;

import java.util.Arrays;

/**
 * Eight Spec256 register lanes packed into {@code long} words.
 *
 * <p>Lane {@code p} occupies byte {@code p} of a word, bits {@code p * 8}
 * through {@code p * 8 + 7}. Arithmetic on these words is lane-local: a carry
 * out of bit 7 stays inside that byte and never spills into the next lane.
 * {@link #LANES} is 8.
 *
 * <p>Each lane has its own A–L, the alternate set, IX, IY and carry. Carry is
 * bit 0 of the lane byte in {@link #getFlagC()}; the other bits of that byte
 * are clear. PC, SP, I, R and every flag except carry belong to the main
 * {@link Z80}. A flags word built for a lane therefore repeats the main flags
 * and then replaces bit 0 with that lane's carry.
 *
 * <p>The leveled logical operations are not per-lane bitwise AND, OR and XOR.
 * They compare the two packed words from lane 7 downward. For each bit, the
 * highest lane in which the words differ decides which side wins, and that
 * choice is then used for the same bit in every lane. {@code XOR A,A} is the
 * exception and yields zero. The ordinary bitwise form is used when the
 * corresponding leveled flag is clear.
 *
 * <p>The screen-XOR buffer covers bitmap addresses {@code 0x4000}–{@code 0x57FF}.
 * {@code XOR (HL)} records the graphics word and the lane accumulators as a
 * key. The next store to the same address restores the previous word on every
 * lane whose accumulator still matches that key, and applies the XOR on the
 * others. Any other instruction disarms the pending XOR.
 */
public final class Z80Gfx {

  /**
   * Number of Spec256 lanes packed into one register word.
   */
  public static final int LANES = 8;

  private static final long MASK_01 = 0x0101010101010101L;
  private static final long MASK_7F = 0x7F7F7F7F7F7F7F7FL;
  private static final long MASK_80 = 0x8080808080808080L;
  private static final long MASK_FE = 0xFEFEFEFEFEFEFEFEL;
  private static final long MASK_0F = 0x0F0F0F0F0F0F0F0FL;
  private static final long MASK_F0 = 0xF0F0F0F0F0F0F0F0L;
  private static final long MASK_ALL = 0xFFFFFFFFFFFFFFFFL;

  private long regA;
  private long regB;
  private long regC;
  private long regD;
  private long regE;
  private long regH;
  private long regL;
  private long altA;
  private long altB;
  private long altC;
  private long altD;
  private long altE;
  private long altH;
  private long altL;
  private long regIXH;
  private long regIXL;
  private long regIYH;
  private long regIYL;
  private long flagC;
  private long altFlagC;
  private long operand;
  private static final int SCREEN_XOR_BASE = 0x4000;
  private static final int SCREEN_XOR_LAST = 0x57FF;
  private static final int SCREEN_XOR_CELLS = 0x1800;

  private boolean leveledXor;
  private boolean leveledOr;
  private boolean leveledAnd;
  private boolean screenXorBuffered;
  private boolean screenXorArmed;
  private int screenXorAddress;
  private long screenXorMemory;
  private long screenXorKey;
  private long[] xorPrevious;
  private long[] xorKey;
  private byte[] xorValid;

  /**
   * Lanes in the Z80 reset state: A and A' are {@code 0xFF} in every lane and
   * every carry is set. The other register words start at zero.
   */
  public Z80Gfx() {
    this.resetAccumulatorAndCarry();
  }

  /**
   * Copies one byte into every lane.
   *
   * @param value byte to repeat; only the low 8 bits are used
   * @return the byte in lane 0 through lane 7
   */
  public static long broadcastByte(final int value) {
    return (value & 0xFFL) * MASK_01;
  }

  /**
   * {@code true} when all eight lanes hold the same byte.
   *
   * @param planes packed lane word
   * @return {@code true} when every lane byte is equal
   */
  public static boolean isUniform(final long planes) {
    return planes == (planes & 0xFFL) * MASK_01;
  }

  /**
   * {@code true} when both the high and the low address words are uniform.
   * A graphics read can then use one address for every lane.
   *
   * @param highPlanes per-lane high address bytes
   * @param lowPlanes per-lane low address bytes
   * @return {@code true} when each word has the same byte in every lane
   */
  public static boolean isUniformPair(final long highPlanes, final long lowPlanes) {
    return isUniform(highPlanes) && isUniform(lowPlanes);
  }

  /**
   * The byte stored for one lane.
   *
   * @param planes packed lane word
   * @param plane lane 0–7
   * @return the lane byte, 0–255
   * @throws IndexOutOfBoundsException if {@code plane} is outside 0–7
   */
  public static int extractPlaneByte(final long planes, final int plane) {
    return (int) ((planes >>> (checkIndex(plane, LANES) << 3)) & 0xFFL);
  }

  /**
   * Replaces one lane and leaves the other seven unchanged.
   *
   * @param planes packed lane word
   * @param plane lane 0–7
   * @param value new lane byte; only the low 8 bits are used
   * @return the word with that lane replaced
   * @throws IndexOutOfBoundsException if {@code plane} is outside 0–7
   */
  public static long replacePlaneByte(final long planes, final int plane, final int value) {
    final int shift = checkIndex(plane, LANES) << 3;
    return (planes & ~(0xFFL << shift)) | ((value & 0xFFL) << shift);
  }

  /**
   * Adds the lanes of {@code right} to the lanes of {@code left} as unsigned
   * bytes. A carry out of a lane is discarded and does not enter the next
   * lane. The carry flag is not updated.
   *
   * @param left packed addend
   * @param right packed addend
   * @return the per-lane 8-bit sums
   */
  public static long add8PreservingCarry(final long left, final long right) {
    return ((left & MASK_7F) + (right & MASK_7F)) ^ ((left ^ right) & MASK_80);
  }

  /** Adds one to every lane. Carry out of a lane is discarded. */
  public static long inc8(final long value) {
    return add8PreservingCarry(value, MASK_01);
  }

  /** Subtracts one from every lane. Borrow out of a lane is discarded. */
  public static long dec8(final long value) {
    return add8PreservingCarry(value, MASK_ALL);
  }

  /**
   * Leveled maximum of two packed words.
   *
   * <p>Lanes are examined from 7 down to 0. For each bit, the highest lane in
   * which the two words differ selects the side that has 1 in that bit. The
   * resulting bit mask is applied to every lane, so the eight result bytes
   * are not eight independent maxima.
   *
   * @param leftPlanes packed left word
   * @param rightPlanes packed right word
   * @return the selected bits, with the same choice repeated on every lane
   */
  public static long maxPixelPlanes(final long leftPlanes, final long rightPlanes) {
    final long leftGreaterMask = compareLeftGreaterMask(leftPlanes, rightPlanes);
    return (leftPlanes & leftGreaterMask) | (rightPlanes & ~leftGreaterMask);
  }

  /**
   * Leveled minimum of two packed words. The comparison is the one described
   * by {@link #maxPixelPlanes}: a bit taken from the greater side there is
   * taken from the other side here.
   *
   * @param leftPlanes packed left word
   * @param rightPlanes packed right word
   * @return the selected bits, with the same choice repeated on every lane
   */
  public static long minPixelPlanes(final long leftPlanes, final long rightPlanes) {
    final long leftGreaterMask = compareLeftGreaterMask(leftPlanes, rightPlanes);
    return (rightPlanes & leftGreaterMask) | (leftPlanes & ~leftGreaterMask);
  }

  private static long compareLeftGreaterMask(final long leftPlanes, final long rightPlanes) {
    int undecided = 0xFF;
    int leftGreater = 0;
    for (int plane = LANES - 1; plane >= 0; plane--) {
      final int shift = plane << 3;
      final int leftByte = (int) ((leftPlanes >>> shift) & 0xFFL);
      final int rightByte = (int) ((rightPlanes >>> shift) & 0xFFL);
      final int diff = (leftByte ^ rightByte) & undecided;
      leftGreater |= diff & leftByte;
      undecided &= ~diff;
    }
    return broadcastByte(leftGreater);
  }

  /** Clears bit {@code bit} in every lane. {@code bit} is 0–7. */
  public static long doRes(final int bit, final long value) {
    return value & broadcastByte(~(1 << bit) & 0xFF);
  }

  /** Sets bit {@code bit} in every lane. {@code bit} is 0–7. */
  public static long doSet(final int bit, final long value) {
    return value | broadcastByte(1 << bit);
  }

  /**
   * Reset state of the accumulators and carries: every lane of A and A' is
   * {@code 0xFF}, and every lane carry is set. Matches a Z80 reset, which
   * sets A and F to {@code 0xFF}.
   */
  public void resetAccumulatorAndCarry() {
    this.regA = MASK_ALL;
    this.altA = MASK_ALL;
    this.flagC = MASK_01;
    this.altFlagC = MASK_01;
  }

  /**
   * Copies the lanes, the leveled-operation flags and the screen-XOR buffer.
   * The XOR tables are cloned, so later updates on either side stay separate.
   *
   * @param source lanes to copy, not {@code null}
   * @throws NullPointerException if {@code source} is {@code null}
   */
  public void copyFrom(final Z80Gfx source) {
    requireNonNull(source, "source must not be null");
    this.regA = source.regA;
    this.regB = source.regB;
    this.regC = source.regC;
    this.regD = source.regD;
    this.regE = source.regE;
    this.regH = source.regH;
    this.regL = source.regL;
    this.altA = source.altA;
    this.altB = source.altB;
    this.altC = source.altC;
    this.altD = source.altD;
    this.altE = source.altE;
    this.altH = source.altH;
    this.altL = source.altL;
    this.regIXH = source.regIXH;
    this.regIXL = source.regIXL;
    this.regIYH = source.regIYH;
    this.regIYL = source.regIYL;
    this.flagC = source.flagC;
    this.altFlagC = source.altFlagC;
    this.operand = source.operand;
    this.leveledXor = source.leveledXor;
    this.leveledOr = source.leveledOr;
    this.leveledAnd = source.leveledAnd;
    this.screenXorBuffered = source.screenXorBuffered;
    this.screenXorArmed = source.screenXorArmed;
    this.screenXorAddress = source.screenXorAddress;
    this.screenXorMemory = source.screenXorMemory;
    this.screenXorKey = source.screenXorKey;
    this.xorPrevious = source.xorPrevious == null ? null : source.xorPrevious.clone();
    this.xorKey = source.xorKey == null ? null : source.xorKey.clone();
    this.xorValid = source.xorValid == null ? null : source.xorValid.clone();
  }

  /**
   * Copies the main CPU's registers into every lane. IX and IY are split into
   * their high and low bytes. Carry is taken from the main F and F' and is
   * therefore the same in every lane after this call.
   *
   * @param mainCpu CPU whose registers are broadcast, not {@code null}
   * @throws NullPointerException if {@code mainCpu} is {@code null}
   */
  public void syncFromMain(final Z80 mainCpu) {
    requireNonNull(mainCpu, "mainCpu must not be null");
    this.regA = broadcastByte(mainCpu.getRegister(Z80.REG_A, false));
    this.regB = broadcastByte(mainCpu.getRegister(Z80.REG_B, false));
    this.regC = broadcastByte(mainCpu.getRegister(Z80.REG_C, false));
    this.regD = broadcastByte(mainCpu.getRegister(Z80.REG_D, false));
    this.regE = broadcastByte(mainCpu.getRegister(Z80.REG_E, false));
    this.regH = broadcastByte(mainCpu.getRegister(Z80.REG_H, false));
    this.regL = broadcastByte(mainCpu.getRegister(Z80.REG_L, false));
    this.altA = broadcastByte(mainCpu.getRegister(Z80.REG_A, true));
    this.altB = broadcastByte(mainCpu.getRegister(Z80.REG_B, true));
    this.altC = broadcastByte(mainCpu.getRegister(Z80.REG_C, true));
    this.altD = broadcastByte(mainCpu.getRegister(Z80.REG_D, true));
    this.altE = broadcastByte(mainCpu.getRegister(Z80.REG_E, true));
    this.altH = broadcastByte(mainCpu.getRegister(Z80.REG_H, true));
    this.altL = broadcastByte(mainCpu.getRegister(Z80.REG_L, true));

    final int ix = mainCpu.getRegister(Z80.REG_IX);
    this.regIXH = broadcastByte(ix >>> 8);
    this.regIXL = broadcastByte(ix);

    final int iy = mainCpu.getRegister(Z80.REG_IY);
    this.regIYH = broadcastByte(iy >>> 8);
    this.regIYL = broadcastByte(iy);

    this.flagC = (mainCpu.getRegister(Z80.REG_F, false) & Z80.FLAG_C) != 0 ? MASK_01 : 0L;
    this.altFlagC = (mainCpu.getRegister(Z80.REG_F, true) & Z80.FLAG_C) != 0 ? MASK_01 : 0L;
  }

  public boolean isLeveledXor() {
    return this.leveledXor;
  }

  public boolean isLeveledOr() {
    return this.leveledOr;
  }

  public boolean isLeveledAnd() {
    return this.leveledAnd;
  }

  /**
   * Selects the leveled form of {@code XOR}, {@code OR} and {@code AND}.
   * A flag left clear keeps the ordinary bitwise operation on the packed words.
   *
   * @param xor {@code XOR} uses the leveled maximum, except {@code XOR A,A}
   * @param or {@code OR} uses the leveled maximum
   * @param and {@code AND} uses the leveled minimum
   */
  public void setLeveledLogicalOps(final boolean xor, final boolean or, final boolean and) {
    this.leveledXor = xor;
    this.leveledOr = or;
    this.leveledAnd = and;
  }

  /**
   * Enables or disables the screen-XOR buffer and drops any recorded cells.
   * Enabling allocates the bitmap tables. Disabling keeps the tables but
   * {@link #armScreenXor} then ignores new XOR operations.
   *
   * @param enabled {@code true} to record and restore repeated screen XORs
   */
  public void setScreenXorBuffered(final boolean enabled) {
    this.screenXorBuffered = enabled;
    this.clearScreenXorBuffer();
    if (enabled) {
      this.ensureScreenXorBuffers();
    }
  }

  /** Drops the armed XOR and every recorded bitmap cell. */
  public void clearScreenXorBuffer() {
    this.screenXorArmed = false;
    if (this.xorValid != null) {
      Arrays.fill(this.xorPrevious, 0L);
      Arrays.fill(this.xorKey, 0L);
      Arrays.fill(this.xorValid, (byte) 0);
    }
  }

  /**
   * Cancels a XOR that was armed and not yet stored. Called when the next
   * instruction is not the matching screen store.
   */
  public void disarmScreenXor() {
    this.screenXorArmed = false;
  }

  /**
   * Arms a screen XOR if buffering is on and {@code address} is in the bitmap
   * ({@code 0x4000}–{@code 0x57FF}). The current lane accumulators are the key.
   * Outside that range, or with buffering off, any pending XOR is disarmed.
   *
   * @param address address of the bitmap byte about to be updated
   * @param memoryBefore graphics word at {@code address} before the XOR
   */
  public void armScreenXor(final int address, final long memoryBefore) {
    this.screenXorArmed = false;
    if (!this.screenXorBuffered || address < SCREEN_XOR_BASE || address > SCREEN_XOR_LAST) {
      return;
    }

    this.ensureScreenXorBuffers();
    this.screenXorArmed = true;
    this.screenXorAddress = address;
    this.screenXorMemory = memoryBefore;
    this.screenXorKey = this.regA;
  }

  /**
   * Applies an armed screen XOR to one address and disarms it.
   *
   * <p>For each lane, a repeated XOR with the same accumulator key restores
   * the graphics byte saved by the previous XOR at this cell. A different key
   * stores {@code xorResult} for that lane and remembers the byte that was
   * there before, together with the new key. A different address, or no armed
   * XOR, returns {@code xorResult} unchanged.
   *
   * @param address address being stored
   * @param xorResult graphics word produced by the XOR
   * @return the word that should be written
   */
  public long consumeScreenXor(final int address, final long xorResult) {
    if (!this.screenXorArmed) {
      return xorResult;
    }

    this.screenXorArmed = false;
    if (address != this.screenXorAddress || this.xorPrevious == null) {
      return xorResult;
    }

    final int slot = address - SCREEN_XOR_BASE;
    final long previous = this.xorPrevious[slot];
    final long storedKey = this.xorKey[slot];
    final int valid = this.xorValid[slot] & 0xFF;
    long written = 0L;
    long nextPrevious = 0L;
    long nextKey = 0L;
    int nextValid = 0;
    for (int plane = 0; plane < LANES; plane++) {
      final int shift = plane << 3;
      final int keyByte = (int) ((this.screenXorKey >>> shift) & 0xFFL);
      final int memoryByte = (int) ((this.screenXorMemory >>> shift) & 0xFFL);
      final int resultByte = (int) ((xorResult >>> shift) & 0xFFL);
      final boolean sameKey = (valid & (1 << plane)) != 0
          && keyByte == (int) ((storedKey >>> shift) & 0xFFL);
      final int storedPrevious = (int) ((previous >>> shift) & 0xFFL);
      written |= (long) (sameKey ? storedPrevious : resultByte) << shift;
      if (!sameKey) {
        nextPrevious |= (long) memoryByte << shift;
        nextKey |= (long) keyByte << shift;
        nextValid |= 1 << plane;
      }
    }
    this.xorPrevious[slot] = nextPrevious;
    this.xorKey[slot] = nextKey;
    this.xorValid[slot] = (byte) nextValid;
    return written;
  }

  private void ensureScreenXorBuffers() {
    if (this.xorPrevious != null) {
      return;
    }

    this.xorPrevious = new long[SCREEN_XOR_CELLS];
    this.xorKey = new long[SCREEN_XOR_CELLS];
    this.xorValid = new byte[SCREEN_XOR_CELLS];
  }

  /** Packed A. {@link #getRegB()} through {@link #getRegL()} use the same lane layout. */
  public long getRegA() {
    return this.regA;
  }

  public void setRegA(final long value) {
    this.regA = value;
  }

  public long getRegB() {
    return this.regB;
  }

  public void setRegB(final long value) {
    this.regB = value;
  }

  public long getRegC() {
    return this.regC;
  }

  public long getRegD() {
    return this.regD;
  }

  public long getRegE() {
    return this.regE;
  }

  public long getRegH() {
    return this.regH;
  }

  public long getRegL() {
    return this.regL;
  }

  /**
   * Per-lane carry. Bit 0 of each lane byte is that lane's carry; the other
   * bits of the byte are clear.
   */
  public long getFlagC() {
    return this.flagC;
  }

  /**
   * Graphics word of the value just read from a register or from memory.
   * The following ALU operation or store consumes it.
   */
  public long getOperand() {
    return this.operand;
  }

  /** Remembers the graphics word of a value that was just read. */
  public void latchOperand(final long value) {
    this.operand = value;
  }

  /**
   * Flags word for a stack push or a lane read of F. Every lane receives
   * {@code mainFlags} with its carry bit cleared, then bit 0 is replaced by
   * this lane's carry.
   *
   * @param mainFlags flags from the main CPU, including its own carry
   * @return eight flag bytes, differing only in bit 0
   */
  public long buildFlagsPlanes(final int mainFlags) {
    return broadcastByte(mainFlags & ~Z80.FLAG_C) | this.flagC;
  }

  /**
   * Keeps bit 0 of each lane as the new carry and discards the other flag bits.
   * Used when F is popped or written: the main CPU keeps S, Z, H, P/V and N.
   *
   * @param flagsPlanes flag bytes whose bit 0 is the carry to store
   */
  public void setCarryFromFlagsPlanes(final long flagsPlanes) {
    this.flagC = flagsPlanes & MASK_01;
  }

  /**
   * Register word selected by a Z80 operand code.
   *
   * <p>Codes 0–3 are B, C, D and E. Code 4 is H, IXH or IYH and code 5 is L,
   * IXL or IYL, chosen by {@code normalizedPrefix}: 0 for the main pair,
   * {@code 0xDD} for IX and {@code 0xFD} for IY. Code 7 is A. Code 6 is a
   * memory operand and is not accepted here.
   *
   * @param regCode operand field from the opcode, 0–5 or 7
   * @param normalizedPrefix 0, {@code 0xDD} or {@code 0xFD}
   * @return the packed register
   * @throws IllegalArgumentException if the code or the prefix is not one of those
   */
  public long readReg8ByOpcodeIndex(final int regCode, final int normalizedPrefix) {
    return switch (regCode) {
      case 0 -> this.regB;
      case 1 -> this.regC;
      case 2 -> this.regD;
      case 3 -> this.regE;
      case 4 -> switch (normalizedPrefix) {
        case 0x00 -> this.regH;
        case 0xDD -> this.regIXH;
        case 0xFD -> this.regIYH;
        default -> throw new IllegalArgumentException("Unexpected prefix: " + normalizedPrefix);
      };
      case 5 -> switch (normalizedPrefix) {
        case 0x00 -> this.regL;
        case 0xDD -> this.regIXL;
        case 0xFD -> this.regIYL;
        default -> throw new IllegalArgumentException("Unexpected prefix: " + normalizedPrefix);
      };
      case 7 -> this.regA;
      default -> throw new IllegalArgumentException("Unexpected register code: " + regCode);
    };
  }

  /**
   * Writes a register selected by the same codes as
   * {@link #readReg8ByOpcodeIndex}.
   *
   * <p>When {@code indexedCb} is set, codes 4 and 5 write H and L even if the
   * prefix is {@code 0xDD} or {@code 0xFD}. That is the undocumented
   * {@code DDCB} and {@code FDCB} form, which names the main registers rather
   * than the index halves.
   *
   * @param regCode operand field from the opcode, 0–5 or 7
   * @param normalizedPrefix 0, {@code 0xDD} or {@code 0xFD}
   * @param indexedCb {@code true} for a {@code DDCB} or {@code FDCB} register write
   * @param value packed lane word to store
   * @throws IllegalArgumentException if the code or the prefix is not valid
   */
  public void writeReg8ByOpcodeIndex(
      final int regCode,
      final int normalizedPrefix,
      final boolean indexedCb,
      final long value
  ) {
    switch (regCode) {
      case 0 -> this.regB = value;
      case 1 -> this.regC = value;
      case 2 -> this.regD = value;
      case 3 -> this.regE = value;
      case 4 -> {
        if (indexedCb || normalizedPrefix == 0x00) {
          this.regH = value;
        } else if (normalizedPrefix == 0xDD) {
          this.regIXH = value;
        } else if (normalizedPrefix == 0xFD) {
          this.regIYH = value;
        } else {
          throw new IllegalArgumentException("Unexpected prefix: " + normalizedPrefix);
        }
      }
      case 5 -> {
        if (indexedCb || normalizedPrefix == 0x00) {
          this.regL = value;
        } else if (normalizedPrefix == 0xDD) {
          this.regIXL = value;
        } else if (normalizedPrefix == 0xFD) {
          this.regIYL = value;
        } else {
          throw new IllegalArgumentException("Unexpected prefix: " + normalizedPrefix);
        }
      }
      case 7 -> this.regA = value;
      default -> throw new IllegalArgumentException("Unexpected register code: " + regCode);
    }
  }

  /**
   * High byte of a register pair.
   *
   * <p>Index 0 is B, 1 is D and 2 is H, IXH or IYH according to
   * {@code normalizedPrefix}. Index 3 is the main CPU's SP, copied into every
   * lane: SP is not stored per lane.
   *
   * @param pairIndex 0–3, the pair field of the opcode
   * @param normalizedPrefix 0, {@code 0xDD} or {@code 0xFD}; used only for index 2
   * @param mainSp current SP of the main CPU, used only for index 3
   * @return the packed high bytes
   */
  public long readPairHigh(final int pairIndex, final int normalizedPrefix, final int mainSp) {
    return switch (pairIndex) {
      case 0 -> this.regB;
      case 1 -> this.regD;
      case 2 -> this.readIndexOrHlHigh(normalizedPrefix);
      case 3 -> broadcastByte(mainSp >>> 8);
      default -> throw new IllegalArgumentException("Unexpected pair index: " + pairIndex);
    };
  }

  /**
   * Low byte of a register pair. The indexes are those of
   * {@link #readPairHigh}: C, E, L or the index low byte, and the low byte of
   * the main SP for index 3.
   *
   * @param pairIndex 0–3
   * @param normalizedPrefix 0, {@code 0xDD} or {@code 0xFD}; used only for index 2
   * @param mainSp current SP of the main CPU, used only for index 3
   * @return the packed low bytes
   */
  public long readPairLow(final int pairIndex, final int normalizedPrefix, final int mainSp) {
    return switch (pairIndex) {
      case 0 -> this.regC;
      case 1 -> this.regE;
      case 2 -> this.readIndexOrHlLow(normalizedPrefix);
      case 3 -> broadcastByte(mainSp);
      default -> throw new IllegalArgumentException("Unexpected pair index: " + pairIndex);
    };
  }

  /**
   * Writes both bytes of a pair. Index 3 is SP and is ignored, because the
   * main CPU owns SP.
   *
   * @param pairIndex 0–3
   * @param normalizedPrefix 0, {@code 0xDD} or {@code 0xFD}; used only for index 2
   * @param highPlanes packed high bytes
   * @param lowPlanes packed low bytes
   */
  public void writePair(
      final int pairIndex,
      final int normalizedPrefix,
      final long highPlanes,
      final long lowPlanes
  ) {
    switch (pairIndex) {
      case 0 -> {
        this.regB = highPlanes;
        this.regC = lowPlanes;
      }
      case 1 -> {
        this.regD = highPlanes;
        this.regE = lowPlanes;
      }
      case 2 -> this.writeIndexOrHl(normalizedPrefix, highPlanes, lowPlanes);
      case 3 -> {
      }
      default -> throw new IllegalArgumentException("Unexpected pair index: " + pairIndex);
    }
  }

  /**
   * High byte pushed by {@code PUSH}. Indexes 0–2 are the same pairs as
   * {@link #readPairHigh}. Index 3 is AF, so the high byte is A.
   *
   * @param pairIndex 0–3
   * @param normalizedPrefix 0, {@code 0xDD} or {@code 0xFD}; used only for index 2
   * @return the packed high bytes
   */
  public long readStackPairHigh(final int pairIndex, final int normalizedPrefix) {
    return switch (pairIndex) {
      case 0 -> this.regB;
      case 1 -> this.regD;
      case 2 -> this.readIndexOrHlHigh(normalizedPrefix);
      case 3 -> this.regA;
      default -> throw new IllegalArgumentException("Unexpected stack pair index: " + pairIndex);
    };
  }

  /**
   * Low byte pushed by {@code PUSH}. Index 3 is F: the main flags with each
   * lane's own carry in bit 0. The other indexes are the low bytes of BC, DE
   * and HL or the index.
   *
   * @param pairIndex 0–3
   * @param normalizedPrefix 0, {@code 0xDD} or {@code 0xFD}; used only for index 2
   * @param mainFlags flags of the main CPU, used only for index 3
   * @return the packed low bytes
   */
  public long readStackPairLow(
      final int pairIndex,
      final int normalizedPrefix,
      final int mainFlags
  ) {
    return switch (pairIndex) {
      case 0 -> this.regC;
      case 1 -> this.regE;
      case 2 -> this.readIndexOrHlLow(normalizedPrefix);
      case 3 -> this.buildFlagsPlanes(mainFlags);
      default -> throw new IllegalArgumentException("Unexpected stack pair index: " + pairIndex);
    };
  }

  /**
   * Writes a pair popped from the stack. Index 3 writes A from
   * {@code highPlanes} and takes each lane's carry from bit 0 of
   * {@code lowPlanes}. The other flag bits are left to the main CPU.
   *
   * @param pairIndex 0–3
   * @param normalizedPrefix 0, {@code 0xDD} or {@code 0xFD}; used only for index 2
   * @param highPlanes packed high bytes
   * @param lowPlanes packed low bytes
   */
  public void writeStackPair(
      final int pairIndex,
      final int normalizedPrefix,
      final long highPlanes,
      final long lowPlanes
  ) {
    switch (pairIndex) {
      case 0 -> {
        this.regB = highPlanes;
        this.regC = lowPlanes;
      }
      case 1 -> {
        this.regD = highPlanes;
        this.regE = lowPlanes;
      }
      case 2 -> this.writeIndexOrHl(normalizedPrefix, highPlanes, lowPlanes);
      case 3 -> {
        this.regA = highPlanes;
        this.setCarryFromFlagsPlanes(lowPlanes);
      }
      default -> throw new IllegalArgumentException("Unexpected stack pair index: " + pairIndex);
    }
  }

  /**
   * Increments a register pair in every lane. Index 3 is SP and is ignored.
   * Carry between the low and high byte stays inside the lane.
   *
   * @param pairIndex 0–3
   * @param normalizedPrefix 0, {@code 0xDD} or {@code 0xFD}; used only for index 2
   */
  public void incPair(final int pairIndex, final int normalizedPrefix) {
    if (pairIndex == 3) {
      return;
    }
    final long high = this.readPairHigh(pairIndex, normalizedPrefix, 0);
    final long low = this.readPairLow(pairIndex, normalizedPrefix, 0);
    final long lowSum = (low & MASK_7F) + MASK_01;
    final long carry = ((low & lowSum) >>> 7) & MASK_01;
    final long newLow = lowSum ^ (low & MASK_80);
    final long newHigh = add8PreservingCarry(high, carry);
    this.writePair(pairIndex, normalizedPrefix, newHigh, newLow);
  }

  /**
   * Decrements a register pair in every lane. Index 3 is SP and is ignored.
   *
   * @param pairIndex 0–3
   * @param normalizedPrefix 0, {@code 0xDD} or {@code 0xFD}; used only for index 2
   */
  public void decPair(final int pairIndex, final int normalizedPrefix) {
    if (pairIndex == 3) {
      return;
    }
    final long high = this.readPairHigh(pairIndex, normalizedPrefix, 0);
    final long low = this.readPairLow(pairIndex, normalizedPrefix, 0);
    final long borrow = (~(((low & MASK_7F) + MASK_7F) | low) >>> 7) & MASK_01;
    final long newLow = dec8(low);
    final long newHigh = add8PreservingCarry(high, borrow * 0xFFL);
    this.writePair(pairIndex, normalizedPrefix, newHigh, newLow);
  }

  /**
   * Adds a pair to HL, IX or IY in every lane and records the carry out of
   * each byte in {@link #getFlagC()}. The high-byte addition uses the carry
   * produced by the low byte. Index 3 reads the main SP.
   *
   * @param pairIndex 0–3, the source pair
   * @param normalizedPrefix 0, {@code 0xDD} or {@code 0xFD}; selects HL, IX or IY as the destination
   * @param mainSp current SP, used when {@code pairIndex} is 3
   */
  public void addHlPair(final int pairIndex, final int normalizedPrefix, final int mainSp) {
    final long dstHigh = this.readIndexOrHlHigh(normalizedPrefix);
    final long dstLow = this.readIndexOrHlLow(normalizedPrefix);
    final long srcHigh = this.readPairHigh(pairIndex, normalizedPrefix, mainSp);
    final long srcLow = this.readPairLow(pairIndex, normalizedPrefix, mainSp);

    final long resLow = this.add8UpdatingCarry(dstLow, srcLow, 0L);
    final long resHigh = this.add8UpdatingCarry(dstHigh, srcHigh, this.flagC);
    this.writeIndexOrHl(normalizedPrefix, resHigh, resLow);
  }

  /**
   * Adds a pair and the current per-lane carry to HL. IX and IY are not
   * affected: {@code ADC HL,} always names HL. The new carry is kept per lane.
   *
   * @param pairIndex 0–3
   * @param mainSp current SP, used when {@code pairIndex} is 3
   */
  public void adcHlPair(final int pairIndex, final int mainSp) {
    final long srcHigh = this.readPairHigh(pairIndex, 0x00, mainSp);
    final long srcLow = this.readPairLow(pairIndex, 0x00, mainSp);

    final long resLow = this.add8UpdatingCarry(this.regL, srcLow, this.flagC);
    final long resHigh = this.add8UpdatingCarry(this.regH, srcHigh, this.flagC);
    this.regH = resHigh;
    this.regL = resLow;
  }

  /**
   * Subtracts a pair and the current per-lane carry from HL. The new borrow
   * is stored as the lane carry.
   *
   * @param pairIndex 0–3
   * @param mainSp current SP, used when {@code pairIndex} is 3
   */
  public void sbcHlPair(final int pairIndex, final int mainSp) {
    final long srcHigh = this.readPairHigh(pairIndex, 0x00, mainSp);
    final long srcLow = this.readPairLow(pairIndex, 0x00, mainSp);

    final long resLow = this.sub8UpdatingCarry(this.regL, srcLow, this.flagC);
    final long resHigh = this.sub8UpdatingCarry(this.regH, srcHigh, this.flagC);
    this.regH = resHigh;
    this.regL = resLow;
  }

  /** Exchanges A with A' and the current carry with the alternate carry. */
  public void exchangeAf() {
    final long tmpA = this.regA;
    this.regA = this.altA;
    this.altA = tmpA;

    final long tmpC = this.flagC;
    this.flagC = this.altFlagC;
    this.altFlagC = tmpC;
  }

  /** Exchanges B–L with their alternates. A and carry are exchanged by {@link #exchangeAf()}. */
  public void exchangeAllGp() {
    long tmp = this.regB;
    this.regB = this.altB;
    this.altB = tmp;

    tmp = this.regC;
    this.regC = this.altC;
    this.altC = tmp;

    tmp = this.regD;
    this.regD = this.altD;
    this.altD = tmp;

    tmp = this.regE;
    this.regE = this.altE;
    this.altE = tmp;

    tmp = this.regH;
    this.regH = this.altH;
    this.altH = tmp;

    tmp = this.regL;
    this.regL = this.altL;
    this.altL = tmp;
  }

  /** Exchanges DE with HL in every lane. */
  public void exchangeDeHl() {
    long tmp = this.regD;
    this.regD = this.regH;
    this.regH = tmp;

    tmp = this.regE;
    this.regE = this.regL;
    this.regL = tmp;
  }

  /** Rotates A left through itself and stores the outgoing bit 7 as the lane carry. */
  public void doRlca() {
    final long carry = (this.regA >>> 7) & MASK_01;
    this.regA = ((this.regA << 1) & MASK_FE) | carry;
    this.flagC = carry;
  }

  /** Rotates A right through itself and stores the outgoing bit 0 as the lane carry. */
  public void doRrca() {
    final long carry = this.regA & MASK_01;
    this.regA = ((this.regA >>> 1) & MASK_7F) | (carry << 7);
    this.flagC = carry;
  }

  /** Rotates A left through the lane carry. */
  public void doRla() {
    final long carry = (this.regA >>> 7) & MASK_01;
    this.regA = ((this.regA << 1) & MASK_FE) | this.flagC;
    this.flagC = carry;
  }

  /** Rotates A right through the lane carry. */
  public void doRra() {
    final long carry = this.regA & MASK_01;
    this.regA = ((this.regA >>> 1) & MASK_7F) | (this.flagC << 7);
    this.flagC = carry;
  }

  /** Inverts every bit of A in every lane. */
  public void doCpl() {
    this.regA = ~this.regA;
  }

  /** Sets the carry of every lane. */
  public void doScf() {
    this.flagC = MASK_01;
  }

  /** Inverts the carry of every lane. */
  public void doCcf() {
    this.flagC ^= MASK_01;
  }

  /** Replaces A with its two's complement in every lane and records the borrow. */
  public void doNeg() {
    this.regA = this.sub8UpdatingCarry(0L, this.regA, 0L);
  }

  /**
   * Decimal-adjusts A in every lane. Half-carry and the subtract flag come
   * from the main CPU and are therefore the same for every lane. Carry in and
   * the adjusted value are per lane, and the resulting carry is stored per lane.
   *
   * @param mainFlagsBeforeDaa main F before {@code DAA}, supplying H and N
   */
  public void doDaa(final int mainFlagsBeforeDaa) {
    final boolean halfCarry = (mainFlagsBeforeDaa & Z80.FLAG_H) != 0;
    final boolean subtract = (mainFlagsBeforeDaa & Z80.FLAG_N) != 0;
    long nextA = 0L;
    long nextC = 0L;
    for (int plane = 0; plane < LANES; plane++) {
      final int shift = plane << 3;
      final int a = (int) ((this.regA >>> shift) & 0xFFL);
      final boolean carryIn = ((this.flagC >>> shift) & 1L) != 0L;
      int delta = 0;
      if (a > 0x99 || carryIn) {
        nextC |= 1L << shift;
        delta = 0x60;
      }
      if ((a & 0x0F) > 0x09 || halfCarry) {
        delta += 0x06;
      }
      final long adjusted = (subtract ? a - delta : a + delta) & 0xFFL;
      nextA |= adjusted << shift;
    }
    this.regA = nextA;
    this.flagC = nextC;
  }

  /**
   * ALU operation on A. The operation codes are the Z80 ALU field: 0 add,
   * 1 add with carry, 2 subtract, 3 subtract with carry, 4 and, 5 xor, 6 or,
   * 7 compare. Compare updates the lane carry and does not write A.
   *
   * <p>When the matching leveled flag is set, AND uses {@link #minPixelPlanes},
   * OR uses {@link #maxPixelPlanes}, and XOR does too unless {@code regCode}
   * is 7 ({@code XOR A}), which yields zero. Otherwise the operation is the
   * ordinary bitwise one on the packed words. Add and subtract always work
   * per lane and update the lane carry.
   *
   * @param op ALU field, 0–7
   * @param regCode source register code; only 7 is special, for leveled {@code XOR A}
   * @param value packed operand
   * @throws IllegalArgumentException if {@code op} is outside 0–7
   */
  public void doAluAccumulator(final int op, final int regCode, final long value) {
    switch (op) {
      case 0 -> this.regA = this.add8UpdatingCarry(this.regA, value, 0L);
      case 1 -> this.regA = this.add8UpdatingCarry(this.regA, value, this.flagC);
      case 2 -> this.regA = this.sub8UpdatingCarry(this.regA, value, 0L);
      case 3 -> this.regA = this.sub8UpdatingCarry(this.regA, value, this.flagC);
      case 4 -> {
        this.regA = this.leveledAnd ? minPixelPlanes(this.regA, value) : (this.regA & value);
        this.flagC = 0L;
      }
      case 5 -> {
        this.regA = this.leveledXor
            ? (regCode == 7 ? 0L : maxPixelPlanes(this.regA, value))
            : (this.regA ^ value);
        this.flagC = 0L;
      }
      case 6 -> {
        this.regA = this.leveledOr ? maxPixelPlanes(this.regA, value) : (this.regA | value);
        this.flagC = 0L;
      }
      case 7 -> this.sub8UpdatingCarry(this.regA, value, 0L);
      default -> throw new IllegalArgumentException("Unexpected ALU operation: " + op);
    }
  }

  /**
   * Shifts one packed word and stores the outgoing bit as the lane carry.
   * The codes follow the CB shift field: 0 rotate left circular, 1 rotate
   * right circular, 2 rotate left through carry, 3 rotate right through carry,
   * 4 shift left arithmetic, 5 shift right arithmetic, 6 shift left and set
   * bit 0, 7 shift right logical. The shifted word is returned and is not
   * written back to a register here.
   *
   * @param op shift field, 0–7
   * @param value packed word to shift
   * @return the shifted lanes
   * @throws IllegalArgumentException if {@code op} is outside 0–7
   */
  public long doRollShift(final int op, final long value) {
    return switch (op) {
      case 0 -> {
        final long carry = (value >>> 7) & MASK_01;
        this.flagC = carry;
        yield ((value << 1) & MASK_FE) | carry;
      }
      case 1 -> {
        final long carry = value & MASK_01;
        this.flagC = carry;
        yield ((value >>> 1) & MASK_7F) | (carry << 7);
      }
      case 2 -> {
        final long carry = (value >>> 7) & MASK_01;
        final long res = ((value << 1) & MASK_FE) | this.flagC;
        this.flagC = carry;
        yield res;
      }
      case 3 -> {
        final long carry = value & MASK_01;
        final long res = ((value >>> 1) & MASK_7F) | (this.flagC << 7);
        this.flagC = carry;
        yield res;
      }
      case 4 -> {
        this.flagC = (value >>> 7) & MASK_01;
        yield (value << 1) & MASK_FE;
      }
      case 5 -> {
        this.flagC = value & MASK_01;
        yield (value & MASK_80) | ((value >>> 1) & MASK_7F);
      }
      case 6 -> {
        this.flagC = (value >>> 7) & MASK_01;
        yield ((value << 1) & MASK_FE) | MASK_01;
      }
      case 7 -> {
        this.flagC = value & MASK_01;
        yield (value >>> 1) & MASK_7F;
      }
      default -> throw new IllegalArgumentException("Unexpected shift operation: " + op);
    };
  }

  /**
   * {@code RRD} on every lane. The low nibble of A and the memory byte rotate
   * right by one nibble. The high nibble of A stays in place, so the old low
   * nibble of memory enters A and the old low nibble of A enters the high
   * nibble of memory.
   *
   * @param memPlanes packed memory bytes
   * @return the memory bytes to write back
   */
  public long doRrd(final long memPlanes) {
    final long nextMem = ((this.regA & MASK_0F) << 4) | ((memPlanes >>> 4) & MASK_0F);
    this.regA = (this.regA & MASK_F0) | (memPlanes & MASK_0F);
    return nextMem;
  }

  /**
   * {@code RLD} on every lane. The low nibble of A and the memory byte rotate
   * left by one nibble. The high nibble of A stays in place, so the old high
   * nibble of memory enters A and the old low nibble of A enters the low
   * nibble of memory.
   *
   * @param memPlanes packed memory bytes
   * @return the memory bytes to write back
   */
  public long doRld(final long memPlanes) {
    final long nextMem = ((memPlanes << 4) & MASK_F0) | (this.regA & MASK_0F);
    this.regA = (this.regA & MASK_F0) | ((memPlanes >>> 4) & MASK_0F);
    return nextMem;
  }

  /**
   * Lane half of {@code INI} or {@code IND}. HL is incremented or decremented
   * per lane, B is decremented per lane, and the lane carry is set when
   * {@code portData + C + delta} wraps in that lane. The port byte itself is
   * the one read by the main CPU and is shared.
   *
   * @param portData byte read from the port, 0–255
   * @param increment {@code true} for {@code INI}, {@code false} for {@code IND}
   */
  public void doIniInd(final int portData, final boolean increment) {
    if (increment) {
      this.incPair(2, 0x00);
    } else {
      this.decPair(2, 0x00);
    }
    this.regB = dec8(this.regB);

    final int delta = increment ? 1 : -1;
    long nextC = 0L;
    for (int plane = 0; plane < LANES; plane++) {
      final int shift = plane << 3;
      final int c = (int) ((this.regC >>> shift) & 0xFFL);
      final int sum = (portData + c + delta) & 0xFF;
      if (sum < portData) {
        nextC |= 1L << shift;
      }
    }
    this.flagC = nextC;
  }

  /**
   * Lane half of {@code OUTI} or {@code OUTD}. B is decremented and HL moves
   * per lane. The lane carry is set when the sum of that lane's memory byte
   * and L wraps.
   *
   * @param memPlanes packed byte read from HL before the pointer moves
   * @param increment {@code true} for {@code OUTI}, {@code false} for {@code OUTD}
   */
  public void doOutiOutd(final long memPlanes, final boolean increment) {
    this.regB = dec8(this.regB);
    if (increment) {
      this.incPair(2, 0x00);
    } else {
      this.decPair(2, 0x00);
    }

    long nextC = 0L;
    for (int plane = 0; plane < LANES; plane++) {
      final int shift = plane << 3;
      final int data = (int) ((memPlanes >>> shift) & 0xFFL);
      final int l = (int) ((this.regL >>> shift) & 0xFFL);
      if (((data + l) & 0xFF) < data) {
        nextC |= 1L << shift;
      }
    }
    this.flagC = nextC;
  }

  /**
   * One lane of a register, for a debugger or a snapshot.
   *
   * <p>PC, SP, I and R are read from {@code mainCpu} and are the same for
   * every lane. F is the main flags with bit 0 replaced by this lane's carry.
   * IX and IY are assembled from this lane's high and low bytes. A–L come
   * from this lane, or from its alternate bank when {@code alt} is set.
   *
   * @param plane lane 0–7
   * @param reg a {@link Z80} {@code REG_*} id
   * @param alt {@code true} for the alternate bank
   * @param mainCpu CPU that owns PC, SP, I, R and the shared flags
   * @return the register value, 0–255, or 0–65535 for IX and IY
   * @throws IndexOutOfBoundsException if {@code plane} is outside 0–7
   * @throws IllegalArgumentException if {@code reg} is not a lane or shared register
   */
  public int getRegister(final int plane, final int reg, final boolean alt, final Z80 mainCpu) {
    checkIndex(plane, LANES);
    return switch (reg) {
      case Z80.REG_IX ->
          (extractPlaneByte(this.regIXH, plane) << 8) | extractPlaneByte(this.regIXL, plane);
      case Z80.REG_IY ->
          (extractPlaneByte(this.regIYH, plane) << 8) | extractPlaneByte(this.regIYL, plane);
      case Z80.REG_PC, Z80.REG_SP, Z80.REG_I, Z80.REG_R -> mainCpu.getRegister(reg);
      case Z80.REG_A -> extractPlaneByte(alt ? this.altA : this.regA, plane);
      case Z80.REG_F -> (mainCpu.getRegister(Z80.REG_F, alt) & ~Z80.FLAG_C)
          | extractPlaneByte(alt ? this.altFlagC : this.flagC, plane);
      case Z80.REG_B -> extractPlaneByte(alt ? this.altB : this.regB, plane);
      case Z80.REG_C -> extractPlaneByte(alt ? this.altC : this.regC, plane);
      case Z80.REG_D -> extractPlaneByte(alt ? this.altD : this.regD, plane);
      case Z80.REG_E -> extractPlaneByte(alt ? this.altE : this.regE, plane);
      case Z80.REG_H -> extractPlaneByte(alt ? this.altH : this.regH, plane);
      case Z80.REG_L -> extractPlaneByte(alt ? this.altL : this.regL, plane);
      default -> throw new IllegalArgumentException("Unexpected register: " + reg);
    };
  }

  /**
   * Writes one lane of a register. PC, SP, I and R are rejected because the
   * main CPU owns them. Writing F stores only bit 0, as this lane's carry.
   *
   * @param plane lane 0–7
   * @param reg a lane register id, including IX, IY and F
   * @param value new value; a 16-bit value is used for IX and IY
   * @param alt {@code true} to write the alternate bank
   * @throws IndexOutOfBoundsException if {@code plane} is outside 0–7
   * @throws IllegalArgumentException if {@code reg} is not stored per lane
   */
  public void setRegister(final int plane, final int reg, final int value, final boolean alt) {
    checkIndex(plane, LANES);
    switch (reg) {
      case Z80.REG_IX -> {
        this.regIXH = replacePlaneByte(this.regIXH, plane, value >>> 8);
        this.regIXL = replacePlaneByte(this.regIXL, plane, value);
      }
      case Z80.REG_IY -> {
        this.regIYH = replacePlaneByte(this.regIYH, plane, value >>> 8);
        this.regIYL = replacePlaneByte(this.regIYL, plane, value);
      }
      case Z80.REG_A -> {
        if (alt) {
          this.altA = replacePlaneByte(this.altA, plane, value);
        } else {
          this.regA = replacePlaneByte(this.regA, plane, value);
        }
      }
      case Z80.REG_F -> {
        if (alt) {
          this.altFlagC = replacePlaneByte(this.altFlagC, plane, value & Z80.FLAG_C);
        } else {
          this.flagC = replacePlaneByte(this.flagC, plane, value & Z80.FLAG_C);
        }
      }
      case Z80.REG_B -> {
        if (alt) {
          this.altB = replacePlaneByte(this.altB, plane, value);
        } else {
          this.regB = replacePlaneByte(this.regB, plane, value);
        }
      }
      case Z80.REG_C -> {
        if (alt) {
          this.altC = replacePlaneByte(this.altC, plane, value);
        } else {
          this.regC = replacePlaneByte(this.regC, plane, value);
        }
      }
      case Z80.REG_D -> {
        if (alt) {
          this.altD = replacePlaneByte(this.altD, plane, value);
        } else {
          this.regD = replacePlaneByte(this.regD, plane, value);
        }
      }
      case Z80.REG_E -> {
        if (alt) {
          this.altE = replacePlaneByte(this.altE, plane, value);
        } else {
          this.regE = replacePlaneByte(this.regE, plane, value);
        }
      }
      case Z80.REG_H -> {
        if (alt) {
          this.altH = replacePlaneByte(this.altH, plane, value);
        } else {
          this.regH = replacePlaneByte(this.regH, plane, value);
        }
      }
      case Z80.REG_L -> {
        if (alt) {
          this.altL = replacePlaneByte(this.altL, plane, value);
        } else {
          this.regL = replacePlaneByte(this.regL, plane, value);
        }
      }
      default -> throw new IllegalArgumentException("Unexpected GFX register: " + reg);
    }
  }

  /**
   * One lane of AF, BC, DE or HL. F is assembled as in {@link #getRegister}.
   *
   * @param plane lane 0–7
   * @param regPair {@link Z80#REGPAIR_AF}, {@link Z80#REGPAIR_BC}, {@link Z80#REGPAIR_DE} or {@link Z80#REGPAIR_HL}
   * @param alt {@code true} for the alternate bank
   * @param mainCpu CPU that owns the shared flag bits
   * @return the pair, high byte in bits 8–15
   */
  public int getRegisterPair(final int plane, final int regPair, final boolean alt,
                             final Z80 mainCpu) {
    checkIndex(plane, LANES);
    return switch (regPair) {
      case Z80.REGPAIR_AF -> (this.getRegister(plane, Z80.REG_A, alt, mainCpu) << 8)
          | this.getRegister(plane, Z80.REG_F, alt, mainCpu);
      case Z80.REGPAIR_BC -> (this.getRegister(plane, Z80.REG_B, alt, mainCpu) << 8)
          | this.getRegister(plane, Z80.REG_C, alt, mainCpu);
      case Z80.REGPAIR_DE -> (this.getRegister(plane, Z80.REG_D, alt, mainCpu) << 8)
          | this.getRegister(plane, Z80.REG_E, alt, mainCpu);
      case Z80.REGPAIR_HL -> (this.getRegister(plane, Z80.REG_H, alt, mainCpu) << 8)
          | this.getRegister(plane, Z80.REG_L, alt, mainCpu);
      default -> throw new IllegalArgumentException("Unexpected register pair: " + regPair);
    };
  }

  /**
   * Writes one lane of AF, BC, DE or HL. The low byte of AF updates only this
   * lane's carry.
   *
   * @param plane lane 0–7
   * @param regPair {@link Z80#REGPAIR_AF}, {@link Z80#REGPAIR_BC}, {@link Z80#REGPAIR_DE} or {@link Z80#REGPAIR_HL}
   * @param value pair value, high byte in bits 8–15
   * @param alt {@code true} to write the alternate bank
   */
  public void setRegisterPair(final int plane, final int regPair, final int value,
                              final boolean alt) {
    final int hi = (value >>> 8) & 0xFF;
    final int lo = value & 0xFF;
    switch (regPair) {
      case Z80.REGPAIR_AF -> {
        this.setRegister(plane, Z80.REG_A, hi, alt);
        this.setRegister(plane, Z80.REG_F, lo, alt);
      }
      case Z80.REGPAIR_BC -> {
        this.setRegister(plane, Z80.REG_B, hi, alt);
        this.setRegister(plane, Z80.REG_C, lo, alt);
      }
      case Z80.REGPAIR_DE -> {
        this.setRegister(plane, Z80.REG_D, hi, alt);
        this.setRegister(plane, Z80.REG_E, lo, alt);
      }
      case Z80.REGPAIR_HL -> {
        this.setRegister(plane, Z80.REG_H, hi, alt);
        this.setRegister(plane, Z80.REG_L, lo, alt);
      }
      default -> throw new IllegalArgumentException("Unexpected register pair: " + regPair);
    }
  }

  private long readIndexOrHlHigh(final int normalizedPrefix) {
    return switch (normalizedPrefix) {
      case 0x00 -> this.regH;
      case 0xDD -> this.regIXH;
      case 0xFD -> this.regIYH;
      default -> throw new IllegalArgumentException("Unexpected prefix: " + normalizedPrefix);
    };
  }

  private long readIndexOrHlLow(final int normalizedPrefix) {
    return switch (normalizedPrefix) {
      case 0x00 -> this.regL;
      case 0xDD -> this.regIXL;
      case 0xFD -> this.regIYL;
      default -> throw new IllegalArgumentException("Unexpected prefix: " + normalizedPrefix);
    };
  }

  private void writeIndexOrHl(final int normalizedPrefix, final long high, final long low) {
    switch (normalizedPrefix) {
      case 0x00 -> {
        this.regH = high;
        this.regL = low;
      }
      case 0xDD -> {
        this.regIXH = high;
        this.regIXL = low;
      }
      case 0xFD -> {
        this.regIYH = high;
        this.regIYL = low;
      }
      default -> throw new IllegalArgumentException("Unexpected prefix: " + normalizedPrefix);
    }
  }

  private long add8UpdatingCarry(final long left, final long right, final long carryIn) {
    final long low = (left & MASK_7F) + (right & MASK_7F) + carryIn;
    final long bit7Sum =
        ((left >>> 7) & MASK_01) + ((right >>> 7) & MASK_01) + ((low >>> 7) & MASK_01);
    this.flagC = (bit7Sum >>> 1) & MASK_01;
    return (low & MASK_7F) | ((bit7Sum & MASK_01) << 7);
  }

  private long sub8UpdatingCarry(final long left, final long right, final long borrowIn) {
    final long diff = this.add8UpdatingCarry(left, ~right, borrowIn ^ MASK_01);
    this.flagC ^= MASK_01;
    return diff;
  }
}
