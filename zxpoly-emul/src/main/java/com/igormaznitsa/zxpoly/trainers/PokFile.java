/*
 * Copyright (C) 2014-2026 Igor Maznitsa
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

package com.igormaznitsa.zxpoly.trainers;

import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static java.util.Locale.ROOT;
import static java.util.Objects.requireNonNull;
import static java.util.stream.Collectors.joining;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import org.apache.commons.io.FileUtils;

public record PokFile(List<Cheat> cheats) {

  public static final int ANY_BANK = 8;
  public static final int USER_VALUE = 256;

  public PokFile {
    cheats = List.copyOf(requireNonNull(cheats, "cheats"));
    if (cheats.isEmpty()) {
      throw new IllegalArgumentException("POKE file has no cheats");
    }
  }

  public static PokFile read(final File file) throws IOException {
    return parse(FileUtils.readFileToString(requireNonNull(file, "file"), ISO_8859_1));
  }

  public static PokFile parse(final String body) {
    requireNonNull(body, "body");
    final List<Cheat> cheats = new ArrayList<>();
    final List<Poke> pokes = new ArrayList<>();
    String title = null;

    for (final String raw : body.split("\\R")) {
      final String line = raw.strip();
      if (line.isEmpty()) {
        continue;
      }

      switch (line.charAt(0)) {
        case 'Y' -> {
          finishCheat(cheats, title, pokes);
          return new PokFile(cheats);
        }
        case 'N' -> {
          finishCheat(cheats, title, pokes);
          title = line.substring(1).strip();
          if (title.isEmpty()) {
            throw new IllegalArgumentException("Cheat has an empty name: " + line);
          }
        }
        case 'M', 'Z' -> {
          if (title == null) {
            throw new IllegalArgumentException("Unexpected poke without title: " + line);
          }
          pokes.add(parsePoke(line));
        }
        default -> throw new IllegalArgumentException("Can't recognize line: " + line);
      }
    }

    finishCheat(cheats, title, pokes);
    return new PokFile(cheats);
  }

  private static void finishCheat(
      final List<Cheat> cheats,
      final String title,
      final List<Poke> pokes
  ) {
    if (title == null) {
      return;
    }
    cheats.add(new Cheat(title, pokes));
    pokes.clear();
  }

  private static String cheatText(final Cheat cheat) {
    final List<Poke> pokes = cheat.pokes();
    final String lines = IntStream.range(0, pokes.size())
        .mapToObj(index -> pokeText(index == pokes.size() - 1 ? 'Z' : 'M', pokes.get(index)))
        .collect(joining());
    return "N" + cheat.title() + "\n" + lines;
  }

  private static String pokeText(final char kind, final Poke poke) {
    return String.format(
        ROOT,
        "%c %d %d %d %d\n",
        kind,
        poke.bank(),
        poke.address(),
        poke.value(),
        poke.original());
  }

  private static Poke parsePoke(final String line) {
    final String[] parts = line.substring(1).strip().split("\\s+");
    if (parts.length != 4) {
      throw new IllegalArgumentException("Illegal poke string: " + line);
    }

    final int bank = number(parts[0], "bank", line);
    final int address = number(parts[1], "address", line);
    final int value = number(parts[2], "value", line);
    final int original = number(parts[3], "original", line);
    try {
      return new Poke(bank, address, value, original);
    } catch (final IllegalArgumentException ex) {
      throw new IllegalArgumentException(ex.getMessage() + ": " + line, ex);
    }
  }

  private static int number(final String token, final String role, final String line) {
    try {
      return Integer.parseInt(token);
    } catch (final NumberFormatException ex) {
      throw new IllegalArgumentException("Can't parse " + role + ": " + line, ex);
    }
  }

  public void write(final File file) throws IOException {
    FileUtils.writeStringToFile(requireNonNull(file, "file"), this.text(), ISO_8859_1);
  }

  public String text() {
    return this.cheats.stream().map(PokFile::cheatText).collect(joining()) + "Y\n";
  }

  public record Cheat(String title, List<Poke> pokes) {
    public Cheat {
      title = requireNonNull(title, "title").strip();
      if (title.isEmpty() || title.chars().anyMatch(ch -> ch < 32 || ch > 255)) {
        throw new IllegalArgumentException("Cheat has an empty or unsupported name");
      }
      pokes = List.copyOf(requireNonNull(pokes, "pokes"));
      if (pokes.isEmpty()) {
        throw new IllegalArgumentException("Cheat \"" + title + "\" has no poke lines");
      }
    }
  }

  public record Poke(int bank, int address, int value, int original) {
    public Poke {
      requireRange(bank, 0, ANY_BANK, "Bank");
      requireRange(address, 0, 0xFFFF, "Address");
      requireRange(value, 0, USER_VALUE, "Value");
      requireRange(original, 0, 255, "Original value");
    }

    public static Poke fresh() {
      return new Poke(ANY_BANK, 0, 0, 0);
    }

    private static void requireRange(
        final int value,
        final int min,
        final int max,
        final String name
    ) {
      if (value < min || value > max) {
        throw new IllegalArgumentException(name + " must be " + min + ".." + max);
      }
    }

    public boolean needsUserValue() {
      return this.value == USER_VALUE;
    }

    public boolean isPaged() {
      return (this.bank & ANY_BANK) == 0 && this.address >= 0xC000;
    }

    public int pagedOffset() {
      return this.address - 0xC000;
    }
  }
}
