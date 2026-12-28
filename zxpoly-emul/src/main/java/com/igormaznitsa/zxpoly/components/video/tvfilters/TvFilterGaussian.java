package com.igormaznitsa.zxpoly.components.video.tvfilters;

public class TvFilterGaussian implements TvFilter {
  private static final TvFilterGaussian INSTANCE = new TvFilterGaussian();
  private static final int RED_BLUE = 0xFF00FF;

  private TvFilterGaussian() {

  }

  public static TvFilterGaussian getInstance() {
    return INSTANCE;
  }

  private static int columnRedBlue(final int above, final int center, final int below) {
    return (above & RED_BLUE) + ((center & RED_BLUE) << 1) + (below & RED_BLUE);
  }

  private static int columnGreen(final int above, final int center, final int below) {
    return ((above >>> 8) & 0xFF) + (((center >>> 8) & 0xFF) << 1) + ((below >>> 8) & 0xFF);
  }

  private static void blurRow(
      final int[] argb,
      final int row,
      final int[] above,
      final int[] center
  ) {
    final int below = row + RASTER_WIDTH_ARGB_INT;
    int leftRedBlue = columnRedBlue(above[0], center[0], argb[below]);
    int leftGreen = columnGreen(above[0], center[0], argb[below]);
    int redBlue = columnRedBlue(above[1], center[1], argb[below + 1]);
    int green = columnGreen(above[1], center[1], argb[below + 1]);

    for (int x = 1; x < RASTER_WIDTH_ARGB_INT - 1; x++) {
      final int rightRedBlue = columnRedBlue(above[x + 1], center[x + 1], argb[below + x + 1]);
      final int rightGreen = columnGreen(above[x + 1], center[x + 1], argb[below + x + 1]);
      argb[row + x] = 0xFF000000
          | (((leftRedBlue + (redBlue << 1) + rightRedBlue) >>> 4) & RED_BLUE)
          | (((leftGreen + (green << 1) + rightGreen) >>> 4) << 8);

      leftRedBlue = redBlue;
      leftGreen = green;
      redBlue = rightRedBlue;
      green = rightGreen;
    }
  }

  @Override
  public void apply(final int[] argb512x384, final int argbBorderColor) {
    int[] above = new int[RASTER_WIDTH_ARGB_INT];
    int[] center = new int[RASTER_WIDTH_ARGB_INT];
    System.arraycopy(argb512x384, 0, center, 0, RASTER_WIDTH_ARGB_INT);

    for (int y = 1; y < RASTER_HEIGHT - 1; y++) {
      final int row = y * RASTER_WIDTH_ARGB_INT;
      final int[] released = above;
      above = center;
      center = released;
      System.arraycopy(argb512x384, row, center, 0, RASTER_WIDTH_ARGB_INT);
      blurRow(argb512x384, row, above, center);
    }
  }
}
