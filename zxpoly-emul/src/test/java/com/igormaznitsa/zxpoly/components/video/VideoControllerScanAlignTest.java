package com.igormaznitsa.zxpoly.components.video;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.igormaznitsa.zxpoly.components.BoardMode;
import com.igormaznitsa.zxpoly.components.Motherboard;
import com.igormaznitsa.zxpoly.components.RomData;
import com.igormaznitsa.zxpoly.components.sound.VolumeProfile;
import com.igormaznitsa.zxpoly.components.video.timings.TimingProfile;
import com.igormaznitsa.zxpoly.components.video.tvfilters.TvFilterChain;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.io.IOException;
import javax.swing.JPanel;
import org.junit.Test;

public class VideoControllerScanAlignTest {

  @Test
  public void testOldTvScanGapsStayLockedWhenScaled() throws IOException {
    this.assertLocked(TimingProfile.SPECTRUM48, 1);
    this.assertLocked(TimingProfile.SPECTRUM48, 10);
    this.assertLocked(TimingProfile.SPECTRUM48, 20);
    this.assertLocked(TimingProfile.SPECTRUM48, 40);
    this.assertLocked(TimingProfile.SPECTRUM128, 1);
    this.assertLocked(TimingProfile.PENTAGON128, 1);
    this.assertLockedFill(TimingProfile.SPECTRUM48, 1920, 1080);
    this.assertLockedFill(TimingProfile.PENTAGON128, 1920, 1080);
  }

  private void assertLocked(final TimingProfile profile, final int zoomSteps) throws IOException {
    final VideoController video = this.preparedVideo(profile);
    this.zoom(video, zoomSteps);
    final Dimension size = video.getPreferredSize();
    this.assertLockedPaint(profile, video, size.width, size.height, "zoomSteps=" + zoomSteps);
  }

  private void assertLockedPaint(
      final TimingProfile profile,
      final VideoController video,
      final int width,
      final int height,
      final String label
  ) {
    final BufferedImage shown = this.paint(video, width, height);
    final int paperX = shown.getWidth() / 2;
    final int paperTop = this.paperTop(shown, paperX);
    final int paperBottom = this.paperBottom(shown, paperX, paperTop);
    final int borderX = this.borderX(shown, paperX, paperTop);
    final int paperSplit = this.lumaSplit(shown, paperX, paperTop, paperBottom);
    final int borderSplit = this.lumaSplit(shown, borderX, paperTop, paperBottom);

    int mismatches = 0;
    for (int y = paperTop; y <= paperBottom; y++) {
      final boolean paperGap = this.luma(shown.getRGB(paperX, y)) < paperSplit;
      final boolean borderGap = this.luma(shown.getRGB(borderX, y)) < borderSplit;
      if (paperGap != borderGap) {
        mismatches++;
      }
    }

    assertTrue(profile.name() + " " + label + " paper span", paperBottom > paperTop);
    assertEquals(profile.name() + " " + label, 0, mismatches);
  }

  private void assertLockedFill(
      final TimingProfile profile,
      final int width,
      final int height
  ) throws IOException {
    final VideoController video = this.preparedVideo(profile);
    new JPanel().add(video);
    video.setFullScreenMode(true);
    video.zoomToFill(new Rectangle(width, height));
    this.assertLockedPaint(profile, video, width, height, "fill " + width + "x" + height);
  }

  private VideoController preparedVideo(final TimingProfile profile) throws IOException {
    final Motherboard board = this.newBoard(profile);
    final VideoController video = board.getVideoController();
    video.setVideoMode(VideoController.VIDEOMODE_ZX48_CPU0);
    video.setTvFilterChain(TvFilterChain.OLDTV);
    this.paintPaperWhite(board, video);
    this.paintWholeBorder(video, 0);
    video.publishPresentedFrame();
    return video;
  }

  private void zoom(final VideoController video, final int steps) {
    final JPanel parent = new JPanel();
    parent.add(video);
    for (int i = 0; i < steps; i++) {
      video.zoomIn();
    }
  }

  private Motherboard newBoard(final TimingProfile profile) throws IOException {
    final RomData rom = new RomData("test-rom", new byte[3 * 0x4000]);
    final Motherboard board = new Motherboard(
        BorderWidth.FULL,
        VolumeProfile.EXPONENTIAL,
        profile,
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

  private void paintPaperWhite(final Motherboard board, final VideoController video) {
    final byte[] heap = board.getHeapRam();
    for (int i = 0; i < 6144; i++) {
      heap[0x14000 + i] = (byte) 0xFF;
    }
    for (int i = 0; i < 768; i++) {
      heap[0x15800 + i] = 0x07;
    }
    video.syncUpdateBuffer(0, VideoController.ZXSCREEN_ROWS, VideoController.LineRenderMode.ALL);
    video.copyWorkScreenToOutputScreen(
        0,
        0,
        VideoController.ZXSCREEN_COLS,
        VideoController.ZXSCREEN_ROWS);
  }

  private void paintWholeBorder(final VideoController video, final int colorIndex) {
    video.setBorderColor(colorIndex);
    video.preStep(0, false, false, false);
    video.postStep(video.getMotherboard().getTimingProfile().tstatesFrame);
  }

  private BufferedImage paint(final VideoController video, final int width, final int height) {
    video.setSize(width, height);
    final BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
    final Graphics2D graphics = image.createGraphics();
    try {
      video.paint(graphics);
    } finally {
      graphics.dispose();
    }
    return image;
  }

  private int paperTop(final BufferedImage shown, final int paperX) {
    for (int y = 0; y < shown.getHeight(); y++) {
      if (this.luma(shown.getRGB(paperX, y)) > 80) {
        return y;
      }
    }
    return 0;
  }

  private int paperBottom(final BufferedImage shown, final int paperX, final int paperTop) {
    int bottom = paperTop;
    for (int y = paperTop; y < shown.getHeight(); y++) {
      if (this.luma(shown.getRGB(paperX, y)) > 80) {
        bottom = y;
      }
    }
    return bottom;
  }

  private int borderX(final BufferedImage shown, final int paperX, final int paperY) {
    for (int x = paperX; x >= 0; x--) {
      if (this.luma(shown.getRGB(x, paperY)) < 80) {
        return Math.max(0, x - 2);
      }
    }
    return 0;
  }

  private int lumaSplit(
      final BufferedImage shown,
      final int x,
      final int top,
      final int bottom
  ) {
    int min = 255;
    int max = 0;
    for (int y = top; y <= bottom; y++) {
      final int luma = this.luma(shown.getRGB(x, y));
      min = Math.min(min, luma);
      max = Math.max(max, luma);
    }
    return (min + max) / 2;
  }

  private int luma(final int rgb) {
    return (((rgb >> 16) & 0xFF) + ((rgb >> 8) & 0xFF) + (rgb & 0xFF)) / 3;
  }
}
