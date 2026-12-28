package com.igormaznitsa.zxpoly.components.video;

import static com.igormaznitsa.zxpoly.components.video.VideoController.PALETTE_SPEC256;
import static com.igormaznitsa.zxpoly.components.video.VideoController.PALETTE_ZXPOLY;
import static com.igormaznitsa.zxpoly.components.video.VideoController.SCREEN_HEIGHT;
import static com.igormaznitsa.zxpoly.components.video.VideoController.SCREEN_WIDTH;
import static com.igormaznitsa.zxpoly.components.video.VideoController.ZXSCREEN_ROWS;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.igormaznitsa.zxpoly.components.BoardMode;
import com.igormaznitsa.zxpoly.components.Motherboard;
import com.igormaznitsa.zxpoly.components.TestBoards;
import com.igormaznitsa.zxpoly.components.ZxPolyConstants;
import com.igormaznitsa.zxpoly.components.video.VideoController.LineRenderMode;
import com.igormaznitsa.zxpoly.components.video.timings.TimingProfile;
import com.igormaznitsa.zxpoly.formats.Spec256Arch;
import com.igormaznitsa.zxpoly.utils.Utils;
import java.io.IOException;
import java.util.Arrays;
import java.util.Random;
import org.junit.Test;

public class VideoControllerPaperTest {

  private static final int SCREEN_BANK = 0x14000;
  private static final int SCREEN_BYTES = 6912;
  private static final int[] ALIGNED =
      Utils.alignPaletteColors(PALETTE_ZXPOLY, PALETTE_SPEC256);

  private static Motherboard newBoard(final BoardMode mode) throws IOException {
    return TestBoards.newBoard(mode, TimingProfile.PENTAGON128, BorderWidth.NONE);
  }

  private static void fillScreensWithNoise(final Motherboard board) {
    final Random random = new Random(3L);
    for (int module = 0; module < 4; module++) {
      final byte[] noise = new byte[SCREEN_BYTES];
      random.nextBytes(noise);
      System.arraycopy(
          noise, 0, board.getHeapRam(), screenOffset(board, module), SCREEN_BYTES);
    }
  }

  private static int screenOffset(final Motherboard board, final int module) {
    return board.getModules()[module].getHeapOffset() + SCREEN_BANK;
  }

  private static void startFlashPhase(final Motherboard board) {
    while (!board.isFlashActive()) {
      board.step(false, true, false, false, false);
    }
  }

  private static int[] paint(final VideoController video, final LineRenderMode rows) {
    video.syncUpdateBuffer(0, ZXSCREEN_ROWS, rows);
    return video.makeCopyOfVideoBuffer(false);
  }

  private void assertPicture(
      final Motherboard board,
      final int mode,
      final boolean flashPhase
  ) {
    final VideoController video = board.getVideoController();
    video.setVideoMode(mode);
    final int[] shown = paint(video, LineRenderMode.ALL);
    for (int y = 0; y < SCREEN_HEIGHT; y++) {
      for (int x = 0; x < SCREEN_WIDTH; x++) {
        final int expected =
            new Model(board, x, y).pixel(mode, ((y & 1) << 1) | (x & 1), flashPhase);
        assertEquals(
            "mode " + mode + " x=" + x + " y=" + y, expected, shown[y * SCREEN_WIDTH + x]);
      }
    }
  }

  @Test
  public void testAllVideoModesFollowThePlatformDescription() throws IOException {
    final Motherboard board = newBoard(BoardMode.ZXPOLY);
    fillScreensWithNoise(board);

    for (int mode = 0; mode < 8; mode++) {
      this.assertPicture(board, mode, false);
    }
    startFlashPhase(board);
    for (int mode = 0; mode < 8; mode++) {
      this.assertPicture(board, mode, true);
    }
  }

  @Test
  public void testInterlacedPassPaintsOnlyItsRows() throws IOException {
    final Motherboard board = newBoard(BoardMode.ZXPOLY);
    final VideoController video = board.getVideoController();
    for (int mode = 0; mode < 8; mode++) {
      video.setVideoMode(mode);
      Arrays.fill(board.getHeapRam(), (byte) 0);
      final int[] blank = paint(video, LineRenderMode.ALL);
      fillScreensWithNoise(board);
      final int[] even = paint(video, LineRenderMode.EVEN);
      final int[] both = paint(video, LineRenderMode.ODD);
      final int[] whole = paint(video, LineRenderMode.ALL);

      for (int i = 0; i < whole.length; i++) {
        final boolean evenRow = ((i / SCREEN_WIDTH) & 1) == 0;
        assertEquals("mode " + mode, evenRow ? whole[i] : blank[i], even[i]);
        assertEquals("mode " + mode, whole[i], both[i]);
      }
    }
  }

  @Test
  public void testModeSwitchKeepsLinesAlreadyPassedByTheBeam() throws IOException {
    final Motherboard board = newBoard(BoardMode.ZXPOLY);
    fillScreensWithNoise(board);
    final VideoController video = board.getVideoController();
    video.setVideoMode(ZxPolyConstants.VIDEOMODE_ZX48_CPU0);
    final int[] before = paint(video, LineRenderMode.ALL);

    video.setVideoMode(ZxPolyConstants.VIDEOMODE_ZXPOLY_256x192);
    assertTrue(Arrays.equals(before, video.makeCopyOfVideoBuffer(false)));

    video.syncUpdateBuffer(96, ZXSCREEN_ROWS, LineRenderMode.ALL);
    final int[] split = video.makeCopyOfVideoBuffer(false);
    assertEquals(-1, Arrays.mismatch(before, 0, 192 * SCREEN_WIDTH, split, 0, 192 * SCREEN_WIDTH));
    assertTrue(Arrays.mismatch(split, before) >= 192 * SCREEN_WIDTH);
  }

  @Test
  public void testSpec256HidesPictureWhereInkEqualsPaper() throws IOException {
    final Motherboard board = newBoard(BoardMode.SPEC256);
    final byte[] gfx = new byte[0x4000 * 8];
    new Random(5L).nextBytes(gfx);
    board.getModules()[0].writeGfxRamPage(
        new Spec256Arch.Spec256GfxOrigPage(5, new byte[0x4000], gfx));

    final VideoController video = board.getVideoController();
    video.setVideoMode(ZxPolyConstants.VIDEOMODE_SPEC256);
    VideoController.setGfxBack(null);
    VideoController.setGfxPaper00InkFF(false);
    VideoController.setGfxHideSameInkPaper(true);
    for (int color = 0; color < 16; color++) {
      final int bits = color & 7;
      final int attribute = bits | (bits << 3) | ((color & 8) << 3);
      Arrays.fill(
          board.getHeapRam(),
          screenOffset(board, 0) + 0x1800,
          screenOffset(board, 0) + SCREEN_BYTES,
          (byte) attribute);

      final int expected = ALIGNED[color];
      assertTrue(
          "colour " + color,
          Arrays.stream(paint(video, LineRenderMode.ALL)).allMatch(rgb -> rgb == expected));
    }
  }

  /**
   * The 2x2 block formulas of docs/ZXPOLY.MD, section 14.
   */
  private static final class Model {
    private final Motherboard board;
    private final int x;
    private final int y;

    private Model(final Motherboard board, final int rasterX, final int rasterY) {
      this.board = board;
      this.x = rasterX >> 1;
      this.y = rasterY >> 1;
    }

    private static int colorOf(final int attribute, final boolean ink) {
      return PALETTE_ZXPOLY[((ink ? attribute : attribute >> 3) & 7)
          | ((attribute & 0x40) == 0 ? 0 : 8)];
    }

    private int attribute(final int module) {
      return this.board.getHeapRam()[screenOffset(this.board, module)
          + 0x1800 + (((this.y >> 3) << 5) | (this.x >> 3))] & 0xFF;
    }

    private boolean isSet(final int module) {
      final int address = ((this.y & 0xC0) << 5) | ((this.y & 7) << 8) | ((this.y & 0x38) << 2)
          | (this.x >> 3);
      final int bits = this.board.getHeapRam()[screenOffset(this.board, module) + address];
      return (bits & (0x80 >> (this.x & 7))) != 0;
    }

    private int planes() {
      return PALETTE_ZXPOLY[(this.isSet(3) ? 8 : 0)
          | (this.isSet(0) ? 4 : 0)
          | (this.isSet(1) ? 2 : 0)
          | (this.isSet(2) ? 1 : 0)];
    }

    private int bit(final int module, final int attribute, final boolean phase) {
      final boolean swap = phase && (attribute & 0x80) != 0;
      return colorOf(attribute, this.isSet(module) != swap);
    }

    private int pixel(final int mode, final int corner, final boolean phase) {
      final int attribute = this.attribute(0);
      final int ink = colorOf(attribute, true);
      final boolean same = ink == colorOf(attribute, false);
      final boolean flash = (attribute & 0x80) != 0;
      return switch (mode) {
        case 0, 1, 2, 3 -> this.bit(mode, this.attribute(mode), phase);
        case 4 -> this.planes();
        case 5 -> this.bit(corner, this.attribute(corner), phase);
        case 6 -> same ? ink : this.planes();
        case 7 -> flash
            ? (same ? ink : this.planes())
            : this.bit(corner, attribute, false);
        default -> throw new IllegalArgumentException("mode " + mode);
      };
    }
  }
}
