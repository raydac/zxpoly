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
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

import com.igormaznitsa.zxpspritecorrector.files.Info;
import com.igormaznitsa.zxpspritecorrector.files.plugins.Z80InZXPOutPlugin;
import org.junit.Test;

public class SpriteCorrectorAddressNavigationTest {

  @Test
  public void mapsLogicalAddressToDocumentOffset() {
    assertEquals(0, SpriteCorrectorMcpServer.logicalAddressToOffset(0x4000, 0x4000, 0x4000));
    assertEquals(0x1234,
        SpriteCorrectorMcpServer.logicalAddressToOffset(0x5234, 0x4000, 0x4000));
    assertEquals(0x3FFF,
        SpriteCorrectorMcpServer.logicalAddressToOffset(0x7FFF, 0x4000, 0x4000));
  }

  @Test
  public void rejectsAddressesOutsideTheLoadedLogicalRange() {
    assertThrows(IllegalArgumentException.class,
        () -> SpriteCorrectorMcpServer.logicalAddressToOffset(0x8000, 0x4000, 0x4000));
    assertThrows(IllegalArgumentException.class,
        () -> SpriteCorrectorMcpServer.logicalAddressToOffset(-1, 0x4000, 0x4000));
    assertThrows(IllegalStateException.class,
        () -> SpriteCorrectorMcpServer.logicalAddressToOffset(0x4000, -1, 0x4000));
  }

  @Test
  public void mapsA48kSnapshotFromItsRamBaseInsteadOfItsProgramCounter() {
    final Info snapshotInfo = new Info("snapshot", 'C', 0x03D6, 3 * 0x4000, 0, true);

    assertEquals(Integer.valueOf(0x4000),
        SpriteCorrectorMcpServer.logicalAddressBase(
            new Z80InZXPOutPlugin(), snapshotInfo, 3 * 0x4000));
    assertEquals(0,
        SpriteCorrectorMcpServer.logicalAddressToOffset(0x4000, 0x4000, 3 * 0x4000));
    assertNull(
        SpriteCorrectorMcpServer.logicalAddressBase(
            new Z80InZXPOutPlugin(), snapshotInfo, 8 * 0x4000));
  }
}
