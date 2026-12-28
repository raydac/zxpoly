package com.igormaznitsa.zxpoly.components.video.tvfilters;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Rectangle;

public interface TvFilter {
  int RASTER_WIDTH_ARGB_INT = 512;
  int RASTER_HEIGHT = 384;

  default int[] makePalette() {
    return null;
  }

  default Color applyBorderColor(final Color borderColor) {
    return borderColor;
  }

  default Color applyBorderGapColor(final Color borderColor) {
    return applyBorderColor(borderColor);
  }

  default boolean hasBorderScanGap() {
    return false;
  }

  /**
   * Filters the raster in place. Implementations keep no state between calls, so the screen and a
   * recording may be filtered at the same time.
   *
   * @param argb512x384     pixels to be changed
   * @param argbBorderColor border colour next to the picture
   */
  default void apply(final int[] argb512x384, final int argbBorderColor) {
  }

  default void apply(
      final Graphics2D gfx,
      final Rectangle imageArea,
      final float zoom
  ) {

  }

  default boolean isGifCompatible() {
    return false;
  }

}
