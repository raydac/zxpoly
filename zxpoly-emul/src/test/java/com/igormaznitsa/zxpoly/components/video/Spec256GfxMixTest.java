/*
 * Copyright (C) 2014-2026 Igor Maznitsa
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

package com.igormaznitsa.zxpoly.components.video;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class Spec256GfxMixTest {

  private static final int[] PALETTE = palette();

  private static int[] palette() {
    final int[] palette = new int[16];
    for (int index = 0; index < palette.length; index++) {
      palette[index] = 0xFF000000 | (index << 16) | (index << 8) | index;
    }
    return palette;
  }

  private static int average(final int left, final int right) {
    return 0xFF000000
        | ((((left >>> 16) & 0xFF) + ((right >>> 16) & 0xFF)) >> 1) << 16
        | ((((left >>> 8) & 0xFF) + ((right >>> 8) & 0xFF)) >> 1) << 8
        | (((left & 0xFF) + (right & 0xFF)) >> 1);
  }

  private static int blend(final int colorSide, final int brightSide, final int percent) {
    final int keep = 100 - percent;
    final int red =
        (((colorSide >>> 16) & 0xFF) * keep + ((brightSide >>> 16) & 0xFF) * percent) / 100;
    final int green =
        (((colorSide >>> 8) & 0xFF) * keep + ((brightSide >>> 8) & 0xFF) * percent) / 100;
    final int blue = ((colorSide & 0xFF) * keep + (brightSide & 0xFF) * percent) / 100;
    return 0xFF000000 | (red << 16) | (green << 8) | blue;
  }

  @Test
  public void testUpperAndLowerBanksStayInsideOneHundredTwentyEightColours() {
    assertEquals(100, Spec256GfxMix.clampDown(100));
    assertEquals(28, Spec256GfxMix.clampUp(100, 100));
    assertTrue(Spec256GfxMix.isUpperBank(255, 0, 64));
    assertFalse(Spec256GfxMix.isUpperBank(191, 0, 64));
    assertTrue(Spec256GfxMix.isLowerBank(0, 1, 64));
    assertFalse(Spec256GfxMix.isLowerBank(1, 1, 64));
    assertFalse(Spec256GfxMix.isMixedBank(100, 64, 64));
  }

  @Test
  public void testBackgroundCoversFfExceptWhiteInk() {
    assertTrue(Spec256GfxMix.backgroundOverridesIndex(0x00, 0x00, false));
    assertFalse(Spec256GfxMix.backgroundOverridesIndex(0xFF, 0x00, false));
    assertTrue(Spec256GfxMix.backgroundOverridesIndex(0xFF, 0x06, true));
    assertFalse(Spec256GfxMix.backgroundOverridesIndex(0xFF, 0x07, true));
    assertFalse(Spec256GfxMix.backgroundOverridesIndex(0xFF, 0x47, true));
  }

  @Test
  public void testMixUsesInkWithoutBrightUntilTheFlagsSayOtherwise() {
    final int palette = 0xFF204060;
    final int dimWhite = average(palette, PALETTE[7]);
    final int litWhite = average(palette, PALETTE[15]);

    assertEquals(dimWhite, Spec256GfxMix.mix(palette, 0x47, false, false, 0, PALETTE));
    assertEquals(litWhite, Spec256GfxMix.mix(palette, 0x47, false, true, 0, PALETTE));
    assertEquals(litWhite, Spec256GfxMix.mix(palette, 0x47, false, false, 100, PALETTE));
    assertEquals(blend(dimWhite, litWhite, 50),
        Spec256GfxMix.mix(palette, 0x47, false, false, 50, PALETTE));
    assertEquals(dimWhite, Spec256GfxMix.mix(palette, 0x38, true, false, 0, PALETTE));
    assertEquals(average(palette, PALETTE[1]),
        Spec256GfxMix.mix(palette, 0x01, false, false, 0, PALETTE));
  }
}
