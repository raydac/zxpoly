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

import static java.util.Objects.checkIndex;
import static java.util.Objects.requireNonNull;

import com.igormaznitsa.zxpoly.trainers.PokFile.Cheat;
import com.igormaznitsa.zxpoly.trainers.PokFile.Poke;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public final class PokeEditorSession {
  private static final String INVALID = "\u0000";

  private final List<EditableCheat> cheats = new ArrayList<>();
  private String savedText = "";
  private File file;

  public int cheatCount() {
    return this.cheats.size();
  }

  public EditableCheat cheatAt(final int index) {
    return this.cheats.get(checkIndex(index, this.cheats.size()));
  }

  public Optional<File> file() {
    return Optional.ofNullable(this.file);
  }

  public boolean isDirty() {
    return !this.savedText.equals(this.text().orElse(INVALID));
  }

  public int addCheat() {
    this.cheats.add(EditableCheat.create("New poke"));
    return this.cheats.size() - 1;
  }

  public void removeCheat(final int index) {
    this.cheats.remove(checkIndex(index, this.cheats.size()));
  }

  public void addLine(final int cheatIndex) {
    this.cheatAt(cheatIndex).lines().add(Poke.fresh());
  }

  public void removeLine(final int cheatIndex, final int lineIndex) {
    final List<Poke> lines = this.cheatAt(cheatIndex).lines();
    lines.remove(checkIndex(lineIndex, lines.size()));
  }

  public void load(final File file, final PokFile pok) {
    requireNonNull(file, "file");
    requireNonNull(pok, "pok");
    this.file = file;
    this.cheats.clear();
    pok.cheats().stream().map(EditableCheat::from).forEach(this.cheats::add);
    this.savedText = pok.text();
  }

  public void rememberSaved(final File file) {
    this.file = requireNonNull(file, "file");
    this.savedText =
        this.text().orElseThrow(() -> new IllegalStateException("Poke file is incomplete"));
  }

  public Optional<String> text() {
    if (this.cheats.isEmpty()) {
      return Optional.of("");
    }
    try {
      return Optional.of(this.toPokFile().text());
    } catch (final IllegalArgumentException ex) {
      return Optional.empty();
    }
  }

  public PokFile toPokFile() {
    return new PokFile(this.cheats.stream().map(EditableCheat::toCheat).toList());
  }

  public Optional<PokFile> checkedFile() {
    final List<Cheat> chosen = this.cheats.stream()
        .filter(EditableCheat::isChecked)
        .map(EditableCheat::toCheat)
        .toList();
    if (chosen.isEmpty()) {
      return Optional.empty();
    }
    return Optional.of(new PokFile(chosen));
  }

  public static final class EditableCheat {
    private final List<Poke> lines = new ArrayList<>();
    private String title;
    private boolean checked;

    private EditableCheat(final String title, final List<Poke> lines) {
      this.title = title;
      this.lines.addAll(lines);
    }

    public static EditableCheat create(final String title) {
      return new EditableCheat(title, List.of(Poke.fresh()));
    }

    static EditableCheat from(final Cheat cheat) {
      return new EditableCheat(cheat.title(), cheat.pokes());
    }

    public String title() {
      return this.title;
    }

    public void setTitle(final String title) {
      this.title = requireNonNull(title, "title");
    }

    public boolean isChecked() {
      return this.checked;
    }

    public void setChecked(final boolean checked) {
      this.checked = checked;
    }

    public List<Poke> lines() {
      return this.lines;
    }

    public Cheat toCheat() {
      return new Cheat(this.title, this.lines);
    }
  }
}
