package com.igormaznitsa.zxpoly.components.video.tvfilters;

public class TvFilterAmberCrt extends AbstractMonochromeOldTvFilter {

  private static final TvFilterAmberCrt INSTANCE = new TvFilterAmberCrt();
  private static final int PEAK_PHOSPHOR = 0xFFB000;

  private TvFilterAmberCrt() {
    super(PEAK_PHOSPHOR);
  }

  public static TvFilterAmberCrt getInstance() {
    return INSTANCE;
  }
}
