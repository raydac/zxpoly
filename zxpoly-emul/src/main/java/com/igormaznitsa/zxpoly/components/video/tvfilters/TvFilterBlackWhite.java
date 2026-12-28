package com.igormaznitsa.zxpoly.components.video.tvfilters;

import java.awt.Color;

public final class TvFilterBlackWhite implements TvFilter {

  private static final int[][] MATRIX = {
      {0, 48, 12, 60, 3, 51, 15, 63},
      {32, 16, 44, 28, 35, 19, 47, 31},
      {8, 56, 4, 52, 11, 59, 7, 55},
      {40, 24, 36, 20, 43, 27, 39, 23},
      {2, 50, 14, 62, 1, 49, 13, 61},
      {34, 18, 46, 30, 33, 17, 45, 29},
      {10, 58, 6, 54, 9, 57, 5, 53},
      {42, 26, 38, 22, 41, 25, 37, 21}
  };

  private static final int HALF_LEVEL = 32;
  private static final TvFilterBlackWhite INSTANCE = new TvFilterBlackWhite();

  public static TvFilterBlackWhite getInstance() {
    return INSTANCE;
  }

  private static int toBitPair(final int color) {
    if (color < 64) {
      return 0;
    }
    if (color < 128) {
      return 1;
    }
    if (color < 192) {
      return 2;
    }
    return 3;
  }

  private static int getLevel64(final int argb) {
    final int r = (argb >> 16) & 0xFF;
    final int g = (argb >> 8) & 0xFF;
    final int b = argb & 0xFF;
    final int bits = (toBitPair(g) << 4) | (toBitPair(r) << 2) | toBitPair(b);
    return bits == 63 ? 64 : bits;
  }

  @Override
  public Color applyBorderColor(final Color borderColor) {
    return getLevel64(borderColor.getRGB()) < HALF_LEVEL ? Color.BLACK : Color.WHITE;
  }

  @Override
  public void apply(final int[] argb512x384, final int argbBorderColor) {
    int source = argb512x384[0];
    int level = getLevel64(source);
    for (int i = 0; i < argb512x384.length; i++) {
      final int pixel = argb512x384[i];
      if (pixel != source) {
        source = pixel;
        level = getLevel64(pixel);
      }
      final int threshold = MATRIX[i & 7][(i / RASTER_WIDTH_ARGB_INT) & 7];
      argb512x384[i] = threshold < level ? 0xFFFFFFFF : 0xFF000000;
    }
  }

  @Override
  public int[] makePalette() {
    return new int[] {0, 0xFFFFFF};
  }

  @Override
  public boolean isGifCompatible() {
    return true;
  }
}
