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
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.awt.Rectangle;
import org.junit.Test;

public class SpriteSheetAreaTest {

  @Test
  public void showsOneScreenOfATallerSheet() {
    final Rectangle bounds = SpriteSheetArea.of(0x0000, 32, 400, false).pixelBounds();

    assertEquals(256, bounds.width);
    assertEquals(SpriteSheetArea.VISIBLE_ROWS, bounds.height);
    assertTrue(SpriteSheetArea.of(0x0000, 32, 400, false).scrolls());
  }

  @Test
  public void keepsAShortSheetOnOneScreen() {
    final SpriteSheetArea sheet = SpriteSheetArea.of(0xC000, 30, 112, false);

    assertEquals(112, sheet.pixelBounds().height);
    assertFalse(sheet.scrolls());
  }

  @Test
  public void rejectsASheetLargerThan64K() {
    assertThrows(IllegalArgumentException.class, () -> SpriteSheetArea.of(0x0000, 32, 2049, false));
  }

  @Test
  public void readsTheColorIndexFromTheFourPlanes() {
    final int packed = (0x80 << 24) | (0x80 << 16);

    assertEquals(12, SpriteSheetArea.colorIndex(packed, 0x80));
  }
}
