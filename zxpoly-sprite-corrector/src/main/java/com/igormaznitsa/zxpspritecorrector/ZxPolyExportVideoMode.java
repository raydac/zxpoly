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

package com.igormaznitsa.zxpspritecorrector;

import java.util.Locale;
import java.util.Map;

final class ZxPolyExportVideoMode {

  private static final Map<String, Integer> NAMED_MODES = Map.of(
      "zx_256x192_cpu0", 0,
      "zx_256x192_cpu1", 1,
      "zx_256x192_cpu2", 2,
      "zx_256x192_cpu3", 3,
      "zxpoly_256x192", 4,
      "zxpoly_512x384", 5,
      "zxpoly_256x192_inkpaper_mask", 6,
      "zxpoly_256x192_flash_mask", 7);

  private ZxPolyExportVideoMode() {
  }

  static int parse(final String value) {
    final String normalized = value.toLowerCase(Locale.ROOT);
    final Integer namedMode = NAMED_MODES.get(normalized);
    if (namedMode != null) {
      return namedMode;
    }

    final int numericMode;
    try {
      numericMode = Integer.parseInt(value);
    } catch (final NumberFormatException ex) {
      throw new IllegalArgumentException("Unknown ZX-Poly video mode: " + value, ex);
    }
    if (numericMode < 0 || numericMode > 7) {
      throw new IllegalArgumentException("ZX-Poly video mode must be between 0 and 7");
    }
    return numericMode;
  }
}
