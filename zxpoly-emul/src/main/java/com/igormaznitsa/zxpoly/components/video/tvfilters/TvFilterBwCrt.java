package com.igormaznitsa.zxpoly.components.video.tvfilters;

import java.awt.Color;
import java.util.stream.IntStream;

public class TvFilterBwCrt extends TvFilterOldTv {

  private static final TvFilterBwCrt INSTANCE = new TvFilterBwCrt();
  private static final int COOL_WHITE_RED = 248;
  private static final int COOL_WHITE_GREEN = 252;

  private TvFilterBwCrt() {
  }

  public static TvFilterBwCrt getInstance() {
    return INSTANCE;
  }

  private static int coolWhite(final int neutral) {
    return ((((neutral * COOL_WHITE_RED) >> 8) << 16)
        | (((neutral * COOL_WHITE_GREEN) >> 8) << 8)
        | neutral);
  }

  @Override
  public boolean isGifCompatible() {
    return true;
  }

  @Override
  public int[] makePalette() {
    return IntStream.range(0, 256).map(TvFilterBwCrt::coolWhite).toArray();
  }

  @Override
  public Color applyBorderColor(final Color borderColor) {
    final int rgb = borderColor.getRGB();
    return new Color(coolWhite(settledNeutral(
        (rgb >> 16) & 0xFF,
        (rgb >> 8) & 0xFF,
        rgb & 0xFF)));
  }

  @Override
  protected int beamColor(final int lifted, final int chromaU, final int chromaV) {
    return coolWhite(neutralFromLifted(lifted));
  }

  @Override
  protected int gapColor(final int spot, final int chromaU, final int chromaV) {
    return coolWhite(neutralFromLifted(CrtScanGap.scale(spot, spot, CrtScanGap.COLOR_FULL)));
  }
}
