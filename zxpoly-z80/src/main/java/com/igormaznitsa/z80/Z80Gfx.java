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

public final class Z80Gfx {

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

  public Z80Gfx() {
    this.resetAccumulatorAndCarry();
  }

  public static long broadcastByte(final int value) {
    return (value & 0xFFL) * MASK_01;
  }

  public static boolean isUniform(final long planes) {
    return planes == (planes & 0xFFL) * MASK_01;
  }

  public static boolean isUniformPair(final long highPlanes, final long lowPlanes) {
    return isUniform(highPlanes) && isUniform(lowPlanes);
  }

  public static int extractPlaneByte(final long planes, final int plane) {
    return (int) ((planes >>> (checkIndex(plane, LANES) << 3)) & 0xFFL);
  }

  public static long replacePlaneByte(final long planes, final int plane, final int value) {
    final int shift = checkIndex(plane, LANES) << 3;
    return (planes & ~(0xFFL << shift)) | ((value & 0xFFL) << shift);
  }

  public static long add8PreservingCarry(final long left, final long right) {
    return ((left & MASK_7F) + (right & MASK_7F)) ^ ((left ^ right) & MASK_80);
  }

  public static long inc8(final long value) {
    return add8PreservingCarry(value, MASK_01);
  }

  public static long dec8(final long value) {
    return add8PreservingCarry(value, MASK_ALL);
  }

  public static long maxPixelPlanes(final long leftPlanes, final long rightPlanes) {
    final long leftGreaterMask = compareLeftGreaterMask(leftPlanes, rightPlanes);
    return (leftPlanes & leftGreaterMask) | (rightPlanes & ~leftGreaterMask);
  }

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

  public static long doRes(final int bit, final long value) {
    return value & broadcastByte(~(1 << bit) & 0xFF);
  }

  public static long doSet(final int bit, final long value) {
    return value | broadcastByte(1 << bit);
  }

  public void resetAccumulatorAndCarry() {
    this.regA = MASK_ALL;
    this.altA = MASK_ALL;
    this.flagC = MASK_01;
    this.altFlagC = MASK_01;
  }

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

  public void setLeveledLogicalOps(final boolean xor, final boolean or, final boolean and) {
    this.leveledXor = xor;
    this.leveledOr = or;
    this.leveledAnd = and;
  }

  public void setScreenXorBuffered(final boolean enabled) {
    this.screenXorBuffered = enabled;
    this.clearScreenXorBuffer();
    if (enabled) {
      this.ensureScreenXorBuffers();
    }
  }

  public void clearScreenXorBuffer() {
    this.screenXorArmed = false;
    if (this.xorValid != null) {
      Arrays.fill(this.xorPrevious, 0L);
      Arrays.fill(this.xorKey, 0L);
      Arrays.fill(this.xorValid, (byte) 0);
    }
  }

  public void disarmScreenXor() {
    this.screenXorArmed = false;
  }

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

  public long getFlagC() {
    return this.flagC;
  }

  public long getOperand() {
    return this.operand;
  }

  public void latchOperand(final long value) {
    this.operand = value;
  }

  public long buildFlagsPlanes(final int mainFlags) {
    return broadcastByte(mainFlags & ~Z80.FLAG_C) | this.flagC;
  }

  public void setCarryFromFlagsPlanes(final long flagsPlanes) {
    this.flagC = flagsPlanes & MASK_01;
  }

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

  public long readPairHigh(final int pairIndex, final int normalizedPrefix, final int mainSp) {
    return switch (pairIndex) {
      case 0 -> this.regB;
      case 1 -> this.regD;
      case 2 -> this.readIndexOrHlHigh(normalizedPrefix);
      case 3 -> broadcastByte(mainSp >>> 8);
      default -> throw new IllegalArgumentException("Unexpected pair index: " + pairIndex);
    };
  }

  public long readPairLow(final int pairIndex, final int normalizedPrefix, final int mainSp) {
    return switch (pairIndex) {
      case 0 -> this.regC;
      case 1 -> this.regE;
      case 2 -> this.readIndexOrHlLow(normalizedPrefix);
      case 3 -> broadcastByte(mainSp);
      default -> throw new IllegalArgumentException("Unexpected pair index: " + pairIndex);
    };
  }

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

  public long readStackPairHigh(final int pairIndex, final int normalizedPrefix) {
    return switch (pairIndex) {
      case 0 -> this.regB;
      case 1 -> this.regD;
      case 2 -> this.readIndexOrHlHigh(normalizedPrefix);
      case 3 -> this.regA;
      default -> throw new IllegalArgumentException("Unexpected stack pair index: " + pairIndex);
    };
  }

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

  public void addHlPair(final int pairIndex, final int normalizedPrefix, final int mainSp) {
    final long dstHigh = this.readIndexOrHlHigh(normalizedPrefix);
    final long dstLow = this.readIndexOrHlLow(normalizedPrefix);
    final long srcHigh = this.readPairHigh(pairIndex, normalizedPrefix, mainSp);
    final long srcLow = this.readPairLow(pairIndex, normalizedPrefix, mainSp);

    final long resLow = this.add8UpdatingCarry(dstLow, srcLow, 0L);
    final long resHigh = this.add8UpdatingCarry(dstHigh, srcHigh, this.flagC);
    this.writeIndexOrHl(normalizedPrefix, resHigh, resLow);
  }

  public void adcHlPair(final int pairIndex, final int mainSp) {
    final long srcHigh = this.readPairHigh(pairIndex, 0x00, mainSp);
    final long srcLow = this.readPairLow(pairIndex, 0x00, mainSp);

    final long resLow = this.add8UpdatingCarry(this.regL, srcLow, this.flagC);
    final long resHigh = this.add8UpdatingCarry(this.regH, srcHigh, this.flagC);
    this.regH = resHigh;
    this.regL = resLow;
  }

  public void sbcHlPair(final int pairIndex, final int mainSp) {
    final long srcHigh = this.readPairHigh(pairIndex, 0x00, mainSp);
    final long srcLow = this.readPairLow(pairIndex, 0x00, mainSp);

    final long resLow = this.sub8UpdatingCarry(this.regL, srcLow, this.flagC);
    final long resHigh = this.sub8UpdatingCarry(this.regH, srcHigh, this.flagC);
    this.regH = resHigh;
    this.regL = resLow;
  }

  public void exchangeAf() {
    final long tmpA = this.regA;
    this.regA = this.altA;
    this.altA = tmpA;

    final long tmpC = this.flagC;
    this.flagC = this.altFlagC;
    this.altFlagC = tmpC;
  }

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

  public void exchangeDeHl() {
    long tmp = this.regD;
    this.regD = this.regH;
    this.regH = tmp;

    tmp = this.regE;
    this.regE = this.regL;
    this.regL = tmp;
  }

  public void doRlca() {
    final long carry = (this.regA >>> 7) & MASK_01;
    this.regA = ((this.regA << 1) & MASK_FE) | carry;
    this.flagC = carry;
  }

  public void doRrca() {
    final long carry = this.regA & MASK_01;
    this.regA = ((this.regA >>> 1) & MASK_7F) | (carry << 7);
    this.flagC = carry;
  }

  public void doRla() {
    final long carry = (this.regA >>> 7) & MASK_01;
    this.regA = ((this.regA << 1) & MASK_FE) | this.flagC;
    this.flagC = carry;
  }

  public void doRra() {
    final long carry = this.regA & MASK_01;
    this.regA = ((this.regA >>> 1) & MASK_7F) | (this.flagC << 7);
    this.flagC = carry;
  }

  public void doCpl() {
    this.regA = ~this.regA;
  }

  public void doScf() {
    this.flagC = MASK_01;
  }

  public void doCcf() {
    this.flagC ^= MASK_01;
  }

  public void doNeg() {
    this.regA = this.sub8UpdatingCarry(0L, this.regA, 0L);
  }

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

  public long doRrd(final long memPlanes) {
    final long nextMem = ((this.regA & MASK_0F) << 4) | ((memPlanes >>> 4) & MASK_0F);
    this.regA = (this.regA & MASK_F0) | (memPlanes & MASK_0F);
    return nextMem;
  }

  public long doRld(final long memPlanes) {
    final long nextMem = ((memPlanes << 4) & MASK_F0) | (this.regA & MASK_0F);
    this.regA = (this.regA & MASK_F0) | ((memPlanes >>> 4) & MASK_0F);
    return nextMem;
  }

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
