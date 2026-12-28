package com.igormaznitsa.zxpoly.components.video.tvfilters;

import static com.igormaznitsa.zxpoly.components.video.tvfilters.TvFilter.RASTER_HEIGHT;
import static com.igormaznitsa.zxpoly.components.video.tvfilters.TvFilter.RASTER_WIDTH_ARGB_INT;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import com.igormaznitsa.zxpoly.components.video.VideoController;
import java.awt.Color;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import org.junit.Test;

public class TvFilterPictureTest {

  private static final int CENTER = 100 * RASTER_WIDTH_ARGB_INT + RASTER_WIDTH_ARGB_INT / 2;
  private static final int[] KERNEL = {1, 2, 1, 2, 4, 2, 1, 2, 1};

  private static int[] filledWith(final int argb) {
    final int[] raster = new int[RASTER_WIDTH_ARGB_INT * RASTER_HEIGHT];
    Arrays.fill(raster, argb);
    return raster;
  }

  private static int[] noise() {
    final Random random = new Random(9L);
    return random.ints((long) RASTER_WIDTH_ARGB_INT * RASTER_HEIGHT)
        .map(rgb -> rgb | 0xFF000000)
        .toArray();
  }

  private static int blurredChannel(final int[] source, final int x, final int y, final int shift) {
    int sum = 0;
    for (int i = 0; i < KERNEL.length; i++) {
      final int neighbour = (y + i / 3 - 1) * RASTER_WIDTH_ARGB_INT + x + i % 3 - 1;
      sum += ((source[neighbour] >>> shift) & 0xFF) * KERNEL[i];
    }
    return (sum / 16) << shift;
  }

  @Test
  public void testBorderMatchesThePaperOfTheSameColour() {
    final List<TvFilter> filters = List.of(
        TvFilterGrayscale.getInstance(),
        TvFilterAmberCrt.getInstance(),
        TvFilterGreenCrt.getInstance(),
        TvFilterBwCrt.getInstance(),
        TvFilterOldTv.getInstance());
    final int ulaPlusDarkRed = 0xFF240000;

    for (final TvFilter filter : filters) {
      for (int i = 0; i < 9; i++) {
        final int argb = i == 8 ? ulaPlusDarkRed : VideoController.PALETTE_ZXPOLY[i];
        final int[] paper = filledWith(argb);
        filter.apply(paper, argb);
        final String label = "%s %08X".formatted(filter.getClass().getSimpleName(), argb);
        assertEquals(
            label,
            filter.applyBorderColor(new Color(argb)).getRGB(),
            paper[CENTER] | 0xFF000000);
        if (filter.hasBorderScanGap()) {
          assertEquals(
              label + " gap",
              filter.applyBorderGapColor(new Color(argb)).getRGB(),
              paper[CENTER + RASTER_WIDTH_ARGB_INT] | 0xFF000000);
        }
      }
    }
  }

  @Test
  public void testBlackAndWhiteBorderFollowsTheDitheredPaper() {
    final TvFilter filter = TvFilterBlackWhite.getInstance();
    for (int i = 0; i < 8; i++) {
      final int argb = VideoController.PALETTE_ZXPOLY[i];
      final int[] paper = filledWith(argb);
      filter.apply(paper, argb);

      final long white = Arrays.stream(paper).filter(rgb -> rgb == 0xFFFFFFFF).count();
      assertEquals(
          "colour " + i,
          white * 2 >= paper.length ? Color.WHITE : Color.BLACK,
          filter.applyBorderColor(new Color(argb)));
    }
  }

  @Test
  public void testGaussianBlurKeepsTheOuterPixels() {
    final int[] source = noise();
    final int[] blurred = source.clone();
    TvFilterGaussian.getInstance().apply(blurred, 0);

    final int[] expected = source.clone();
    for (int y = 1; y < RASTER_HEIGHT - 1; y++) {
      for (int x = 1; x < RASTER_WIDTH_ARGB_INT - 1; x++) {
        expected[y * RASTER_WIDTH_ARGB_INT + x] = 0xFF000000
            | blurredChannel(source, x, y, 16)
            | blurredChannel(source, x, y, 8)
            | blurredChannel(source, x, y, 0);
      }
    }
    assertArrayEquals(expected, blurred);
  }

  @Test
  public void testFiltersKeepNoStateBetweenPictures() {
    for (final TvFilterChain chain : TvFilterChain.values()) {
      for (final TvFilter filter : chain.getFilterChain()) {
        final int[] first = noise();
        filter.apply(first, 0xFF0000BE);
        filter.apply(filledWith(0xFFFFFFFF), 0xFFBE0000);
        final int[] second = noise();
        filter.apply(second, 0xFF0000BE);
        assertArrayEquals(chain.getText(), first, second);
      }
    }
  }
}
