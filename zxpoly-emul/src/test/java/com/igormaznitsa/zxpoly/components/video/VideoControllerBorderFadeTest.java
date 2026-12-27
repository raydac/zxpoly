package com.igormaznitsa.zxpoly.components.video;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.igormaznitsa.zxpoly.components.BoardMode;
import com.igormaznitsa.zxpoly.components.Motherboard;
import com.igormaznitsa.zxpoly.components.RomData;
import com.igormaznitsa.zxpoly.components.sound.VolumeProfile;
import com.igormaznitsa.zxpoly.components.video.timings.TimingProfile;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import org.junit.Test;

public class VideoControllerBorderFadeTest {

  private static final int GREEN_BORDER = 0xFF00BE00;
  private static final int BLACK = 0xFF000000;

  @Test
  public void testExactWindowKeepsTheBorderAtTheCorner() throws IOException {
    final VideoController video = this.preparedVideo();
    final BufferedImage shown = this.paint(video, video.getPreferredSize());

    assertEquals(GREEN_BORDER, shown.getRGB(0, shown.getHeight() / 2));
  }

  @Test
  public void testWideWindowKeepsBlackSurroundAndFadesTheBorderSides() throws IOException {
    final VideoController video = this.preparedVideo();
    final Dimension preferred = video.getPreferredSize();
    final BufferedImage shown = this.paint(
        video,
        new Dimension(preferred.width + 200, preferred.height));
    final int midY = shown.getHeight() / 2;
    final int crtLeft = 100;

    assertEquals(BLACK, shown.getRGB(0, midY));
    assertEquals(BLACK, shown.getRGB(shown.getWidth() - 1, midY));
    assertEquals(GREEN_BORDER, shown.getRGB(crtLeft, midY));
    assertEquals(GREEN_BORDER, shown.getRGB(crtLeft + preferred.width - 1, midY));

    final int fadePixel = shown.getRGB(crtLeft - 8, midY);
    assertTrue((fadePixel & 0x00FF00) > 0);
    assertTrue((fadePixel & 0x00FF00) < (GREEN_BORDER & 0x00FF00));
  }

  private VideoController preparedVideo() throws IOException {
    final VideoController video = this.newBoard().getVideoController();
    video.setVideoMode(VideoController.VIDEOMODE_ZX48_CPU0);
    this.paintWholeBorder(video, 4);
    video.publishPresentedFrame();
    return video;
  }

  private Motherboard newBoard() throws IOException {
    final RomData rom = new RomData("test-rom", new byte[3 * 0x4000]);
    final Motherboard board = new Motherboard(
        BorderWidth.FULL,
        VolumeProfile.EXPONENTIAL,
        TimingProfile.SPECTRUM48,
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

  private void paintWholeBorder(final VideoController video, final int colorIndex) {
    video.setBorderColor(colorIndex);
    video.preStep(0, false, false, false);
    video.postStep(video.getMotherboard().getTimingProfile().tstatesFrame);
  }

  private BufferedImage paint(final VideoController video, final Dimension size) {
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
