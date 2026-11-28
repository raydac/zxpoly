/*
 * Copyright (C) 2026 Igor Maznitsa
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

package com.igormaznitsa.zxpoly.formats;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.igormaznitsa.z80.Z80;
import com.igormaznitsa.z80.Z80Gfx;
import com.igormaznitsa.zxpoly.components.BoardMode;
import com.igormaznitsa.zxpoly.components.KeyboardKempstonAndTapeIn;
import com.igormaznitsa.zxpoly.components.Motherboard;
import com.igormaznitsa.zxpoly.components.RomData;
import com.igormaznitsa.zxpoly.components.ZxPolyModule;
import com.igormaznitsa.zxpoly.components.sound.VolumeProfile;
import com.igormaznitsa.zxpoly.components.video.BorderWidth;
import com.igormaznitsa.zxpoly.components.video.VideoController;
import com.igormaznitsa.zxpoly.components.video.VideoController.LineRenderMode;
import com.igormaznitsa.zxpoly.components.video.VirtualKeyboardLook;
import com.igormaznitsa.zxpoly.components.video.timings.TimingProfile;
import java.awt.Label;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import org.apache.commons.io.IOUtils;
import org.junit.Test;

public class FormatSpec256Test {

  private static byte[] readSnapshot(final String name) throws IOException {
    return IOUtils.resourceToByteArray("/snapshots/" + name);
  }

  private static RomData makeSyntheticRom() {
    final byte[] romBytes = new byte[3 * 0x4000];
    romBytes[0x0038] = (byte) 0xFB;
    romBytes[0x0039] = (byte) 0xC9;
    for (int i = 0x3D00; i < 0x4000; i++) {
      romBytes[0x4000 + i] = (byte) (0x3C ^ (i & 0xFF));
    }
    romBytes[0x4000 + 0x0038] = (byte) 0xFB;
    romBytes[0x4000 + 0x0039] = (byte) 0xC9;
    return new RomData("test-rom", romBytes);
  }

  private static Motherboard createTestBoard(final BoardMode initialMode) throws IOException {
    final Motherboard board = new Motherboard(
        BorderWidth.NONE,
        VolumeProfile.EXPONENTIAL,
        TimingProfile.PENTAGON128,
        makeSyntheticRom(),
        null,
        initialMode,
        false,
        false,
        false,
        false,
        false,
        false,
        VirtualKeyboardLook.DEFAULT.load(),
        false,
        true
    );
    board.findIoDevices().forEach(d -> d.init(true));
    board.resetIoDevices();
    return board;
  }

  private static void stepFrames(final Motherboard board, final int frames) {
    final int frameTstates = board.getTimingProfile().tstatesFrame;
    for (int frame = 0; frame < frames; frame++) {
      boolean newFrame = true;
      do {
        board.step(newFrame, newFrame, false, newFrame, true);
        newFrame = false;
      } while (board.getFrameTiStates() < frameTstates);
    }
  }

  @Test
  public void testLoadAndStepSpec256SnapshotsWithSingleGfxCpu() throws Exception {
    final Motherboard board = createTestBoard(BoardMode.ZXPOLY);
    try {
      assertFalse(board.getMasterCpu().isGfxMode());

      final FormatSpec256 format = new FormatSpec256();

      format.loadFromArray(
          null, board, board.getVideoController(), readSnapshot("Renegade_spec256.zip"));
      assertEquals(BoardMode.SPEC256, board.getBoardMode());
      assertTrue(board.getMasterCpu().isGfxMode());
      assertFalse(
          "Renegade must keep Paper00InkFF off so 0xFF sprite fringes are not attribute ink",
          VideoController.isGfxPaper00InkFF());
      for (int i = 1; i < 4; i++) {
        assertFalse(board.getModules()[i].getCpu().isGfxMode());
      }

      final ZxPolyModule masterModule = board.getModules()[0];
      final int expectedFontByte = masterModule.readAddress(0x3D80) & 0xFF;
      assertTrue(expectedFontByte != 0);
      assertEquals(
          Z80Gfx.broadcastByte(expectedFontByte),
          masterModule.readGfxMemory(
              board.getMasterCpu(), 0, 0x3D80, expectedFontByte, 0L, 0L, false));

      stepFrames(board, 3);
      final byte[] savedArchive = format.saveToArray(board, board.getVideoController());
      assertTrue(savedArchive.length > 0);

      format.loadFromArray(null, board, board.getVideoController(), savedArchive);
      stepFrames(board, 2);

      format.loadFromArray(
          null, board, board.getVideoController(), readSnapshot("Jetpac_spec256.zip"));
      assertEquals(BoardMode.SPEC256, board.getBoardMode());
      assertTrue(board.getMasterCpu().isGfxMode());
      stepFrames(board, 3);

      format.loadFromArray(
          null, board, board.getVideoController(), readSnapshot("TreeWeeks128k_spec256.zip"));
      assertEquals(BoardMode.SPEC256, board.getBoardMode());
      assertTrue(board.getMasterCpu().isGfxMode());
      stepFrames(board, 3);

      board.setBoardMode(BoardMode.ZX128, true);
      assertFalse(board.getMasterCpu().isGfxMode());
      board.setBoardMode(BoardMode.ZXPOLY, true);
      assertFalse(board.getMasterCpu().isGfxMode());
    } finally {
      board.dispose();
    }
  }

  @Test
  public void testRuntimeShiftTableInvertedTableAndMaskTableRules() throws Exception {
    final Motherboard board = createTestBoard(BoardMode.SPEC256);
    try {
      final ZxPolyModule module = board.getModules()[0];
      final Z80 cpu = board.getMasterCpu();
      module.makeAndLockZx48Mode();
      cpu.doReset();
      cpu.setGfxMode(true);

      for (int i = 0; i < 256; i++) {
        final int shifted = (i >>> 1) & 0xFF;
        module.writeMemory(cpu, 0, 0xF000 + i, (byte) shifted);
        module.writeGfxMemory(cpu, 0, 0xF000 + i, Z80Gfx.broadcastByte(shifted));

        final int invertedShift = (~(i >>> 1)) & 0xFF;
        module.writeMemory(cpu, 0, 0xF200 + i, (byte) invertedShift);
        module.writeGfxMemory(cpu, 0, 0xF200 + i, Z80Gfx.broadcastByte(invertedShift));

        final int dilatedMask = (~(i | ((i << 1) & 0xFF) | (i >>> 1))) & 0xFF;
        module.writeMemory(cpu, 0, 0xF400 + i, (byte) dilatedMask);
        module.writeGfxMemory(cpu, 0, 0xF400 + i, Z80Gfx.broadcastByte(dilatedMask));
      }

      long spritePlanes = 0L;
      for (int plane = 0; plane < Z80Gfx.LANES; plane++) {
        spritePlanes = Z80Gfx.replacePlaneByte(spritePlanes, plane, 1 << plane);
      }
      module.writeMemory(cpu, 0, 0x9000, (byte) 0x02);
      module.writeGfxMemory(cpu, 0, 0x9000, spritePlanes);

      final int[] program = {
          0x3A, 0x00, 0x90,
          0x26, 0xF0,
          0x6F,
          0x7E,
          0x32, 0x01, 0x90,
          0x3A, 0x00, 0x90,
          0x26, 0xF2,
          0x6F,
          0x7E,
          0x32, 0x02, 0x90,
          0x3E, 0xFF,
          0xA6,
          0x32, 0x03, 0x90,
          0x3A, 0x00, 0x90,
          0x26, 0xF4,
          0x6F,
          0x7E,
          0x32, 0x04, 0x90,
          0x3A, 0x00, 0x90,
          0x26, 0xF2,
          0x6F,
          0xAF,
          0xAE,
          0x00,
          0x32, 0x05, 0x90,
          0x26, 0xF2,
          0x2E, 0x00,
          0xAF,
          0xAE,
          0x00,
          0x32, 0x06, 0x90
      };
      for (int i = 0; i < program.length; i++) {
        module.writeMemory(cpu, 0, 0x8000 + i, (byte) program[i]);
        module.writeGfxMemory(cpu, 0, 0x8000 + i, Z80Gfx.broadcastByte(program[i]));
      }

      cpu.setRegister(Z80.REG_PC, 0x8000);
      cpu.setRegister(Z80.REG_SP, 0xFF00);
      cpu.syncGfxStateFromMain();

      while (cpu.getPC() < 0x8000 + program.length) {
        cpu.nextInstruction(0, false, false, false);
      }

      final long shiftedPlanes = module.readGfxMemory(cpu, 0, 0x9001, 0, 0L, 0L, false);
      final long invShiftedPlanes = module.readGfxMemory(cpu, 0, 0x9002, 0, 0L, 0L, false);
      final long maskedPlanes = module.readGfxMemory(cpu, 0, 0x9003, 0, 0L, 0L, false);
      final long dilatedPlanes = module.readGfxMemory(cpu, 0, 0x9004, 0, 0L, 0L, false);
      final long patchedXorColoredPlanes = module.readGfxMemory(cpu, 0, 0x9005, 0, 0L, 0L, false);
      final long patchedXorEmptyPlanes = module.readGfxMemory(cpu, 0, 0x9006, 0, 0L, 0L, false);

      assertEquals(0x01, module.readAddress(0x9005) & 0xFF);
      assertEquals(0x00, module.readAddress(0x9006) & 0xFF);
      assertEquals(0L, patchedXorEmptyPlanes);
      for (int plane = 0; plane < Z80Gfx.LANES; plane++) {
        assertEquals((1 << plane) >>> 1, Z80Gfx.extractPlaneByte(shiftedPlanes, plane));
        assertEquals((~((1 << plane) >>> 1)) & 0xFF,
            Z80Gfx.extractPlaneByte(invShiftedPlanes, plane));
        assertEquals(0xFE, Z80Gfx.extractPlaneByte(maskedPlanes, plane));
        assertEquals(0xF8, Z80Gfx.extractPlaneByte(dilatedPlanes, plane));
        assertEquals((1 << plane) >>> 1, Z80Gfx.extractPlaneByte(patchedXorColoredPlanes, plane));
      }
    } finally {
      board.dispose();
    }
  }

  @Test
  public void diagnoseKnightLore() throws Exception {
    final Path knlorePath = Path.of("/home/igorm/Misc/SpecGames/SPC256/Knlore.zip");
    final Path rom128Path =
        Path.of("/home/igorm/SPEC256DOC/karabas-go-core-spec256/src/roms/128_0.rom");
    final Path rom48Path =
        Path.of("/home/igorm/SPEC256DOC/karabas-go-core-spec256/src/roms/82.rom");
    if (!Files.exists(knlorePath) || !Files.exists(rom128Path) || !Files.exists(rom48Path)) {
      return;
    }
    final byte[] rom128 = Files.readAllBytes(rom128Path);
    final byte[] rom48 = Files.readAllBytes(rom48Path);
    final byte[] fullRom = new byte[3 * 0x4000];
    System.arraycopy(rom128, 0, fullRom, 0, 0x4000);
    System.arraycopy(rom48, 0, fullRom, 0x4000, 0x4000);

    final Motherboard board = new Motherboard(
        BorderWidth.NONE,
        VolumeProfile.EXPONENTIAL,
        TimingProfile.PENTAGON128,
        new RomData("real-rom", fullRom),
        null,
        BoardMode.SPEC256,
        false,
        false,
        false,
        false,
        false,
        false,
        VirtualKeyboardLook.DEFAULT.load(),
        false,
        true
    );
    board.findIoDevices().forEach(d -> d.init(true));
    board.resetIoDevices();
    try {
      final FormatSpec256 format = new FormatSpec256();
      format.loadFromArray(
          knlorePath.toFile(), board, board.getVideoController(), Files.readAllBytes(knlorePath));

      final KeyboardKempstonAndTapeIn kbd = board.findIoDevice(KeyboardKempstonAndTapeIn.class);
      final Label dummySrc = new Label();

      stepFrames(board, 10);
      kbd.doInterface2Fire(1, true);
      stepFrames(board, 10);
      kbd.doInterface2Fire(1, false);
      stepFrames(board, 30);
      kbd.doInterface2Fire(1, true);
      stepFrames(board, 20);
      kbd.doInterface2Fire(1, false);
      stepFrames(board, 220);
      kbd.doInterface2Left(1);
      stepFrames(board, 25);
      kbd.doInterface2CenterX(1);
      stepFrames(board, 10);

      board.getVideoController().syncUpdateBuffer(0, 192, LineRenderMode.ALL);
      final int[] rgb = board.getVideoController().makeCopyOfVideoBuffer(false);
      final BufferedImage img = new BufferedImage(512, 384, BufferedImage.TYPE_INT_RGB);
      img.setRGB(0, 0, 512, 384, rgb, 0, 512);
      ImageIO.write(img, "png", new File("target/knlore_z80_gfx.png"));
    } finally {
      board.dispose();
    }
  }
}
