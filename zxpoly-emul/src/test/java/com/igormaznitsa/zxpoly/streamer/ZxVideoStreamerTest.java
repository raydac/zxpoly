package com.igormaznitsa.zxpoly.streamer;

import static com.igormaznitsa.zxpoly.streamer.ZxVideoStreamer.intsBetweenFrames;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class ZxVideoStreamerTest {

  @Test
  public void testFrameRateIsCountedInInterrupts() {
    assertEquals(1, intsBetweenFrames(50));
    assertEquals(2, intsBetweenFrames(25));
    assertEquals(5, intsBetweenFrames(10));
    assertEquals(50, intsBetweenFrames(1));
  }
}
