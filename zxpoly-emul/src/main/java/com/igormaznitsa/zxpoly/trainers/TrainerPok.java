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

import static javax.swing.JOptionPane.OK_CANCEL_OPTION;
import static javax.swing.JOptionPane.OK_OPTION;
import static javax.swing.JOptionPane.PLAIN_MESSAGE;
import static javax.swing.JOptionPane.showConfirmDialog;

import com.igormaznitsa.zxpoly.components.Motherboard;
import com.igormaznitsa.zxpoly.trainers.PokFile.Cheat;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.io.IOException;
import java.util.List;
import javax.swing.JCheckBox;
import javax.swing.JList;
import javax.swing.JScrollPane;
import javax.swing.ListCellRenderer;
import javax.swing.ListSelectionModel;
import javax.swing.UIManager;

public final class TrainerPok extends AbstractTrainer {

  public TrainerPok() {
    super("POK file (*.pok)", "pok");
  }

  @Override
  public void apply(final Component parent, final File file, final Motherboard motherboard) {
    final List<Cheat> chosen = this.choose(parent, this.read(file));
    if (!chosen.isEmpty()) {
      PokApplier.apply(parent, motherboard, chosen);
    }
  }

  private PokFile read(final File file) {
    try {
      return PokFile.read(file);
    } catch (final IOException ex) {
      throw new IllegalStateException("Can't load file", ex);
    }
  }

  private List<Cheat> choose(final Component parent, final PokFile pok) {
    final List<Choice> choices = pok.cheats().stream().map(Choice::new).toList();
    final JList<Choice> list = new JList<>(choices.toArray(Choice[]::new));
    list.setVisibleRowCount(12);
    list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
    list.setCellRenderer(new ChoiceRenderer());
    list.addMouseListener(new MouseAdapter() {
      @Override
      public void mouseClicked(final MouseEvent event) {
        final int index = list.locationToIndex(event.getPoint());
        if (index < 0) {
          return;
        }
        final Choice choice = list.getModel().getElementAt(index);
        choice.setSelected(!choice.isSelected());
        list.repaint();
      }
    });

    final JScrollPane scroll = new JScrollPane(list);
    scroll.setPreferredSize(new Dimension(440, 280));
    if (showConfirmDialog(parent, scroll, "Found trainers", OK_CANCEL_OPTION, PLAIN_MESSAGE)
        != OK_OPTION) {
      return List.of();
    }
    return choices.stream().filter(Choice::isSelected).map(Choice::cheat).toList();
  }

  private static final class Choice {
    private final Cheat cheat;
    private boolean selected;

    private Choice(final Cheat cheat) {
      this.cheat = cheat;
    }

    private Cheat cheat() {
      return this.cheat;
    }

    private boolean isSelected() {
      return this.selected;
    }

    private void setSelected(final boolean selected) {
      this.selected = selected;
    }

    @Override
    public String toString() {
      return this.cheat.title();
    }
  }

  private static final class ChoiceRenderer extends JCheckBox implements ListCellRenderer<Choice> {
    @Override
    public Component getListCellRendererComponent(
        final JList<? extends Choice> list,
        final Choice value,
        final int index,
        final boolean isSelected,
        final boolean cellHasFocus
    ) {
      this.setText(value.toString());
      this.setSelected(value.isSelected());
      this.setEnabled(list.isEnabled());
      this.setFont(list.getFont());
      this.setOpaque(true);
      this.setBackground(isSelected ? list.getSelectionBackground() : list.getBackground());
      this.setForeground(isSelected ? list.getSelectionForeground() : list.getForeground());
      this.setBorder(cellHasFocus
          ? UIManager.getBorder("List.focusCellHighlightBorder")
          : UIManager.getBorder("List.cellNoFocusBorder"));
      return this;
    }
  }
}
