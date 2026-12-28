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

  @Test
  public void testFillUsesTheExactSmallerAxis() {
    assertEquals(2.8125f, VideoController.zoomToFill(1920, 1080, 512, 384), 0.0f);
  }

  @Test
  public void testFillKeepsFullBorderOnScreen() {
    assertEquals(1080 / 608.0f, VideoController.zoomToFill(1920, 1080, 768, 608), 0.0f);
  }

  @Test
  public void testFillStaysAtMinimumZoomWhenTheDisplayIsSmall() {
    assertEquals(1.0f, VideoController.zoomToFill(256, 192, 512, 384), 0.0f);
  }

  @Test
  public void testFillIsNotCappedAtWindowedMaximum() {
    assertEquals(10.0f, VideoController.zoomToFill(5120, 3840, 512, 384), 0.0f);
  }

  @Test
  public void testEmptyFillAreaStaysAtMinimumZoom() {
    assertEquals(1.0f, VideoController.zoomToFill(0, 0, 512, 384), 0.0f);
  }
}
