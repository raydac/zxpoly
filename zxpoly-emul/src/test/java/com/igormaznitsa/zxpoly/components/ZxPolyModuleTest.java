package com.igormaznitsa.zxpoly.components;

import static org.junit.Assert.assertEquals;

import java.util.Random;
import org.junit.Test;

public class ZxPolyModuleTest {

  private static long planesToPixelsBitByBit(final long planes) {
    long result = 0L;
    for (int pixel = 0; pixel < 8; pixel++) {
      for (int plane = 0; plane < 8; plane++) {
        final long bit = (planes >>> (plane * 8 + pixel)) & 1L;
        result |= bit << (pixel * 8 + plane);
      }
    }
    return result;
  }

  @Test
  public void testPlanesBecomePixelIndexes() {
    assertEquals(0x0100_0000_0000_0000L, ZxPolyModule.planesToPixels(0x80L));
    assertEquals(0x01L, ZxPolyModule.planesToPixels(0x01L));
    assertEquals(0x80L, ZxPolyModule.planesToPixels(0x0100_0000_0000_0000L));

    final Random random = new Random(1L);
    for (int i = 0; i < 10_000; i++) {
      final long planes = random.nextLong();
      assertEquals(planesToPixelsBitByBit(planes), ZxPolyModule.planesToPixels(planes));
    }
  }
}
