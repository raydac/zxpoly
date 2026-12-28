package com.igormaznitsa.zxpoly.components.video.tvfilters;

public class TvFilterAmberCrt extends AbstractMonochromeOldTvFilter {

  private static final TvFilterAmberCrt INSTANCE = new TvFilterAmberCrt();
  private static final int PEAK_PHOSPHOR = 0xFFB000;

  private TvFilterAmberCrt() {
    super();
  }

  public static TvFilterAmberCrt getInstance() {
    return INSTANCE;
  }

  @Override
  protected int getPeakPhosphor() {
    return PEAK_PHOSPHOR;
  }

}
