package com.igormaznitsa.zxpoly.components.video.tvfilters;

import static java.lang.Math.max;
import static java.lang.Math.sqrt;

final class PalHeadroom {

  static final int UNIT = 256;
  static final int KEEP = 192;

  private PalHeadroom() {
  }

  static int chromaScale(final int luma, final int u, final int v, final int fullScale) {
    if ((u == 0 && v == 0) || fullScale <= 0) {
      return UNIT;
    }

    final int room = Math.clamp(luma, 0, max(fullScale - luma, 0));
    final double amplitude = sqrt((double) u * u + (double) v * v);
    if (amplitude <= room) {
      return UNIT;
    }
    return Math.clamp((int) (room * (double) UNIT / amplitude), KEEP, UNIT);
  }
}
