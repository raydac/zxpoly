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

package com.igormaznitsa.zxpspritecorrector.mcp;

import java.util.Map;

public record McpToolContent(String type, String text, String data, String mimeType) {

  public static McpToolContent text(final String text) {
    return new McpToolContent("text", text, null, null);
  }

  public static McpToolContent image(final String data, final String mimeType) {
    return new McpToolContent("image", null, data, mimeType);
  }

  public Map<String, Object> asMap() {
    return switch (this.type) {
      case "text" -> Map.of("type", this.type, "text", this.text);
      case "image" -> Map.of("type", this.type, "data", this.data, "mimeType", this.mimeType);
      default -> throw new IllegalStateException("Unsupported MCP content type: " + this.type);
    };
  }
}
