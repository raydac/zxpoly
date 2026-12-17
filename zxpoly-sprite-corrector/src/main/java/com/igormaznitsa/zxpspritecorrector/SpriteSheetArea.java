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

import com.igormaznitsa.zxpspritecorrector.components.ZXPolyData;
import com.igormaznitsa.zxpspritecorrector.utils.ZXPalette;
import java.awt.Color;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;

final class SpriteSheetArea {

  static final int MAX_COLUMNS = 32;
  static final int MAX_BYTES = 65536;
  static final int VISIBLE_ROWS = 192;

  private final int address;
  private final int columns;
  private final int rows;
  private final boolean mode512;

  private SpriteSheetArea(final int address, final int columns, final int rows,
                          final boolean mode512) {
    this.address = address;
    this.columns = columns;
    this.rows = rows;
    this.mode512 = mode512;
  }

  static SpriteSheetArea of(final int address, final int columns, final int rows,
                            final boolean mode512) {
    if (address < 0 || address > 0xFFFF) {
      throw new IllegalArgumentException("address must be a 16-bit logical address");
    }
    if (columns < 1 || columns > MAX_COLUMNS) {
      throw new IllegalArgumentException("columns must be from 1 to " + MAX_COLUMNS);
    }
    if (rows < 1 || (long) columns * rows > MAX_BYTES) {
      throw new IllegalArgumentException("A sprite sheet must fit in " + MAX_BYTES + " bytes");
    }
    return new SpriteSheetArea(address, columns, rows, mode512);
  }

  static int colorIndex(final int packed, final int bitMask) {
    return (((packed >>> 24) & bitMask) == 0 ? 0 : 8)
        | (((packed >>> 16) & bitMask) == 0 ? 0 : 4)
        | (((packed >>> 8) & bitMask) == 0 ? 0 : 2)
        | ((packed & bitMask) == 0 ? 0 : 1);
  }

  int address() {
    return this.address;
  }

  int columns() {
    return this.columns;
  }

  int rows() {
    return this.rows;
  }

  boolean isMode512() {
    return this.mode512;
  }

  String modeName() {
    return this.mode512 ? "512x384" : "256x192";
  }

  void requireFits(final int offset, final int dataLength) {
    final long lastByte = (long) offset + (long) this.columns * this.rows - 1L;
    if (offset < 0 || lastByte >= dataLength) {
      throw new IllegalArgumentException(
          "Sprite sheet does not fit in the open document");
    }
  }

  Rectangle pixelBounds() {
    final int scale = this.mode512 ? 2 : 1;
    final int visible = Math.min(VISIBLE_ROWS, this.rows);
    return new Rectangle(0, 0, this.columns * 8 * scale, visible * scale);
  }

  int scrollExtent() {
    return this.columns * Math.min(VISIBLE_ROWS, this.rows);
  }

  int lastAddress(final int offset) {
    return offset + this.columns * this.rows;
  }

  boolean scrolls() {
    return this.rows > VISIBLE_ROWS;
  }

  BufferedImage render(final ZXPolyData data, final int offset, final Color baseOn,
                       final Color baseOff, final Color planeOn, final Color planeOff) {
    final int scale = this.mode512 ? 2 : 1;
    final BufferedImage image = new BufferedImage(
        this.columns * 8 * scale, this.rows * scale, BufferedImage.TYPE_INT_RGB);
    for (int row = 0; row < this.rows; row++) {
      for (int column = 0; column < this.columns; column++) {
        this.paintByte(image, data, offset + row * this.columns + column, column, row,
            baseOn, baseOff, planeOn, planeOff);
      }
    }
    return image;
  }

  private void paintByte(final BufferedImage image, final ZXPolyData data, final int address,
                         final int column, final int row, final Color baseOn, final Color baseOff,
                         final Color planeOn, final Color planeOff) {
    final int base = data.getBaseData(address);
    final int mask = data.getMask(address);
    final int packed = data.getPackedZxPolyData3012(address);
    for (int bit = 0; bit < 8; bit++) {
      final int bitMask = 0x80 >> bit;
      final int x = (column * 8 + bit) * (this.mode512 ? 2 : 1);
      final int y = row * (this.mode512 ? 2 : 1);
      if (this.mode512) {
        this.paint512(image, x, y, packed, base, mask, bitMask, baseOn, baseOff, planeOn, planeOff);
      } else if ((mask & bitMask) == 0) {
        image.setRGB(x, y, ((base & bitMask) == 0 ? baseOff : baseOn).getRGB());
      } else {
        image.setRGB(x, y, ZXPalette.COLORS[colorIndex(packed, bitMask)].getRGB());
      }
    }
  }

  private void paint512(final BufferedImage image, final int x, final int y, final int packed,
                        final int base, final int mask, final int bitMask, final Color baseOn,
                        final Color baseOff, final Color planeOn, final Color planeOff) {
    if ((mask & bitMask) == 0) {
      final int rgb = ((base & bitMask) == 0 ? baseOff : baseOn).getRGB();
      image.setRGB(x, y, rgb);
      image.setRGB(x + 1, y, rgb);
      image.setRGB(x, y + 1, rgb);
      image.setRGB(x + 1, y + 1, rgb);
      return;
    }
    image.setRGB(x, y, ((packed >>> 16) & bitMask) == 0 ? planeOff.getRGB() : planeOn.getRGB());
    image.setRGB(x + 1, y, ((packed >>> 8) & bitMask) == 0 ? planeOff.getRGB() : planeOn.getRGB());
    image.setRGB(x, y + 1, (packed & bitMask) == 0 ? planeOff.getRGB() : planeOn.getRGB());
    image.setRGB(x + 1, y + 1,
        ((packed >>> 24) & bitMask) == 0 ? planeOff.getRGB() : planeOn.getRGB());
  }
}
