package com.igormaznitsa.zxpoly.components.video.tvfilters;

import static java.lang.Math.min;

import java.util.stream.IntStream;

final class CrtScanGap {

  static final int COLOR_FULL = 1020;
  static final int PHOSPHOR_FULL = 255;

  // Soft groove, as on a television seen from the chair: 0.62 + 0.55t - 0.21t^2.
  private static final int REACH_FLOOR = 635;
  private static final int REACH_LINEAR = 563;
  private static final int REACH_SQUARE = 215;
  private static final int REACH_UNIT = 1024;

  private CrtScanGap() {
  }

  static int scale(final int sample, final int beam, final int fullScale) {
    return dim(sample, reach(beam, fullScale));
  }

  static int dim(final int sample, final int reach) {
    return sample * reach / REACH_UNIT;
  }

  static int[] reachByBeam(final int fullScale) {
    return IntStream.rangeClosed(0, fullScale).map(beam -> reach(beam, fullScale)).toArray();
  }

  private static int reach(final int beam, final int fullScale) {
    if (beam <= 0 || fullScale <= 0) {
      return 0;
    }

    final long span = fullScale;
    final long unit = min(beam, fullScale);
    final long reach = REACH_FLOOR
        + (REACH_LINEAR * unit) / span
        - (REACH_SQUARE * unit * unit) / (span * span);
    return Math.clamp(reach, 0, REACH_UNIT);
  }
}
