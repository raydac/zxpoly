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

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class Z80GfxTest {

  private static long packPixelColorsToPlanes(final int... pixelColorsLeftToRight) {
    assertEquals(8, pixelColorsLeftToRight.length);
    long planes = 0L;
    for (int pix = 0; pix < 8; pix++) {
      final int color = pixelColorsLeftToRight[pix] & 0xFF;
      final int bitInByte = 7 - pix;
      for (int plane = 0; plane < 8; plane++) {
        if (((color >>> plane) & 1) != 0) {
          planes |= 1L << ((plane << 3) | bitInByte);
        }
      }
    }
    return planes;
  }

  private static int[] unpackPlanesToPixelColors(final long planes) {
    final int[] colors = new int[8];
    for (int pix = 0; pix < 8; pix++) {
      final int bitInByte = 7 - pix;
      int color = 0;
      for (int plane = 0; plane < 8; plane++) {
        if (((planes >>> ((plane << 3) | bitInByte)) & 1L) != 0L) {
          color |= 1 << plane;
        }
      }
      colors[pix] = color;
    }
    return colors;
  }

  @Test
  public void testColoredSpriteShiftThroughCarryAndStackBlit() {
    final GfxTestMemory mem = new GfxTestMemory();
    final Z80 cpu = new Z80(mem);
    cpu.setGfxMode(true);
    cpu.setRegister(Z80.REG_SP, 0xFF00);
    cpu.setRegister(Z80.REG_PC, 0x4000);

    final int[] spriteColors = {0x12, 0x34, 0x56, 0x78, 0x9A, 0xBC, 0xDE, 0xF1};
    mem.writePair(0x8000, 0xFF, packPixelColorsToPlanes(spriteColors));
    mem.writePair(0x8001, 0x00, 0L);

    mem.writeCode(0x4000,
        0x21, 0x00, 0x80,
        0xAF,
        0x7E,
        0x1F,
        0x77,
        0x23,
        0x7E,
        0x1F,
        0x77,
        0x31, 0x00, 0x80,
        0xE1,
        0x31, 0x02, 0x90,
        0xE5
    );

    while (cpu.getPC() < 0x4013) {
      cpu.nextInstruction(0, false, false, false);
    }

    final int[] shiftedLeftByte = unpackPlanesToPixelColors(mem.gfxRam[0x9000]);
    final int[] shiftedRightByte = unpackPlanesToPixelColors(mem.gfxRam[0x9001]);

    assertEquals(0x00, shiftedLeftByte[0]);
    for (int i = 0; i < 7; i++) {
      assertEquals(spriteColors[i], shiftedLeftByte[i + 1]);
    }
    assertEquals(spriteColors[7], shiftedRightByte[0]);
    for (int i = 1; i < 8; i++) {
      assertEquals(0x00, shiftedRightByte[i]);
    }
  }

  @Test
  public void testControlFlowUsesMainCpuFlagsNotLaneCarry() {
    final GfxTestMemory mem = new GfxTestMemory();
    final Z80 cpu = new Z80(mem);
    cpu.setGfxMode(true);
    cpu.setRegister(Z80.REG_SP, 0xFF00);
    cpu.setRegister(Z80.REG_PC, 0x4000);

    mem.writePair(0x8000, 0x00, packPixelColorsToPlanes(0, 0, 0, 0, 0, 0, 0, 0xAA));
    mem.writeCode(0x4000,
        0x3A, 0x00, 0x80,
        0x0F,
        0x38, 0x04,
        0x32, 0x01, 0x80,
        0x00
    );

    cpu.nextInstruction(0, false, false, false);
    cpu.nextInstruction(0, false, false, false);
    assertEquals(0, cpu.getRegister(Z80.REG_F) & Z80.FLAG_C);
    assertEquals(1, cpu.getGfxRegister(1, Z80.REG_F) & Z80.FLAG_C);

    cpu.nextInstruction(0, false, false, false);
    assertEquals(0x4006, cpu.getPC());

    cpu.nextInstruction(0, false, false, false);
    final int[] rotated = unpackPlanesToPixelColors(mem.gfxRam[0x8001]);
    assertEquals(0xAA, rotated[0]);
  }

  @Test
  public void testSpriteFlipViaBitReversalLookupTable() {
    final GfxTestMemory mem = new GfxTestMemory();
    mem.enableFlipTableAtPage(0x64);
    for (int i = 0; i < 256; i++) {
      final int reversed = Integer.reverse(i) >>> 24;
      mem.writePair(0x6400 + i, reversed, Z80Gfx.broadcastByte(reversed));
    }

    final int[] originalColors = {0x05, 0x17, 0x29, 0x3B, 0x4D, 0x5F, 0xA2, 0xC8};
    mem.writePair(0x9000, 0x81, packPixelColorsToPlanes(originalColors));

    final Z80 cpu = new Z80(mem);
    cpu.setGfxMode(true);
    cpu.setRegister(Z80.REG_PC, 0x4000);

    mem.writeCode(0x4000,
        0x3A, 0x00, 0x90,
        0x26, 0x64,
        0x6F,
        0x7E,
        0x32, 0x01, 0x90
    );

    while (cpu.getPC() < 0x400A) {
      cpu.nextInstruction(0, false, false, false);
    }

    assertEquals(0x81, mem.mainRam[0x9001] & 0xFF);
    final int[] flippedColors = unpackPlanesToPixelColors(mem.gfxRam[0x9001]);
    for (int i = 0; i < 8; i++) {
      assertEquals(originalColors[7 - i], flippedColors[i]);
    }
  }

  @Test
  public void testSixteenBitAddHlHlAndSbcAAExpandColoredCarry() {
    final GfxTestMemory mem = new GfxTestMemory();
    final Z80 cpu = new Z80(mem);
    cpu.setGfxMode(true);
    cpu.setRegister(Z80.REG_PC, 0x4000);

    final int[] leftColors = {0x7E, 0x11, 0x22, 0x33, 0x44, 0x55, 0x66, 0x77};
    final int[] rightColors = {0x88, 0x99, 0xAA, 0xBB, 0xCC, 0xDD, 0xEE, 0x3C};
    mem.writePair(0x8000, 0xAA, packPixelColorsToPlanes(rightColors));
    mem.writePair(0x8001, 0x80, packPixelColorsToPlanes(leftColors));

    mem.writeCode(0x4000,
        0x2A, 0x00, 0x80,
        0x29,
        0x22, 0x10, 0x80,
        0x9F,
        0x32, 0x12, 0x80
    );

    while (cpu.getPC() < 0x400B) {
      cpu.nextInstruction(0, false, false, false);
    }

    final int[] shiftedHigh = unpackPlanesToPixelColors(mem.gfxRam[0x8011]);
    final int[] shiftedLow = unpackPlanesToPixelColors(mem.gfxRam[0x8010]);
    final int[] expandedCarry = unpackPlanesToPixelColors(mem.gfxRam[0x8012]);

    for (int i = 0; i < 7; i++) {
      assertEquals(leftColors[i + 1], shiftedHigh[i]);
    }
    assertEquals(rightColors[0], shiftedHigh[7]);
    for (int i = 0; i < 7; i++) {
      assertEquals(rightColors[i + 1], shiftedLow[i]);
    }
    assertEquals(0, shiftedLow[7]);

    for (int i = 0; i < 8; i++) {
      assertEquals(0x7E, expandedCarry[i]);
    }
  }

  @Test
  public void testLeveledLogicalOpsUsePaletteIndexMinAndMax() {
    final GfxTestMemory mem = new GfxTestMemory();
    final Z80 cpu = new Z80(mem);
    cpu.setGfxMode(true);
    cpu.setGfxLeveledLogicalOps(true, true, true);
    cpu.setRegister(Z80.REG_PC, 0x4000);

    final int[] colorsA = {10, 200, 50, 50, 0, 255, 127, 128};
    final int[] colorsB = {20, 100, 50, 60, 255, 0, 128, 127};
    mem.writePair(0x8000, 0xAA, packPixelColorsToPlanes(colorsA));
    mem.writePair(0x8001, 0x55, packPixelColorsToPlanes(colorsB));

    mem.writeCode(0x4000,
        0x3A, 0x00, 0x80,
        0x21, 0x01, 0x80,
        0xA6,
        0x32, 0x10, 0x80,
        0x3A, 0x00, 0x80,
        0xB6,
        0x32, 0x11, 0x80,
        0x3A, 0x00, 0x80,
        0xAE,
        0x32, 0x12, 0x80,
        0xAF,
        0x32, 0x13, 0x80
    );

    while (cpu.getPC() < 0x401B) {
      cpu.nextInstruction(0, false, false, false);
    }

    final int[] minColors = unpackPlanesToPixelColors(mem.gfxRam[0x8010]);
    final int[] maxOrColors = unpackPlanesToPixelColors(mem.gfxRam[0x8011]);
    final int[] maxXorColors = unpackPlanesToPixelColors(mem.gfxRam[0x8012]);
    final int[] zeroXorAColors = unpackPlanesToPixelColors(mem.gfxRam[0x8013]);

    for (int i = 0; i < 8; i++) {
      assertEquals(Math.min(colorsA[i], colorsB[i]), minColors[i]);
      assertEquals(Math.max(colorsA[i], colorsB[i]), maxOrColors[i]);
      assertEquals(Math.max(colorsA[i], colorsB[i]), maxXorColors[i]);
      assertEquals(0, zeroXorAColors[i]);
    }
  }

  @Test
  public void testScreenXorBufferRestoresLeveledXorOnTheSameKey() {
    final int[] screen = new int[] {10, 10, 10, 10, 10, 10, 10, 10};
    final int[] key = new int[] {20, 20, 20, 20, 20, 20, 20, 20};

    final int[] restored = this.runScreenXorPair(true, 0x4000, screen, key, key);
    final int[] leveledAgain = this.runScreenXorPair(false, 0x4000, screen, key, key);
    final int[] outsideScreen = this.runScreenXorPair(true, 0x5800, screen, key, key);

    for (int pixel = 0; pixel < 8; pixel++) {
      assertEquals(screen[pixel], restored[pixel]);
      assertEquals(key[pixel], leveledAgain[pixel]);
      assertEquals(key[pixel], outsideScreen[pixel]);
    }
  }

  @Test
  public void testScreenXorBufferIgnoresABrokenPair() {
    final GfxTestMemory mem = new GfxTestMemory();
    final Z80 cpu = new Z80(mem);
    cpu.setGfxMode(true);
    cpu.setGfxLeveledLogicalOps(true, false, false);
    cpu.setGfxScreenXorBuffered(true);
    mem.writePair(0x4000, 0x00, packPixelColorsToPlanes(10, 10, 10, 10, 10, 10, 10, 10));
    mem.writePair(0x8100, 0x00, packPixelColorsToPlanes(20, 20, 20, 20, 20, 20, 20, 20));
    mem.writeCode(0xC000,
        0x21, 0x00, 0x40,
        0x3A, 0x00, 0x81,
        0xAE,
        0x00,
        0x77);
    cpu.setRegister(Z80.REG_PC, 0xC000);
    this.runUntil(cpu, 0xC00A);

    final int[] written = unpackPlanesToPixelColors(mem.gfxRam[0x4000]);
    for (int pixel = 0; pixel < 8; pixel++) {
      assertEquals(20, written[pixel]);
    }
  }

  private int[] runScreenXorPair(
      final boolean buffered,
      final int address,
      final int[] screen,
      final int[] firstKey,
      final int[] secondKey
  ) {
    final GfxTestMemory mem = new GfxTestMemory();
    final Z80 cpu = new Z80(mem);
    cpu.setGfxMode(true);
    cpu.setGfxLeveledLogicalOps(true, false, false);
    cpu.setGfxScreenXorBuffered(buffered);
    mem.writePair(address, 0x00, packPixelColorsToPlanes(screen));
    mem.writePair(0x8100, 0x00, packPixelColorsToPlanes(firstKey));
    mem.writePair(0x8101, 0x00, packPixelColorsToPlanes(secondKey));
    mem.writeCode(0xC000,
        0x21, address & 0xFF, (address >>> 8) & 0xFF,
        0x3A, 0x00, 0x81,
        0xAE,
        0x77,
        0x3A, 0x01, 0x81,
        0xAE,
        0x77);
    cpu.setRegister(Z80.REG_PC, 0xC000);
    this.runUntil(cpu, 0xC00D);
    return unpackPlanesToPixelColors(mem.gfxRam[address]);
  }

  private void runUntil(final Z80 cpu, final int endPc) {
    while (cpu.getPC() < endPc) {
      cpu.nextInstruction(0, false, false, false);
    }
  }

  private static final class GfxTestMemory implements Z80CPUBus {

    private final byte[] mainRam = new byte[0x10000];
    private final long[] gfxRam = new long[0x10000];
    private final boolean[] flipTablePages = new boolean[256];

    private void enableFlipTableAtPage(final int page) {
      this.flipTablePages[page & 0xFF] = true;
    }

    private void writePair(final int address, final int mainByte, final long gfxPlanes) {
      this.mainRam[address & 0xFFFF] = (byte) mainByte;
      this.gfxRam[address & 0xFFFF] = gfxPlanes;
    }

    private void writeCode(final int startAddress, final int... opcodes) {
      int addr = startAddress;
      for (final int op : opcodes) {
        this.writePair(addr++, op, Z80Gfx.broadcastByte(op));
      }
    }

    @Override
    public byte readMemory(
        final Z80 cpu,
        final int ctx,
        final int address,
        final boolean m1,
        final boolean cmdOrPrefix
    ) {
      return this.mainRam[address & 0xFFFF];
    }

    @Override
    public void writeMemory(final Z80 cpu, final int ctx, final int address, final byte data) {
      this.mainRam[address & 0xFFFF] = data;
    }

    @Override
    public long readGfxMemory(
        final Z80 cpu,
        final int ctx,
        final int address,
        final int mainByte,
        final long gfxAddressHigh,
        final long gfxAddressLow,
        final boolean indexedByPair
    ) {
      final int page = (address >>> 8) & 0xFF;
      if (indexedByPair
          && this.flipTablePages[page]
          && !Z80Gfx.isUniformPair(gfxAddressHigh, gfxAddressLow)) {
        long result = 0L;
        for (int plane = 0; plane < Z80Gfx.LANES; plane++) {
          final int laneH = Z80Gfx.extractPlaneByte(gfxAddressHigh, plane);
          final int laneL = Z80Gfx.extractPlaneByte(gfxAddressLow, plane);
          final int targetAddr = laneH == page ? ((page << 8) | laneL) : address;
          final int planeByte = Z80Gfx.extractPlaneByte(this.gfxRam[targetAddr], plane);
          result = Z80Gfx.replacePlaneByte(result, plane, planeByte);
        }
        return result;
      }
      return this.gfxRam[address & 0xFFFF];
    }

    @Override
    public void writeGfxMemory(final Z80 cpu, final int ctx, final int address, final long data) {
      this.gfxRam[address & 0xFFFF] = data;
    }

    @Override
    public byte readPort(final Z80 cpu, final int ctx, final int port) {
      return (byte) 0xFF;
    }

    @Override
    public void writePort(final Z80 cpu, final int ctx, final int port, final byte data) {
    }

    @Override
    public byte onCPURequestDataLines(final Z80 cpu, final int ctx) {
      return (byte) 0xFF;
    }

    @Override
    public void onRETI(final Z80 cpu, final int ctx) {
    }

    @Override
    public void onInterrupt(final Z80 cpu, final int ctx, final boolean nmi) {
    }
  }
}
