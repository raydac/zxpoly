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
  private static volatile int[] gfxPrerenderedBack = null;
  private static volatile int[] gfxBackIndex = null;
  private final VirtualKeyboardDecoration vkbdContainer;
  private final Motherboard board;
  private final BufferedImage workZxScreenImage;
  private final BufferedImage outputZxScreenImage;
  private final int[] workZxScreenImageRgbData;
  private final int[] outputZxScreenImageRgbData;
  private final ZxPolyModule[] modules;
  private final boolean showVkbdApart;
  private final TimingProfile timingProfile;
  private final boolean syncRepaint;
  private final Dimension baseComponentSize;
  private final BufferedImage borderImage;
  private final int[] borderImageRgbData;
  private final BufferedImage presentedPaperImage;
  private final int[] presentedPaperRgb;
  private final int[] presentedRawBorderRgbData;
  private BufferedImage presentedBorderImage;
  private int[] presentedBorderRgbData;
  private BufferedImage scanLockedBorderImage;
  private int[] scanLockedBorderRgb;
  private final BufferedImage filterSourceImage;
  private final int[] filterSourceRgb;
  private final BufferedImage filterPresentImage;
  private final int[] filterPresentRgb;
  private volatile int presentedSerial;
  private int filteredSerial = Integer.MIN_VALUE;
  private TvFilterChain filteredChain;
  private final BorderWidth borderWidth;
  private final boolean virtualKeyboardUndecorated;
  private final UlaPlusContainer ulaPlus;
  private final Lock lockWorkImage = new ReentrantLock();
  private final Lock lockOutputImage = new ReentrantLock();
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
  private boolean batchBorderPaint;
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

    this.workZxScreenImage = screenImage(SCREEN_WIDTH, SCREEN_HEIGHT, BufferedImage.TYPE_INT_RGB);
    this.outputZxScreenImage = screenImage(SCREEN_WIDTH, SCREEN_HEIGHT, BufferedImage.TYPE_INT_RGB);
    this.presentedPaperImage = screenImage(SCREEN_WIDTH, SCREEN_HEIGHT, BufferedImage.TYPE_INT_RGB);
    this.filterSourceImage = screenImage(SCREEN_WIDTH, SCREEN_HEIGHT, BufferedImage.TYPE_INT_RGB);
    this.filterPresentImage = screenImage(SCREEN_WIDTH, SCREEN_HEIGHT, BufferedImage.TYPE_INT_ARGB);
    this.workZxScreenImageRgbData = rgbBank(this.workZxScreenImage);
    this.outputZxScreenImageRgbData = rgbBank(this.outputZxScreenImage);
    this.presentedPaperRgb = rgbBank(this.presentedPaperImage);
    this.filterSourceRgb = rgbBank(this.filterSourceImage);
    this.filterPresentRgb = rgbBank(this.filterPresentImage);

    this.borderImage = screenImage(
        this.timingProfile.tstatesPerLine,
        this.timingProfile.scanLines,
        BufferedImage.TYPE_INT_RGB);
    this.borderImageRgbData = rgbBank(this.borderImage);
    this.presentedRawBorderRgbData = new int[this.borderImageRgbData.length];
    this.ensurePresentedBorderRaster();

    this.addMouseWheelListener(this);
    this.addMouseListener(new MouseAdapter() {

      @Override
      public void mousePressed(final MouseEvent e) {
        if (!e.isConsumed() && vkbdWindow == null && !mouseTrapActive && showVkb) {
          vkbdRender.setLastMouseEvent(e);
          e.consume();
        }
      }

      @Override
      public void mouseReleased(final MouseEvent e) {
        if (!e.isConsumed() && vkbdWindow == null && !mouseTrapActive && showVkb) {
          vkbdRender.setLastMouseEvent(e);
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

  private static int zxPaperOffset(final int lineAddress, final int column) {
    return (extractYFromAddress(lineAddress) << 10) + (column << 4);
  }

  private static void fillDataBufferForZxSpectrum128Mode(
      final LineRenderMode renderLines,
      final ZxPolyModule[] modules,
      final int[] pixelRgbBuffer,
      final boolean flashActive,
      final int lineFrom,
      final int lineTo,
      final int columnFrom,
      final int columnTo,
      final UlaPlusContainer ulaPlus
  ) {
    final ZxPolyModule mainModule = modules[0];
    final byte[] heap = mainModule.getMotherboard().getHeapRam();

    final int videoRamHeapOffset;
    if ((mainModule.read7FFD() & PORTw_ZX128_SCREEN) == 0) {
      // RAM 5
      videoRamHeapOffset = mainModule.getHeapOffset() + 0x14000;
    } else {
      // RAM 7
      videoRamHeapOffset = mainModule.getHeapOffset() + 0x1C000;
    }

    final boolean useUlaPlus = ulaPlus.isActive();

    int offset = 0;
    int attributeOffset = 0;

    for (int yy = lineFrom; yy < lineTo; yy++) {
      final int addressFrom = ZX_SCREEN_ROW_OFFSETS[yy];
      offset = zxPaperOffset(addressFrom, columnFrom);
      attributeOffset = calcAttributeAddressZxMode(addressFrom) + columnFrom;
      for (int i = addressFrom + columnFrom; i < addressFrom + columnTo; i++) {
        int currentPixels = heap[videoRamHeapOffset + i] & 0xFF;

        final int attrOffset = attributeOffset++;

        final int argbInkColor;
        final int argbPaperColor;

        if (useUlaPlus) {
          final int attribute = heap[videoRamHeapOffset + attrOffset] & 0xFF;
          argbInkColor = ulaPlus.findInkRgbForAttribute(attribute);
          argbPaperColor = ulaPlus.findPaperRgbForAttribute(attribute);
        } else {
          int effectiveAttribute = heap[videoRamHeapOffset + attrOffset];
          effectiveAttribute =
              flashActive && ((effectiveAttribute & 0x80) != 0) ?
                  (effectiveAttribute & 0b01_000_000)
                      | ((effectiveAttribute >> 3) & 7)
                      | ((effectiveAttribute & 7) << 3) : effectiveAttribute;
          argbInkColor = extractInkPaletteColor(effectiveAttribute);
          argbPaperColor = extractPaperPaletteColor(effectiveAttribute);
        }

        int x = 8;

        while (x-- > 0) {
          final int color = (currentPixels & 0x80) == 0 ? argbPaperColor : argbInkColor;
          currentPixels <<= 1;
          offset = renderLines.apply(pixelRgbBuffer, offset, color);
        }
      }
    }
  }

  private static int[] generateZxScreenRowStartOffsets() {
    final int[] result = new int[ZXSCREEN_ROWS + 1];
    for (int y = 0; y < ZXSCREEN_ROWS + 1; y++) {
      result[y] = ((y & 0b1100_0000) << 5) | ((y & 0b0000_0111) << 8) | ((y & 0b0011_1000) << 2);
    }
    return result;
  }

  public static void setGfxBack(final Spec256Arch.Spec256Bkg bkg) {
    if (bkg == null) {
      gfxPrerenderedBack = null;
      gfxBackIndex = null;
    } else {
      final int yoffset = (bkg.getHeight() - ZXSCREEN_ROWS) / 2;
      final int xoffset = (bkg.getWidth() - ZXSCREEN_COLS) / 2;
      final int[] prerendered = new int[SCREEN_WIDTH * SCREEN_HEIGHT];
      final int[] indices = new int[SCREEN_WIDTH * SCREEN_HEIGHT];
      final byte[] imgData = bkg.getData();
      for (int y = 0; y < ZXSCREEN_ROWS; y++) {
        for (int x = 0; x < ZXSCREEN_COLS; x++) {
          final int index = imgData[(y + yoffset) * bkg.getWidth() + x + xoffset] & 0xFF;
          final int color = PALETTE_SPEC256[index];
          int zxoffset = y * 512 * 2 + x * 2;
          prerendered[zxoffset] = color;
          indices[zxoffset] = index;
          prerendered[zxoffset + SCREEN_WIDTH] = color;
          indices[zxoffset + SCREEN_WIDTH] = index;
          zxoffset++;
          prerendered[zxoffset] = color;
          indices[zxoffset] = index;
          prerendered[zxoffset + SCREEN_WIDTH] = color;
          indices[zxoffset + SCREEN_WIDTH] = index;
        }
      }
      gfxBackIndex = indices;
      gfxPrerenderedBack = prerendered;
    }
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

  private static void fillDataBufferForSpec256VideoMode(
      final LineRenderMode renderLines,
      final ZxPolyModule[] modules,
      final int[] pixelRgbBuffer,
      final boolean flashActive,
      final int lineFrom,
      final int lineTo,
      final int columnFrom,
      final int columnTo) {
    final int[] preRenderedBack = gfxPrerenderedBack;
    final int[] backIndex = gfxBackIndex;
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

    final ZxPolyModule sourceModule = modules[0];
    int offset = 0;
    int aoffset = 0;

    for (int yy = lineFrom; yy < lineTo; yy++) {
      final int addressFrom = ZX_SCREEN_ROW_OFFSETS[yy];
      offset = zxPaperOffset(addressFrom, columnFrom);
      aoffset = calcAttributeAddressZxMode(addressFrom) + columnFrom;
      for (int i = addressFrom + columnFrom; i < addressFrom + columnTo; i++) {
        final int attrOffset = aoffset++;
        long pixelData = sourceModule.readGfxVideo(i);

        final int attrData = sourceModule.readVideo(attrOffset);
        final int inkColor = extractInkColorSpec256(attrData, flashActive);
        final int paperColor = extractPaperColor(attrData, flashActive);

        int x = 8;
        while (x-- > 0) {
          final int colorIndex = (int) ((pixelData >>> 56) & 0xFF);
          final boolean upperMixed = Spec256GfxMix.isUpperBank(colorIndex, downMixed, upMixed);
          final boolean lowerMixed = Spec256GfxMix.isLowerBank(colorIndex, downMixed, upMixed);

          int color = PALETTE_SPEC256[colorIndex];
          boolean draw = true;

          if (preRenderedBack == null) {
            if (hideSameInkPaper && inkColor == paperColor) {
              color = inkColor;
            } else if (paper00inkFF) {
              if (colorIndex == 0) {
                color = paperColor;
              } else if (colorIndex == 0xFF) {
                color = inkColor;
              }
            }
          } else {
            final boolean backShouldBeShown = ((attrData & 0x80) != 0 && flashActive)
                || (hideSameInkPaper && inkColor == paperColor);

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

          if (draw && (upperMixed || lowerMixed)) {
            color = Spec256GfxMix.mix(
                color,
                attrData,
                upperMixed ? upMixPaper : downMixPaper,
                useBrightInMix,
                upperMixed ? upMixChgBright : downMixChgBright,
                PALETTE_ALIGNED_ZXPOLY);
          }

          pixelData <<= 8;

          int shown = draw ? color : preRenderedBack[offset];
          if (!draw && bkMixed && backIndex != null) {
            final int backgroundIndex = backIndex[offset];
            if (Spec256GfxMix.isMixedBank(backgroundIndex, downMixed, upMixed)) {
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
          final int theColor = shown;
          switch (renderLines) {
            case ALL: {
              pixelRgbBuffer[offset++] = theColor;
              pixelRgbBuffer[offset] = theColor;
              offset += SCREEN_WIDTH;
              pixelRgbBuffer[offset--] = theColor;
              pixelRgbBuffer[offset] = theColor;
              offset -= SCREEN_WIDTH - 2;
            }
            break;
            case EVEN: {
              pixelRgbBuffer[offset++] = theColor;
              pixelRgbBuffer[offset++] = theColor;
            }
            break;
            case ODD: {
              pixelRgbBuffer[SCREEN_WIDTH + offset++] = theColor;
              pixelRgbBuffer[SCREEN_WIDTH + offset++] = theColor;
            }
            break;
            default:
              throw new Error("Unexpected mode");
          }
        }
      }
    }
  }

  private static void fillDataBufferForZxPolyVideoMode(
      final LineRenderMode renderLines,
      final int zxPolyVideoMode,
      final ZxPolyModule[] modules,
      final int[] pixelRgbBuffer,
      final boolean flashActive,
      final int lineFrom,
      final int lineTo,
      final int columnFrom,
      final int columnTo
  ) {
    switch (zxPolyVideoMode) {
      case VIDEOMODE_ZX48_CPU0:
      case VIDEOMODE_ZX48_CPU1:
      case VIDEOMODE_ZX48_CPU2:
      case VIDEOMODE_ZX48_CPU3: {
        final ZxPolyModule sourceModule = modules[zxPolyVideoMode & 0x3];

        int offset = 0;
        int attributeOffset = 0;

        for (int yy = lineFrom; yy < lineTo; yy++) {
          final int addressFrom = ZX_SCREEN_ROW_OFFSETS[yy];
          offset = zxPaperOffset(addressFrom, columnFrom);
          attributeOffset = calcAttributeAddressZxMode(addressFrom) + columnFrom;
          for (int i = addressFrom + columnFrom; i < addressFrom + columnTo; i++) {
            final int attrOffset = attributeOffset++;

            int effectiveAttribute = sourceModule.readVideo(attrOffset);
            effectiveAttribute = flashActive && ((effectiveAttribute & 0x80) != 0)
                ? (effectiveAttribute & 0b01_000_000)
                | ((effectiveAttribute >> 3) & 7)
                | ((effectiveAttribute & 7) << 3) : effectiveAttribute;

            int videoPixels = sourceModule.readVideo(i);

            final int inkColor = extractInkPaletteColor(effectiveAttribute);
            final int paperColor = extractPaperPaletteColor(effectiveAttribute);

            int x = 8;
            while (x-- > 0) {
              final int color = (videoPixels & 0x80) == 0 ? paperColor : inkColor;
              videoPixels <<= 1;

              switch (renderLines) {
                case ALL: {
                  pixelRgbBuffer[offset++] = color;
                  pixelRgbBuffer[offset] = color;
                  offset += SCREEN_WIDTH;

                  pixelRgbBuffer[offset--] = color;
                  pixelRgbBuffer[offset] = color;
                  offset -= SCREEN_WIDTH - 2;
                }
                break;
                case EVEN: {
                  pixelRgbBuffer[offset++] = color;
                  pixelRgbBuffer[offset++] = color;
                }
                break;
                case ODD: {
                  pixelRgbBuffer[SCREEN_WIDTH + (offset++)] = color;
                  pixelRgbBuffer[SCREEN_WIDTH + (offset++)] = color;
                }
                break;
                default:
                  throw new Error("Unexpected mode");
              }
            }
          }
        }
      }
      break;
      case VIDEOMODE_ZXPOLY_256x192_INKPAPER_MASK:
      case VIDEOMODE_ZXPOLY_256x192_FLASH_MASK:
      case VIDEOMODE_ZXPOLY_256x192: {
        int offset = 0;
        int attributeoffset = 0;

        final ZxPolyModule module0 = modules[0];
        final ZxPolyModule module1 = modules[1];
        final ZxPolyModule module2 = modules[2];
        final ZxPolyModule module3 = modules[3];

        for (int yy = lineFrom; yy < lineTo; yy++) {
          final int addressFrom = ZX_SCREEN_ROW_OFFSETS[yy];
          offset = zxPaperOffset(addressFrom, columnFrom);
          attributeoffset = calcAttributeAddressZxMode(addressFrom) + columnFrom;

          for (int i = addressFrom + columnFrom; i < addressFrom + columnTo; i++) {

            int videoValue0 = module0.readVideo(i);
            int videoValue1 = module1.readVideo(i);
            int videoValue2 = module2.readVideo(i);
            int videoValue3 = module3.readVideo(i);

            switch (zxPolyVideoMode) {
              case VIDEOMODE_ZXPOLY_256x192_INKPAPER_MASK: {
                final int attrModule0 = module0.readVideo(attributeoffset++);

                final int inkColor = extractInkColor(attrModule0, flashActive);
                final int paperColor = extractPaperColor(attrModule0, flashActive);

                int x = 8;
                if (inkColor == paperColor) {
                  while (x-- > 0) {

                    switch (renderLines) {
                      case ALL: {
                        pixelRgbBuffer[offset++] = inkColor;
                        pixelRgbBuffer[offset] = inkColor;
                        offset += SCREEN_WIDTH;

                        pixelRgbBuffer[offset--] = inkColor;
                        pixelRgbBuffer[offset] = inkColor;
                        offset -= SCREEN_WIDTH - 2;
                      }
                      break;
                      case EVEN: {
                        pixelRgbBuffer[offset++] = inkColor;
                        pixelRgbBuffer[offset++] = inkColor;
                      }
                      break;
                      case ODD: {
                        pixelRgbBuffer[SCREEN_WIDTH + offset++] = inkColor;
                        pixelRgbBuffer[SCREEN_WIDTH + offset++] = inkColor;
                      }
                      break;
                      default:
                        throw new Error("Unexpected mode");
                    }
                  }
                } else {
                  while (x-- > 0) {
                    final int value = ((videoValue3 & 0x80) == 0 ? 0 : 0x08)
                        | ((videoValue0 & 0x80) == 0 ? 0 : 0x04)
                        | ((videoValue1 & 0x80) == 0 ? 0 : 0x02)
                        | ((videoValue2 & 0x80) == 0 ? 0 : 0x01);

                    videoValue0 <<= 1;
                    videoValue1 <<= 1;
                    videoValue2 <<= 1;
                    videoValue3 <<= 1;

                    final int color = PALETTE_ZXPOLY[value];

                    switch (renderLines) {
                      case ALL: {
                        pixelRgbBuffer[offset++] = color;
                        pixelRgbBuffer[offset] = color;
                        offset += SCREEN_WIDTH;

                        pixelRgbBuffer[offset--] = color;
                        pixelRgbBuffer[offset] = color;
                        offset -= SCREEN_WIDTH - 2;
                      }
                      break;
                      case EVEN: {
                        pixelRgbBuffer[offset++] = color;
                        pixelRgbBuffer[offset++] = color;
                      }
                      break;
                      case ODD: {
                        pixelRgbBuffer[SCREEN_WIDTH + (offset++)] = color;
                        pixelRgbBuffer[SCREEN_WIDTH + (offset++)] = color;
                      }
                      break;
                      default:
                        throw new Error("Unexpected mode");
                    }
                  }
                }
              }
              break;
              case VIDEOMODE_ZXPOLY_256x192_FLASH_MASK: {
                final int attrModule0 = module0.readVideo(attributeoffset++);

                final int inkColorMod0 = extractInkColor(attrModule0, false);
                final int paperColorMod0 = extractPaperColor(attrModule0, false);

                int x = 8;
                if ((attrModule0 & 0b1000_0000) == 0) {
                  while (x-- > 0) {
                    switch (renderLines) {
                      case ALL: {
                        pixelRgbBuffer[offset] =
                            (videoValue0 & 0x80) == 0 ? paperColorMod0 : inkColorMod0;

                        pixelRgbBuffer[offset + SCREEN_WIDTH] =
                            (videoValue2 & 0x80) == 0 ? paperColorMod0 : inkColorMod0;

                        pixelRgbBuffer[++offset] =
                            (videoValue1 & 0x80) == 0 ? paperColorMod0 : inkColorMod0;

                        pixelRgbBuffer[offset++ + SCREEN_WIDTH] =
                            (videoValue3 & 0x80) == 0 ? paperColorMod0 : inkColorMod0;

                      }
                      break;
                      case EVEN: {
                        pixelRgbBuffer[offset++] =
                            (videoValue0 & 0x80) == 0 ? paperColorMod0 : inkColorMod0;
                        pixelRgbBuffer[offset++] =
                            (videoValue1 & 0x80) == 0 ? paperColorMod0 : inkColorMod0;
                      }
                      break;
                      case ODD: {
                        pixelRgbBuffer[offset++ + SCREEN_WIDTH] =
                            (videoValue2 & 0x80) == 0 ? paperColorMod0 : inkColorMod0;
                        pixelRgbBuffer[offset++ + SCREEN_WIDTH] =
                            (videoValue3 & 0x80) == 0 ? paperColorMod0 : inkColorMod0;
                      }
                      break;
                      default:
                        throw new Error("Unexpected mode");
                    }
                    videoValue0 <<= 1;
                    videoValue2 <<= 1;
                    videoValue1 <<= 1;
                    videoValue3 <<= 1;
                  }
                } else {
                  if (inkColorMod0 == paperColorMod0) {
                    while (x-- > 0) {
                      switch (renderLines) {
                        case ALL: {
                          pixelRgbBuffer[offset++] = inkColorMod0;
                          pixelRgbBuffer[offset] = inkColorMod0;
                          offset += SCREEN_WIDTH;

                          pixelRgbBuffer[offset--] = inkColorMod0;
                          pixelRgbBuffer[offset] = inkColorMod0;
                          offset -= SCREEN_WIDTH - 2;
                        }
                        break;
                        case EVEN: {
                          pixelRgbBuffer[offset++] = inkColorMod0;
                          pixelRgbBuffer[offset++] = inkColorMod0;
                        }
                        break;
                        case ODD: {
                          pixelRgbBuffer[SCREEN_WIDTH + (offset++)] = inkColorMod0;
                          pixelRgbBuffer[SCREEN_WIDTH + (offset++)] = inkColorMod0;
                        }
                        break;
                        default:
                          throw new Error("Unexpected mode");
                      }
                    }
                  } else {
                    while (x-- > 0) {
                      final int value = ((videoValue3 & 0x80) == 0 ? 0 : 0x08)
                          | ((videoValue0 & 0x80) == 0 ? 0 : 0x04)
                          | ((videoValue1 & 0x80) == 0 ? 0 : 0x02)
                          | ((videoValue2 & 0x80) == 0 ? 0 : 0x01);

                      videoValue0 <<= 1;
                      videoValue1 <<= 1;
                      videoValue2 <<= 1;
                      videoValue3 <<= 1;

                      final int color = PALETTE_ZXPOLY[value];

                      switch (renderLines) {
                        case ALL: {
                          pixelRgbBuffer[offset++] = color;
                          pixelRgbBuffer[offset] = color;
                          offset += SCREEN_WIDTH;

                          pixelRgbBuffer[offset--] = color;
                          pixelRgbBuffer[offset] = color;
                          offset -= SCREEN_WIDTH - 2;
                        }
                        break;
                        case EVEN: {
                          pixelRgbBuffer[offset++] = color;
                          pixelRgbBuffer[offset++] = color;
                        }
                        break;
                        case ODD: {
                          pixelRgbBuffer[SCREEN_WIDTH + offset++] = color;
                          pixelRgbBuffer[SCREEN_WIDTH + offset++] = color;
                        }
                        break;
                        default:
                          throw new Error("Unexpected mode");
                      }
                    }
                  }
                }
              }
              break;
              default: {
                int x = 8;
                while (x-- > 0) {
                  final int value = ((videoValue3 & 0x80) == 0 ? 0 : 0x08)
                      | ((videoValue0 & 0x80) == 0 ? 0 : 0x04)
                      | ((videoValue1 & 0x80) == 0 ? 0 : 0x02)
                      | ((videoValue2 & 0x80) == 0 ? 0 : 0x01);

                  videoValue0 <<= 1;
                  videoValue1 <<= 1;
                  videoValue2 <<= 1;
                  videoValue3 <<= 1;

                  final int color = PALETTE_ZXPOLY[value];

                  switch (renderLines) {
                    case ALL: {
                      pixelRgbBuffer[offset++] = color;
                      pixelRgbBuffer[offset] = color;
                      offset += SCREEN_WIDTH;

                      pixelRgbBuffer[offset--] = color;
                      pixelRgbBuffer[offset] = color;
                      offset -= SCREEN_WIDTH - 2;
                    }
                    break;
                    case EVEN: {
                      pixelRgbBuffer[offset++] = color;
                      pixelRgbBuffer[offset++] = color;
                    }
                    break;
                    case ODD: {
                      pixelRgbBuffer[SCREEN_WIDTH + offset++] = color;
                      pixelRgbBuffer[SCREEN_WIDTH + offset++] = color;
                    }
                    break;
                    default:
                      throw new Error("Unexpected mode");
                  }
                }
              }
              break;
            }
          }
        }
      }
      break;
      case VIDEOMODE_ZXPOLY_512x384: {
        int offset = 0;
        int attributeOffset = 0;

        final ZxPolyModule module0 = modules[0];
        final ZxPolyModule module1 = modules[1];
        final ZxPolyModule module2 = modules[2];
        final ZxPolyModule module3 = modules[3];

        for (int yy = lineFrom; yy < lineTo; yy++) {
          final int addressFrom = ZX_SCREEN_ROW_OFFSETS[yy];
          offset = zxPaperOffset(addressFrom, columnFrom);
          attributeOffset = calcAttributeAddressZxMode(addressFrom) + columnFrom;

          for (int i = addressFrom + columnFrom; i < addressFrom + columnTo; i++) {
            int videoValue0 = module0.readVideo(i);
            final int attribute0 = module0.readVideo(attributeOffset);

            int videoValue1 = module1.readVideo(i);
            final int attribute1 = module1.readVideo(attributeOffset);

            int videoValue2 = module2.readVideo(i);
            final int attribute2 = module2.readVideo(attributeOffset);

            int videoValue3 = module3.readVideo(i);
            final int attribute3 = module3.readVideo(attributeOffset++);

            int x = 8;
            while (x-- > 0) {
              switch (renderLines) {
                case ALL: {
                  pixelRgbBuffer[offset] =
                      (videoValue0 & 0x80) == 0 ? extractPaperColor(attribute0, flashActive) :
                          extractInkColor(attribute0, flashActive);

                  pixelRgbBuffer[offset + SCREEN_WIDTH] =
                      (videoValue2 & 0x80) == 0 ? extractPaperColor(attribute2, flashActive) :
                          extractInkColor(attribute2, flashActive);
                  pixelRgbBuffer[++offset] =
                      (videoValue1 & 0x80) == 0 ? extractPaperColor(attribute1, flashActive) :
                          extractInkColor(attribute1, flashActive);

                  pixelRgbBuffer[offset++ + SCREEN_WIDTH] =
                      (videoValue3 & 0x80) == 0 ? extractPaperColor(attribute3, flashActive) :
                          extractInkColor(attribute3, flashActive);
                }
                break;
                case EVEN: {
                  pixelRgbBuffer[offset++] =
                      (videoValue0 & 0x80) == 0 ? extractPaperColor(attribute0, flashActive) :
                          extractInkColor(attribute0, flashActive);
                  pixelRgbBuffer[offset++] =
                      (videoValue1 & 0x80) == 0 ? extractPaperColor(attribute1, flashActive) :
                          extractInkColor(attribute1, flashActive);
                }
                break;
                case ODD: {
                  pixelRgbBuffer[offset++ + SCREEN_WIDTH] =
                      (videoValue2 & 0x80) == 0 ? extractPaperColor(attribute2, flashActive) :
                          extractInkColor(attribute2, flashActive);
                  pixelRgbBuffer[offset++ + SCREEN_WIDTH] =
                      (videoValue3 & 0x80) == 0 ? extractPaperColor(attribute3, flashActive) :
                          extractInkColor(attribute3, flashActive);
                }
                break;
                default:
                  throw new Error("Unexpected mode");
              }

              videoValue0 <<= 1;
              videoValue2 <<= 1;
              videoValue1 <<= 1;
              videoValue3 <<= 1;
            }
          }
        }
      }
      break;
      default:
        throw new Error("Unexpected video mode [" + zxPolyVideoMode + ']');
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

  public static int extractYFromAddress(final int address) {
    return ((address & 0x1800) >> 5) | ((address & 0x700) >> 8) | ((address & 0xE0) >> 2);
  }

  public static int calcAttributeAddressZxMode(final int screenOffset) {
    final int line = ((screenOffset >>> 5) & 0x07) | ((screenOffset >>> 8) & 0x18);
    final int column = screenOffset & 0x1F;
    final int off = ((line >>> 3) << 8) | (((line & 0x07) << 5) | column);
    return 0x1800 + off;
  }

  private static int extractInkColor(final int attribute, final boolean flashActive) {
    final int bright = (attribute & 0x40) == 0 ? 0 : 0x08;
    final int inkColor = PALETTE_ZXPOLY[(attribute & 0x07) | bright];
    final int paperColor = PALETTE_ZXPOLY[((attribute >> 3) & 0x07) | bright];
    final boolean flash = (attribute & 0x80) != 0;

    final int result;

    if (flash) {
      if (flashActive) {
        result = paperColor;
      } else {
        result = inkColor;
      }
    } else {
      result = inkColor;
    }
    return result;
  }

  private static int extractPaperPaletteColor(final int attribute) {
    final int bright = (attribute & 0x40) == 0 ? 0 : 0x08;
    return PALETTE_ZXPOLY[((attribute >> 3) & 0x07) | bright];
  }

  private static int extractInkPaletteColor(final int attribute) {
    final int bright = (attribute & 0x40) == 0 ? 0 : 0x08;
    return PALETTE_ZXPOLY[(attribute & 0x07) | bright];
  }

  private static int extractInkColorSpec256(final int attribute, final boolean flashActive) {
    final int bright = (attribute & 0x40) == 0 ? 0 : 0x08;
    final int inkColor = PALETTE_ALIGNED_ZXPOLY[(attribute & 0x07) | bright];
    final int paperColor = PALETTE_ALIGNED_ZXPOLY[((attribute >> 3) & 0x07) | bright];
    final boolean flash = (attribute & 0x80) != 0;

    final int result;

    if (flash) {
      if (flashActive) {
        result = paperColor;
      } else {
        result = inkColor;
      }
    } else {
      result = inkColor;
    }
    return result;
  }

  private static int extractPaperColor(final int attribute, final boolean flashActive) {
    final int bright = (attribute & 0x40) == 0 ? 0 : 0x08;
    final int inkColor = PALETTE_ZXPOLY[(attribute & 0x07) | bright];
    final int paperColor = PALETTE_ZXPOLY[((attribute >> 3) & 0x07) | bright];
    final boolean flash = (attribute & 0x80) != 0;

    final int result;

    if (flash) {
      if (flashActive) {
        result = inkColor;
      } else {
        result = paperColor;
      }
    } else {
      result = paperColor;
    }
    return result;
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

  public void setTvFilterChain(final TvFilterChain chain) {
    this.tvFilterChain = chain == null ? TvFilterChain.NONE : chain;
    this.filteredSerial = Integer.MIN_VALUE;
    this.lockOutputImage.lock();
    try {
      this.tonePresentedBorder();
    } finally {
      this.lockOutputImage.unlock();
    }
  }

  public boolean isVkbShow() {
    return this.showVkb;
  }

  public void setVkbShow(final boolean show) {
    if (!(show && this.showVkb)) {
      this.showVkb = show;
      this.vkbdRender.doReset();
      if (this.showVkb) {
        if (this.showVkbdApart && !this.fullScreenMode) {
          if (this.vkbdWindow != null) {
            this.vkbdWindow.dispose();
          }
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
              lastVirtualKeyboardWindowPosition = vkbdWindow.getBounds();
              showVkb = false;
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
                VideoController.this.vkbdRender.setLastMouseEvent(e);
                e.consume();
              }
            }

            @Override
            public void mouseReleased(final MouseEvent e) {
              if (!e.isConsumed()) {
                VideoController.this.vkbdRender.setLastMouseEvent(e);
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
        if (this.vkbdWindow != null) {
          this.lastVirtualKeyboardWindowPosition = vkbdWindow.getBounds();
          this.vkbdWindow.dispose();
        }
      }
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

  public void setTrapMouseActive(final boolean flag) {
    this.mouseTrapActive = flag;
    this.setHideMouse(flag);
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

  public void copyWorkScreenToOutputScreen(final int x, final int y, final int width,
                                           final int height) {
    this.lockWorkImage.lock();
    try {
      this.lockOutputImage.lock();
      try {
        final int srcX = x << 1;
        final int srcY = y << 1;
        final int copyWidth = Math.min(width << 1, SCREEN_WIDTH - srcX);
        final int copyHeight = Math.min(height << 1, SCREEN_HEIGHT - srcY);
        if (srcX < 0 || srcY < 0 || copyWidth <= 0 || copyHeight <= 0) {
          return;
        }

        for (int row = 0; row < copyHeight; row++) {
          final int offset = (srcY + row) * SCREEN_WIDTH + srcX;
          System.arraycopy(
              this.workZxScreenImageRgbData,
              offset,
              this.outputZxScreenImageRgbData,
              offset,
              copyWidth);
        }
      } finally {
        this.lockOutputImage.unlock();
      }
    } finally {
      this.lockWorkImage.unlock();
    }
  }

  private void refreshBufferData(
      final LineRenderMode renderLines,
      final int lineFrom,
      final int lineTo,
      final int columnFrom,
      final int columnTo,
      final int videoMode
  ) {
    switch (videoMode) {
      case VIDEOMODE_ZX48_CPU0: {
        fillDataBufferForZxSpectrum128Mode(
            renderLines,
            this.modules,
            this.workZxScreenImageRgbData,
            this.board.isFlashActive(),
            lineFrom,
            lineTo,
            columnFrom,
            columnTo,
            this.ulaPlus
        );
      }
      break;
      case VIDEOMODE_SPEC256: {
        fillDataBufferForSpec256VideoMode(
            renderLines,
            this.modules,
            this.workZxScreenImageRgbData,
            this.board.isFlashActive(),
            lineFrom,
            lineTo,
            columnFrom,
            columnTo
        );
      }
      break;
      default: {
        fillDataBufferForZxPolyVideoMode(
            renderLines,
            this.currentVideoMode,
            this.modules,
            this.workZxScreenImageRgbData,
            this.board.isFlashActive(),
            lineFrom,
            lineTo,
            columnFrom,
            columnTo
        );
      }
      break;
    }
  }

  public byte[] grabRgb(final byte[] array) {
    byte[] result;
    this.lockWorkImage.lock();
    try {
      final int[] buffer = this.workZxScreenImageRgbData;
      final int bufferLen = buffer.length;
      result = array == null ? new byte[bufferLen * 3] : array;
      int outIndex = 0;
      for (final int argb : buffer) {
        result[outIndex++] = (byte) (argb >> 16);
        result[outIndex++] = (byte) (argb >> 8);
        result[outIndex++] = (byte) argb;
      }
    } finally {
      this.lockWorkImage.unlock();
    }
    if (this.tvFilterChain != null) {
      final int argbBorderColor = PALETTE_ZXPOLY[this.portFEw & 7];
      for (final TvFilter f : this.tvFilterChain.getFilterChain()) {
        result = f.apply(false, result, argbBorderColor);
      }
    }
    return result;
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

  private void paintPresentedBorder(
      final Graphics2D g2,
      final int screenOffsetX,
      final int screenOffsetY
  ) {
    this.lockOutputImage.lock();
    try {
      g2.setColor(Color.BLACK);
      g2.fillRect(0, 0, this.getWidth(), this.getHeight());
      final TimingProfile.BorderBlit blit = this.timingProfile.alignBorderToPaper(
          screenOffsetX,
          screenOffsetY,
          this.size.width,
          this.size.height);
      this.drawPresentedBorder(g2, blit, screenOffsetY);
      this.fadePresentedBorderSides(g2, blit, screenOffsetY);
    } finally {
      this.lockOutputImage.unlock();
    }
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

  public void setVideoMode(final int newVideoMode) {
    this.lockWorkImage.lock();
    try {
      if (this.currentVideoMode != newVideoMode) {
        this.currentVideoMode = newVideoMode;
        log.log(Level.INFO, "mode set: " + decodeVideoModeCode(newVideoMode));
        this.refreshBufferData(LineRenderMode.ALL, 0, ZXSCREEN_ROWS, 0, 32, this.currentVideoMode);
      }
    } finally {
      this.lockWorkImage.unlock();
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

  public void syncUpdateBuffer(
      final int lineFrom,
      final int lineTo,
      final int columnFrom,
      final int columnTo,
      final LineRenderMode renderLines
  ) {
    this.lockWorkImage.lock();
    try {
      this.refreshBufferData(
          renderLines, lineFrom, lineTo, columnFrom, columnTo, this.currentVideoMode);
    } finally {
      this.lockWorkImage.unlock();
    }
  }

  public int[] makeCopyOfVideoBuffer(final boolean applyFilters) {
    int[] cloneOfBuffer;
    Color borderColor;
    this.lockWorkImage.lock();
    try {
      cloneOfBuffer = this.workZxScreenImageRgbData.clone();
      borderColor = PALETTE_ZXPOLY_COLORS[this.portFEw & 7];
    } finally {
      this.lockWorkImage.unlock();
    }

    if (applyFilters) {
      byte[] rgb = argb2rgb(cloneOfBuffer);

      for (TvFilter f : this.tvFilterChain.getFilterChain()) {
        rgb = f.apply(false, rgb, borderColor.getRGB());
        borderColor = f.applyBorderColor(borderColor);
      }

      cloneOfBuffer = rgb2argb(rgb);
    }
    return cloneOfBuffer;
  }

  private byte[] argb2rgb(final int[] argb) {
    final byte[] result = new byte[argb.length * 3];
    int j = 0;
    for (final int value : argb) {
      result[j++] = (byte) (value >> 16);
      result[j++] = (byte) (value >> 8);
      result[j++] = (byte) value;
    }
    return result;
  }

  private int[] rgb2argb(final byte[] rgb) {
    final int[] result = new int[rgb.length / 3];
    int j = 0;
    for (int i = 0; i < rgb.length; ) {
      final int r = rgb[i++] & 0xFF;
      final int g = rgb[i++] & 0xFF;
      final int b = rgb[i++] & 0xFF;
      result[j++] = 0xFF000000 | (r << 16) | (g << 8) | b;
    }
    return result;
  }

  public RenderedImage makeCopyOfCurrentPicture() {
    final BufferedImage result =
        new BufferedImage(this.workZxScreenImage.getWidth(), this.workZxScreenImage.getHeight(),
            BufferedImage.TYPE_INT_RGB);
    final Graphics2D gfx = result.createGraphics();
    try {
      drawBuffer(gfx, 0, 0, 1.0f, this.tvFilterChain);
    } finally {
      gfx.dispose();
    }
    return result;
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

  public void publishPresentedFrame() {
    this.flushPendingBorder();

    this.lockOutputImage.lock();
    try {
      System.arraycopy(
          this.outputZxScreenImageRgbData,
          0,
          this.presentedPaperRgb,
          0,
          this.presentedPaperRgb.length);
      System.arraycopy(
          this.borderImageRgbData,
          0,
          this.presentedRawBorderRgbData,
          0,
          this.presentedRawBorderRgbData.length);
      this.tonePresentedBorder();
      this.presentedSerial++;
    } finally {
      this.lockOutputImage.unlock();
    }
  }

  private void tonePresentedBorder() {
    this.ensurePresentedBorderRaster();
    if (this.tvFilterChain.hasBorderScanGap()) {
      this.tonePresentedBorderScanGap();
      return;
    }

    System.arraycopy(
        this.presentedRawBorderRgbData,
        0,
        this.presentedBorderRgbData,
        0,
        this.presentedRawBorderRgbData.length);
    if (this.tvFilterChain.isEmpty()) {
      return;
    }

    int raw = Integer.MIN_VALUE;
    int toned = 0;
    for (int i = 0; i < this.presentedBorderRgbData.length; i++) {
      final int pixel = this.presentedBorderRgbData[i];
      if (pixel != raw) {
        raw = pixel;
        toned = this.tvFilterChain.applyBorderColor(new Color(pixel)).getRGB();
      }
      this.presentedBorderRgbData[i] = toned;
    }
  }

  private void tonePresentedBorderScanGap() {
    final int stride = this.timingProfile.tstatesPerLine;
    for (int line = 0; line < this.timingProfile.scanLines; line++) {
      this.tonePresentedBorderScanGapLine(line * stride, (line << 1) * stride, stride);
    }
  }

  private void tonePresentedBorderScanGapLine(
      final int rawRow,
      final int beamRow,
      final int stride
  ) {
    final int gapRow = beamRow + stride;
    int raw = Integer.MIN_VALUE;
    int beam = 0;
    int gap = 0;
    for (int x = 0; x < stride; x++) {
      final int pixel = this.presentedRawBorderRgbData[rawRow + x];
      if (pixel != raw) {
        raw = pixel;
        final Color source = new Color(pixel);
        beam = this.tvFilterChain.applyBorderColor(source).getRGB();
        gap = this.tvFilterChain.applyBorderGapColor(source).getRGB();
      }
      this.presentedBorderRgbData[beamRow + x] = beam;
      this.presentedBorderRgbData[gapRow + x] = gap;
    }
  }

  private void ensurePresentedBorderRaster() {
    final int height = this.timingProfile.scanLines
        * (this.tvFilterChain.hasBorderScanGap() ? 2 : 1);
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

    final BufferedImage filtered = this.filterPresentedPaper(filterChain, zoom);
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
    this.lockOutputImage.lock();
    try {
      this.drawScaledImage(gfx, this.presentedPaperImage, x, y, zoom);
    } finally {
      this.lockOutputImage.unlock();
    }
  }

  private BufferedImage filterPresentedPaper(final TvFilterChain filterChain, final float zoom) {
    final int serial = this.presentedSerial;
    if (serial == this.filteredSerial && filterChain == this.filteredChain) {
      return this.filterPresentImage;
    }

    final int borderArgbColor = this.copyPresentedPaperForFilter();

    synchronized (TvFilter.RASTER_LOCK) {
      final TvFilter[] filters = filterChain.getFilterChain();
      BufferedImage processed = this.filterSourceImage;
      for (int i = 0; i < filters.length; i++) {
        processed = filters[i].apply(processed, zoom, borderArgbColor, i == 0);
      }
      final BufferedImage filtered = this.copyFilterResult(processed);
      if (this.presentedSerial == serial) {
        this.filteredSerial = serial;
        this.filteredChain = filterChain;
      }
      return filtered;
    }
  }

  private int copyPresentedPaperForFilter() {
    this.lockOutputImage.lock();
    try {
      System.arraycopy(
          this.presentedPaperRgb,
          0,
          this.filterSourceRgb,
          0,
          this.filterSourceRgb.length);
      return this.presentedRawBorderRgbData[this.presentedRawBorderRgbData.length / 2];
    } finally {
      this.lockOutputImage.unlock();
    }
  }

  private BufferedImage copyFilterResult(final BufferedImage processed) {
    if (processed.getWidth() == SCREEN_WIDTH
        && processed.getHeight() == SCREEN_HEIGHT
        && processed.getRaster().getDataBuffer() instanceof DataBufferInt) {
      final int[] source = ((DataBufferInt) processed.getRaster().getDataBuffer()).getData();
      if (source == this.filterPresentRgb) {
        return this.filterPresentImage;
      }
      if (source.length == this.filterPresentRgb.length) {
        System.arraycopy(source, 0, this.filterPresentRgb, 0, source.length);
        return this.filterPresentImage;
      }
    }

    final BufferedImage copy =
        new BufferedImage(processed.getWidth(), processed.getHeight(), processed.getType());
    final Graphics2D graphics = copy.createGraphics();
    try {
      graphics.drawImage(processed, 0, 0, null);
    } finally {
      graphics.dispose();
    }
    return copy;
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
    this.batchBorderPaint = tryLessSystemResources;
    this.vkbdRender = new VirtualKeyboardRender(this.board, this.vkbdContainer);
  }

  private void latchBorderIo(final ZxPolyModule module, final int value) {
    this.portFEw = value & 0xFF;
    this.borderChangeCpuTstate =
        this.board.getFrameTiStates() + module.getCpu().getStepTstates();
    this.ioBorderColor = this.resolveBorderRgb();
  }

  private int resolveBorderRgb() {
    if (this.ulaPlus == null || !this.ulaPlus.isActive()) {
      return PALETTE_ZXPOLY_COLORS[this.portFEw & 7].getRGB();
    }
    return this.ulaPlus.findColorForIndex((this.portFEw & 7) | 8).getRGB();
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
    final UlaPlusContainer ulaPlusContainer = this.ulaPlus;

    if (signalReset) {
      this.portFEw = 0x00;
      if (ulaPlusContainer != null) {
        ulaPlusContainer.reset();
      }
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
    final int cpuT = this.stepStartTiStates;
    if (cpuT < 0 || spentTiStates <= 0) {
      return;
    }

    final int frame = this.timingProfile.tstatesFrame;
    final int end = (int) Math.min(frame, (long) cpuT + spentTiStates);
    if (end <= cpuT) {
      return;
    }

    if (this.batchBorderPaint) {
      this.queueBorderTstates(cpuT, end, this.borderChangeCpuTstate);
      return;
    }

    this.paintBorderTstates(cpuT, end, this.borderChangeCpuTstate);
  }

  private void paintBorderTstates(final int from, final int end, final int changeAt) {
    final int preColor = this.preStepBorderColor;
    final int ioColor = this.ioBorderColor;
    final TimingProfile profile = this.timingProfile;
    final int[] data = this.borderImageRgbData;
    final int visibleChange = changeAt < 0 ? -1 : profile.borderVisibleCpuT(changeAt);

    for (int cpuT = from; cpuT < end; cpuT++) {
      final int color = visibleChange >= 0 && cpuT >= visibleChange ? ioColor : preColor;
      data[profile.toBorderRasterTstate(cpuT)] = color;
    }
  }

  private void queueBorderTstates(final int from, final int end, final int changeAt) {
    final int visibleChange = changeAt < 0 ? -1 : this.timingProfile.borderVisibleCpuT(changeAt);
    if (visibleChange > from && visibleChange < end) {
      this.queueBorderSpan(from, visibleChange, this.preStepBorderColor);
      this.queueBorderSpan(visibleChange, end, this.ioBorderColor);
    } else {
      final int color =
          visibleChange >= 0 && from >= visibleChange ? this.ioBorderColor :
              this.preStepBorderColor;
      this.queueBorderSpan(from, end, color);
    }

    if (end == this.timingProfile.tstatesFrame) {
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

    if (this.pendingBorderTo - this.pendingBorderFrom >= this.timingProfile.tstatesPerLine) {
      this.flushPendingBorder();
    }
  }

  private void flushPendingBorder() {
    final int from = this.pendingBorderFrom;
    if (from < 0) {
      return;
    }

    final int to = this.pendingBorderTo;
    final int color = this.pendingBorderColor;
    this.pendingBorderFrom = -1;
    this.paintBorderRange(from, to, color);
  }

  private void paintBorderRange(final int from, final int to, final int color) {
    final int length = to - from;
    if (length <= 0) {
      return;
    }

    fillRotatedBorder(
        this.borderImageRgbData,
        this.timingProfile.tstatesFrame,
        this.timingProfile.toBorderRasterTstate(from),
        length,
        color);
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
    if (this.syncRepaint) {
      this.doSyncRepaint();
    } else {
      this.repaint(0L);
    }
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
    ALL((pixelRgbBuffer, offset, color) -> {
      pixelRgbBuffer[offset++] = color;
      pixelRgbBuffer[offset] = color;
      offset += SCREEN_WIDTH;

      pixelRgbBuffer[offset--] = color;
      pixelRgbBuffer[offset] = color;
      offset -= SCREEN_WIDTH - 2;
      return offset;
    }),
    EVEN((pixelRgbBuffer, offset, color) -> {
      pixelRgbBuffer[offset++] = color;
      pixelRgbBuffer[offset++] = color;
      return offset;
    }),
    ODD((pixelRgbBuffer, offset, color) -> {
      pixelRgbBuffer[SCREEN_WIDTH + offset++] = color;
      pixelRgbBuffer[SCREEN_WIDTH + offset++] = color;
      return offset;
    });
    private final LineRenderModeFunction processor;

    LineRenderMode(final LineRenderModeFunction processor) {
      this.processor = processor;
    }

    public int apply(final int[] buffer, final int offset, final int color) {
      return this.processor.apply(buffer, offset, color);
    }

  }

  @FunctionalInterface
  public interface LineRenderModeFunction {
    int apply(int[] buffer, int offset, int color);
  }

  private record PaperLocation(int x, int y) {
  }
}
