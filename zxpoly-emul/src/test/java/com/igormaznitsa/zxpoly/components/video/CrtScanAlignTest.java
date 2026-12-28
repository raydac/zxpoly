package com.igormaznitsa.zxpoly.components.video;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class CrtScanAlignTest {

  @Test
  public void testOriginPlacesTheFirstPaperBeamOnThePaperTop() {
    assertEquals(112.0, CrtScanAlign.borderOriginY(112, 384, 64) + 128, 0.0);
    assertEquals(1.0, CrtScanAlign.scaleY(384), 0.0);
    assertEquals(1.5, CrtScanAlign.scaleY(576), 0.0);
  }

  @Test
  public void testBorderRowFollowsThePaperRowAboveAndBelow() {
    final int paperY = 112;
    final int paperHeight = 384;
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
        firstPaperLine * 2 + 10,
        CrtScanAlign.borderSourceRow(
            paperY + 10,
            paperY,
            paperHeight,
            firstPaperLine,
            borderHeight));
  }

  @Test
  public void testScaledRowsFollowTheSameNearestSampleAsThePaperBlit() {
    final int paperY = 107;
    final int paperHeight = 394;
    final int firstPaperLine = 64;
    final int borderHeight = 624;

    assertEquals(
        firstPaperLine * 2,
        CrtScanAlign.borderSourceRow(paperY, paperY, paperHeight, firstPaperLine, borderHeight));
    assertEquals(
        firstPaperLine * 2 + 1,
        CrtScanAlign.borderSourceRow(paperY + 1, paperY, paperHeight, firstPaperLine,
            borderHeight));
    assertEquals(
        firstPaperLine * 2 + 95,
        CrtScanAlign.borderSourceRow(paperY + 98, paperY, paperHeight, firstPaperLine,
            borderHeight));
  }
}
