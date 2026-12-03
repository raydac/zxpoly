package com.igormaznitsa.zxpoly.components.video.tvfilters;

import static com.igormaznitsa.zxpoly.components.video.tvfilters.CrtScanGap.COLOR_FULL;
import static com.igormaznitsa.zxpoly.components.video.tvfilters.CrtScanGap.scale;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class CrtScanGapTest {

  @Test
  public void testWhiteBeamAlmostFillsTheGap() {
    final int gap = scale(COLOR_FULL, COLOR_FULL, COLOR_FULL);

    assertTrue(gap > COLOR_FULL * 85 / 100);
    assertTrue(gap < COLOR_FULL);
  }

  @Test
  public void testDimBeamLeavesADarkGap() {
    final int beam = COLOR_FULL / 8;
    final int gap = scale(beam, beam, COLOR_FULL);

    assertTrue(gap < beam * 3 / 4);
    assertTrue(gap > beam / 2);
  }

  @Test
  public void testChromaShrinksWithTheBeam() {
    final int beam = COLOR_FULL / 8;

    assertTrue(scale(-400, beam, COLOR_FULL) < -400 / 2);
    assertTrue(scale(-400, beam, COLOR_FULL) > -400 * 4 / 5);
  }

  @Test
  public void testSilenceStaysDark() {
    assertEquals(0, scale(0, COLOR_FULL, COLOR_FULL));
    assertEquals(0, scale(COLOR_FULL, 0, COLOR_FULL));
  }
}
