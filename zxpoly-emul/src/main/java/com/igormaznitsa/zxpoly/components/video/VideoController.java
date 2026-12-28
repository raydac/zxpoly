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

package com.igormaznitsa.zxpoly.components.video;

import com.igormaznitsa.zxpoly.Bounds;
import com.igormaznitsa.zxpoly.MainForm;
import com.igormaznitsa.zxpoly.components.BoardMode;
import com.igormaznitsa.zxpoly.components.IoDevice;
import com.igormaznitsa.zxpoly.components.Motherboard;
import com.igormaznitsa.zxpoly.components.ZxPolyConstants;
import com.igormaznitsa.zxpoly.components.ZxPolyModule;
import com.igormaznitsa.zxpoly.components.video.timings.TimingProfile;
import com.igormaznitsa.zxpoly.components.video.tvfilters.TvFilter;
import com.igormaznitsa.zxpoly.components.video.tvfilters.TvFilterChain;
import com.igormaznitsa.zxpoly.formats.Spec256Arch;
import com.igormaznitsa.zxpoly.ui.FastButton;
import com.igormaznitsa.zxpoly.utils.AppOptions;
import com.igormaznitsa.zxpoly.utils.Utils;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.event.MouseWheelListener;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.awt.image.RenderedImage;
import java.io.Serial;
import java.lang.reflect.InvocationTargetException;
import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.SwingUtilities;

public final class VideoController extends JComponent
    implements ZxPolyConstants, MouseWheelListener, IoDevice {

  public static final int ZXSCREEN_ROWS = 192;
  public static final int ZXSCREEN_COLS = 256;

  public static final int SCREEN_WIDTH = 512;
  public static final int SCREEN_HEIGHT = 384;
  public static final int[] PALETTE_ZXPOLY = new int[] {
      0xFF000000,
      0xFF0000BE,
      0xFFBE0000,
      0xFFBE00BE,
      0xFF00BE00,
      0xFF00BEBE,
      0xFFBEBE00,
      0xFFBEBEBE,
      0xFF000000,
      0xFF0000FF,
      0xFFFF0000,
      0xFFFF00FF,
      0xFF00FF00,
      0xFF00FFFF,
      0xFFFFFF00,
      0xFFFFFFFF};
  public static final Color[] PALETTE_ZXPOLY_COLORS = new Color[] {
      // normal bright
      new Color(0, 0, 0), // Black
      new Color(0, 0, 190), // Blue
      new Color(190, 0, 0), // Red
      new Color(190, 0, 190),
      new Color(0, 190, 0), // Green
      new Color(0, 190, 190),
      new Color(190, 190, 0),
      new Color(190, 190, 190),
      // high bright
      new Color(0, 0, 0),
      new Color(0, 0, 255),
      new Color(255, 0, 0),
      new Color(255, 0, 255),
      new Color(0, 255, 0),
      new Color(0, 255, 255),
      new Color(255, 255, 0),
      new Color(255, 255, 255)
  };
  public static final int[] PALETTE_SPEC256 = Utils.readRawPalette(
      VideoController.class.getResourceAsStream("/com/igormaznitsa/zxpoly/pal/spec256.raw.pal"),
      true);
  private static final int[] PALETTE_ALIGNED_ZXPOLY =
      Utils.alignPaletteColors(PALETTE_ZXPOLY, PALETTE_SPEC256);
  private static final Logger log = Logger.getLogger(VideoController.class.getName());
  @Serial
  private static final long serialVersionUID = -6290427036692912036L;
  private static final Image MOUSE_TRAPPED = Utils.loadIcon("escmouse.png");
  private static final float SCALE_STEP = 0.025f;
  private static final float SCALE_MIN = 1.0f;
  private static final float SCALE_MAX = 6.0f;
  private static final int[] ZX_SCREEN_ROW_OFFSETS = generateZxScreenRowStartOffsets();
  private static final int BORDER_SHORT = 16;
  private static final int CELL_WIDTH = 16;
  private static final int UNCHANGED_FRAMES_BEFORE_REPAINT = 25;
  private static volatile boolean gfxBackOverFF = false;
  private static volatile boolean gfxPaper00InkFF = false;
  private static volatile boolean gfxHideSameInkPaper = true;
  private static volatile int gfxUpColorsMixed = 64;
  private static volatile int gfxDownColorsMixed = 0;
  private static volatile int gfxUpMixChgBright = 0;
  private static volatile int gfxDownMixChgBright = 0;
  private static volatile boolean gfxUseBrightInMix = false;
  private static volatile boolean gfxUpMixPaper = false;
  private static volatile boolean gfxDownMixPaper = false;
  private static volatile boolean gfxBkMixed = false;
  private static volatile boolean gfxBkMixBkAttr = false;
  private static volatile byte[] gfxBackIndex = null;
  private final VirtualKeyboardDecoration vkbdContainer;
  private final Motherboard board;
  private final int[] paperRgb = new int[SCREEN_WIDTH * SCREEN_HEIGHT];
  private final ZxPolyModule[] modules;
  private final boolean showVkbdApart;
  private final TimingProfile timingProfile;
  private final boolean syncRepaint;
  private final Dimension baseComponentSize;
  private final int[] borderRgb;
  private final BufferedImage presentedPaperImage;
  private final int[] presentedPaperRgb;
  private final int[] presentedRawBorderRgbData;
  private BufferedImage presentedBorderImage;
  private int[] presentedBorderRgbData;
  private BufferedImage scanLockedBorderImage;
  private int[] scanLockedBorderRgb;
  private final Lock presentedFrameLock = new ReentrantLock();
  private BufferedImage filteredImage;
  private int[] filteredRgb;
  private int presentedPaperSerial;
  private int filteredPaperSerial;
  private TvFilterChain filteredChain;
  private int filteredBorderArgb;
  private boolean presentedFrameChanged = true;
  private final BorderWidth borderWidth;
  private final boolean virtualKeyboardUndecorated;
  private final UlaPlusContainer ulaPlus;
  private int unchangedFrames;
  private volatile int currentVideoMode = VIDEOMODE_ZXPOLY_256x192_FLASH_MASK;
  private Dimension size = new Dimension(SCREEN_WIDTH, SCREEN_HEIGHT);
  private volatile float zoom = 1.0f;
  private volatile int portFEw = 0;
  private volatile boolean mouseTrapActive = false;
  private volatile boolean mouseTrapEnabled = false;
  private volatile boolean showVkb = false;
  private volatile TvFilterChain tvFilterChain = TvFilterChain.NONE;
  private volatile boolean enableMouseTrapIndicator = false;
  private Window vkbdWindow = null;
  private boolean fullScreenMode;
  private VirtualKeyboardRender vkbdRender;
  private int stepStartTiStates = 0;
  private int preStepBorderColor;
  private int ioBorderColor;
  private int borderChangeCpuTstate = -1;
  private int pendingBorderFrom = -1;
  private int pendingBorderTo;
  private int pendingBorderColor;
  private BufferedImage leftBorderFadeStrip;
  private int[] leftBorderFadeRgb;
  private BufferedImage rightBorderFadeStrip;
  private int[] rightBorderFadeRgb;
  private int[] leftBorderFadeEdgeRgb = new int[0];
  private int[] rightBorderFadeEdgeRgb = new int[0];
  private int[] sampledBorderFadeEdgeRgb = new int[0];
  private int[] borderFadeWeights = new int[0];
  private int cachedLeftBorderFadeWidth;
  private int cachedRightBorderFadeWidth;
  private int cachedBorderFadeHeight;
  private Rectangle lastVirtualKeyboardWindowPosition = null;

  public VideoController(
      final BorderWidth borderWidth,
      final TimingProfile timingProfile,
      final boolean syncRepaint,
      final Bounds virtualKeyboardPosition,
      final Motherboard board,
      final VirtualKeyboardDecoration vkbdContainer,
      final boolean ulaPlus) {
    super();

    this.ulaPlus = new UlaPlusContainer(ulaPlus);

    if (this.ulaPlus.isEnabled()) {
      log.info("ULA PLUS is enabled");
    }

    this.borderWidth = borderWidth;
    this.syncRepaint = syncRepaint;
    this.timingProfile = timingProfile;

    switch (this.borderWidth) {
      case FULL: {
        this.baseComponentSize = new Dimension(
            SCREEN_WIDTH + (this.timingProfile.tstatesPerBorderLeft << 2)
                + (this.timingProfile.tstatesPerBorderRight << 2),
            SCREEN_HEIGHT + (this.timingProfile.linesBorderTop << 1)
                + (this.timingProfile.linesBorderBottom << 1));
      }
      break;
      case SHORT: {
        this.baseComponentSize =
            new Dimension(SCREEN_WIDTH + (BORDER_SHORT << 1), SCREEN_HEIGHT + (BORDER_SHORT << 1));
      }
      break;
      case NONE: {
        this.baseComponentSize = new Dimension(SCREEN_WIDTH, SCREEN_HEIGHT);
      }
      break;
      default:
        throw new Error("Unsupported border width: " + this.borderWidth);
    }

    this.setFocusTraversalKeysEnabled(false);

    this.vkbdContainer = Objects.requireNonNull(vkbdContainer);
    if (virtualKeyboardPosition == null) {
      this.showVkbdApart = AppOptions.getInstance().isVkbdApart();
      this.virtualKeyboardUndecorated = false;
    } else {
      this.showVkbdApart = true;
      this.virtualKeyboardUndecorated = true;
      this.lastVirtualKeyboardWindowPosition = virtualKeyboardPosition.asRectangle();
    }

    this.board = board;
    this.modules = board.getModules();

    this.presentedPaperImage = screenImage(SCREEN_WIDTH, SCREEN_HEIGHT, BufferedImage.TYPE_INT_RGB);
    this.presentedPaperRgb = rgbBank(this.presentedPaperImage);

    this.borderRgb = new int[this.timingProfile.tstatesFrame];
    this.presentedRawBorderRgbData = new int[this.borderRgb.length];
    this.ensurePresentedBorderRaster(this.tvFilterChain);

    this.addMouseWheelListener(this);
    this.addMouseListener(new MouseAdapter() {

      @Override
      public void mousePressed(final MouseEvent e) {
        if (!e.isConsumed() && vkbdWindow == null && !mouseTrapActive && showVkb) {
          vkbdRender.addMouseEvent(e);
          e.consume();
        }
      }

      @Override
      public void mouseReleased(final MouseEvent e) {
        if (!e.isConsumed() && vkbdWindow == null && !mouseTrapActive && showVkb) {
          vkbdRender.addMouseEvent(e);
          e.consume();
        }
      }
    });

    this.setDoubleBuffered(false);
  }

  private static BufferedImage screenImage(final int width, final int height, final int type) {
    return new BufferedImage(width, height, type);
  }

  private static int[] rgbBank(final BufferedImage image) {
    return ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
  }

  private static int rasterCell(final int line, final int column) {
    return (line << 10) + (column << 4);
  }

  private static int attributeRowOffset(final int line) {
    return 0x1800 + ((line >>> 3) << 5);
  }

  private static int firstPaintedRow(final LineRenderMode rows, final int cell) {
    return rows == LineRenderMode.ODD ? cell + SCREEN_WIDTH : cell;
  }

  private static void duplicateRow(
      final int[] rgb,
      final LineRenderMode rows,
      final int firstRow
  ) {
    if (rows == LineRenderMode.ALL) {
      System.arraycopy(rgb, firstRow, rgb, firstRow + SCREEN_WIDTH, CELL_WIDTH);
    }
  }

  private static void paintBits(
      final int[] rgb,
      final LineRenderMode rows,
      final int cell,
      final int bits,
      final int ink,
      final int paper
  ) {
    final int firstRow = firstPaintedRow(rows, cell);
    for (int bit = 7, x = firstRow; bit >= 0; bit--, x += 2) {
      final int color = ((bits >>> bit) & 1) == 0 ? paper : ink;
      rgb[x] = color;
      rgb[x + 1] = color;
    }
    duplicateRow(rgb, rows, firstRow);
  }

  public static void setGfxBack(final Spec256Arch.Spec256Bkg bkg) {
    gfxBackIndex = bkg == null ? null : cropToZxScreen(bkg);
  }

  private static int[] generateZxScreenRowStartOffsets() {
    final int[] result = new int[ZXSCREEN_ROWS + 1];
    for (int y = 0; y < ZXSCREEN_ROWS + 1; y++) {
      result[y] = ((y & 0b1100_0000) << 5) | ((y & 0b0000_0111) << 8) | ((y & 0b0011_1000) << 2);
    }
    return result;
  }

  private static byte[] cropToZxScreen(final Spec256Arch.Spec256Bkg bkg) {
    final int top = (bkg.getHeight() - ZXSCREEN_ROWS) / 2;
    final int left = (bkg.getWidth() - ZXSCREEN_COLS) / 2;
    final byte[] cropped = new byte[ZXSCREEN_ROWS * ZXSCREEN_COLS];
    for (int line = 0; line < ZXSCREEN_ROWS; line++) {
      System.arraycopy(
          bkg.getData(),
          (line + top) * bkg.getWidth() + left,
          cropped,
          line * ZXSCREEN_COLS,
          ZXSCREEN_COLS);
    }
    return cropped;
  }

  private static boolean isSwappedByFlash(final int attribute, final boolean flashActive) {
    return flashActive && (attribute & 0x80) != 0;
  }

  public static int toZxPolyIndex(final byte spec256PaletteIndex) {
    final int spec256argb = PALETTE_SPEC256[spec256PaletteIndex & 0xFF];
    final int sr = (spec256argb >>> 16) & 0xFF;
    final int sg = (spec256argb >>> 8) & 0xFF;
    final int sb = spec256argb & 0xFF;

    double minDistance = Double.MAX_VALUE;
    int zxPolyIndex = 0;
    for (int i = 0; i < PALETTE_ZXPOLY.length; i++) {
      final int zpolyArgb = PALETTE_ZXPOLY[i];
      final double dr = sr - ((zpolyArgb >>> 16) & 0xFF);
      final double dg = sg - ((zpolyArgb >>> 8) & 0xFF);
      final double db = sb - (zpolyArgb & 0xFF);

      final double dist = Math.sqrt(Math.pow(dr, 2) + Math.pow(dg, 2) + Math.pow(db, 2));
      if (Double.compare(dist, minDistance) < 0) {
        zxPolyIndex = i;
        minDistance = dist;
      }
    }
    return zxPolyIndex;
  }

  private static int brightOffset(final int attribute) {
    return (attribute & 0x40) >>> 3;
  }

  private static int inkIndex(final int attribute, final boolean flashActive) {
    final int color = isSwappedByFlash(attribute, flashActive) ? attribute >>> 3 : attribute;
    return (color & 7) | brightOffset(attribute);
  }

  private static int paperIndex(final int attribute, final boolean flashActive) {
    final int color = isSwappedByFlash(attribute, flashActive) ? attribute : attribute >>> 3;
    return (color & 7) | brightOffset(attribute);
  }

  private static boolean hasSameInkPaper(final int attribute) {
    return (attribute & 7) == ((attribute >>> 3) & 7);
  }

  private static void fillArea(
      final Graphics2D g2,
      final int x,
      final int y,
      final int width,
      final int height
  ) {
    if (width > 0 && height > 0) {
      g2.fillRect(x, y, width, height);
    }
  }

  private static boolean copyIfChanged(final int[] source, final int[] target) {
    if (Arrays.equals(source, target)) {
      return false;
    }
    System.arraycopy(source, 0, target, 0, source.length);
    return true;
  }

  static int findRunEnd(final int[] data, final int from, final int limit) {
    final int lastEqual = Arrays.mismatch(data, from, limit - 1, data, from + 1, limit);
    return lastEqual < 0 ? limit : from + lastEqual + 1;
  }

  private void paintSpectrumPaper(
      final ZxPolyModule module,
      final boolean useUlaPlus,
      final LineRenderMode rows,
      final int lineFrom,
      final int lineTo,
      final int columnFrom,
      final int columnTo
  ) {
    final boolean flashActive = this.board.isFlashActive();
    for (int line = lineFrom; line < lineTo; line++) {
      final int pixelRow = ZX_SCREEN_ROW_OFFSETS[line];
      final int attributeRow = attributeRowOffset(line);
      for (int column = columnFrom; column < columnTo; column++) {
        final int attribute = module.readVideo(attributeRow + column);
        paintBits(
            this.paperRgb,
            rows,
            rasterCell(line, column),
            module.readVideo(pixelRow + column),
            useUlaPlus
                ? this.ulaPlus.findInkRgbForAttribute(attribute)
                : PALETTE_ZXPOLY[inkIndex(attribute, flashActive)],
            useUlaPlus
                ? this.ulaPlus.findPaperRgbForAttribute(attribute)
                : PALETTE_ZXPOLY[paperIndex(attribute, flashActive)]);
      }
    }
  }

  private void paintSpec256Paper(
      final LineRenderMode rows,
      final int lineFrom,
      final int lineTo,
      final int columnFrom,
      final int columnTo
  ) {
    final boolean flashActive = this.board.isFlashActive();
    final byte[] backIndex = gfxBackIndex;
    final boolean bkOverFF = gfxBackOverFF;
    final boolean paper00inkFF = gfxPaper00InkFF;
    final boolean hideSameInkPaper = gfxHideSameInkPaper;
    final boolean useBrightInMix = gfxUseBrightInMix;
    final boolean upMixPaper = gfxUpMixPaper;
    final boolean downMixPaper = gfxDownMixPaper;
    final boolean bkMixed = gfxBkMixed;
    final boolean bkMixBkAttr = gfxBkMixBkAttr;
    final int upMixChgBright = gfxUpMixChgBright;
    final int downMixChgBright = gfxDownMixChgBright;
    final int downMixed = Spec256GfxMix.clampDown(gfxDownColorsMixed);
    final int upMixed = Spec256GfxMix.clampUp(gfxDownColorsMixed, gfxUpColorsMixed);

    final ZxPolyModule sourceModule = this.modules[0];

    for (int line = lineFrom; line < lineTo; line++) {
      final int pixelRow = ZX_SCREEN_ROW_OFFSETS[line];
      final int attributeRow = attributeRowOffset(line);
      for (int column = columnFrom; column < columnTo; column++) {
        final long pixelData = sourceModule.readGfxVideo(pixelRow + column);

        final int attrData = sourceModule.readVideo(attributeRow + column);
        final int inkColor = PALETTE_ALIGNED_ZXPOLY[inkIndex(attrData, flashActive)];
        final int paperColor = PALETTE_ALIGNED_ZXPOLY[paperIndex(attrData, flashActive)];
        final boolean inkHidden = hideSameInkPaper && hasSameInkPaper(attrData);
        final boolean pictureHidden = inkHidden && backIndex == null;

        final int cell = rasterCell(line, column);
        final int firstRow = firstPaintedRow(rows, cell);
        for (int x = 0; x < CELL_WIDTH; x += 2) {
          final int colorIndex = (int) (pixelData >>> (56 - (x << 2))) & 0xFF;
          final boolean upperMixed = Spec256GfxMix.isUpperBank(colorIndex, downMixed, upMixed);
          final boolean lowerMixed = Spec256GfxMix.isLowerBank(colorIndex, downMixed, upMixed);

          int color = PALETTE_SPEC256[colorIndex];
          boolean draw = true;

          if (backIndex == null) {
            if (pictureHidden) {
              color = inkColor;
            } else if (paper00inkFF) {
              if (colorIndex == 0) {
                color = paperColor;
              } else if (colorIndex == 0xFF) {
                color = inkColor;
              }
            }
          } else {
            final boolean backShouldBeShown =
                ((attrData & 0x80) != 0 && flashActive) || inkHidden;

            if (paper00inkFF) {
              if (colorIndex == 0) {
                color = paperColor;
              } else if (colorIndex == 0xFF) {
                color = inkColor;
              } else {
                draw = !backShouldBeShown;
              }
            } else {
              draw = !(backShouldBeShown
                  || Spec256GfxMix.backgroundOverridesIndex(colorIndex, attrData, bkOverFF));
            }
          }

          if (draw && !pictureHidden && (upperMixed || lowerMixed)) {
            color = Spec256GfxMix.mix(
                color,
                attrData,
                upperMixed ? upMixPaper : downMixPaper,
                useBrightInMix,
                upperMixed ? upMixChgBright : downMixChgBright,
                PALETTE_ALIGNED_ZXPOLY);
          }

          int shown = color;
          if (!draw) {
            final int backgroundIndex =
                backIndex[line * ZXSCREEN_COLS + (column << 3) + (x >>> 1)] & 0xFF;
            shown = PALETTE_SPEC256[backgroundIndex];
            if (bkMixed && Spec256GfxMix.isMixedBank(backgroundIndex, downMixed, upMixed)) {
              final boolean backgroundUpper =
                  Spec256GfxMix.isUpperBank(backgroundIndex, downMixed, upMixed);
              shown = Spec256GfxMix.mix(
                  shown,
                  attrData,
                  bkMixBkAttr,
                  useBrightInMix,
                  backgroundUpper ? upMixChgBright : downMixChgBright,
                  PALETTE_ALIGNED_ZXPOLY);
            }
          }
          this.paperRgb[firstRow + x] = shown;
          this.paperRgb[firstRow + x + 1] = shown;
        }
        duplicateRow(this.paperRgb, rows, firstRow);
      }
    }
  }

  public static int preciseRgbColorToIndex(final int rgbColor) {
    return switch (rgbColor | 0xFF000000) {
      case 0xFF000000 -> 0;
      case 0xFF0000BE -> 1;
      case 0xFFBE0000 -> 2;
      case 0xFFBE00BE -> 3;
      case 0xFF00BE00 -> 4;
      case 0xFF00BEBE -> 5;
      case 0xFFBEBE00 -> 6;
      case 0xFFBEBEBE -> 7;
      case 0xFF0000FF -> 9;
      case 0xFFFF0000 -> 10;
      case 0xFFFF00FF -> 11;
      case 0xFF00FF00 -> 12;
      case 0xFF00FFFF -> 13;
      case 0xFFFFFF00 -> 14;
      case 0xFFFFFFFF -> 15;
      default -> -1;
    };
  }

  private void paintPolyPaper(
      final int videoMode,
      final LineRenderMode rows,
      final int lineFrom,
      final int lineTo,
      final int columnFrom,
      final int columnTo
  ) {
    final boolean flashActive = this.board.isFlashActive();
    for (int line = lineFrom; line < lineTo; line++) {
      final int pixelRow = ZX_SCREEN_ROW_OFFSETS[line];
      final int attributeRow = attributeRowOffset(line);
      for (int column = columnFrom; column < columnTo; column++) {
        final int cell = rasterCell(line, column);
        final int pixels = pixelRow + column;
        final int attributes = attributeRow + column;
        switch (videoMode) {
          case VIDEOMODE_ZXPOLY_256x192 -> this.paintPlanes(rows, cell, pixels);
          case VIDEOMODE_ZXPOLY_256x192_INKPAPER_MASK ->
              this.paintInkPaperMasked(rows, cell, pixels, attributes);
          case VIDEOMODE_ZXPOLY_256x192_FLASH_MASK ->
              this.paintFlashMasked(rows, cell, pixels, attributes);
          case VIDEOMODE_ZXPOLY_512x384 ->
              this.paintOwnAttributes(rows, cell, pixels, attributes, flashActive);
          default -> throw new Error("Unexpected video mode [" + videoMode + ']');
        }
      }
    }
  }

  private void paintInkPaperMasked(
      final LineRenderMode rows,
      final int cell,
      final int pixels,
      final int attributes
  ) {
    final int attribute = this.modules[0].readVideo(attributes);
    if (hasSameInkPaper(attribute)) {
      this.paintSolid(rows, cell, attribute);
    } else {
      this.paintPlanes(rows, cell, pixels);
    }
  }

  private void paintFlashMasked(
      final LineRenderMode rows,
      final int cell,
      final int pixels,
      final int attributes
  ) {
    final int attribute = this.modules[0].readVideo(attributes);
    if ((attribute & 0x80) == 0) {
      this.paintChess(rows, cell, pixels, attribute, attribute, attribute, attribute, false);
    } else if (hasSameInkPaper(attribute)) {
      this.paintSolid(rows, cell, attribute);
    } else {
      this.paintPlanes(rows, cell, pixels);
    }
  }

  private void paintOwnAttributes(
      final LineRenderMode rows,
      final int cell,
      final int pixels,
      final int attributes,
      final boolean flashActive
  ) {
    this.paintChess(
        rows,
        cell,
        pixels,
        this.modules[0].readVideo(attributes),
        this.modules[1].readVideo(attributes),
        this.modules[2].readVideo(attributes),
        this.modules[3].readVideo(attributes),
        flashActive);
  }

  private void paintSolid(final LineRenderMode rows, final int cell, final int attribute) {
    final int color = PALETTE_ZXPOLY[inkIndex(attribute, false)];
    paintBits(this.paperRgb, rows, cell, 0, color, color);
  }

  public static void setGfxUpColorsMixed(final int value) {
    gfxUpColorsMixed = value;
  }

  public static void setGfxDownColorsMixed(final int value) {
    gfxDownColorsMixed = value;
  }

  public static void setGfxUpMixChgBright(final int value) {
    gfxUpMixChgBright = value;
  }

  public static void setGfxDownMixChgBright(final int value) {
    gfxDownMixChgBright = value;
  }

  public static void setGfxUseBrightInMix(final boolean flag) {
    gfxUseBrightInMix = flag;
  }

  public static void setGfxUpMixPaper(final boolean flag) {
    gfxUpMixPaper = flag;
  }

  public static void setGfxDownMixPaper(final boolean flag) {
    gfxDownMixPaper = flag;
  }

  public static void setGfxBkMixed(final boolean flag) {
    gfxBkMixed = flag;
  }

  public static void setGfxBkMixBkAttr(final boolean flag) {
    gfxBkMixBkAttr = flag;
  }

  public static void setGfxBackOverFF(final boolean flag) {
    gfxBackOverFF = flag;
  }

  public static boolean isGfxPaper00InkFF() {
    return gfxPaper00InkFF;
  }

  public static void setGfxPaper00InkFF(final boolean flag) {
    gfxPaper00InkFF = flag;
  }

  public static void setGfxHideSameInkPaper(final boolean flag) {
    gfxHideSameInkPaper = flag;
  }

  private static String decodeVideoModeCode(final int code) {
    return switch (code) {
      case 0 -> "ZX-Spectrum 0";
      case 1 -> "ZX-Spectrum 1";
      case 2 -> "ZX-Spectrum 2";
      case 3 -> "ZX-Spectrum 3";
      case 4 -> "ZX-Poly 256x192";
      case 5 -> "ZX-Poly 512x384";
      case 6 -> "ZX-Poly 256x192M0";
      case 7 -> "ZX-Poly 256x192M1";
      case VIDEOMODE_SPEC256 -> "SPEC256 256x192";
      default -> "Unknown [" + code + ']';
    };
  }

  static void fillRotatedBorder(
      final int[] data,
      final int frame,
      final int dest,
      final int length,
      final int color) {
    if (length <= 0 || frame <= 0) {
      return;
    }

    final int clamped = Math.min(length, frame);
    if (dest + clamped <= frame) {
      Arrays.fill(data, dest, dest + clamped, color);
      return;
    }

    Arrays.fill(data, dest, frame, color);
    Arrays.fill(data, 0, dest + clamped - frame, color);
  }

  static float zoomToFit(
      final int areaWidth,
      final int areaHeight,
      final int contentWidth,
      final int contentHeight) {
    final float widthZoom = steppedZoom(areaWidth * (1.0f - SCALE_STEP), contentWidth);
    final float heightZoom = steppedZoom(areaHeight, contentHeight);

    return Math.clamp(Math.min(widthZoom, heightZoom), SCALE_MIN, SCALE_MAX);
  }

  static float zoomToFill(
      final int areaWidth,
      final int areaHeight,
      final int contentWidth,
      final int contentHeight) {
    if (areaWidth <= 0 || areaHeight <= 0 || contentWidth <= 0 || contentHeight <= 0) {
      return SCALE_MIN;
    }

    return Math.max(
        SCALE_MIN,
        Math.min(areaWidth / (float) contentWidth, areaHeight / (float) contentHeight));
  }

  private static float steppedZoom(final float available, final int contentSize) {
    if (contentSize <= 0 || available <= 0.0f) {
      return 0.0f;
    }

    return (int) ((available / contentSize) / SCALE_STEP) * SCALE_STEP;
  }

  public UlaPlusContainer getUlaPlus() {
    return this.ulaPlus;
  }

  public TvFilterChain getTvFilterChain() {
    return tvFilterChain;
  }

  private void paintPlanes(final LineRenderMode rows, final int cell, final int pixels) {
    final int green = this.modules[0].readVideo(pixels);
    final int red = this.modules[1].readVideo(pixels);
    final int blue = this.modules[2].readVideo(pixels);
    final int bright = this.modules[3].readVideo(pixels);

    final int firstRow = firstPaintedRow(rows, cell);
    for (int bit = 7, x = firstRow; bit >= 0; bit--, x += 2) {
      final int color = PALETTE_ZXPOLY[(((bright >>> bit) & 1) << 3)
          | (((green >>> bit) & 1) << 2)
          | (((red >>> bit) & 1) << 1)
          | ((blue >>> bit) & 1)];
      this.paperRgb[x] = color;
      this.paperRgb[x + 1] = color;
    }
    duplicateRow(this.paperRgb, rows, firstRow);
  }

  public boolean isVkbShow() {
    return this.showVkb;
  }

  private void paintChess(
      final LineRenderMode rows,
      final int cell,
      final int pixels,
      final int attribute0,
      final int attribute1,
      final int attribute2,
      final int attribute3,
      final boolean flashActive
  ) {
    if (rows != LineRenderMode.ODD) {
      this.paintChessRow(
          cell,
          this.modules[0].readVideo(pixels),
          attribute0,
          this.modules[1].readVideo(pixels),
          attribute1,
          flashActive);
    }
    if (rows != LineRenderMode.EVEN) {
      this.paintChessRow(
          cell + SCREEN_WIDTH,
          this.modules[2].readVideo(pixels),
          attribute2,
          this.modules[3].readVideo(pixels),
          attribute3,
          flashActive);
    }
  }

  private void paintChessRow(
      final int row,
      final int leftBits,
      final int leftAttribute,
      final int rightBits,
      final int rightAttribute,
      final boolean flashActive
  ) {
    final int leftInk = PALETTE_ZXPOLY[inkIndex(leftAttribute, flashActive)];
    final int leftPaper = PALETTE_ZXPOLY[paperIndex(leftAttribute, flashActive)];
    final int rightInk = PALETTE_ZXPOLY[inkIndex(rightAttribute, flashActive)];
    final int rightPaper = PALETTE_ZXPOLY[paperIndex(rightAttribute, flashActive)];

    for (int bit = 7, x = row; bit >= 0; bit--, x += 2) {
      this.paperRgb[x] = ((leftBits >>> bit) & 1) == 0 ? leftPaper : leftInk;
      this.paperRgb[x + 1] = ((rightBits >>> bit) & 1) == 0 ? rightPaper : rightInk;
    }
  }

  public Optional<Rectangle> getVirtualKeyboardWindowPosition() {
    final Window window = this.vkbdWindow;
    final Rectangle result;
    if (window == null) {
      result = this.lastVirtualKeyboardWindowPosition;
    } else {
      result = window.getBounds();
    }
    return Optional.ofNullable(result);
  }

  public void setVirtualKeyboardWindowPosition(final Rectangle position) {
    this.lastVirtualKeyboardWindowPosition = position;
    if (position != null) {
      final Runnable call = () -> {
        final Window window = this.vkbdWindow;
        if (window != null) {
          window.setBounds(position);
        }
      };
      if (SwingUtilities.isEventDispatchThread()) {
        call.run();
      } else {
        SwingUtilities.invokeLater(call);
      }
    }
  }

  public void setEnableTrapMouse(
      final boolean flag,
      final boolean enableMouseTrapIndicator) {
    this.enableMouseTrapIndicator = enableMouseTrapIndicator;
    this.mouseTrapEnabled = flag;
    this.setTrapMouseActive(flag);
  }

  public void setTvFilterChain(final TvFilterChain chain) {
    this.presentedFrameLock.lock();
    try {
      this.tvFilterChain = chain == null ? TvFilterChain.NONE : chain;
      this.tonePresentedBorder();
    } finally {
      this.presentedFrameLock.unlock();
    }

    if (this.tvFilterChain.isEmpty()) {
      this.filteredImage = null;
      this.filteredRgb = null;
    }
    this.repaint();
  }

  public boolean isMouseTrapEnabled() {
    return this.mouseTrapEnabled;
  }

  public boolean isMouseTrapActive() {
    return this.mouseTrapActive;
  }

  public void setHideMouse(final boolean doHide) {
    final Runnable runnable = () -> {
      if (doHide) {
        setCursor(Toolkit.getDefaultToolkit()
            .createCustomCursor(new BufferedImage(1, 1, BufferedImage.TRANSLUCENT), new Point(0, 0),
                "InvisibleCursor"));
      } else {
        setCursor(Cursor.getDefaultCursor());
      }
    };
    Utils.safeSwingCall(runnable);
  }

  public void zoomIn() {
    if (this.fullScreenMode) {
      return;
    }
    this.updateZoom(Math.min(SCALE_MAX, this.zoom + SCALE_STEP));
  }

  public void zoomOut() {
    if (this.fullScreenMode) {
      return;
    }
    this.updateZoom(Math.max(SCALE_MIN, this.zoom - SCALE_STEP));
  }

  @Override
  public void mouseWheelMoved(final MouseWheelEvent e) {
    if (this.fullScreenMode || !e.isControlDown()) {
      return;
    }

    final float newZoom;
    if (e.getPreciseWheelRotation() > 0) {
      newZoom = Math.max(SCALE_MIN, this.zoom - SCALE_STEP);
    } else {
      newZoom = Math.min(SCALE_MAX, this.zoom + SCALE_STEP);
    }
    if (newZoom != this.zoom) {
      this.updateZoom(newZoom);
    }
  }

  @Override
  public Dimension getPreferredSize() {
    return new Dimension(Math.max(this.size.width, baseComponentSize.width),
        Math.max(this.size.height, baseComponentSize.height));
  }

  @Override
  public Dimension getMinimumSize() {
    return baseComponentSize;
  }

  private void updateZoom(final float value) {
    this.zoom = value;
    this.size = new Dimension(Math.round(SCREEN_WIDTH * value),
        Math.round(SCREEN_HEIGHT * value));
    this.repaint();
    this.getParent().revalidate();
    this.getParent().repaint();
  }

  public void setVkbShow(final boolean show) {
    if (!(show && this.showVkb)) {
      this.showVkb = show;
      this.vkbdRender.doReset();
      if (this.showVkb) {
        if (this.showVkbdApart && !this.fullScreenMode) {
          this.closeVkbdWindow();
          final Window mainFrame = SwingUtilities.windowForComponent(this);
          this.vkbdWindow =
              new JDialog(mainFrame, "ZX-Poly virtual keyboard", Dialog.ModalityType.MODELESS,
                  this.getGraphicsConfiguration());
          if (this.virtualKeyboardUndecorated) {
            ((JDialog) this.vkbdWindow).setUndecorated(true);
          }

          this.vkbdWindow.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(final WindowEvent e) {
              setVkbShow(false);
              ((MainForm) mainFrame).setFastButtonState(FastButton.VIRTUAL_KEYBOARD, false);
            }
          });

          final JComponent keyboardPanel = new JComponent() {
            private final Dimension size =
                new Dimension(vkbdRender.getImageWidth(), vkbdRender.getImageHeight());

            @Override
            public Dimension getPreferredSize() {
              return size;
            }

            @Override
            public Dimension getMinimumSize() {
              return this.size;
            }

            @Override
            public Dimension getMaximumSize() {
              return this.size;
            }

            @Override
            public boolean isFocusable() {
              return false;
            }

            @Override
            public boolean isOpaque() {
              return true;
            }

            @Override
            public void paintComponent(final Graphics g) {
              final Graphics2D g2d = (Graphics2D) g;
              g2d.setColor(Color.GRAY);
              g2d.fillRect(this.getX(), this.getY(), this.size.width, this.size.height);
              VideoController.this.vkbdRender.render(this, g2d,
                  new Rectangle(0, 0, this.getWidth(), this.getHeight()), false);
            }
          };

          keyboardPanel.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(final MouseEvent e) {
              if (!e.isConsumed()) {
                VideoController.this.vkbdRender.addMouseEvent(e);
                e.consume();
              }
            }

            @Override
            public void mouseReleased(final MouseEvent e) {
              if (!e.isConsumed()) {
                VideoController.this.vkbdRender.addMouseEvent(e);
                e.consume();
              }
            }
          });

          this.vkbdWindow.add(keyboardPanel);
          this.vkbdWindow.setFocusableWindowState(false);

          this.vkbdWindow.setLocation(mainFrame.getLocation());
          this.vkbdWindow.setVisible(true);
          this.vkbdWindow.pack();

          if (this.lastVirtualKeyboardWindowPosition != null) {
            this.vkbdWindow.setBounds(this.lastVirtualKeyboardWindowPosition);
          }
        }
      } else {
        this.closeVkbdWindow();
      }
      this.repaint();
    }
  }

  private void closeVkbdWindow() {
    if (this.vkbdWindow != null) {
      this.lastVirtualKeyboardWindowPosition = this.vkbdWindow.getBounds();
      this.vkbdWindow.dispose();
      this.vkbdWindow = null;
    }
  }

  private PaperLocation locatePaper(final int visibleWidth, final int visibleHeight) {
    if (this.borderWidth != BorderWidth.FULL) {
      return new PaperLocation(
          (visibleWidth - this.size.width) / 2,
          (visibleHeight - this.size.height) / 2);
    }

    final TimingProfile.BorderBlit crt = this.timingProfile.alignBorderToPaper(
        0,
        0,
        this.size.width,
        this.size.height);
    return new PaperLocation(
        (visibleWidth - crt.visibleWidth()) / 2 - crt.visibleX(),
        (visibleHeight - crt.visibleHeight()) / 2 - crt.visibleY());
  }

  @Override
  public void paintComponent(final Graphics g) {
    final Graphics2D g2 = (Graphics2D) g;

    final Rectangle bounds = this.getBounds();

    final int visibleWidth = bounds.width;
    final int visibleHeight = bounds.height;

    final PaperLocation paper = this.locatePaper(visibleWidth, visibleHeight);

    this.paintPresentedBorder(g2, paper.x(), paper.y());
    this.drawBuffer(g2, paper.x(), paper.y(), this.zoom, this.tvFilterChain);

    if (this.mouseTrapActive && this.enableMouseTrapIndicator) {
      g2.drawImage(MOUSE_TRAPPED, 2, 2, null);
    }

    if (this.showVkb) {
      final int imgWidth = this.vkbdRender.getImageWidth();
      final int imgHeight = this.vkbdRender.getImageHeight();

      final Rectangle renderRectangle;

      if (bounds.width >= imgWidth) {
        if (bounds.width >= imgWidth * 3) {
          final double scale = ((double) bounds.width / 3) / (double) imgWidth;
          final int newWidth = (int) Math.round(scale * imgWidth);
          final int newHeight = (int) Math.round(scale * imgHeight);
          renderRectangle =
              new Rectangle((bounds.width - newWidth) / 2, bounds.height - newHeight, newWidth,
                  newHeight);
        } else {
          renderRectangle =
              new Rectangle((bounds.width - imgWidth) / 2, bounds.height - imgHeight, imgWidth,
                  imgHeight);
        }
      } else {
        final double scale = (double) bounds.width / (double) imgWidth;
        final int newWidth = (int) Math.round(scale * imgWidth);
        final int newHeight = (int) Math.round(scale * imgHeight);
        renderRectangle = new Rectangle(0, bounds.height - newHeight, newWidth, newHeight);
      }

      if (!this.showVkbdApart || this.fullScreenMode) {
        this.vkbdRender.render(this, g2, renderRectangle, true);
      } else if (this.vkbdWindow != null) {
        this.vkbdWindow.repaint();
      }
    }
  }

  public void setTrapMouseActive(final boolean flag) {
    this.mouseTrapActive = flag;
    this.setHideMouse(flag);
    this.repaint();
  }

  private void refreshBufferData(
      final LineRenderMode rows,
      final int lineFrom,
      final int lineTo,
      final int columnFrom,
      final int columnTo
  ) {
    final int videoMode = this.currentVideoMode;
    switch (videoMode) {
      case VIDEOMODE_ZX48_CPU0 -> this.paintSpectrumPaper(
          this.modules[0],
          this.ulaPlus.isActive(),
          rows,
          lineFrom,
          lineTo,
          columnFrom,
          columnTo);
      case VIDEOMODE_ZX48_CPU1, VIDEOMODE_ZX48_CPU2, VIDEOMODE_ZX48_CPU3 -> this.paintSpectrumPaper(
          this.modules[videoMode & 0x3],
          false,
          rows,
          lineFrom,
          lineTo,
          columnFrom,
          columnTo);
      case VIDEOMODE_SPEC256 ->
          this.paintSpec256Paper(rows, lineFrom, lineTo, columnFrom, columnTo);
      default -> this.paintPolyPaper(videoMode, rows, lineFrom, lineTo, columnFrom, columnTo);
    }
  }

  public byte[] grabRgb() {
    final int[] picture =
        this.tvFilterChain.isEmpty() ? this.paperRgb : this.makeCopyOfVideoBuffer(true);
    final byte[] result = new byte[picture.length * 3];
    int outIndex = 0;
    for (final int argb : picture) {
      result[outIndex++] = (byte) (argb >> 16);
      result[outIndex++] = (byte) (argb >> 8);
      result[outIndex++] = (byte) argb;
    }
    return result;
  }

  private void fadePresentedBorderSides(
      final Graphics2D g2,
      final TimingProfile.BorderBlit blit,
      final int paperY
  ) {
    final int crtLeft = blit.visibleX();
    final int crtRight = blit.visibleX() + blit.visibleWidth();
    final int fadeTop = Math.max(0, blit.visibleY());
    final int fadeBottom = Math.min(this.getHeight(), blit.visibleY() + blit.visibleHeight());
    final int fadeHeight = fadeBottom - fadeTop;
    if (fadeHeight <= 0) {
      return;
    }

    this.paintBorderSideFade(g2, blit, paperY, crtLeft, fadeTop, fadeHeight, true);
    this.paintBorderSideFade(g2, blit, paperY, crtRight, fadeTop, fadeHeight, false);
    this.cachedBorderFadeHeight = fadeHeight;
  }

  private void paintBorderSideFade(
      final Graphics2D g2,
      final TimingProfile.BorderBlit blit,
      final int paperY,
      final int crtEdgeX,
      final int fadeTop,
      final int fadeHeight,
      final boolean leftSide
  ) {
    final int leftover = leftSide ? crtEdgeX : this.getWidth() - crtEdgeX;
    final int fadeWidth = BorderSideFade.bandWidth(leftover, this.zoom);
    if (fadeWidth <= 0) {
      return;
    }

    this.ensureBorderFadeBuffers(fadeWidth, fadeHeight, leftSide);
    this.sampleBorderEdge(blit, paperY, leftSide ? crtEdgeX : crtEdgeX - 1, fadeTop, fadeHeight);
    if (this.needsBorderFadeRefresh(fadeWidth, fadeHeight, leftSide)) {
      this.refreshBorderFadeStrip(fadeWidth, fadeHeight, leftSide);
    }
    g2.drawImage(
        leftSide ? this.leftBorderFadeStrip : this.rightBorderFadeStrip,
        leftSide ? crtEdgeX - fadeWidth : crtEdgeX,
        fadeTop,
        null);
  }

  private boolean needsBorderFadeRefresh(
      final int fadeWidth,
      final int fadeHeight,
      final boolean leftSide
  ) {
    return
        fadeWidth != (leftSide ? this.cachedLeftBorderFadeWidth : this.cachedRightBorderFadeWidth)
            || fadeHeight != this.cachedBorderFadeHeight
            || !BorderSideFade.sameEdge(
            this.sampledBorderFadeEdgeRgb,
            leftSide ? this.leftBorderFadeEdgeRgb : this.rightBorderFadeEdgeRgb,
            fadeHeight);
  }

  private void refreshBorderFadeStrip(
      final int fadeWidth,
      final int fadeHeight,
      final boolean leftSide
  ) {
    BorderSideFade.fillWeights(this.borderFadeWeights, fadeWidth, !leftSide);
    BorderSideFade.fillStrip(
        leftSide ? this.leftBorderFadeRgb : this.rightBorderFadeRgb,
        fadeWidth,
        fadeHeight,
        this.sampledBorderFadeEdgeRgb,
        this.borderFadeWeights);
    System.arraycopy(
        this.sampledBorderFadeEdgeRgb,
        0,
        leftSide ? this.leftBorderFadeEdgeRgb : this.rightBorderFadeEdgeRgb,
        0,
        fadeHeight);
    if (leftSide) {
      this.cachedLeftBorderFadeWidth = fadeWidth;
    } else {
      this.cachedRightBorderFadeWidth = fadeWidth;
    }
  }

  private void sampleBorderEdge(
      final TimingProfile.BorderBlit blit,
      final int paperY,
      final int screenX,
      final int fadeTop,
      final int fadeHeight
  ) {
    if (this.sampledBorderFadeEdgeRgb.length < fadeHeight) {
      this.sampledBorderFadeEdgeRgb = new int[fadeHeight];
    }

    final int srcX = this.borderSourceIndex(
        screenX - blit.imageX(),
        blit.imageWidth(),
        this.timingProfile.tstatesPerLine);
    final int lineStride = this.timingProfile.tstatesPerLine;
    final boolean scanLocked = this.needsScanLock();
    for (int row = 0; row < fadeHeight; row++) {
      final int srcY = scanLocked
          ? CrtScanAlign.borderSourceRow(
          fadeTop + row,
          paperY,
          this.size.height,
          this.timingProfile.tstatesFirstPaperLine,
          this.presentedBorderImage.getHeight())
          : this.borderSourceIndex(
          fadeTop + row - blit.imageY(),
          blit.imageHeight(),
          this.presentedBorderImage.getHeight());
      this.sampledBorderFadeEdgeRgb[row] = this.presentedBorderRgbData[srcY * lineStride + srcX];
    }
  }

  private int borderSourceIndex(final int screenOffset, final int imageSize, final int sourceSize) {
    if (imageSize <= 0) {
      return 0;
    }
    return Math.clamp(screenOffset * sourceSize / imageSize, 0, sourceSize - 1);
  }

  private void ensureBorderFadeBuffers(
      final int fadeWidth,
      final int fadeHeight,
      final boolean leftSide
  ) {
    if (this.borderFadeWeights.length < fadeWidth) {
      this.borderFadeWeights = new int[fadeWidth];
    }
    if (this.leftBorderFadeEdgeRgb.length < fadeHeight) {
      this.leftBorderFadeEdgeRgb = new int[fadeHeight];
      this.rightBorderFadeEdgeRgb = new int[fadeHeight];
      this.cachedBorderFadeHeight = 0;
    }

    if (leftSide) {
      if (this.leftBorderFadeStrip != null
          && this.leftBorderFadeStrip.getWidth() == fadeWidth
          && this.leftBorderFadeStrip.getHeight() == fadeHeight) {
        return;
      }
      this.leftBorderFadeStrip = screenImage(fadeWidth, fadeHeight, BufferedImage.TYPE_INT_RGB);
      this.leftBorderFadeRgb = rgbBank(this.leftBorderFadeStrip);
      this.cachedLeftBorderFadeWidth = 0;
      return;
    }

    if (this.rightBorderFadeStrip != null
        && this.rightBorderFadeStrip.getWidth() == fadeWidth
        && this.rightBorderFadeStrip.getHeight() == fadeHeight) {
      return;
    }
    this.rightBorderFadeStrip = screenImage(fadeWidth, fadeHeight, BufferedImage.TYPE_INT_RGB);
    this.rightBorderFadeRgb = rgbBank(this.rightBorderFadeStrip);
    this.cachedRightBorderFadeWidth = 0;
  }

  private void drawPresentedBorder(
      final Graphics2D g2,
      final TimingProfile.BorderBlit blit,
      final int paperY
  ) {
    final Shape previousClip = g2.getClip();
    g2.clipRect(blit.visibleX(), blit.visibleY(), blit.visibleWidth(), blit.visibleHeight());
    if (this.needsScanLock()) {
      this.drawScanLockedBorder(g2, blit, paperY);
    } else {
      this.drawNearestImage(
          g2,
          this.presentedBorderImage,
          blit.imageX(),
          blit.imageY(),
          blit.imageWidth(),
          blit.imageHeight());
    }
    g2.setClip(previousClip);
  }

  private boolean needsScanLock() {
    return this.tvFilterChain.hasBorderScanGap() && this.size.height != SCREEN_HEIGHT;
  }

  private void drawScanLockedBorder(
      final Graphics2D g2,
      final TimingProfile.BorderBlit blit,
      final int paperY
  ) {
    this.remapScanLockedBorder(blit, paperY);
    this.drawNearestImage(
        g2,
        this.scanLockedBorderImage,
        blit.imageX(),
        blit.imageY(),
        blit.imageWidth(),
        blit.imageHeight());
  }

  private void remapScanLockedBorder(final TimingProfile.BorderBlit blit, final int paperY) {
    final int sourceWidth = this.presentedBorderImage.getWidth();
    final int sourceHeight = this.presentedBorderImage.getHeight();
    final int destHeight = blit.imageHeight();
    this.ensureScanLockedBorderRaster(sourceWidth, destHeight);

    final int destY = blit.imageY();
    for (int destRow = 0; destRow < destHeight; destRow++) {
      System.arraycopy(
          this.presentedBorderRgbData,
          this.scanLockedSourceRow(destY + destRow, paperY, sourceHeight) * sourceWidth,
          this.scanLockedBorderRgb,
          destRow * sourceWidth,
          sourceWidth);
    }
  }

  private void ensureScanLockedBorderRaster(final int width, final int height) {
    if (this.scanLockedBorderImage != null
        && this.scanLockedBorderImage.getWidth() == width
        && this.scanLockedBorderImage.getHeight() == height) {
      return;
    }

    this.scanLockedBorderImage = screenImage(width, height, BufferedImage.TYPE_INT_RGB);
    this.scanLockedBorderRgb = rgbBank(this.scanLockedBorderImage);
  }

  private int scanLockedSourceRow(
      final int screenY,
      final int paperY,
      final int sourceHeight
  ) {
    return CrtScanAlign.borderSourceRow(
        screenY,
        paperY,
        this.size.height,
        this.timingProfile.tstatesFirstPaperLine,
        sourceHeight);
  }

  private void drawNearestImage(
      final Graphics2D gfx,
      final BufferedImage image,
      final int x,
      final int y,
      final int width,
      final int height
  ) {
    this.applyNearestHints(gfx);
    gfx.drawImage(image, x, y, width, height, null);
  }

  private void applyNearestHints(final Graphics2D gfx) {
    gfx.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
        RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
    gfx.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
    gfx.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_SPEED);
  }

  public int[] findCurrentPalette() {
    if (this.tvFilterChain.isEmpty()) {
      switch (this.currentVideoMode) {
        case VIDEOMODE_SPEC256:
        case VIDEOMODE_SPEC256_16: {
          return PALETTE_SPEC256;
        }
        default: {
          if (this.ulaPlus.isActive()) {
            return this.ulaPlus.getArgbPalette();
          } else {
            return PALETTE_ZXPOLY;
          }
        }
      }
    } else {
      return this.tvFilterChain.findPalette();
    }
  }

  public int getVideoMode() {
    return this.currentVideoMode;
  }

  private void paintPresentedBorder(
      final Graphics2D g2,
      final int screenOffsetX,
      final int screenOffsetY
  ) {
    this.presentedFrameLock.lock();
    try {
      final TimingProfile.BorderBlit blit = this.timingProfile.alignBorderToPaper(
          screenOffsetX,
          screenOffsetY,
          this.size.width,
          this.size.height);
      this.paintSurround(g2, blit);
      this.drawPresentedBorder(g2, blit, screenOffsetY);
      this.fadePresentedBorderSides(g2, blit, screenOffsetY);
    } finally {
      this.presentedFrameLock.unlock();
    }
  }

  public void setBorderColor(final int colorIndex) {
    final int old = this.portFEw & 0xFFFFFFF8;
    this.portFEw = old | (colorIndex & 0x07);
  }

  public void syncUpdateBuffer(final int lineFrom, final int lineTo,
                               final LineRenderMode renderLines) {
    this.syncUpdateBuffer(lineFrom, lineTo, 0, 32, renderLines);
  }

  private void paintSurround(final Graphics2D g2, final TimingProfile.BorderBlit blit) {
    final Rectangle crt =
        new Rectangle(blit.imageX(), blit.imageY(), blit.imageWidth(), blit.imageHeight())
            .intersection(new Rectangle(
                blit.visibleX(), blit.visibleY(), blit.visibleWidth(), blit.visibleHeight()));
    final int right = crt.x + crt.width;
    final int bottom = crt.y + crt.height;

    g2.setColor(Color.BLACK);
    fillArea(g2, 0, 0, this.getWidth(), crt.y);
    fillArea(g2, 0, bottom, this.getWidth(), this.getHeight() - bottom);
    fillArea(g2, 0, crt.y, crt.x, crt.height);
    fillArea(g2, right, crt.y, this.getWidth() - right, crt.height);
  }

  public void setVideoMode(final int newVideoMode) {
    if (this.currentVideoMode != newVideoMode) {
      this.currentVideoMode = newVideoMode;
      log.log(Level.INFO, "mode set: " + decodeVideoModeCode(newVideoMode));
    }
  }

  public void syncUpdateBuffer(
      final int lineFrom,
      final int lineTo,
      final int columnFrom,
      final int columnTo,
      final LineRenderMode renderLines
  ) {
    this.refreshBufferData(renderLines, lineFrom, lineTo, columnFrom, columnTo);
  }

  @Override
  public Motherboard getMotherboard() {
    return this.board;
  }

  @Override
  public int readIo(final ZxPolyModule module, final int port) {
    int result = -1;
    if (this.ulaPlus.isEnabled()) {
      if (port == UlaPlusContainer.PORT_DATA) {
        // data port
        result = this.ulaPlus.getData();
      }
    }
    return result;
  }

  public int getPortFE() {
    return this.portFEw;
  }

  @Override
  public void writeIo(final ZxPolyModule module, final int port, final int value) {
    if (!module.isTrdosActive()) {
      final boolean zxPolyMode = module.getMotherboard().getBoardMode() == BoardMode.ZXPOLY;
      if (zxPolyMode) {
        if ((port & 0xFF) == 0xFE) {
          this.latchBorderIo(module, value);
        }
      } else {
        if ((port & 1) == 0) {
          this.latchBorderIo(module, value);
        }
      }

      if (this.ulaPlus.isEnabled()) {
        if (port == UlaPlusContainer.PORT_DATA) {
          // data port
          this.ulaPlus.setData(value);
        } else if (port == UlaPlusContainer.PORT_REGISTER) {
          // register port
          this.ulaPlus.setRegister(value);
        } else if ((port & 0xFF) == UlaPlusContainer.PORT_TIMEX_FF) {
          this.ulaPlus.setPortFF(value);
        }
      }
    }
  }

  @Override
  public int getNotificationFlags() {
    return NOTIFICATION_PRESTEP | NOTIFICATION_POSTSTEP;
  }

  public int[] makeCopyOfVideoBuffer(final boolean applyFilters) {
    final int[] copy = this.paperRgb.clone();
    if (applyFilters) {
      final int argbBorderColor = PALETTE_ZXPOLY[this.portFEw & 7];
      for (final TvFilter filter : this.tvFilterChain.getFilterChain()) {
        filter.apply(copy, argbBorderColor);
      }
    }
    return copy;
  }

  public RenderedImage makeCopyOfCurrentPicture() {
    final BufferedImage result =
        screenImage(SCREEN_WIDTH, SCREEN_HEIGHT, BufferedImage.TYPE_INT_RGB);
    final Graphics2D gfx = result.createGraphics();
    try {
      drawBuffer(gfx, 0, 0, 1.0f, this.tvFilterChain);
    } finally {
      gfx.dispose();
    }
    return result;
  }

  public void publishPresentedFrame() {
    this.flushPendingBorder();

    this.presentedFrameLock.lock();
    try {
      final boolean paperChanged = copyIfChanged(this.paperRgb, this.presentedPaperRgb);
      if (paperChanged) {
        this.presentedPaperSerial++;
      }

      final boolean borderChanged = copyIfChanged(this.borderRgb, this.presentedRawBorderRgbData);
      if (borderChanged) {
        this.tonePresentedBorder();
      }

      this.presentedFrameChanged = paperChanged || borderChanged;
    } finally {
      this.presentedFrameLock.unlock();
    }
  }

  private void tonePresentedBorder() {
    final TvFilterChain chain = this.tvFilterChain;
    this.ensurePresentedBorderRaster(chain);
    if (chain.isEmpty()) {
      System.arraycopy(
          this.presentedRawBorderRgbData,
          0,
          this.presentedBorderRgbData,
          0,
          this.presentedRawBorderRgbData.length);
      return;
    }

    BorderTone tone = BorderTone.of(chain, this.presentedRawBorderRgbData[0]);
    for (int line = 0; line < this.timingProfile.scanLines; line++) {
      tone = this.tonePresentedBorderLine(chain, line, tone);
    }
  }

  private BorderTone tonePresentedBorderLine(
      final TvFilterChain chain,
      final int line,
      final BorderTone previousTone
  ) {
    final int stride = this.timingProfile.tstatesPerLine;
    final boolean scanGap = chain.hasBorderScanGap();
    final int beamShift = scanGap ? line * stride : 0;
    final int lineEnd = (line + 1) * stride;

    BorderTone tone = previousTone;
    int from = line * stride;
    while (from < lineEnd) {
      final int to = findRunEnd(this.presentedRawBorderRgbData, from, lineEnd);
      if (this.presentedRawBorderRgbData[from] != tone.raw()) {
        tone = BorderTone.of(chain, this.presentedRawBorderRgbData[from]);
      }
      Arrays.fill(this.presentedBorderRgbData, from + beamShift, to + beamShift, tone.beam());
      if (scanGap) {
        Arrays.fill(
            this.presentedBorderRgbData,
            from + beamShift + stride,
            to + beamShift + stride,
            tone.gap());
      }
      from = to;
    }
    return tone;
  }

  private void ensurePresentedBorderRaster(final TvFilterChain chain) {
    final int height = this.timingProfile.scanLines * (chain.hasBorderScanGap() ? 2 : 1);
    if (this.presentedBorderImage != null && this.presentedBorderImage.getHeight() == height) {
      return;
    }

    this.presentedBorderImage = screenImage(
        this.timingProfile.tstatesPerLine,
        height,
        BufferedImage.TYPE_INT_RGB);
    this.presentedBorderRgbData = rgbBank(this.presentedBorderImage);
    this.cachedBorderFadeHeight = 0;
    this.cachedLeftBorderFadeWidth = 0;
    this.cachedRightBorderFadeWidth = 0;
  }

  public void drawBuffer(
      final Graphics2D gfx,
      final int x,
      final int y,
      final float zoom,
      final TvFilterChain filterChain
  ) {
    if (filterChain.isEmpty()) {
      this.drawPresentedPaper(gfx, x, y, zoom);
      return;
    }

    final BufferedImage filtered = this.filterPresentedPaper(filterChain);
    final Rectangle area = this.drawFilteredImage(gfx, filtered, x, y, zoom);
    for (final TvFilter filter : filterChain.getFilterChain()) {
      filter.apply(gfx, area, zoom);
    }
  }

  private void drawPresentedPaper(
      final Graphics2D gfx,
      final int x,
      final int y,
      final float zoom
  ) {
    this.presentedFrameLock.lock();
    try {
      this.drawScaledImage(gfx, this.presentedPaperImage, x, y, zoom);
    } finally {
      this.presentedFrameLock.unlock();
    }
  }

  private BufferedImage filterPresentedPaper(final TvFilterChain filterChain) {
    if (this.takeUnfilteredPaper(filterChain)) {
      for (final TvFilter filter : filterChain.getFilterChain()) {
        filter.apply(this.filteredRgb, this.filteredBorderArgb);
      }
    }
    return this.filteredImage;
  }

  private boolean takeUnfilteredPaper(final TvFilterChain filterChain) {
    this.presentedFrameLock.lock();
    try {
      final int borderArgb =
          this.presentedRawBorderRgbData[this.presentedRawBorderRgbData.length / 2];
      if (this.filteredImage != null
          && this.filteredPaperSerial == this.presentedPaperSerial
          && this.filteredBorderArgb == borderArgb
          && this.filteredChain == filterChain) {
        return false;
      }

      this.ensureFilteredImage();
      System.arraycopy(this.presentedPaperRgb, 0, this.filteredRgb, 0, this.filteredRgb.length);
      this.filteredPaperSerial = this.presentedPaperSerial;
      this.filteredBorderArgb = borderArgb;
      this.filteredChain = filterChain;
      return true;
    } finally {
      this.presentedFrameLock.unlock();
    }
  }

  private void ensureFilteredImage() {
    if (this.filteredImage == null) {
      this.filteredImage = screenImage(SCREEN_WIDTH, SCREEN_HEIGHT, BufferedImage.TYPE_INT_ARGB);
      this.filteredRgb = rgbBank(this.filteredImage);
    }
  }

  private void drawScaledImage(
      final Graphics2D gfx,
      final BufferedImage image,
      final int x,
      final int y,
      final float zoom
  ) {
    final float normalZoom = Math.max(1.0f, zoom);
    if (normalZoom == 1.0f) {
      gfx.drawImage(image, null, x, y);
      return;
    }

    gfx.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
    gfx.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_SPEED);
    gfx.drawImage(
        image,
        x,
        y,
        Math.round(SCREEN_WIDTH * normalZoom),
        Math.round(SCREEN_HEIGHT * normalZoom),
        null);
  }

  private Rectangle drawFilteredImage(
      final Graphics2D gfx,
      final BufferedImage image,
      final int x,
      final int y,
      final float zoom
  ) {
    if (zoom == 1.0f || image.getWidth() != SCREEN_WIDTH) {
      gfx.drawImage(image, null, x, y);
      return new Rectangle(x, y, SCREEN_WIDTH, SCREEN_HEIGHT);
    }

    final float normalizedZoom = Math.max(1.0f, zoom);
    gfx.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
    gfx.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_SPEED);
    final Rectangle area = new Rectangle(
        x,
        y,
        Math.round(SCREEN_WIDTH * normalizedZoom),
        Math.round(SCREEN_HEIGHT * normalizedZoom));
    gfx.drawImage(image, x, y, area.width, area.height, null);
    return area;
  }

  @Override
  public void init(final boolean tryLessSystemResources) {
    this.vkbdRender = new VirtualKeyboardRender(this.board, this.vkbdContainer);
  }

  private void latchBorderIo(final ZxPolyModule module, final int value) {
    this.portFEw = value & 0xFF;
    this.borderChangeCpuTstate =
        this.board.getFrameTiStates() + module.getCpu().getStepTstates();
    this.ioBorderColor = this.resolveBorderRgb();
  }

  private int resolveBorderRgb() {
    return this.ulaPlus.isActive()
        ? this.ulaPlus.findRgbForIndex((this.portFEw & 7) | 8)
        : PALETTE_ZXPOLY[this.portFEw & 7];
  }

  @Override
  public void preStep(
      final int frameTiStates,
      final boolean signalReset,
      final boolean tiStatesIntReached,
      final boolean wallClockInt
  ) {
    if (signalReset) {
      this.flushPendingBorder();
    }

    this.stepStartTiStates =
        frameTiStates < this.timingProfile.tstatesFrame ? frameTiStates : -1;
    this.borderChangeCpuTstate = -1;

    if (signalReset) {
      this.portFEw = 0x00;
      this.ulaPlus.reset();
    }
    this.vkbdRender.preState(signalReset, tiStatesIntReached, wallClockInt);
    this.preStepBorderColor = this.resolveBorderRgb();
  }

  @Override
  public void doReset() {
    this.flushPendingBorder();
    this.vkbdRender.doReset();
  }

  @Override
  public void postStep(final int spentTiStates) {
    final int from = this.stepStartTiStates;
    if (from < 0 || spentTiStates <= 0) {
      return;
    }

    final int frame = this.timingProfile.tstatesFrame;
    final int to = (int) Math.min(frame, (long) from + spentTiStates);
    final int change = this.borderChangeCpuTstate < 0
        ? to
        : Math.clamp(this.timingProfile.borderVisibleCpuT(this.borderChangeCpuTstate), from, to);

    this.queueBorderSpan(from, change, this.preStepBorderColor);
    this.queueBorderSpan(change, to, this.ioBorderColor);

    if (to == frame) {
      this.flushPendingBorder();
    }
  }

  private void queueBorderSpan(final int from, final int to, final int color) {
    if (from >= to) {
      return;
    }

    if (this.pendingBorderFrom >= 0
        && color == this.pendingBorderColor
        && from == this.pendingBorderTo) {
      this.pendingBorderTo = to;
    } else {
      this.flushPendingBorder();
      this.pendingBorderFrom = from;
      this.pendingBorderTo = to;
      this.pendingBorderColor = color;
    }
  }

  private void flushPendingBorder() {
    final int from = this.pendingBorderFrom;
    if (from < 0) {
      return;
    }

    this.pendingBorderFrom = -1;
    fillRotatedBorder(
        this.borderRgb,
        this.timingProfile.tstatesFrame,
        this.timingProfile.toRasterTstate(from),
        this.pendingBorderTo - from,
        this.pendingBorderColor);
  }

  public float getZoom() {
    return this.zoom;
  }

  @Override
  public String toString() {
    return this.getName();
  }

  public void zoomForSize(final Rectangle rectangle) {
    Objects.requireNonNull(rectangle, "rectangle must not be null");

    if (this.fullScreenMode) {
      this.zoomToFill(rectangle);
      return;
    }

    this.updateZoom(zoomToFit(
        rectangle.width,
        rectangle.height,
        this.baseComponentSize.width,
        this.baseComponentSize.height));
  }

  public void zoomToFill(final Rectangle rectangle) {
    Objects.requireNonNull(rectangle, "rectangle must not be null");
    if (rectangle.width <= 0 || rectangle.height <= 0) {
      return;
    }

    this.updateZoom(zoomToFill(
        rectangle.width,
        rectangle.height,
        this.baseComponentSize.width,
        this.baseComponentSize.height));
  }

  public long getVkbState() {
    return this.vkbdRender.getKeyState();
  }

  public Window getVirtualKeboardWindow() {
    return this.vkbdWindow;
  }

  public void setFullScreenMode(final boolean active) {
    this.fullScreenMode = active;
    this.setVkbShow(false);
  }

  @Override
  public boolean isOpaque() {
    return true;
  }

  private void doImmediatePaint() {
    this.paintImmediately(0, 0, this.getWidth(), this.getHeight());
    Toolkit.getDefaultToolkit().sync();
  }

  public void notifyRepaint() {
    if (!this.isRepaintDue()) {
      return;
    }

    if (this.syncRepaint) {
      this.doSyncRepaint();
    } else {
      this.repaint(0L);
    }
  }

  boolean isRepaintDue() {
    this.unchangedFrames++;
    if (this.presentedFrameChanged
        || this.showVkb
        || this.unchangedFrames >= UNCHANGED_FRAMES_BEFORE_REPAINT) {
      this.unchangedFrames = 0;
      return true;
    }
    return false;
  }

  // can make application very slow on high resolutions screens!
  public void doSyncRepaint() {
    if (SwingUtilities.isEventDispatchThread()) {
      this.doImmediatePaint();
    } else {
      try {
        SwingUtilities.invokeAndWait(this::doImmediatePaint);
      } catch (final InterruptedException ex) {
        Thread.currentThread().interrupt();
      } catch (final InvocationTargetException ex) {
        final Throwable failure = ex.getCause() == null ? ex : ex.getCause();
        log.log(Level.WARNING, "screen paint failed", failure);
      }
    }
  }

  public enum LineRenderMode {
    ALL,
    EVEN,
    ODD
  }

  private record PaperLocation(int x, int y) {
  }

  private record BorderTone(int raw, int beam, int gap) {
    private static BorderTone of(final TvFilterChain chain, final int raw) {
      final Color color = new Color(raw);
      return new BorderTone(
          raw,
          chain.applyBorderColor(color).getRGB(),
          chain.applyBorderGapColor(color).getRGB());
    }
  }
}
