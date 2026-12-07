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

package com.igormaznitsa.zxpspritecorrector.components;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import com.igormaznitsa.zxpspritecorrector.components.EditorComponent.ZXPolyPatch;
import com.igormaznitsa.zxpspritecorrector.files.Info;
import java.awt.Color;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.util.List;
import javax.swing.SwingUtilities;
import org.junit.Test;

public class EditorComponentPatchTest {

  @Test
  public void appliesPatchAsOneUndoableEdit() throws Exception {
    SwingUtilities.invokeAndWait(() -> {
      final EditorComponent editor = createEditor();
      final ZXPolyData data = editor.getProcessingData();

      editor.applyZXPolyPatch(List.of(new ZXPolyPatch(0, 0x0F, 0x0E, 0x0D, 0x0C, 0x0B)));

      assertTrue(editor.isChanged());
      assertTrue(editor.hasUndo());
      assertEquals(0x0F, data.getMask(0));
      assertEquals(0x0B0E0D0C, data.getPackedZxPolyData3012(0));
      assertEquals(0xAE, data.getDataForCPU(0)[0] & 0xFF);
      assertEquals(0xAD, data.getDataForCPU(1)[0] & 0xFF);
      assertEquals(0xAC, data.getDataForCPU(2)[0] & 0xFF);
      assertEquals(0xAB, data.getDataForCPU(3)[0] & 0xFF);

      editor.undo();

      assertEquals(0, data.getMask(0));
      assertEquals(0, data.getPackedZxPolyData3012(0));
      assertTrue(editor.hasRedo());
    });
  }

  @Test
  public void rejectsInvalidPatchWithoutChangingDocumentOrUndoHistory() throws Exception {
    SwingUtilities.invokeAndWait(() -> {
      final EditorComponent editor = createEditor();
      final ZXPolyData data = editor.getProcessingData();

      assertThrows(IllegalArgumentException.class,
          () -> editor.applyZXPolyPatch(List.of(new ZXPolyPatch(1, 0xFF, 0, 0, 0, 0))));
      assertThrows(IllegalArgumentException.class,
          () -> editor.applyZXPolyPatch(List.of(
              new ZXPolyPatch(0, 0xFF, 1, 1, 1, 1),
              new ZXPolyPatch(0, 0xFF, 2, 2, 2, 2))));

      assertEquals(0, data.getMask(0));
      assertEquals(0, data.getPackedZxPolyData3012(0));
      assertFalse(editor.isChanged());
      assertFalse(editor.hasUndo());
    });
  }

  @Test
  public void stampsImageAsOneUndoableEdit() throws Exception {
    SwingUtilities.invokeAndWait(() -> {
      final EditorComponent editor = createEditor();
      final BufferedImage image = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
      image.setRGB(0, 0, Color.WHITE.getRGB());

      editor.stampImage(image, 0, 0);

      assertTrue(editor.isChanged());
      assertTrue(editor.hasUndo());
      assertEquals(0x80, editor.getProcessingData().getMask(0));
      editor.undo();
      assertEquals(0, editor.getProcessingData().getMask(0));
    });
  }

  @Test
  public void validatesSelectedAreaAgainstDisplayBounds() throws Exception {
    SwingUtilities.invokeAndWait(() -> {
      final EditorComponent editor = createEditor();
      editor.setSelectedArea(new Rectangle(0, 0, 8, 8));
      assertEquals(new Rectangle(0, 0, 8, 8), editor.getSelectedArea());
      assertThrows(IllegalArgumentException.class,
          () -> editor.setSelectedArea(new Rectangle(255, 0, 2, 1)));
    });
  }

  @Test
  public void cropsMcpPngToVisibleColumnWidth() throws Exception {
    SwingUtilities.invokeAndWait(() -> {
      final EditorComponent editor = createEditor();

      final BufferedImage standardCanvas = editor.makeMcpImage();
      assertEquals(256, standardCanvas.getWidth());
      assertEquals(192, standardCanvas.getHeight());

      editor.setColumns(2);
      assertEquals(16, editor.makeMcpImage().getWidth());

      editor.setColumnMode(EditorComponent.ColumnMode.ODD);
      assertEquals(8, editor.makeMcpImage().getWidth());

      editor.setColumnMode(EditorComponent.ColumnMode.EVEN);
      assertEquals(8, editor.makeMcpImage().getWidth());

      editor.setColumnMode(EditorComponent.ColumnMode.ALL);
      editor.setMode512(true);
      final BufferedImage highResolutionCanvas = editor.makeMcpImage();
      assertEquals(32, highResolutionCanvas.getWidth());
      assertEquals(384, highResolutionCanvas.getHeight());

      editor.setColumnMode(EditorComponent.ColumnMode.ODD);
      assertEquals(16, editor.makeMcpImage().getWidth());
    });
  }

  private static EditorComponent createEditor() {
    final EditorComponent editor = new EditorComponent();
    editor.setProcessingData(new ZXPolyData(
        new Info("test", 'C', 0x4000, 1, 0, true),
        null,
        new byte[] {(byte) 0xA5}));
    editor.setChanged(false);
    return editor;
  }
}
