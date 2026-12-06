/*
 * Copyright (C) 2014-2019 Igor Maznitsa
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

package com.igormaznitsa.zxpoly.tracer;

import java.awt.Color;
import java.awt.Font;
import java.util.Objects;
import javax.swing.JFormattedTextField;

public abstract class AbstractHexValueField extends JFormattedTextField {

  protected static final String ALLOWED_CHARS = "0123456789abcdefABCDEF";
  private final Color stableForeground;
  protected int intValue;
  private Color changeColor = Color.RED;

  public AbstractHexValueField() {
    super();
    this.stableForeground = this.getForeground();
    this.setFont(new Font(Font.MONOSPACED, Font.PLAIN, this.getFont().getSize()));
  }

  public Color getChangeColor() {
    return this.changeColor;
  }

  public void setChangeColor(final Color color) {
    this.changeColor = Objects.requireNonNull(color);
  }

  public void setValue(final int value) {
    final int processed = this.processValue(value);
    if (this.intValue == processed) {
      if (this.getForeground() != this.stableForeground) {
        this.setForeground(this.stableForeground);
      }
      return;
    }

    this.intValue = processed;
    this.setForeground(this.changeColor);
    this.refreshTextValue();
  }

  protected abstract void refreshTextValue();

  protected abstract int processValue(int value);

  public int getIntValue() {
    final String text = this.getText();
    if (text == null || text.isBlank()) {
      return this.intValue;
    }
    try {
      return Integer.parseInt(text.strip(), 16);
    } catch (final NumberFormatException ex) {
      return this.intValue;
    }
  }
}
