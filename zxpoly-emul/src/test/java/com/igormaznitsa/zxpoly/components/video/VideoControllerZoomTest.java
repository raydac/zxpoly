package com.igormaznitsa.zxpoly.components.video;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class VideoControllerZoomTest {

  @Test
  public void testNarrowWindowStaysAtMinimumZoom() {
    assertEquals(1.0f, VideoController.zoomToFit(480, 400, 512, 384), 0.0f);
  }

  @Test
  public void testShortWindowStaysAtMinimumZoom() {
    assertEquals(1.0f, VideoController.zoomToFit(1056, 200, 512, 384), 0.0f);
  }

  @Test
  public void testFitsBothAxes() {
    assertEquals(2.0f, VideoController.zoomToFit(1056, 770, 512, 384), 0.0f);
  }

  @Test
  public void testLimitedByTheSmallerAxis() {
    assertEquals(1.5f, VideoController.zoomToFit(1056, 580, 512, 384), 0.0f);
  }

  @Test
  public void testHugeWindowStopsAtMaximumZoom() {
    assertEquals(6.0f, VideoController.zoomToFit(20_000, 20_000, 512, 384), 0.0f);
  }

  @Test
  public void testEmptyAreaStaysAtMinimumZoom() {
    assertEquals(1.0f, VideoController.zoomToFit(0, 0, 512, 384), 0.0f);
  }
}
