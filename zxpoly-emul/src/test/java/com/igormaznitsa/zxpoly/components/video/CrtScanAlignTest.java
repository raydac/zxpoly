package com.igormaznitsa.zxpoly.components.video;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class CrtScanAlignTest {

  @Test
  public void testIdentityKeepsEachSourceRow() {
    assertEquals(0, CrtScanAlign.sourceRow(0, 384, 384));
    assertEquals(17, CrtScanAlign.sourceRow(17, 384, 384));
    assertEquals(383, CrtScanAlign.sourceRow(383, 384, 384));
  }

  @Test
  public void testDoubleZoomRepeatsEachSourceRow() {
    assertEquals(0, CrtScanAlign.sourceRow(0, 768, 384));
    assertEquals(0, CrtScanAlign.sourceRow(1, 768, 384));
    assertEquals(1, CrtScanAlign.sourceRow(2, 768, 384));
    assertEquals(383, CrtScanAlign.sourceRow(767, 768, 384));
  }

  @Test
  public void testBorderRowFollowsThePaperRowAboveAndBelow() {
    final int paperY = 112;
    final int paperHeight = 394;
    final int firstPaperLine = 64;
    final int borderHeight = 624;

    assertEquals(
        firstPaperLine * 2,
        CrtScanAlign.borderSourceRow(paperY, paperY, paperHeight, firstPaperLine, borderHeight));
    assertEquals(
        firstPaperLine * 2 - 1,
        CrtScanAlign.borderSourceRow(paperY - 1, paperY, paperHeight, firstPaperLine,
            borderHeight));
    assertEquals(
        firstPaperLine * 2 + CrtScanAlign.sourceRow(10, paperHeight, VideoController.SCREEN_HEIGHT),
        CrtScanAlign.borderSourceRow(
            paperY + 10,
            paperY,
            paperHeight,
            firstPaperLine,
            borderHeight));
  }

  @Test
  public void testStretchRowsRepeatsTheMappedSourceRow() {
    final int[] source = {1, 1, 2, 2, 3, 3};
    final int[] dest = new int[8];

    CrtScanAlign.stretchRows(source, 2, 3, dest, 4);

    assertEquals(1, dest[0]);
    assertEquals(1, dest[2]);
    assertEquals(2, dest[4]);
    assertEquals(3, dest[6]);
  }
}
