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

import org.junit.Test;

public class SpriteCorrectorScreenAttributesTest {

  @Test
  public void decodesInkAndPaperIndicesUsingSpectrumBrightnessFlag() {
    assertEquals(2, SpriteCorrectorMcpServer.screenAttributeInkIndex(0x0A));
    assertEquals(1, SpriteCorrectorMcpServer.screenAttributePaperIndex(0x0A));
    assertEquals(10, SpriteCorrectorMcpServer.screenAttributeInkIndex(0x4A));
    assertEquals(9, SpriteCorrectorMcpServer.screenAttributePaperIndex(0x4A));
  }
}
