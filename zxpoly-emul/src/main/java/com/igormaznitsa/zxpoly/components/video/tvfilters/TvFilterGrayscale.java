package com.igormaznitsa.zxpoly.components.video.tvfilters;

import java.awt.Color;

public final class TvFilterGrayscale implements TvFilter {

  private static final TvFilterGrayscale INSTANCE = new TvFilterGrayscale();

  private TvFilterGrayscale() {
  }

  public static TvFilterGrayscale getInstance() {
    return INSTANCE;
  }

  private static int grayOf(final int argb) {
    final int y = Math.min(
        Math.round(((argb >>> 16) & 0xFF) * 0.4047f
            + ((argb >>> 8) & 0xFF) * 0.5913f
            + (argb & 0xFF) * 0.2537f),
        255);
    return (argb & 0xFF000000) | (y << 16) | (y << 8) | y;
  }

  @Override
  public void apply(final int[] argb512x384, final int argbBorderColor) {
    int source = argb512x384[0];
    int gray = grayOf(source);
    for (int i = 0; i < argb512x384.length; i++) {
      final int pixel = argb512x384[i];
      if (pixel != source) {
        source = pixel;
        gray = grayOf(pixel);
      }
      argb512x384[i] = gray;
    }
  }

  @Override
  public Color applyBorderColor(final Color borderColor) {
    return new Color(grayOf(borderColor.getRGB()));
  }

  @Override
  public int[] makePalette() {
    final int[] palette = new int[256];
    for (int y = 0; y < 256; y++) {
      palette[y] = (y << 16) | (y << 8) | y;
    }
    return palette;
  }

  @Override
  public boolean isGifCompatible() {
    return true;
  }
}
