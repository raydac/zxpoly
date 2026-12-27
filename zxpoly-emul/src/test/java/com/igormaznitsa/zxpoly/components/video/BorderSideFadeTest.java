package com.igormaznitsa.zxpoly.components.video;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class BorderSideFadeTest {

  @Test
  public void testBandUsesLeftoverWhenItIsNarrow() {
    assertEquals(12, BorderSideFade.bandWidth(12, 1.0f));
  }

  @Test
  public void testBandCapsWideLeftover() {
    assertEquals(64, BorderSideFade.bandWidth(300, 1.0f));
    assertEquals(128, BorderSideFade.bandWidth(400, 2.0f));
  }

  @Test
  public void testEmptyLeftoverHasNoBand() {
    assertEquals(0, BorderSideFade.bandWidth(0, 2.0f));
  }

  @Test
  public void testCrtEdgeKeepsTheBorderColor() {
    assertEquals(0xFF00BE00, BorderSideFade.towardBlack(0xFF00BE00, 0, 64));
  }

  @Test
  public void testOuterFadeReachesBlack() {
    assertEquals(0xFF000000, BorderSideFade.towardBlack(0xFF00BE00, 64, 64));
  }

  @Test
  public void testMidFadeIsDarkerThanTheEdge() {
    final int mid = BorderSideFade.towardBlack(0xFF00BE00, 32, 64);
    assertTrue((mid & 0xFF00) < 0xBE00);
    assertTrue((mid & 0xFF00) > 0);
  }

  @Test
  public void testLeftStripPutsTheEdgeOnTheRight() {
    final int[] dest = new int[4];
    BorderSideFade.fillStrip(dest, 4, 1, new int[] {0xFFFF0000}, false);

    assertEquals(0xFFFF0000, dest[3]);
    assertTrue((dest[0] & 0x00FF0000) < (dest[2] & 0x00FF0000));
    assertTrue((dest[2] & 0x00FF0000) < (dest[3] & 0x00FF0000));
  }

  @Test
  public void testSolidEdgeCopiesTheFirstFadedRow() {
    final int[] dest = new int[8];
    BorderSideFade.fillStrip(dest, 4, 2, new int[] {0xFFFF0000, 0xFFFF0000}, false);

    assertEquals(dest[0], dest[4]);
    assertEquals(dest[3], dest[7]);
    assertEquals(0xFFFF0000, dest[3]);
  }
}
