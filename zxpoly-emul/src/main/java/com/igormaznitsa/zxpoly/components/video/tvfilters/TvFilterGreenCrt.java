package com.igormaznitsa.zxpoly.components.video.tvfilters;

public class TvFilterGreenCrt extends AbstractMonochromeOldTvFilter {

  private static final TvFilterGreenCrt INSTANCE = new TvFilterGreenCrt();
  private static final int PEAK_PHOSPHOR = 0x00FF00;

  private TvFilterGreenCrt() {
    super();
  }

  public static TvFilterGreenCrt getInstance() {
    return INSTANCE;
  }

  @Override
  protected int getPeakPhosphor() {
    return PEAK_PHOSPHOR;
  }

}
