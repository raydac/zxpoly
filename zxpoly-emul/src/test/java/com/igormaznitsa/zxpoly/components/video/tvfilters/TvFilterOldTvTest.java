/*
 * Copyright (C) 2026 Igor Maznitsa
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package com.igormaznitsa.zxpoly.components.video.tvfilters;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.Arrays;
import org.junit.Test;

public class TvFilterOldTvTest {

  private static int red(final int rgb) {
    return (rgb >> 16) & 0xFF;
  }

  private static int green(final int rgb) {
    return (rgb >> 8) & 0xFF;
  }

  private static int blue(final int rgb) {
    return rgb & 0xFF;
  }

  @Test
  public void testPalTubeKeepsHueAndOpensAScanGap() {
    final BufferedImage redImage = this.filled(0xFFFF0000);
    TvFilterOldTv.getInstance().apply(redImage, 1.0f, 0xFFFF0000, false);
    final int redBeam = redImage.getRGB(256, 100);
    assertTrue(red(redBeam) > green(redBeam) + 40);
    assertTrue(red(redBeam) > blue(redBeam) + 40);
    assertTrue(green(redBeam) > 10);
    assertTrue(red(redBeam) < 240);

    final BufferedImage white = this.filled(0xFFFFFFFF);
    TvFilterOldTv.getInstance().apply(white, 1.0f, 0xFFFFFFFF, false);
    final int beam = white.getRGB(256, 100);
    final int gap = white.getRGB(256, 101);
    assertTrue(green(gap) > green(beam) * 4 / 5);
    assertTrue(green(gap) < green(beam));

    final BufferedImage blue = this.filled(0xFF0000BE);
    TvFilterOldTv.getInstance().apply(blue, 1.0f, 0xFF0000BE, false);
    final int blueBeam = blue.getRGB(256, 100);
    final int blueGap = blue.getRGB(256, 101);
    assertTrue(blue(blueBeam) > 140);
    assertTrue(blue(blueGap) < blue(blueBeam) * 4 / 5);
    assertTrue(blue(blueGap) > blue(blueBeam) / 2);
  }

  @Test
  public void testVideoCapacitorSoftensAnEdge() {
    final BufferedImage image = this.filled(0xFF000000);
    final int[] pixels = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
    for (int y = 0; y < 384; y++) {
      for (int x = 300; x < 420; x++) {
        pixels[y * 512 + x] = 0xFFFFFFFF;
      }
    }
    TvFilterOldTv.getInstance().apply(image, 1.0f, 0xFF000000, false);

    final int edge = image.getRGB(300, 100);
    final int settled = image.getRGB(380, 100);
    assertTrue(red(edge) + green(edge) + blue(edge)
        < red(settled) + green(settled) + blue(settled) - 40);
  }

  @Test
  public void testColourEchoesPastTheRightEdge() {
    final BufferedImage image = this.filled(0xFF000000);
    final int[] pixels = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
    for (int y = 0; y < 384; y++) {
      for (int x = 80; x < 160; x++) {
        pixels[y * 512 + x] = 0xFFFF0000;
      }
    }
    TvFilterOldTv.getInstance().apply(image, 1.0f, 0xFF000000, false);

    final int echo = image.getRGB(168, 100);
    final int far = image.getRGB(280, 100);
    assertTrue(red(echo) > red(far) + 8);
    assertTrue(red(image.getRGB(140, 100)) > red(echo));
  }

  @Test
  public void testPalDelayLineMixesTheLineAbove() {
    final BufferedImage image = this.filled(0xFF000000);
    final int[] pixels = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
    for (int y = 96; y < 112; y += 2) {
      for (int x = 0; x < 512; x++) {
        pixels[y * 512 + x] = 0xFFFF0000;
      }
    }
    TvFilterOldTv.getInstance().apply(image, 1.0f, 0xFF000000, false);

    assertTrue(red(image.getRGB(256, 112)) > red(image.getRGB(256, 120)) + 8);
  }

  @Test
  public void testHanoverBarsFlipOnAlternatePalLines() {
    final BufferedImage image = this.filled(0xFFFF0000);
    final int[] pixels = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
    for (int y = 0; y < 384; y++) {
      for (int x = 256; x < 512; x++) {
        pixels[y * 512 + x] = 0xFF0000FF;
      }
    }
    TvFilterOldTv.getInstance().apply(image, 1.0f, 0xFFFF0000, false);

    final int evenLine = image.getRGB(258, 100);
    final int oddLine = image.getRGB(258, 102);
    assertTrue(Math.abs(red(evenLine) - red(oddLine)) > 6
        || Math.abs(green(evenLine) - green(oddLine)) > 6
        || Math.abs(blue(evenLine) - blue(oddLine)) > 6);
  }

  @Test
  public void testFineDetailPicksUpChroma() {
    final BufferedImage image = this.filled(0xFF000000);
    final int[] pixels = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
    for (int y = 0; y < 384; y++) {
      for (int x = 0; x < 512; x++) {
        pixels[y * 512 + x] = ((x >>> 1) & 1) == 0 ? 0xFFFFFFFF : 0xFF000000;
      }
    }
    TvFilterOldTv.getInstance().apply(image, 1.0f, 0xFF000000, false);

    int spread = 0;
    for (int x = 200; x < 232; x++) {
      final int pixel = image.getRGB(x, 100);
      final int max = Math.max(red(pixel), Math.max(green(pixel), blue(pixel)));
      final int min = Math.min(red(pixel), Math.min(green(pixel), blue(pixel)));
      spread += max - min;
    }
    assertTrue(spread / 32 > 8);
  }

  @Test
  public void testBorderColourMatchesTheSettledPaper() {
    this.assertBorderMatchesPaper(0xFF000000);
    this.assertBorderMatchesPaper(0xFFBE0000);
    this.assertBorderMatchesPaper(0xFFFFFFFF);
    assertTrue((TvFilterOldTv.getInstance().applyBorderColor(Color.BLACK).getRGB() & 0xFFFFFF) > 0);
  }

  @Test
  public void testBorderGapMatchesThePaperGroove() {
    this.assertBorderGapMatchesPaper(0xFF000000);
    this.assertBorderGapMatchesPaper(0xFFBE0000);
    this.assertBorderGapMatchesPaper(0xFFFFFFFF);
    assertTrue(TvFilterOldTv.getInstance().hasBorderScanGap());
    assertTrue(TvFilterBwCrt.getInstance().hasBorderScanGap());
    assertTrue(TvFilterAmberCrt.getInstance().hasBorderScanGap());
    assertTrue(
        this.level(TvFilterBwCrt.getInstance().applyBorderGapColor(Color.WHITE).getRGB())
            < this.level(TvFilterBwCrt.getInstance().applyBorderColor(Color.WHITE).getRGB()));
    assertTrue(
        this.level(TvFilterAmberCrt.getInstance().applyBorderGapColor(Color.WHITE).getRGB())
            < this.level(TvFilterAmberCrt.getInstance().applyBorderColor(Color.WHITE).getRGB()));
  }

  @Test
  public void testByteRasterMatchesTheScreen() {
    final BufferedImage image = this.filled(0xFF00BE00);
    final int[] pixels = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
    for (int i = 0; i < pixels.length; i += 7) {
      pixels[i] = 0xFF0000BE;
    }
    final byte[] bytes = new byte[512 * 384 * 3];
    for (int i = 0; i < pixels.length; i++) {
      bytes[i * 3] = (byte) (pixels[i] >> 16);
      bytes[i * 3 + 1] = (byte) (pixels[i] >> 8);
      bytes[i * 3 + 2] = (byte) pixels[i];
    }

    TvFilterOldTv.getInstance().apply(image, 1.0f, 0xFF00BE00, false);
    final byte[] filtered = TvFilterOldTv.getInstance().apply(true, bytes, 0xFF00BE00);
    final int pixel = image.getRGB(40, 40);
    final int offset = (40 * 512 + 40) * 3;
    assertEquals((byte) red(pixel), filtered[offset]);
    assertEquals((byte) green(pixel), filtered[offset + 1]);
    assertEquals((byte) blue(pixel), filtered[offset + 2]);
  }

  @Test
  public void testPhosphorTubesKeepTheirColourAndAScanGap() {
    final BufferedImage greenImage = this.filled(0xFFFFFFFF);
    TvFilterGreenCrt.getInstance().apply(greenImage, 1.0f, 0xFFFFFFFF, false);
    final int greenBeam = greenImage.getRGB(256, 100);
    final int greenGap = greenImage.getRGB(256, 101);
    assertTrue(green(greenBeam) > red(greenBeam) && green(greenBeam) > blue(greenBeam));
    assertTrue(red(greenBeam) < 16 && blue(greenBeam) < 16);
    assertTrue(green(greenBeam) > 240);
    assertTrue(green(greenGap) > green(greenBeam) * 4 / 5);
    assertTrue(green(greenGap) < green(greenBeam));

    final BufferedImage amberImage = this.filled(0xFFFFFFFF);
    TvFilterAmberCrt.getInstance().apply(amberImage, 1.0f, 0xFFFFFFFF, false);
    final int amberBeam = amberImage.getRGB(256, 100);
    final int amberGap = amberImage.getRGB(256, 101);
    assertTrue(red(amberBeam) > green(amberBeam) && green(amberBeam) > blue(amberBeam));
    assertTrue(red(amberBeam) > 240);
    assertTrue(green(amberBeam) > 150 && green(amberBeam) < 200);
    assertTrue(blue(amberBeam) < 16);
    assertTrue(red(amberGap) > red(amberBeam) * 4 / 5);
    assertTrue(red(amberGap) < red(amberBeam));

    final BufferedImage dimGreen = this.filled(0xFF0000BE);
    TvFilterGreenCrt.getInstance().apply(dimGreen, 1.0f, 0xFF000000, false);
    assertTrue(green(dimGreen.getRGB(256, 101)) < green(dimGreen.getRGB(256, 100)));
    assertTrue(green(dimGreen.getRGB(256, 101)) > green(dimGreen.getRGB(256, 100)) * 3 / 5);

    final BufferedImage redSource = this.filled(0xFFFF0000);
    final BufferedImage blueSource = this.filled(0xFF0000FF);
    TvFilterGreenCrt.getInstance().apply(redSource, 1.0f, 0xFF000000, false);
    TvFilterGreenCrt.getInstance().apply(blueSource, 1.0f, 0xFF000000, false);
    assertTrue(green(redSource.getRGB(256, 100)) > green(blueSource.getRGB(256, 100)));

    final BufferedImage normalWhite = this.filled(0xFFBEBEBE);
    final BufferedImage brightWhite = this.filled(0xFFFFFFFF);
    TvFilterGreenCrt.getInstance().apply(normalWhite, 1.0f, 0xFFBEBEBE, false);
    TvFilterGreenCrt.getInstance().apply(brightWhite, 1.0f, 0xFFFFFFFF, false);
    assertTrue(green(normalWhite.getRGB(256, 100)) < green(brightWhite.getRGB(256, 100)) - 20);
    assertTrue(green(redSource.getRGB(256, 100)) > green(blueSource.getRGB(256, 100)) + 20);

    final byte[] bytes = new byte[512 * 384 * 3];
    Arrays.fill(bytes, (byte) 0xFF);
    final byte[] filtered = TvFilterGreenCrt.getInstance().apply(true, bytes, 0xFFFFFFFF);
    final int offset = (100 * 512 + 256) * 3;
    assertEquals((byte) red(greenBeam), filtered[offset]);
    assertEquals((byte) green(greenBeam), filtered[offset + 1]);
    assertEquals((byte) blue(greenBeam), filtered[offset + 2]);
  }

  @Test
  public void testBlackAndWhiteTubeKeepsTheColorSetLookWithoutChroma() {
    assertEquals("Old TV B&W", TvFilterChain.BWCRT.getText());
    assertTrue(TvFilterChain.BWCRT.isGifCompatible());

    final BufferedImage white = this.filled(0xFFFFFFFF);
    TvFilterBwCrt.getInstance().apply(white, 1.0f, 0xFFFFFFFF, false);
    final int beam = white.getRGB(256, 100);
    final int gap = white.getRGB(256, 101);
    assertTrue(this.isCoolWhite(beam));
    assertTrue(blue(beam) > 220);
    assertTrue(green(gap) > green(beam) * 4 / 5);
    assertTrue(green(gap) < green(beam));
    assertTrue(Arrays.stream(TvFilterBwCrt.getInstance().makePalette())
        .anyMatch(entry -> entry == (beam & 0xFFFFFF)));

    final int whiteLevel = this.level(this.settled(0xFFFFFFFF));
    final int yellowLevel = this.level(this.settled(0xFFFFFF00));
    final int cyanLevel = this.level(this.settled(0xFF00FFFF));
    final int greenLevel = this.level(this.settled(0xFF00FF00));
    final int magentaLevel = this.level(this.settled(0xFFFF00FF));
    final int redLevel = this.level(this.settled(0xFFFF0000));
    final int blueLevel = this.level(this.settled(0xFF0000FF));
    final int blackLevel = this.level(this.settled(0xFF000000));
    assertTrue(whiteLevel > yellowLevel);
    assertTrue(yellowLevel > cyanLevel);
    assertTrue(cyanLevel > greenLevel);
    assertTrue(greenLevel > magentaLevel);
    assertTrue(magentaLevel > redLevel);
    assertTrue(redLevel > blueLevel);
    assertTrue(blueLevel > blackLevel);

    final BufferedImage edgeImage = this.filled(0xFF000000);
    final int[] edgePixels = ((DataBufferInt) edgeImage.getRaster().getDataBuffer()).getData();
    for (int y = 0; y < 384; y++) {
      for (int x = 300; x < 420; x++) {
        edgePixels[y * 512 + x] = 0xFFFFFFFF;
      }
    }
    TvFilterBwCrt.getInstance().apply(edgeImage, 1.0f, 0xFF000000, false);
    final int edge = edgeImage.getRGB(300, 100);
    final int settled = edgeImage.getRGB(380, 100);
    assertTrue(this.level(edge) < this.level(settled) - 40);
    assertTrue(this.isCoolWhite(settled));

    final BufferedImage redBlock = this.filled(0xFF000000);
    final int[] blockPixels = ((DataBufferInt) redBlock.getRaster().getDataBuffer()).getData();
    for (int y = 0; y < 384; y++) {
      for (int x = 80; x < 160; x++) {
        blockPixels[y * 512 + x] = 0xFFFF0000;
      }
    }
    TvFilterBwCrt.getInstance().apply(redBlock, 1.0f, 0xFF000000, false);
    final int echo = redBlock.getRGB(160, 100);
    final int far = redBlock.getRGB(280, 100);
    assertTrue(this.level(echo) > this.level(far) + 8);
    assertTrue(this.isCoolWhite(echo));
    assertTrue(this.level(redBlock.getRGB(140, 100)) > this.level(echo));

    final BufferedImage detail = this.filled(0xFF000000);
    final int[] detailPixels = ((DataBufferInt) detail.getRaster().getDataBuffer()).getData();
    for (int y = 0; y < 384; y++) {
      for (int x = 0; x < 512; x++) {
        detailPixels[y * 512 + x] = ((x >>> 1) & 1) == 0 ? 0xFFFFFFFF : 0xFF000000;
      }
    }
    TvFilterBwCrt.getInstance().apply(detail, 1.0f, 0xFF000000, false);
    for (int x = 200; x < 232; x++) {
      assertTrue(this.isCoolWhite(detail.getRGB(x, 100)));
    }

    final Color redBorder = TvFilterBwCrt.getInstance().applyBorderColor(new Color(190, 0, 0));
    final Color whiteBorder = TvFilterBwCrt.getInstance().applyBorderColor(Color.WHITE);
    assertTrue(this.isCoolWhite(redBorder.getRGB()));
    assertTrue(whiteBorder.getBlue() > redBorder.getBlue());

    final BufferedImage image = this.filled(0xFF00BE00);
    final int[] pixels = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
    for (int i = 0; i < pixels.length; i += 7) {
      pixels[i] = 0xFF0000BE;
    }
    final byte[] bytes = new byte[512 * 384 * 3];
    for (int i = 0; i < pixels.length; i++) {
      bytes[i * 3] = (byte) (pixels[i] >> 16);
      bytes[i * 3 + 1] = (byte) (pixels[i] >> 8);
      bytes[i * 3 + 2] = (byte) pixels[i];
    }
    TvFilterBwCrt.getInstance().apply(image, 1.0f, 0xFF00BE00, false);
    final byte[] filtered = TvFilterBwCrt.getInstance().apply(true, bytes, 0xFF00BE00);
    final int pixel = image.getRGB(40, 40);
    final int offset = (40 * 512 + 40) * 3;
    assertEquals((byte) red(pixel), filtered[offset]);
    assertEquals((byte) green(pixel), filtered[offset + 1]);
    assertEquals((byte) blue(pixel), filtered[offset + 2]);
  }

  private int settled(final int rgb) {
    final BufferedImage image = this.filled(rgb);
    TvFilterBwCrt.getInstance().apply(image, 1.0f, rgb, false);
    return image.getRGB(256, 100);
  }

  private int level(final int rgb) {
    return red(rgb) + green(rgb) + blue(rgb);
  }

  private boolean isCoolWhite(final int rgb) {
    return blue(rgb) >= green(rgb)
        && green(rgb) >= red(rgb)
        && blue(rgb) - red(rgb) < 20;
  }

  private void assertBorderMatchesPaper(final int rgb) {
    final BufferedImage image = this.filled(rgb);
    TvFilterOldTv.getInstance().apply(image, 1.0f, rgb, false);
    assertEquals(
        image.getRGB(256, 100) & 0xFFFFFF,
        TvFilterOldTv.getInstance().applyBorderColor(new Color(rgb)).getRGB() & 0xFFFFFF);
  }

  private void assertBorderGapMatchesPaper(final int rgb) {
    final BufferedImage image = this.filled(rgb);
    TvFilterOldTv.getInstance().apply(image, 1.0f, rgb, false);
    assertEquals(
        image.getRGB(256, 101) & 0xFFFFFF,
        TvFilterOldTv.getInstance().applyBorderGapColor(new Color(rgb)).getRGB() & 0xFFFFFF);
    assertTrue(
        this.level(TvFilterOldTv.getInstance().applyBorderGapColor(new Color(rgb)).getRGB())
            < this.level(image.getRGB(256, 100)));
  }

  private BufferedImage filled(final int rgb) {
    final BufferedImage image = new BufferedImage(512, 384, BufferedImage.TYPE_INT_RGB);
    final int[] pixels = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
    Arrays.fill(pixels, rgb);
    return image;
  }
}
