package com.igormaznitsa.zxpoly.components.video;

import static com.igormaznitsa.zxpoly.components.KeyboardKempstonAndTapeIn.ZXKEY_A;
import static com.igormaznitsa.zxpoly.components.KeyboardKempstonAndTapeIn.ZXKEY_CS;
import static com.igormaznitsa.zxpoly.components.KeyboardKempstonAndTapeIn.ZXKEY_NONE;
import static org.junit.Assert.assertEquals;

import com.igormaznitsa.zxpoly.components.BoardMode;
import com.igormaznitsa.zxpoly.components.TestBoards;
import com.igormaznitsa.zxpoly.components.video.timings.TimingProfile;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.IOException;
import javax.swing.JPanel;
import org.junit.Before;
import org.junit.Test;

public class VirtualKeyboardRenderTest {

  private static final int KEY_CAPS_SHIFT = 0;
  private static final int KEY_A = 8;
  private static final int KEY_L = 49;

  private final JPanel panel = new JPanel();
  private VirtualKeyboardDecoration decoration;
  private VirtualKeyboardRender keyboard;
  private Rectangle area;

  @Before
  public void setUp() throws IOException {
    this.decoration = VirtualKeyboardLook.DEFAULT.load();
    this.area = new Rectangle(0, 0, this.decoration.getWidth(), this.decoration.getHeight());
    this.keyboard = new VirtualKeyboardRender(
        TestBoards.newBoard(BoardMode.ZX128, TimingProfile.PENTAGON128, BorderWidth.NONE),
        this.decoration);
  }

  private long pressedKeys() {
    return ZXKEY_NONE & ~this.keyboard.getKeyState();
  }

  private MouseEvent mouse(final int id, final int keyIndex) {
    final Rectangle key = this.decoration.getKeyRectangleForBitIndex(keyIndex);
    return this.mouseAt(id, new Point((int) key.getCenterX(), (int) key.getCenterY()));
  }

  private MouseEvent mouseAt(final int id, final Point point) {
    return new MouseEvent(this.panel, id, 0L, 0, point.x, point.y, 1, false);
  }

  private void showFrame() {
    final BufferedImage image =
        new BufferedImage(this.area.width, this.area.height, BufferedImage.TYPE_INT_RGB);
    final Graphics2D graphics = image.createGraphics();
    try {
      this.keyboard.render(this.panel, graphics, this.area, false);
    } finally {
      graphics.dispose();
    }
  }

  @Test
  public void testQuickClickIsHeldForAFrame() {
    this.keyboard.addMouseEvent(this.mouse(MouseEvent.MOUSE_PRESSED, KEY_A));
    this.keyboard.addMouseEvent(this.mouse(MouseEvent.MOUSE_RELEASED, KEY_A));

    this.showFrame();
    assertEquals(ZXKEY_A, this.pressedKeys());
    this.showFrame();
    assertEquals(0L, this.pressedKeys());
  }

  @Test
  public void testKeyIsReleasedWhereverTheButtonGoesUp() {
    this.keyboard.processVkbMouseClick(this.area, this.mouse(MouseEvent.MOUSE_PRESSED, KEY_A));
    this.keyboard.processVkbMouseClick(this.area, this.mouse(MouseEvent.MOUSE_RELEASED, KEY_L));
    assertEquals(0L, this.pressedKeys());

    this.keyboard.processVkbMouseClick(this.area, this.mouse(MouseEvent.MOUSE_PRESSED, KEY_A));
    this.keyboard.processVkbMouseClick(
        this.area, this.mouseAt(MouseEvent.MOUSE_RELEASED, new Point(-50, -50)));
    assertEquals(0L, this.pressedKeys());
  }

  @Test
  public void testShiftStaysHeldUntilItIsClickedAgain() {
    this.keyboard.processVkbMouseClick(
        this.area, this.mouse(MouseEvent.MOUSE_PRESSED, KEY_CAPS_SHIFT));
    this.keyboard.processVkbMouseClick(
        this.area, this.mouse(MouseEvent.MOUSE_RELEASED, KEY_CAPS_SHIFT));
    assertEquals(ZXKEY_CS, this.pressedKeys());

    this.keyboard.processVkbMouseClick(this.area, this.mouse(MouseEvent.MOUSE_PRESSED, KEY_A));
    assertEquals(ZXKEY_CS | ZXKEY_A, this.pressedKeys());
    this.keyboard.processVkbMouseClick(this.area, this.mouse(MouseEvent.MOUSE_RELEASED, KEY_A));
    assertEquals(ZXKEY_CS, this.pressedKeys());

    this.keyboard.processVkbMouseClick(
        this.area, this.mouse(MouseEvent.MOUSE_PRESSED, KEY_CAPS_SHIFT));
    assertEquals(0L, this.pressedKeys());
  }
}
