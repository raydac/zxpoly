package com.igormaznitsa.zxpoly.components.video;

final class BorderSideFade {

  private static final int BLACK = 0xFF000000;
  private static final int MIN_BAND = 32;
  private static final int BAND_AT_ZOOM_1 = 64;
  private static final int FULL_WEIGHT = 256;

  private BorderSideFade() {
  }

  static int bandWidth(final int leftover, final float zoom) {
    if (leftover <= 0) {
      return 0;
    }
    return Math.min(leftover, preferredBand(zoom));
  }

  static int preferredBand(final float zoom) {
    return Math.max(MIN_BAND, Math.round(BAND_AT_ZOOM_1 * Math.max(1.0f, zoom)));
  }

  static int towardBlack(final int rgb, final int distanceFromCrt, final int fadeWidth) {
    return blend(rgb, fadeWeight(distanceFromCrt, fadeWidth));
  }

  static void fillStrip(
      final int[] dest,
      final int destWidth,
      final int destHeight,
      final int[] edgeRgbByRow,
      final boolean edgeOnLeft
  ) {
    fillStrip(dest, destWidth, destHeight, edgeRgbByRow, fadeWeights(destWidth, edgeOnLeft));
  }

  static void fillStrip(
      final int[] dest,
      final int destWidth,
      final int destHeight,
      final int[] edgeRgbByRow,
      final int[] weights
  ) {
    if (isSolidEdge(edgeRgbByRow, destHeight)) {
      fillRow(dest, 0, destWidth, edgeRgbByRow[0], weights);
      copySolidRows(dest, destWidth, destHeight);
      return;
    }

    for (int y = 0; y < destHeight; y++) {
      fillRow(dest, y * destWidth, destWidth, edgeRgbByRow[y], weights);
    }
  }

  static void fillWeights(final int[] weights, final int fadeWidth, final boolean edgeOnLeft) {
    for (int x = 0; x < fadeWidth; x++) {
      weights[x] = fadeWeight(edgeOnLeft ? x : fadeWidth - 1 - x, fadeWidth);
    }
  }

  static boolean sameEdge(final int[] left, final int[] right, final int length) {
    for (int i = 0; i < length; i++) {
      if (left[i] != right[i]) {
        return false;
      }
    }
    return true;
  }

  static int fadeWeight(final int distanceFromCrt, final int fadeWidth) {
    if (fadeWidth <= 0 || distanceFromCrt >= fadeWidth) {
      return 0;
    }
    if (distanceFromCrt <= 0) {
      return FULL_WEIGHT;
    }

    final int remain = ((fadeWidth - distanceFromCrt) * FULL_WEIGHT) / fadeWidth;
    final int squared = (remain * remain) >> 8;
    return Math.clamp((squared * ((3 * FULL_WEIGHT) - (remain << 1))) >> 8, 0, FULL_WEIGHT);
  }

  private static int[] fadeWeights(final int fadeWidth, final boolean edgeOnLeft) {
    final int[] weights = new int[fadeWidth];
    fillWeights(weights, fadeWidth, edgeOnLeft);
    return weights;
  }

  private static boolean isSolidEdge(final int[] edgeRgbByRow, final int destHeight) {
    final int first = edgeRgbByRow[0];
    for (int y = 1; y < destHeight; y++) {
      if (edgeRgbByRow[y] != first) {
        return false;
      }
    }
    return true;
  }

  private static void fillRow(
      final int[] dest,
      final int row,
      final int destWidth,
      final int edgeRgb,
      final int[] weights
  ) {
    for (int x = 0; x < destWidth; x++) {
      dest[row + x] = blend(edgeRgb, weights[x]);
    }
  }

  private static void copySolidRows(final int[] dest, final int destWidth, final int destHeight) {
    for (int y = 1; y < destHeight; y++) {
      System.arraycopy(dest, 0, dest, y * destWidth, destWidth);
    }
  }

  private static int blend(final int rgb, final int weight) {
    if (weight >= FULL_WEIGHT) {
      return rgb | BLACK;
    }
    if (weight <= 0) {
      return BLACK;
    }
    return BLACK
        | ((((rgb >> 16) & 0xFF) * weight) >> 8) << 16
        | ((((rgb >> 8) & 0xFF) * weight) >> 8) << 8
        | (((rgb & 0xFF) * weight) >> 8);
  }
}
