package com.igormaznitsa.zxpoly.components.video.tvfilters;

import java.awt.Color;
import java.util.Arrays;

public class TvFilterOldTv implements TvFilter {

  private static final int PHASE_STEP = 81;
  private static final int RED_BLUE = 0xFF00FF;
  private static final int GREEN = 0x00FF00;
  private static final int ALPHA = 0xFF000000;
  private static final int[] SIN = sinTable();
  private static final int[] GAP_REACH = CrtScanGap.reachByBeam(CrtScanGap.COLOR_FULL);
  private static final TvFilterOldTv INSTANCE = new TvFilterOldTv();

  TvFilterOldTv() {

  }

  private static int[] sinTable() {
    final int[] table = new int[256];
    for (int i = 0; i < 256; i++) {
      table[i] = (int) Math.round(Math.sin(i * Math.PI / 128.0) * 256.0);
    }
    return table;
  }

  private static int rgb2y(final int rgb) {
    return (2449 * ((rgb >>> 16) & 0xFF) + 4809 * ((rgb >>> 8) & 0xFF) + 934 * (rgb & 0xFF) + 1024)
        >> 11;
  }

  private static int rgb2u(final int rgb) {
    return (4096 * (rgb & 0xFF) - 1383 * ((rgb >>> 16) & 0xFF) - 2713 * ((rgb >>> 8) & 0xFF) + 1024)
        >> 11;
  }

  private static int rgb2v(final int rgb) {
    return (4096 * ((rgb >>> 16) & 0xFF) - 3430 * ((rgb >>> 8) & 0xFF) - 666 * (rgb & 0xFF) + 1024)
        >> 11;
  }

  private static int compositeToRgb(final int y, final int u, final int v) {
    return (clampChannel((8192 * y + 11485 * v + 16384) >> 15) << 16)
        | (clampChannel((8192 * y - 2819 * u - 5850 * v + 16384) >> 15) << 8)
        | clampChannel((8192 * y + 14516 * u + 16384) >> 15);
  }

  private static int clampChannel(final int value) {
    return Math.clamp(value, 0, 255);
  }

  static int neutralFromLifted(final int lifted) {
    return clampChannel((8192 * lifted + 16384) >> 15);
  }

  static int settledNeutral(final int rgb) {
    return neutralFromLifted(liftBlackLevel(rgb2y(rgb)));
  }

  private static int liftBlackLevel(final int smeared) {
    return Math.min(CrtScanGap.COLOR_FULL, ((smeared * 15) >> 4) + 48);
  }

  static int dimInGap(final int sample, final int spot) {
    return CrtScanGap.dim(sample, GAP_REACH[spot]);
  }

  public static TvFilterOldTv getInstance() {
    return INSTANCE;
  }

  private static SettledBeam settledBeam(final int rgb) {
    final int lifted = liftBlackLevel(rgb2y(rgb));
    final int chromaU = rgb2u(rgb);
    final int chromaV = rgb2v(rgb);
    final int scale = PalHeadroom.chromaScale(lifted, chromaU, chromaV, CrtScanGap.COLOR_FULL);
    return new SettledBeam(lifted, (chromaU * scale) >> 8, (chromaV * scale) >> 8);
  }

  private static void softenRow(final int[] argb, final int row) {
    final int last = row + RASTER_WIDTH_ARGB_INT - 1;
    int previous = argb[row];
    for (int x = row; x <= last; x++) {
      final int current = argb[x];
      final int next = x == last ? current : argb[x + 1];
      argb[x] = (current & ALPHA) | soften(current, previous, next);
      previous = current;
    }
  }

  private static int soften(final int center, final int left, final int right) {
    final int redBlue =
        (left & RED_BLUE) + ((center & RED_BLUE) << 1) + (right & RED_BLUE);
    final int green = (left & GREEN) + ((center & GREEN) << 1) + (right & GREEN);
    return ((redBlue >>> 2) & RED_BLUE) | ((green >>> 2) & GREEN);
  }

  @Override
  public Color applyBorderColor(final Color borderColor) {
    final SettledBeam beam = settledBeam(borderColor.getRGB());
    return new Color(this.beamColor(beam.lifted(), beam.chromaU(), beam.chromaV()));
  }

  @Override
  public Color applyBorderGapColor(final Color borderColor) {
    final SettledBeam beam = settledBeam(borderColor.getRGB());
    return new Color(this.gapColor(beam.lifted(), beam.chromaU(), beam.chromaV()));
  }

  @Override
  public boolean hasBorderScanGap() {
    return true;
  }

  protected boolean isColorDecoded() {
    return true;
  }

  protected int beamColor(final int lifted, final int chromaU, final int chromaV) {
    return compositeToRgb(lifted, chromaU, chromaV);
  }

  protected int gapColor(final int spot, final int chromaU, final int chromaV) {
    return compositeToRgb(
        dimInGap(spot, spot),
        dimInGap(chromaU, spot),
        dimInGap(chromaV, spot));
  }

  @Override
  public void apply(final int[] argb512x384, final int argbBorderColor) {
    final Beam beam = new Beam(this, argbBorderColor);
    // Two rows are one PAL line. The odd row is the dark gap between beams.
    for (int zxLine = 0; zxLine < RASTER_HEIGHT / 2; zxLine++) {
      final int beamRow = zxLine * 2 * RASTER_WIDTH_ARGB_INT;
      if (this.isColorDecoded()) {
        beam.paintColorLine(argb512x384, beamRow, zxLine);
      } else {
        beam.paintLumaLine(argb512x384, beamRow);
      }
      beam.paintGap(argb512x384, beamRow + RASTER_WIDTH_ARGB_INT);
    }
  }

  private record SettledBeam(int lifted, int chromaU, int chromaV) {
  }

  private static final class Beam {
    private final TvFilterOldTv tone;
    private final int[] luma = new int[RASTER_WIDTH_ARGB_INT];
    private final int[] chromaU = new int[RASTER_WIDTH_ARGB_INT];
    private final int[] chromaV = new int[RASTER_WIDTH_ARGB_INT];
    private final int[] delayU = new int[RASTER_WIDTH_ARGB_INT];
    private final int[] delayV = new int[RASTER_WIDTH_ARGB_INT];
    private final int borderY;
    private final int borderU;
    private final int borderV;

    private Beam(final TvFilterOldTv tone, final int argbBorder) {
      this.tone = tone;
      this.borderY = rgb2y(argbBorder);
      this.borderU = rgb2u(argbBorder);
      this.borderV = rgb2v(argbBorder);
      Arrays.fill(this.delayU, this.borderU);
      Arrays.fill(this.delayV, this.borderV);
    }

    private void paintColorLine(final int[] argb, final int row, final int zxLine) {
      final boolean evenLine = (zxLine & 1) == 0;
      final int phaseV = evenLine ? 0 : 128;
      int phase = (zxLine * 48) & 255;
      int previousLuma = this.borderY;
      int previousU = this.borderU;
      int previousV = this.borderV;

      int source = argb[row];
      int sourceY = rgb2y(source);
      int sourceU = rgb2u(source);
      int sourceV = rgb2v(source);

      for (int x = 0; x < RASTER_WIDTH_ARGB_INT; x++) {
        final int pixel = argb[row + x];
        if (pixel != source) {
          source = pixel;
          sourceY = rgb2y(pixel);
          sourceU = rgb2u(pixel);
          sourceV = rgb2v(pixel);
        }

        final int high = sourceY - previousLuma;
        final int u = sourceU + ((high * SIN[(phase + 64) & 255]) >> 10);
        final int v = sourceV + ((high * SIN[(phase + phaseV) & 255]) >> 10);
        phase = (phase + PHASE_STEP) & 255;

        final int vError = (evenLine ? v - previousV : previousV - v) >> 1;
        // Chroma trails about four ZX pixels, PAL then averages this line with the one above.
        previousU = (previousU * 7 + u) >> 3;
        previousV = (previousV * 7 + v) >> 3;
        final int echoedU = (previousU + this.delayU[x]) >> 1;
        final int echoedV = (previousV + vError + this.delayV[x]) >> 1;
        this.delayU[x] = previousU;
        this.delayV[x] = previousV;

        previousLuma = (sourceY * 3 + previousLuma) >> 2;
        final int lifted = liftBlackLevel(previousLuma);
        final int scale =
            PalHeadroom.chromaScale(lifted, echoedU, echoedV, CrtScanGap.COLOR_FULL);
        this.luma[x] = lifted;
        this.chromaU[x] = (echoedU * scale) >> 8;
        this.chromaV[x] = (echoedV * scale) >> 8;
        argb[row + x] = (pixel & ALPHA)
            | this.tone.beamColor(lifted, this.chromaU[x], this.chromaV[x]);
      }
      softenRow(argb, row);
    }

    private void paintLumaLine(final int[] argb, final int row) {
      int previousLuma = this.borderY;
      int source = argb[row];
      int sourceY = rgb2y(source);
      for (int x = 0; x < RASTER_WIDTH_ARGB_INT; x++) {
        final int pixel = argb[row + x];
        if (pixel != source) {
          source = pixel;
          sourceY = rgb2y(pixel);
        }

        previousLuma = (sourceY * 3 + previousLuma) >> 2;
        this.luma[x] = liftBlackLevel(previousLuma);
        argb[row + x] = (pixel & ALPHA) | this.tone.beamColor(this.luma[x], 0, 0);
      }
      softenRow(argb, row);
    }

    private void paintGap(final int[] argb, final int row) {
      final int last = RASTER_WIDTH_ARGB_INT - 1;
      int left = this.luma[0];
      for (int x = 0; x <= last; x++) {
        final int center = this.luma[x];
        final int right = x == last ? center : this.luma[x + 1];
        final int spot = (left + (center << 1) + right) >> 2;
        argb[row + x] = (argb[row + x] & ALPHA)
            | this.tone.gapColor(spot, this.chromaU[x], this.chromaV[x]);
        left = center;
      }
      softenRow(argb, row);
    }
  }
}
