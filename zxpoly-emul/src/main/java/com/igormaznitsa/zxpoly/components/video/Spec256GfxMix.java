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

import static java.lang.Math.clamp;

public final class Spec256GfxMix {

  private static final int BANK_LIMIT = 128;

  private Spec256GfxMix() {
  }

  public static int clampDown(final int downCount) {
    return clamp(downCount, 0, BANK_LIMIT);
  }

  public static int clampUp(final int downCount, final int upCount) {
    return clamp(upCount, 0, BANK_LIMIT - clampDown(downCount));
  }

  public static boolean isUpperBank(final int colorIndex, final int downCount, final int upCount) {
    final int up = clampUp(downCount, upCount);
    return up > 0 && (colorIndex & 0xFF) > 0xFF - up;
  }

  public static boolean isLowerBank(final int colorIndex, final int downCount, final int upCount) {
    return (colorIndex & 0xFF) < clampDown(downCount);
  }

  public static boolean isMixedBank(final int colorIndex, final int downCount, final int upCount) {
    return isUpperBank(colorIndex, downCount, upCount)
        || isLowerBank(colorIndex, downCount, upCount);
  }

  public static boolean backgroundOverridesIndex(
      final int colorIndex,
      final int attribute,
      final boolean backgroundOverFf
  ) {
    return colorIndex == 0
        || (backgroundOverFf && colorIndex == 0xFF && (attribute & 7) != 7);
  }

  public static int mix(
      final int paletteRgb,
      final int attribute,
      final boolean paper,
      final boolean useBright,
      final int brightPercent,
      final int[] alignedSpectrumPalette
  ) {
    final int bits = paper ? (attribute >>> 3) & 7 : attribute & 7;
    final boolean brightBit = (attribute & 0x40) != 0;
    final int percent = clamp(brightPercent, 0, 100);
    final int colorRgb = alignedSpectrumPalette[bits | ((useBright && brightBit) ? 0x08 : 0)];
    final int brightRgb = alignedSpectrumPalette[bits | (brightBit ? 0x08 : 0)];
    if (percent <= 0) {
      return average(paletteRgb, colorRgb);
    }
    if (percent >= 100) {
      return average(paletteRgb, brightRgb);
    }
    return blend(average(paletteRgb, colorRgb), average(paletteRgb, brightRgb), percent);
  }

  private static int average(final int left, final int right) {
    return 0xFF000000
        | ((((left >>> 16) & 0xFF) + ((right >>> 16) & 0xFF)) >> 1) << 16
        | ((((left >>> 8) & 0xFF) + ((right >>> 8) & 0xFF)) >> 1) << 8
        | (((left & 0xFF) + (right & 0xFF)) >> 1);
  }

  private static int blend(final int colorSide, final int brightSide, final int percent) {
    final int keep = 100 - percent;
    final int red = channel(colorSide, brightSide, keep, percent, 16);
    final int green = channel(colorSide, brightSide, keep, percent, 8);
    final int blue = channel(colorSide, brightSide, keep, percent, 0);
    return 0xFF000000 | (red << 16) | (green << 8) | blue;
  }

  private static int channel(
      final int colorSide,
      final int brightSide,
      final int keep,
      final int percent,
      final int shift
  ) {
    return (((colorSide >>> shift) & 0xFF) * keep + ((brightSide >>> shift) & 0xFF) * percent) /
        100;
  }
}
