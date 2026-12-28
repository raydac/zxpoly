package com.igormaznitsa.zxpoly.components.video;

final class CrtScanAlign {

  static final int ROWS_PER_SCAN_GAP_LINE = 2;

  private CrtScanAlign() {
  }

  static int sourceRow(final int dest, final int destSize, final int sourceSize) {
    if (destSize <= 0 || sourceSize <= 0) {
      return 0;
    }
    return Math.clamp(Math.floorDiv(dest * sourceSize, destSize), 0, sourceSize - 1);
  }

  static int borderSourceRow(
      final int screenY,
      final int paperY,
      final int paperHeight,
      final int firstPaperLine,
      final int borderSourceHeight
  ) {
    final int paperSource = paperHeight <= 0
        ? 0
        : Math.floorDiv((screenY - paperY) * VideoController.SCREEN_HEIGHT, paperHeight);
    return Math.clamp(
        firstPaperLine * ROWS_PER_SCAN_GAP_LINE + paperSource,
        0,
        Math.max(0, borderSourceHeight - 1));
  }

  static void stretchRows(
      final int[] source,
      final int width,
      final int sourceHeight,
      final int[] dest,
      final int destHeight
  ) {
    for (int destY = 0; destY < destHeight; destY++) {
      System.arraycopy(
          source,
          sourceRow(destY, destHeight, sourceHeight) * width,
          dest,
          destY * width,
          width);
    }
  }

  static void copyLockedBorderRows(
      final int[] source,
      final int width,
      final int sourceHeight,
      final int[] dest,
      final int destTop,
      final int destHeight,
      final int paperY,
      final int paperHeight,
      final int firstPaperLine
  ) {
    for (int row = 0; row < destHeight; row++) {
      System.arraycopy(
          source,
          borderSourceRow(destTop + row, paperY, paperHeight, firstPaperLine, sourceHeight) * width,
          dest,
          row * width,
          width);
    }
  }
}
