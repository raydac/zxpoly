package com.igormaznitsa.zxpoly.components.video.tvfilters;

import static com.igormaznitsa.zxpoly.components.video.tvfilters.CrtScanGap.COLOR_FULL;
import static com.igormaznitsa.zxpoly.components.video.tvfilters.PalHeadroom.KEEP;
import static com.igormaznitsa.zxpoly.components.video.tvfilters.PalHeadroom.UNIT;
import static com.igormaznitsa.zxpoly.components.video.tvfilters.PalHeadroom.chromaScale;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PalHeadroomTest {

  @Test
  public void testLegalChromaIsKept() {
    assertEquals(UNIT, chromaScale(COLOR_FULL, 0, 0, COLOR_FULL));
    assertEquals(UNIT, chromaScale(COLOR_FULL / 2, 40, -30, COLOR_FULL));
  }

  @Test
  public void testBoldRedIsPulledBackButNotGrey() {
    final int scale = chromaScale(300, -170, 510, COLOR_FULL);

    assertTrue(scale < UNIT);
    assertTrue(scale >= KEEP);
  }
}
