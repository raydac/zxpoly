package com.igormaznitsa.zxpoly.components.video.tvfilters;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.Arrays;

public class TvFilterOldTv implements TvFilter {

  private static final TvFilterOldTv INSTANCE = new TvFilterOldTv();
  private static final int PHASE_STEP = 81;
  private static final int[] SIN = sinTable();

  TvFilterOldTv() {

  }

  private static int[] sinTable() {
    final int[] table = new int[256];
    for (int i = 0; i < 256; i++) {
      table[i] = (int) Math.round(Math.sin(i * Math.PI / 128.0) * 256.0);
    }
    return table;
  }

  private static int rgb2y(final int r, final int g, final int b) {
    return (2449 * r + 4809 * g + 934 * b + 1024) >> 11;
  }

  private static int rgb2u(final int r, final int g, final int b) {
    return (4096 * b - 1383 * r - 2713 * g + 1024) >> 11;
  }

  private static int rgb2v(final int r, final int g, final int b) {
    return (4096 * r - 3430 * g - 666 * b + 1024) >> 11;
  }

  private static int compositeToRgb(final int y, final int u, final int v) {
    return (clampChannel((8192 * y + 11485 * v + 16384) >> 15) << 16)
        | (clampChannel((8192 * y - 2819 * u - 5850 * v + 16384) >> 15) << 8)
        | clampChannel((8192 * y + 14516 * u + 16384) >> 15);
  }

  private static int clampChannel(final int value) {
    return Math.min(255, Math.max(0, value));
  }

  public static TvFilterOldTv getInstance() {
    return INSTANCE;
  }

  protected final BufferedImage writableImage(
      final BufferedImage source,
      final boolean firstInChain
  ) {
    if (!firstInChain) {
      return source;
    }

    System.arraycopy(
        ((DataBufferInt) source.getRaster().getDataBuffer()).getData(),
        0,
        SHARED_BUFFER_RASTER,
        0,
        SHARED_BUFFER_RASTER.length);
    return SHARED_BUFFER;
  }

  @Override
  public BufferedImage apply(
      final BufferedImage srcImageArgb512x384,
      final float zoom,
      final int argbBorder,
      final boolean firstInChain
  ) {
    final BufferedImage image = this.writableImage(srcImageArgb512x384, firstInChain);
    final int[] argbBuffer = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
    this.paintPal(argbBuffer, image.getWidth(), image.getHeight(), argbBorder);
    return image;
  }

  @Override
  public byte[] apply(
      final boolean forceCopy,
      final byte[] rgbArray512x384,
      final int argbBorder
  ) {
    final byte[] rgbBuffer =
        forceCopy ? Arrays.copyOf(rgbArray512x384, rgbArray512x384.length) : rgbArray512x384;
    this.paintPal(rgbBuffer, argbBorder);
    return rgbBuffer;
  }

  private void paintPal(final int[] argb, final int width, final int height, final int argbBorder) {
    final Beam beam = new Beam(width, argbBorder);
    // Two rows are one PAL line. The odd row is the dark gap between beams.
    for (int y = 0; y < height; y++) {
      final int row = y * width;
      if ((y & 1) != 0) {
        this.paintArgbGap(argb, row, width, beam);
        continue;
      }

      beam.beginLine(y >>> 1);
      for (int x = 0; x < width; x++) {
        final int pos = row + x;
        final int pixel = argb[pos];
        argb[pos] = beam.beamPixel(
            (pixel >>> 16) & 0xFF,
            (pixel >>> 8) & 0xFF,
            pixel & 0xFF,
            x) | (pixel & 0xFF000000);
      }
    }
  }

  private void paintArgbGap(final int[] argb, final int row, final int width, final Beam beam) {
    for (int x = 0; x < width; x++) {
      final int pos = row + x;
      argb[pos] = beam.gapPixel(x, width) | (argb[pos] & 0xFF000000);
    }
  }

  private void paintPal(final byte[] rgb, final int argbBorder) {
    final Beam beam = new Beam(RASTER_WIDTH_ARGB_INT, argbBorder);
    for (int y = 0; y < RASTER_HEIGHT; y++) {
      final int row = y * RASTER_WIDTH_ARGB_INT;
      if ((y & 1) != 0) {
        this.paintByteGap(rgb, row, beam);
        continue;
      }

      beam.beginLine(y >>> 1);
      for (int x = 0; x < RASTER_WIDTH_ARGB_INT; x++) {
        final int pos = (row + x) * 3;
        final int pixel =
            beam.beamPixel(rgb[pos] & 0xFF, rgb[pos + 1] & 0xFF, rgb[pos + 2] & 0xFF, x);
        rgb[pos] = (byte) (pixel >> 16);
        rgb[pos + 1] = (byte) (pixel >> 8);
        rgb[pos + 2] = (byte) pixel;
      }
    }
  }

  private void paintByteGap(final byte[] rgb, final int row, final Beam beam) {
    for (int x = 0; x < RASTER_WIDTH_ARGB_INT; x++) {
      final int pos = (row + x) * 3;
      final int pixel = beam.gapPixel(x, RASTER_WIDTH_ARGB_INT);
      rgb[pos] = (byte) (pixel >> 16);
      rgb[pos + 1] = (byte) (pixel >> 8);
      rgb[pos + 2] = (byte) pixel;
    }
  }

  private static final class Beam {
    private final int[] luma;
    private final int[] chromaU;
    private final int[] chromaV;
    private final int borderY;
    private final int borderU;
    private final int borderV;
    private int previousLuma;
    private int previousU;
    private int previousV;
    private int phase;
    private int zxLine;
    private int vFlip;

    private Beam(final int width, final int argbBorder) {
      this.luma = new int[width];
      this.chromaU = new int[width];
      this.chromaV = new int[width];
      final int red = (argbBorder >> 16) & 0xFF;
      final int green = (argbBorder >> 8) & 0xFF;
      final int blue = argbBorder & 0xFF;
      this.borderY = rgb2y(red, green, blue);
      this.borderU = rgb2u(red, green, blue);
      this.borderV = rgb2v(red, green, blue);
    }

    private void beginLine(final int zxLine) {
      this.zxLine = zxLine;
      this.vFlip = (zxLine & 1) == 0 ? 0 : 128;
      this.phase = (zxLine * 48) & 255;
      this.previousLuma = this.borderY;
      this.previousU = this.borderU;
      this.previousV = this.borderV;
    }

    private int beamPixel(final int red, final int green, final int blue, final int x) {
      final int luma = rgb2y(red, green, blue);
      final int high = luma - this.previousLuma;
      final int crossU = (high * SIN[(this.phase + 64) & 255]) >> 10;
      final int crossV = (high * SIN[(this.phase + this.vFlip) & 255]) >> 10;
      this.phase = (this.phase + PHASE_STEP) & 255;

      final int u = rgb2u(red, green, blue) + crossU;
      final int v = rgb2v(red, green, blue) + crossV;
      final int vError = ((this.zxLine & 1) == 0 ? v - this.previousV : this.previousV - v) >> 1;
      this.previousU = (this.previousU * 7 + u) >> 3;
      this.previousV = (this.previousV * 7 + v) >> 3;

      final int smeared = (luma * 3 + this.previousLuma) >> 2;
      this.previousLuma = smeared;
      final int lifted = Math.min(1020, ((smeared * 15) >> 4) + 48);

      this.luma[x] = lifted;
      this.chromaU[x] = this.previousU;
      this.chromaV[x] = this.previousV + vError;
      return compositeToRgb(lifted, this.chromaU[x], this.chromaV[x]);
    }

    private int gapPixel(final int x, final int width) {
      final int left = x == 0 ? this.luma[0] : this.luma[x - 1];
      final int right = x == width - 1 ? this.luma[x] : this.luma[x + 1];
      final int spot = (left + (this.luma[x] << 1) + right) >> 2;
      return compositeToRgb((spot * 5) >> 3, this.chromaU[x], this.chromaV[x]);
    }
  }
}
