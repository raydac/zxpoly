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

import java.util.Map;
import java.util.Properties;
import java.util.Set;

final class Spec256ExportOptions {

  private static final Map<String, Setting> SETTINGS = Map.ofEntries(
      Map.entry("spec256_gfx_leveled_xor", Setting.bool("GFXLeveledXOR")),
      Map.entry("spec256_gfx_leveled_or", Setting.bool("GFXLeveledOR")),
      Map.entry("spec256_gfx_leveled_and", Setting.bool("GFXLeveledAND")),
      Map.entry("spec256_gfx_screen_xor_buffered", Setting.bool("GFXScreenXORBuffered")),
      Map.entry("spec256_paper00_ink_ff", Setting.bool("Paper00InkFF")),
      Map.entry("spec256_use_bright_in_mix", Setting.bool("UseBrightInMix")),
      Map.entry("spec256_hide_same_ink_paper", Setting.bool("HideSameInkPaper")),
      Map.entry("spec256_up_mix_paper", Setting.bool("UpMixPaper")),
      Map.entry("spec256_down_mix_paper", Setting.bool("DownMixPaper")),
      Map.entry("spec256_bk_mixed", Setting.bool("BkMixed")),
      Map.entry("spec256_bk_mix_bk_attr", Setting.bool("BkMixBkAttr")),
      Map.entry("spec256_bk_over_ff", Setting.bool("BkOverFF")),
      Map.entry("spec256_gfx_colors16", Setting.bool("GFXColors16")),
      Map.entry("spec256_up_colors_mixed", Setting.number("UpColorsMixed", 0, 64)),
      Map.entry("spec256_down_colors_mixed", Setting.number("DownColorsMixed", 0, 64)),
      Map.entry("spec256_up_mix_chg_bright", Setting.number("UpMixChgBright", 0, 100)),
      Map.entry("spec256_down_mix_chg_bright", Setting.number("DownMixChgBright", 0, 100)));

  private Spec256ExportOptions() {
  }

  static Set<String> getArgumentNames() {
    return SETTINGS.keySet();
  }

  static Properties withOverrides(final Properties baseProperties,
                                  final Map<String, String> arguments) {
    final Properties result = new Properties();
    result.putAll(baseProperties);
    for (final Map.Entry<String, Setting> entry : SETTINGS.entrySet()) {
      final String value = arguments.get(entry.getKey());
      if (value != null) {
        result.setProperty(entry.getValue().propertyName(),
            entry.getValue().parse(entry.getKey(), value));
      }
    }
    return result;
  }

  private record Setting(String propertyName, boolean booleanValue, int minimum, int maximum) {

    static Setting bool(final String propertyName) {
      return new Setting(propertyName, true, 0, 1);
    }

    static Setting number(final String propertyName, final int minimum, final int maximum) {
      return new Setting(propertyName, false, minimum, maximum);
    }

    String parse(final String argumentName, final String value) {
      if (this.booleanValue) {
        return switch (value.toLowerCase(java.util.Locale.ROOT)) {
          case "true", "on", "yes" -> "1";
          case "false", "off", "no" -> "0";
          default -> throw new IllegalArgumentException(
              argumentName + " must be true/on/yes or false/off/no");
        };
      }

      final int parsed;
      try {
        parsed = Integer.parseInt(value);
      } catch (final NumberFormatException ex) {
        throw new IllegalArgumentException(argumentName + " must be an integer", ex);
      }
      if (parsed < this.minimum || parsed > this.maximum) {
        throw new IllegalArgumentException(argumentName + " must be between "
            + this.minimum + " and " + this.maximum);
      }
      return Integer.toString(parsed);
    }
  }
}
