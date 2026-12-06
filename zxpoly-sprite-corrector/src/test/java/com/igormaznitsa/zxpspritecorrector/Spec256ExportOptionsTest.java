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

import com.igormaznitsa.zxpspritecorrector.files.Spec256ConfigEditorPanel;
import java.util.Map;
import java.util.Properties;
import org.junit.Test;

public class Spec256ExportOptionsTest {

  @Test
  public void overlaysExportSettingsWithoutChangingTheBase() {
    final Properties baseProperties = Spec256ConfigEditorPanel.makeDefault();

    final Properties result = Spec256ExportOptions.withOverrides(baseProperties, Map.of(
        "spec256_gfx_leveled_xor", "yes",
        "spec256_up_colors_mixed", "64",
        "spec256_down_mix_chg_bright", "37"));

    assertEquals("1", result.getProperty("GFXLeveledXOR"));
    assertEquals("64", result.getProperty("UpColorsMixed"));
    assertEquals("37", result.getProperty("DownMixChgBright"));
    assertEquals("0", baseProperties.getProperty("GFXLeveledXOR"));
    assertEquals("0", baseProperties.getProperty("UpColorsMixed"));
  }

  @Test
  public void rejectsInvalidBooleanAndOutOfRangeNumbers() {
    assertThrows(IllegalArgumentException.class, () ->
        Spec256ExportOptions.withOverrides(Spec256ConfigEditorPanel.makeDefault(),
            Map.of("spec256_bk_over_ff", "maybe")));
    assertThrows(IllegalArgumentException.class, () ->
        Spec256ExportOptions.withOverrides(Spec256ConfigEditorPanel.makeDefault(),
            Map.of("spec256_up_colors_mixed", "65")));
    assertThrows(IllegalArgumentException.class, () ->
        Spec256ExportOptions.withOverrides(Spec256ConfigEditorPanel.makeDefault(),
            Map.of("spec256_up_mix_chg_bright", "-1")));
  }
}
