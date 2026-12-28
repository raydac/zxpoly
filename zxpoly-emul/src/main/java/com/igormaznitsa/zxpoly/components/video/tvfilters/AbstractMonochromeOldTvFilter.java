package com.igormaznitsa.zxpoly.components.video.tvfilters;

import java.awt.Color;
import java.util.stream.IntStream;

public abstract class AbstractMonochromeOldTvFilter implements TvFilter {

  private static final int BLACK_LEVEL = 0x18;
  private static final int ALPHA = 0xFF000000;

  private final int[] beamRgb;
  private final int[] gapRgb;

  AbstractMonochromeOldTvFilter(final int peakPhosphor) {
    this.beamRgb = IntStream.range(0, 256)
        .map(luma -> scalePhosphor(peakPhosphor, liftBlack(luma)))
        .toArray();
    this.gapRgb = IntStream.range(0, 256)
        .map(luma -> this.beamRgb[CrtScanGap.scale(luma, luma, CrtScanGap.PHOSPHOR_FULL)])
        .toArray();
  }

  private static int rgb2y(final int rgb) {
    return (77 * ((rgb >>> 16) & 0xFF) + 150 * ((rgb >>> 8) & 0xFF) + 29 * (rgb & 0xFF) + 128) >> 8;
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

  @Override
  public int[] makePalette() {
    return this.beamRgb.clone();
  }

  @Override
  public boolean isGifCompatible() {
    return true;
  }

  @Override
  public boolean hasBorderScanGap() {
    return true;
  }

  @Override
  public Color applyBorderColor(final Color borderColor) {
    return new Color(this.beamRgb[rgb2y(borderColor.getRGB())]);
  }

  @Override
  public Color applyBorderGapColor(final Color borderColor) {
    return new Color(this.gapRgb[rgb2y(borderColor.getRGB())]);
  }

  @Override
  public final void apply(final int[] argb512x384, final int argbBorderColor) {
    final int borderLuma = rgb2y(argbBorderColor);
    final int[] beam = new int[RASTER_WIDTH_ARGB_INT];
    for (int row = 0; row < argb512x384.length; row += RASTER_WIDTH_ARGB_INT * 2) {
      this.paintBeam(argb512x384, row, borderLuma, beam);
      this.paintGap(argb512x384, row + RASTER_WIDTH_ARGB_INT, beam);
    }
  }

  private void paintBeam(
      final int[] argb,
      final int row,
      final int borderLuma,
      final int[] beam
  ) {
    int smeared = borderLuma;
    int source = argb[row];
    int sourceLuma = rgb2y(source);
    for (int x = 0; x < RASTER_WIDTH_ARGB_INT; x++) {
      final int pixel = argb[row + x];
      if (pixel != source) {
        source = pixel;
        sourceLuma = rgb2y(pixel);
      }
      smeared = (sourceLuma * 3 + smeared) >> 2;
      beam[x] = smeared;
      argb[row + x] = (pixel & ALPHA) | this.beamRgb[smeared];
    }
  }

  private void paintGap(final int[] argb, final int row, final int[] beam) {
    final int last = RASTER_WIDTH_ARGB_INT - 1;
    int left = beam[0];
    for (int x = 0; x <= last; x++) {
      final int center = beam[x];
      final int right = x == last ? center : beam[x + 1];
      argb[row + x] =
          (argb[row + x] & ALPHA) | this.gapRgb[(left + (center << 1) + right) >> 2];
      left = center;
    }
  }
}
