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

package com.igormaznitsa.zxpoly.formats;

import static com.igormaznitsa.zxpoly.formats.Spec256Arch.GFn_PATTERN;
import static java.util.Objects.requireNonNull;

import com.igormaznitsa.z80.Z80;
import com.igormaznitsa.zxpoly.MainForm;
import com.igormaznitsa.zxpoly.components.BoardMode;
import com.igormaznitsa.zxpoly.components.Motherboard;
import com.igormaznitsa.zxpoly.components.RomData;
import com.igormaznitsa.zxpoly.components.ZxPolyConstants;
import com.igormaznitsa.zxpoly.components.ZxPolyModule;
import com.igormaznitsa.zxpoly.components.video.VideoController;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream;
import org.apache.commons.compress.archivers.zip.ZipFile;
import org.apache.commons.compress.utils.SeekableInMemoryByteChannel;
import org.apache.commons.io.IOUtils;

public class FormatSpec256 extends Snapshot {

  private static byte[] lastReadSnapshot = null;

  private static Spec256Arch.Spec256GfxOrigPage decodeGfx(
      final Spec256Arch.Spec256GfxOrigPage from
  ) {
    final byte[] gfxData = from.getGfxData();
    final int dataLen = gfxData.length;
    final byte[] result = new byte[dataLen];

    for (int offset = 0; offset < dataLen; offset += 8) {
      for (int ctx = 0; ctx < 8; ctx++) {
        final int bitMask = 1 << ctx;
        int accumulator = 0;
        for (int i = 0; i < 8; i++) {
          if ((gfxData[offset + i] & bitMask) != 0) {
            accumulator |= 1 << i;
          }
        }
        result[offset + ctx] = (byte) accumulator;
      }
    }

    return new Spec256Arch.Spec256GfxOrigPage(from, result);
  }

  private static Spec256Arch.Spec256GfxOrigPage adaptPageForColor16(
      final Spec256Arch.Spec256GfxOrigPage page
  ) {
    final byte[] origData = page.getOrigData();
    final byte[] gfxData = page.getGfxData();
    final byte[] newGfx = new byte[gfxData.length];

    final Map<Byte, Byte> cache = new HashMap<>();

    for (int i = 0; i < origData.length; i++) {
      final int gfxOffset = i * 8;
      for (int b = 0; b < 8; b++) {
        final int gfxAddr = gfxOffset + b;
        final byte oldGfx = gfxData[gfxAddr];
        if (oldGfx != 0 && oldGfx != (byte) 0xFF) {
          newGfx[gfxAddr] = cache.computeIfAbsent(oldGfx, spindex -> {
            byte zxpIndex = (byte) VideoController.toZxPolyIndex(spindex);
            return zxpIndex == 0 ? (byte) 8 : zxpIndex;
          });
        } else {
          newGfx[gfxAddr] = oldGfx;
        }
      }
    }
    return new Spec256Arch.Spec256GfxOrigPage(page, newGfx);
  }

  private static byte[] makeSna(final Motherboard motherboard, final VideoController vc)
      throws IOException {
    return new FormatSNA().saveToArray(motherboard, vc);
  }

  private static Map<Integer, Spec256Arch.Spec256GfxPage> makeGfxPages(final Motherboard board) {
    final BoardMode mode = board.getBoardMode();

    if (mode == BoardMode.SPEC256) {
      return IntStream.range(0, 8)
          .mapToObj(board.getModules()[0]::getGfxRamPage)
          .collect(Collectors.toMap(Spec256Arch.Spec256GfxPage::getPageIndex, Function.identity()));
    }
    throw new Error("Unexpected board mode: " + mode);
  }

  private static byte[] makeSnapshotSpec256(
      final byte[] baseSpec256Archive,
      final Motherboard board,
      final VideoController vc
  ) throws IOException {
    return replaceInArchive(
        baseSpec256Archive,
        board.getModules()[0].read7FFD() & 7,
        makeSna(board, vc),
        makeGfxPages(board));
  }

  private static byte[] replaceInArchive(
      final byte[] zipArchive,
      final int topPageIndex,
      final byte[] snaBody,
      final Map<Integer, Spec256Arch.Spec256GfxPage> gfxPages
  ) throws IOException {
    final ByteArrayOutputStream result = new ByteArrayOutputStream(zipArchive.length);
    final ZipArchiveOutputStream output = new ZipArchiveOutputStream(result);

    try (ZipFile zipFile = new ZipFile(new SeekableInMemoryByteChannel(zipArchive))) {
      final Enumeration<ZipArchiveEntry> iterator = zipFile.getEntries();
      while (iterator.hasMoreElements()) {
        final ZipArchiveEntry entry = iterator.nextElement();
        if (entry.isDirectory()) {
          continue;
        }
        final String normalizedName =
            entry.getName().replace('\\', '/').toLowerCase(Locale.ENGLISH);
        if (normalizedName.endsWith(".sna")) {
          output.putArchiveEntry(new ZipArchiveEntry(entry.getName()));
          IOUtils.copy(new ByteArrayInputStream(snaBody), output);
          output.closeArchiveEntry();
        } else if (normalizedName.endsWith(".gfx")) {
          output.putArchiveEntry(new ZipArchiveEntry(entry.getName()));
          IOUtils.copy(new ByteArrayInputStream(gfxPages.get(5).packGfxData()), output);
          IOUtils.copy(new ByteArrayInputStream(gfxPages.get(2).packGfxData()), output);
          IOUtils.copy(new ByteArrayInputStream(gfxPages.get(topPageIndex).packGfxData()), output);
          output.closeArchiveEntry();
        } else {
          final Matcher gfxMatcher = GFn_PATTERN.matcher(normalizedName);
          if (gfxMatcher.find()) {
            final int pageIndex = Integer.parseInt(gfxMatcher.group(1));
            final Spec256Arch.Spec256GfxPage page = gfxPages.get(pageIndex);
            if (page == null) {
              throw new IOException("Can't find page " + pageIndex + " in GFX page map");
            }
            output.putArchiveEntry(new ZipArchiveEntry(entry.getName()));
            IOUtils.copy(new ByteArrayInputStream(page.packGfxData()), output);
            output.closeArchiveEntry();
          } else {
            output.addRawArchiveEntry(entry, zipFile.getRawInputStream(entry));
          }
        }
      }
    }
    output.finish();
    return result.toByteArray();
  }

  @Override
  public void loadFromArray(
      final File srcFile,
      final Motherboard board,
      final VideoController vc,
      final byte[] array
  ) throws IOException {
    final RomData activeRom =
        MainForm.BASE_ROM != null ? MainForm.BASE_ROM : board.getModules()[0].getRomData();
    final Spec256Arch archive = new Spec256Arch(activeRom, array);

    LOGGER.info("Archive: " + archive);
    final SNAParser parser = archive.getParsedSna();

    if (archive.is128()) {
      this.doModeSpec256_128(board);
    } else {
      this.doModeSpec256_48(board);
    }

    final ZxPolyModule module = board.getModules()[0];
    final Z80 cpu = module.getCpu();

    module.write7FFD(archive.is128() ? parser.getEXTENDEDDATA().port7ffd : 0b00_1_1_0_000, true);

    cpu.setRegisterPair(Z80.REGPAIR_AF, parser.getREGAF());
    cpu.setRegisterPair(Z80.REGPAIR_BC, parser.getREGBC());
    cpu.setRegisterPair(Z80.REGPAIR_DE, parser.getREGDE());
    cpu.setRegisterPair(Z80.REGPAIR_HL, parser.getREGHL());

    cpu.setRegisterPair(Z80.REGPAIR_AF, parser.getALTREGAF(), true);
    cpu.setRegisterPair(Z80.REGPAIR_BC, parser.getALTREGBC(), true);
    cpu.setRegisterPair(Z80.REGPAIR_DE, parser.getALTREGDE(), true);
    cpu.setRegisterPair(Z80.REGPAIR_HL, parser.getALTREGHL(), true);

    cpu.setRegister(Z80.REG_IX, parser.getREGIX());
    cpu.setRegister(Z80.REG_IY, parser.getREGIY());

    cpu.setRegister(Z80.REG_I, parser.getREGI());
    cpu.setRegister(Z80.REG_R, parser.getREGR());

    cpu.setIM(parser.getINTMODE());
    final boolean iff = (parser.getIFF2() & 4) != 0;
    cpu.setIFF(iff, iff);

    final int[] pages =
        archive.is128() ? new int[] {0, 1, 2, 3, 4, 5, 6, 7} : new int[] {5, 2, 0};

    for (final int pageIndex : pages) {
      final Optional<Spec256Arch.Spec256GfxOrigPage> gfxPage = archive.getGfxRamPages().stream()
          .filter(x -> x.getPageIndex() == pageIndex)
          .findFirst();
      if (gfxPage.isPresent()) {
        final Spec256Arch.Spec256GfxOrigPage page = gfxPage.get();
        LOGGER.info("Detected RAM page: " + page.getPageIndex());
        module.writeHeapPage(page.getPageIndex(), page.getOrigData());
        module.writeGfxRamPage(decodeGfx(page));
      } else if (archive.is128()) {
        final byte[] ramPage = Spec256Arch.findRam(pageIndex, parser);
        module.writeHeapPage(pageIndex, ramPage);
        module.fillGfxRamPageFromMainRam(pageIndex, ramPage);
      }
    }

    module.makeCopyOfRomToGfxRom();
    if (!archive.getGfxRoms().isEmpty()) {
      LOGGER.info("provided adapted ROM");
      archive.getGfxRoms()
          .forEach(x -> module.writeGfxRomPage(decodeGfx(x)));
    }

    if (archive.is128()) {
      LOGGER.info("Detected SNA 128");
      LOGGER.info("#" + Integer.toHexString(parser.getEXTENDEDDATA().getREGPC()) + " => PC");
      cpu.setRegister(Z80.REG_PC, parser.getEXTENDEDDATA().getREGPC());
      LOGGER.info("#" + Integer.toHexString(parser.getREGSP()) + " => SP");
      cpu.setRegister(Z80.REG_SP, parser.getREGSP());
      LOGGER.info("#" + Integer.toHexString(parser.getEXTENDEDDATA().getPORT7FFD()) + " => #7FFD");
      module.write7FFD(parser.getEXTENDEDDATA().getPORT7FFD(), true);
      module.setTrdosActive(parser.getEXTENDEDDATA().getONTRDOS() != 0);
    } else {
      LOGGER.info("Detected SNA 48");
      int spValue = parser.getREGSP();
      final int lowPc;
      final int highPc;
      if (spValue < 0x4000) {
        final byte[] romData = activeRom.getAsArray();
        lowPc = romData[spValue] & 0xFF;
        spValue = (spValue + 1) & 0xFFFF;
        highPc = romData[spValue] & 0xFF;
        spValue = (spValue + 1) & 0xFFFF;
      } else {
        lowPc = parser.getRAMDUMP()[spValue - 0x4000] & 0xFF;
        spValue = (spValue + 1) & 0xFFFF;
        highPc = parser.getRAMDUMP()[spValue - 0x4000] & 0xFF;
        spValue = (spValue + 1) & 0xFFFF;
      }
      final int pcAddr = (highPc << 8) | lowPc;
      LOGGER.info("#" + Integer.toHexString(pcAddr) + " => PC");
      LOGGER.info("#" + Integer.toHexString(spValue) + " => SP");
      cpu.setRegister(Z80.REG_SP, spValue);
      cpu.setRegister(Z80.REG_PC, pcAddr);
    }
    LOGGER.info("Interrupt mode: " + parser.getINTMODE());

    board.set3D00(0b1_00_000_0_1, true);
    vc.setBorderColor(parser.getBORDERCOLOR() & 7);
    vc.setVideoMode(ZxPolyConstants.VIDEOMODE_SPEC256);

    final Optional<Spec256Arch.Spec256Bkg> bkg = archive.getBackgrounds().stream()
        .min(Comparator.comparingInt(Spec256Arch.Spec256Bkg::getIndex));
    if (bkg.isPresent()) {
      LOGGER.info("Detected GFX background image");
      VideoController.setGfxBack(bkg.get());
    } else {
      LOGGER.info("No any GFX background");
      VideoController.setGfxBack(null);
    }

    VideoController.setGfxBackOverFF(!"0".equals(this.findProperty(archive, "BkOverFF", "1")));
    VideoController.setGfxHideSameInkPaper(
        !"0".equals(this.findProperty(archive, "HideSameInkPaper", "1")));
    VideoController.setGfxDownColorsMixed(
        this.safeParseInt(this.findProperty(archive, "DownColorsMixed", "0"), 0));
    VideoController.setGfxUpColorsMixed(
        this.safeParseInt(this.findProperty(archive, "UpColorsMixed", "64"), 64));
    VideoController.setGfxUpMixChgBright(
        this.safeParseInt(this.findProperty(archive, "UpMixChgBright", "0"), 0));
    VideoController.setGfxDownMixChgBright(
        this.safeParseInt(this.findProperty(archive, "DownMixChgBright", "0"), 0));
    VideoController.setGfxUseBrightInMix(
        !"0".equals(this.findProperty(archive, "UseBrightInMix", "0")));
    VideoController.setGfxUpMixPaper(!"0".equals(this.findProperty(archive, "UpMixPaper", "0")));
    VideoController.setGfxDownMixPaper(
        !"0".equals(this.findProperty(archive, "DownMixPaper", "0")));
    VideoController.setGfxBkMixed(!"0".equals(this.findProperty(archive, "BkMixed", "0")));
    VideoController.setGfxBkMixBkAttr(
        !"0".equals(this.findProperty(archive, "BkMixBkAttr", "0")));
    VideoController.setGfxPaper00InkFF(
        !"0".equals(this.findProperty(
            archive,
            "Paper00InkFF",
            this.defaultPaper00InkFF(archive.getSnaName(), bkg.isPresent()))));

    final boolean leveledXor = !"0".equals(this.findProperty(archive, "GFXLeveledXOR", "0"));
    final boolean leveledOr = !"0".equals(this.findProperty(archive, "GFXLeveledOR", "0"));
    final boolean leveledAnd = !"0".equals(this.findProperty(archive, "GFXLeveledAND", "0"));
    board.setGfxLeveledLogicalOps(leveledXor, leveledOr, leveledAnd);
    board.setGfxScreenXorBuffered(
        !"0".equals(this.findProperty(archive, "GFXScreenXORBuffered", "0")));

    cpu.syncGfxStateFromMain();

    lastReadSnapshot = array;
  }

  @Override
  public boolean canMakeSnapshotForBoardMode(final BoardMode mode) {
    return mode == BoardMode.SPEC256;
  }

  private String findProperty(final Spec256Arch arch, final String name, final String dflt) {
    final Properties properties = arch.getProperties();
    if (properties == null) {
      return dflt;
    }

    final String direct = properties.getProperty(name);
    if (direct != null) {
      return direct;
    }

    for (final String key : properties.stringPropertyNames()) {
      if (key.equalsIgnoreCase(name)) {
        return properties.getProperty(key);
      }
    }
    return dflt;
  }

  private String defaultPaper00InkFF(final String snaName, final boolean hasBackground) {
    return this.isPaper00InkFfOffBySnapshot(snaName) || hasBackground ? "0" : "1";
  }

  private boolean isPaper00InkFfOffBySnapshot(final String snaName) {
    final String name = snaName.toLowerCase(Locale.ENGLISH);
    return name.contains("booty")
        || name.contains("cybernoid_ii")
        || name.contains("cybernoidii")
        || name.startsWith("eaglesn")
        || name.startsWith("rene");
  }

  private int safeParseInt(final String str, final int dflt) {
    try {
      return Integer.parseInt(str.strip());
    } catch (NumberFormatException ex) {
      return dflt;
    }
  }

  @Override
  public String getExtension() {
    return "zip";
  }

  @Override
  public byte[] saveToArray(final Motherboard board, final VideoController vc) throws IOException {
    final byte[] origSnapshot =
        requireNonNull(lastReadSnapshot, "Can't find last read Spec256 snapshot");

    if (board.getBoardMode() == BoardMode.SPEC256) {
      return makeSnapshotSpec256(origSnapshot, board, vc);
    }
    throw new IOException("Unsupported board mode: " + board.getBoardMode());
  }

  @Override
  public String getName() {
    return "Spec256 snapshot";
  }

  @Override
  public boolean accept(final File f) {
    return f != null
        && (f.isDirectory() || f.getName().toLowerCase(Locale.ENGLISH).endsWith(".zip"));
  }

  @Override
  public String getDescription() {
    return "Spec256 archive (*.zip)";
  }
}
