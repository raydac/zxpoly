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

package com.igormaznitsa.zxpspritecorrector.files;

import java.util.List;

public record McpExportOptions(List<String> zxNames, List<Character> zxTypes) {

  public McpExportOptions {
    if (zxNames.size() != 4 || zxTypes.size() != 4) {
      throw new IllegalArgumentException("Export metadata must provide four CPU names and types");
    }
    zxNames = List.copyOf(zxNames);
    zxTypes = List.copyOf(zxTypes);
  }
}
