package com.igormaznitsa.zxpoly.components.video.tvfilters;

import com.igormaznitsa.zxpoly.components.video.VideoController;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.Arrays;

public abstract class AbstractMonochromeOldTvFilter extends TvFilterOldTv {

  private static final int BLACK_LEVEL = 0x18;

  private final Color[] borderColors;
  private final Color[] borderGapColors;

  AbstractMonochromeOldTvFilter() {
    super();
    this.borderColors = this.precalculateEightBorderColors(false);
    this.borderGapColors = this.precalculateEightBorderColors(true);
  }

  public static int rgb2y(final int r, final int g, final int b) {
    return (77 * r + 150 * g + 29 * b + 128) >> 8;
  }

  private static int liftBlack(final int y) {
    return BLACK_LEVEL + (((255 - BLACK_LEVEL) * y + 127) / 255);
  }

  private static int scaleChannel(final int peak, final int level) {
    return (peak * level + 127) / 255;
  }

  private static int scalePhosphor(final int peak, final int level) {
    return (scaleChannel((peak >> 16) & 0xFF, level) << 16)
        | (scaleChannel((peak >> 8) & 0xFF, level) << 8)
        | scaleChannel(peak & 0xFF, level);
  }

  private static int smearedLuma(
      final int red,
      final int green,
      final int blue,
      final int previous
  ) {
    return (rgb2y(red, green, blue) * 3 + previous) >> 2;
  }

  private static int gapLuma(final int[] beam, final int x, final int width) {
    final int left = x == 0 ? beam[0] : beam[x - 1];
    final int right = x == width - 1 ? beam[x] : beam[x + 1];
    final int spot = (left + (beam[x] << 1) + right) >> 2;
    return CrtScanGap.scale(spot, spot, CrtScanGap.PHOSPHOR_FULL);
  }

  @Override
  public int[] makePalette() {
    final int[] result = new int[256];
    for (int y = 0; y < 256; y++) {
      result[y] = y2rgb(y);
    }
    return result;
  }

  private static int borderIndex(final Color borderColor) {
    final int rgb = borderColor.getRGB();
    return (((rgb >> 16) & 0xFF) == 0 ? 0 : 0b100)
        | (((rgb >> 8) & 0xFF) == 0 ? 0 : 0b010)
        | ((rgb & 0xFF) == 0 ? 0 : 0b001);
  }

  @Override
  public boolean isGifCompatible() {
    return true;
  }

  protected abstract int getPeakPhosphor();

  protected final int y2rgb(final int y) {
    return scalePhosphor(this.getPeakPhosphor(), liftBlack(y));
  }

  @Override
  public final BufferedImage apply(
      final BufferedImage srcImageArgb512x384,
      final float zoom,
      final int argbBorderColor,
      final boolean firstInChain
  ) {
    final BufferedImage image = this.writableImage(srcImageArgb512x384, firstInChain);
    final int[] argb = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
    this.paintPhosphor(argb, image.getWidth(), image.getHeight(), argbBorderColor);
    return image;
  }

  @Override
  public final byte[] apply(
      final boolean forceCopy,
      final byte[] rgbArray512x384,
      final int argbBorderColor
  ) {
    final byte[] rgb = forceCopy
        ? Arrays.copyOf(rgbArray512x384, rgbArray512x384.length)
        : rgbArray512x384;
    this.paintPhosphor(rgb, argbBorderColor);
    return rgb;
  }

  private void paintPhosphor(
      final int[] argb,
      final int width,
      final int height,
      final int argbBorder
  ) {
    final int borderLuma = rgb2y(
        (argbBorder >> 16) & 0xFF,
        (argbBorder >> 8) & 0xFF,
        argbBorder & 0xFF);
    final int[] beam = new int[width];
    for (int y = 0; y < height; y++) {
      final int row = y * width;
      if ((y & 1) != 0) {
        this.paintPhosphorGap(argb, row, width, beam);
        continue;
      }

      int previous = borderLuma;
      for (int x = 0; x < width; x++) {
        final int pos = row + x;
        final int pixel = argb[pos];
        final int smeared = smearedLuma(
            (pixel >>> 16) & 0xFF,
            (pixel >>> 8) & 0xFF,
            pixel & 0xFF,
            previous);
        previous = smeared;
        beam[x] = smeared;
        argb[pos] = (pixel & 0xFF000000) | this.y2rgb(smeared);
      }
    }
  }

  private void paintPhosphorGap(
      final int[] argb,
      final int row,
      final int width,
      final int[] beam
  ) {
    for (int x = 0; x < width; x++) {
      final int pos = row + x;
      argb[pos] = (argb[pos] & 0xFF000000) | this.y2rgb(gapLuma(beam, x, width));
    }
  }

  private void paintPhosphor(final byte[] rgb, final int argbBorder) {
    final int borderLuma = rgb2y(
        (argbBorder >> 16) & 0xFF,
        (argbBorder >> 8) & 0xFF,
        argbBorder & 0xFF);
    final int[] beam = new int[RASTER_WIDTH_ARGB_INT];
    for (int y = 0; y < RASTER_HEIGHT; y++) {
      final int row = y * RASTER_WIDTH_ARGB_INT;
      if ((y & 1) != 0) {
        for (int x = 0; x < RASTER_WIDTH_ARGB_INT; x++) {
          final int pos = (row + x) * 3;
          final int pixel = this.y2rgb(gapLuma(beam, x, RASTER_WIDTH_ARGB_INT));
          rgb[pos] = (byte) (pixel >> 16);
          rgb[pos + 1] = (byte) (pixel >> 8);
          rgb[pos + 2] = (byte) pixel;
        }
        continue;
      }

      int previous = borderLuma;
      for (int x = 0; x < RASTER_WIDTH_ARGB_INT; x++) {
        final int pos = (row + x) * 3;
        final int smeared = smearedLuma(
            rgb[pos] & 0xFF,
            rgb[pos + 1] & 0xFF,
            rgb[pos + 2] & 0xFF,
            previous);
        previous = smeared;
        beam[x] = smeared;
        final int pixel = this.y2rgb(smeared);
        rgb[pos] = (byte) (pixel >> 16);
        rgb[pos + 1] = (byte) (pixel >> 8);
        rgb[pos + 2] = (byte) pixel;
      }
    }
  }

  private Color[] precalculateEightBorderColors(final boolean gap) {
    final Color[] result = new Color[8];
    for (int i = 0; i < 8; i++) {
      final Color color = VideoController.PALETTE_ZXPOLY_COLORS[i];
      final int y = rgb2y(color.getRed(), color.getGreen(), color.getBlue());
      final int level = gap ? CrtScanGap.scale(y, y, CrtScanGap.PHOSPHOR_FULL) : y;
      result[i] = new Color(this.y2rgb(level));
    }
    return result;
  }

  @Override
  public Color applyBorderColor(final Color borderColor) {
    return this.borderColors[borderIndex(borderColor)];
  }

  @Override
  public Color applyBorderGapColor(final Color borderColor) {
    return this.borderGapColors[borderIndex(borderColor)];
  }
}
