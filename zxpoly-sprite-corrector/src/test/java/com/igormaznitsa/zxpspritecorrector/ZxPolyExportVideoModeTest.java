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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import org.junit.Test;

public class ZxPolyExportVideoModeTest {

  @Test
  public void parsesNamedAndNumericModes() {
    assertEquals(4, ZxPolyExportVideoMode.parse("zxpoly_256x192"));
    assertEquals(5, ZxPolyExportVideoMode.parse("zxpoly_512x384"));
    assertEquals(6, ZxPolyExportVideoMode.parse("zxpoly_256x192_inkpaper_mask"));
    assertEquals(7, ZxPolyExportVideoMode.parse("zxpoly_256x192_flash_mask"));
    assertEquals(3, ZxPolyExportVideoMode.parse("3"));
  }

  @Test
  public void rejectsUnknownOrOutOfRangeModes() {
    assertThrows(IllegalArgumentException.class,
        () -> ZxPolyExportVideoMode.parse("zxpoly_1024x768"));
    assertThrows(IllegalArgumentException.class,
        () -> ZxPolyExportVideoMode.parse("8"));
  }
}
