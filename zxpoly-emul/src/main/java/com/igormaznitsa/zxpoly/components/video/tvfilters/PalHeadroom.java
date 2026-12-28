package com.igormaznitsa.zxpoly.components.video.tvfilters;

import static java.lang.Math.max;
import static java.lang.Math.sqrt;

final class PalHeadroom {

  static final int UNIT = 256;
  static final int KEEP = 192;

  private PalHeadroom() {
  }

  static int chromaScale(final int luma, final int u, final int v, final int fullScale) {
    if (fullScale <= 0) {
      return UNIT;
    }

    final int room = Math.clamp(luma, 0, max(fullScale - luma, 0));
    final int energy = u * u + v * v;
    if (energy <= room * room) {
      return UNIT;
    }
    if (isBeyondPullback(energy, room)) {
      return KEEP;
    }
    return Math.clamp((int) (room * (double) UNIT / sqrt(energy)), KEEP, UNIT);
  }

  private static boolean isBeyondPullback(final int energy, final int room) {
    return (long) energy * KEEP * KEEP >= (long) room * room * UNIT * UNIT;
  }
}
