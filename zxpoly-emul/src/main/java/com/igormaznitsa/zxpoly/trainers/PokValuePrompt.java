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

import static java.util.Locale.ROOT;
import static javax.swing.JOptionPane.OK_CANCEL_OPTION;
import static javax.swing.JOptionPane.OK_OPTION;
import static javax.swing.JOptionPane.PLAIN_MESSAGE;
import static javax.swing.JOptionPane.showConfirmDialog;

import java.awt.Component;
import java.awt.FlowLayout;
import java.util.OptionalInt;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;

public final class PokValuePrompt {
  private PokValuePrompt() {
  }

  public static OptionalInt ask(final Component parent, final String title, final int address) {
    final JPanel panel = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
    panel.add(new JLabel("Byte value (" + title + "):"));
    final JSpinner spinner = new JSpinner(new SpinnerNumberModel(0, 0, 255, 1));
    panel.add(spinner);

    if (showConfirmDialog(
        parent,
        panel,
        String.format(ROOT, "%s, value for address %d", title, address),
        OK_CANCEL_OPTION,
        PLAIN_MESSAGE) != OK_OPTION) {
      return OptionalInt.empty();
    }
    return OptionalInt.of((Integer) spinner.getValue());
  }
}
