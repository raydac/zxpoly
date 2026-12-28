package com.igormaznitsa.zxpoly.components.video;

final class CrtScanAlign {

  static final int ROWS_PER_SCAN_GAP_LINE = 2;

  private CrtScanAlign() {
  }

  static double scaleY(final int paperHeight) {
    return paperHeight / (double) VideoController.SCREEN_HEIGHT;
  }

  static double borderOriginY(
      final int paperY,
      final int paperHeight,
      final int firstPaperLine
  ) {
    return paperY - firstPaperLine * ROWS_PER_SCAN_GAP_LINE * scaleY(paperHeight);
  }

  static int borderSourceRow(
      final int screenY,
      final int paperY,
      final int paperHeight,
      final int firstPaperLine,
      final int borderSourceHeight
  ) {
    if (paperHeight <= 0 || borderSourceHeight <= 0) {
      return 0;
    }

    final int source = firstPaperLine * ROWS_PER_SCAN_GAP_LINE
        + paperSourceRow(screenY - paperY, paperHeight);
    return Math.clamp(source, 0, borderSourceHeight - 1);
  }

  private static int paperSourceRow(final int paperOffsetY, final int paperHeight) {
    return (int) Math.ceil((paperOffsetY + 0.5) / scaleY(paperHeight)) - 1;
  }
}
