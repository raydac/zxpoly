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

package com.igormaznitsa.zxpoly.components.video;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.igormaznitsa.zxpoly.components.BoardMode;
import com.igormaznitsa.zxpoly.components.Motherboard;
import com.igormaznitsa.zxpoly.components.RomData;
import com.igormaznitsa.zxpoly.components.TestBoards;
import com.igormaznitsa.zxpoly.components.sound.VolumeProfile;
import com.igormaznitsa.zxpoly.components.video.timings.TimingProfile;
import com.igormaznitsa.zxpoly.components.video.tvfilters.TvFilterChain;
import com.igormaznitsa.zxpoly.components.video.tvfilters.TvFilterOldTv;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.io.IOException;
import javax.swing.JPanel;
import org.junit.Test;

public class VideoControllerPresentedFrameTest {

  @Test
  public void testPaintKeepsThePublishedFrameAfterTheNextOneStarts() throws IOException {
    final Motherboard board = this.newBoard();
    final VideoController video = board.getVideoController();
    video.setVideoMode(VideoController.VIDEOMODE_ZX48_CPU0);

    final byte[] heap = board.getHeapRam();
    heap[0x14000] = (byte) 0xFF;
    heap[0x15800] = 0x07;
    this.renderPaper(video);
    this.paintWholeBorder(video, 4);
    video.publishPresentedFrame();

    heap[0x15800] = 0x01;
    this.renderPaper(video);
    this.paintWholeBorder(video, 2);

    final BufferedImage shown = this.paint(video);
    assertEquals(0xFF00BE00, shown.getRGB(2, 2));
    assertEquals(0xFFBEBEBE, shown.getRGB(16, 16));
  }

  @Test
  public void testOldTvTonesThePublishedBorder() throws IOException {
    final Motherboard board = this.newBoard();
    final VideoController video = board.getVideoController();
    video.setVideoMode(VideoController.VIDEOMODE_ZX48_CPU0);
    video.setTvFilterChain(TvFilterChain.OLDTV);

    this.paintWholeBorder(video, 0);
    video.publishPresentedFrame();

    final BufferedImage shown = this.paint(video);
    final int beam = TvFilterOldTv.getInstance().applyBorderColor(Color.BLACK).getRGB();
    final int gap = TvFilterOldTv.getInstance().applyBorderGapColor(Color.BLACK).getRGB();
    assertTrue(this.containsBorderPair(shown, beam, gap));
    assertTrue((beam & 0xFFFFFF) > 0);
    assertTrue((gap & 0xFFFFFF) < (beam & 0xFFFFFF));
  }

  @Test
  public void testEveryPixelOfTheWindowIsPainted() throws IOException {
    for (final BorderWidth borderWidth : BorderWidth.values()) {
      for (final TimingProfile profile : TimingProfile.values()) {
        final VideoController video =
            TestBoards.newBoard(BoardMode.ZX128, profile, borderWidth).getVideoController();
        new JPanel().add(video);
        this.renderPaper(video);
        this.paintWholeBorder(video, 2);
        video.publishPresentedFrame();

        for (final Dimension window : new Dimension[] {
            new Dimension(1920, 1080),
            new Dimension(1301, 703),
            new Dimension(700, 1200),
            new Dimension(400, 300)}) {
          video.zoomForSize(new Rectangle(window));
          video.setSize(window);
          final String label = borderWidth + " " + profile + " " + window;
          assertArrayEquals(
              label,
              this.paintOver(video, window, Color.BLACK),
              this.paintOver(video, window, Color.MAGENTA));
        }
      }
    }
  }

  @Test
  public void testUnchangedFrameIsRepaintedOnlyFromTimeToTime() throws IOException {
    final VideoController video = this.newBoard().getVideoController();
    this.renderPaper(video);
    this.paintWholeBorder(video, 1);
    video.publishPresentedFrame();
    assertTrue(video.isRepaintDue());

    int repaints = 0;
    for (int i = 0; i < 100; i++) {
      this.paintWholeBorder(video, 1);
      video.publishPresentedFrame();
      repaints += video.isRepaintDue() ? 1 : 0;
    }
    assertEquals(4, repaints);

    this.paintWholeBorder(video, 3);
    video.publishPresentedFrame();
    assertTrue(video.isRepaintDue());
    video.publishPresentedFrame();
    assertFalse(video.isRepaintDue());
  }

  private int[] paintOver(
      final VideoController video,
      final Dimension window,
      final Color leftover
  ) {
    final BufferedImage image =
        new BufferedImage(window.width, window.height, BufferedImage.TYPE_INT_RGB);
    final Graphics2D graphics = image.createGraphics();
    try {
      graphics.setColor(leftover);
      graphics.fillRect(0, 0, window.width, window.height);
      video.paint(graphics);
    } finally {
      graphics.dispose();
    }
    return image.getRGB(0, 0, window.width, window.height, null, 0, window.width);
  }

  private boolean containsBorderPair(
      final BufferedImage shown,
      final int beam,
      final int gap
  ) {
    boolean sawBeam = false;
    boolean sawGap = false;
    for (int y = 0; y < shown.getHeight(); y++) {
      final int pixel = shown.getRGB(2, y);
      sawBeam |= pixel == beam;
      sawGap |= pixel == gap;
    }
    return sawBeam && sawGap;
  }

  private Motherboard newBoard() throws IOException {
    final RomData rom = new RomData("test-rom", new byte[3 * 0x4000]);
    final Motherboard board = new Motherboard(
        BorderWidth.SHORT,
        VolumeProfile.EXPONENTIAL,
        TimingProfile.PENTAGON128,
        rom,
        null,
        BoardMode.ZX128,
        false,
        false,
        false,
        false,
        false,
        false,
        VirtualKeyboardLook.DEFAULT.load(),
        false,
        true);
    board.findIoDevices().forEach(device -> device.init(true));
    return board;
  }

  private void renderPaper(final VideoController video) {
    video.syncUpdateBuffer(0, VideoController.ZXSCREEN_ROWS, VideoController.LineRenderMode.ALL);
  }

  private void paintWholeBorder(final VideoController video, final int colorIndex) {
    video.setBorderColor(colorIndex);
    video.preStep(0, false, false, false);
    video.postStep(video.getMotherboard().getTimingProfile().tstatesFrame);
  }

  private BufferedImage paint(final VideoController video) {
    final Dimension size = video.getPreferredSize();
    video.setSize(size);
    final BufferedImage image =
        new BufferedImage(size.width, size.height, BufferedImage.TYPE_INT_RGB);
    final Graphics2D graphics = image.createGraphics();
    try {
      video.paint(graphics);
    } finally {
      graphics.dispose();
    }
    return image;
  }
}
