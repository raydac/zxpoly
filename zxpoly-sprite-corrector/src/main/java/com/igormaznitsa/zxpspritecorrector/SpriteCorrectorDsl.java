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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class SpriteCorrectorDsl {

  static final int MAX_SCRIPT_LENGTH = 65_536;
  static final int MAX_COMMANDS = 100;

  private SpriteCorrectorDsl() {
  }

  static List<Command> parse(final String script) {
    if (script == null || script.isBlank()) {
      throw new IllegalArgumentException("The editor script must not be empty");
    }
    if (script.length() > MAX_SCRIPT_LENGTH) {
      throw new IllegalArgumentException(
          "The editor script exceeds " + MAX_SCRIPT_LENGTH + " characters");
    }

    final List<Command> result = new ArrayList<>();
    final String[] lines = script.split("\\R", -1);
    for (int index = 0; index < lines.length; index++) {
      final List<String> tokens = tokenize(lines[index], index + 1);
      if (tokens.isEmpty()) {
        continue;
      }
      if (result.size() == MAX_COMMANDS) {
        throw new IllegalArgumentException(
            "The editor script exceeds " + MAX_COMMANDS + " commands");
      }

      final String name = tokens.getFirst().toLowerCase(java.util.Locale.ROOT);
      final Map<String, String> arguments = new LinkedHashMap<>();
      for (int tokenIndex = 1; tokenIndex < tokens.size(); tokenIndex++) {
        final String token = tokens.get(tokenIndex);
        final int equalsIndex = token.indexOf('=');
        if (equalsIndex < 1) {
          throw syntaxError(index + 1, "expected key=value, got '" + token + '\'');
        }
        final String key = token.substring(0, equalsIndex).toLowerCase(java.util.Locale.ROOT);
        final String value = token.substring(equalsIndex + 1);
        if (!key.matches("[a-z][a-z0-9_]*") || value.isEmpty()) {
          throw syntaxError(index + 1, "invalid argument '" + token + '\'');
        }
        if (arguments.putIfAbsent(key, value) != null) {
          throw syntaxError(index + 1, "duplicate argument '" + key + '\'');
        }
      }
      result.add(new Command(index + 1, name, Map.copyOf(arguments)));
    }

    if (result.isEmpty()) {
      throw new IllegalArgumentException("The editor script contains no commands");
    }
    return List.copyOf(result);
  }

  private static List<String> tokenize(final String line, final int lineNumber) {
    final List<String> result = new ArrayList<>();
    final StringBuilder token = new StringBuilder();
    boolean quoted = false;
    boolean escaped = false;
    boolean tokenStarted = false;
    for (int index = 0; index < line.length(); index++) {
      final char character = line.charAt(index);
      if (escaped) {
        if (character != '"' && character != '\\') {
          throw syntaxError(lineNumber, "only escaped quotes and backslashes are supported");
        }
        token.append(character);
        escaped = false;
        tokenStarted = true;
      } else if (quoted && character == '\\') {
        escaped = true;
      } else if (character == '"') {
        quoted = !quoted;
        tokenStarted = true;
      } else if (Character.isWhitespace(character) && !quoted) {
        if (tokenStarted) {
          result.add(token.toString());
          token.setLength(0);
          tokenStarted = false;
        }
      } else {
        token.append(character);
        tokenStarted = true;
      }
    }

    if (escaped || quoted) {
      throw syntaxError(lineNumber, "unterminated quoted value");
    }
    if (tokenStarted) {
      result.add(token.toString());
    }
    return result;
  }

  private static IllegalArgumentException syntaxError(final int lineNumber, final String message) {
    return new IllegalArgumentException("Script line " + lineNumber + ": " + message);
  }

  record Command(int lineNumber, String name, Map<String, String> arguments) {
  }
}
