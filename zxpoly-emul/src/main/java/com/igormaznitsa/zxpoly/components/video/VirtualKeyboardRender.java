package com.igormaznitsa.zxpoly.components.video;

import static com.igormaznitsa.zxpoly.components.KeyboardKempstonAndTapeIn.ZXKEY_0;
import static com.igormaznitsa.zxpoly.components.KeyboardKempstonAndTapeIn.ZXKEY_1;
import static com.igormaznitsa.zxpoly.components.KeyboardKempstonAndTapeIn.ZXKEY_2;
import static com.igormaznitsa.zxpoly.components.KeyboardKempstonAndTapeIn.ZXKEY_3;
import static com.igormaznitsa.zxpoly.components.KeyboardKempstonAndTapeIn.ZXKEY_4;
import static com.igormaznitsa.zxpoly.components.KeyboardKempstonAndTapeIn.ZXKEY_5;
import static com.igormaznitsa.zxpoly.components.KeyboardKempstonAndTapeIn.ZXKEY_6;
import static com.igormaznitsa.zxpoly.components.KeyboardKempstonAndTapeIn.ZXKEY_7;
import static com.igormaznitsa.zxpoly.components.KeyboardKempstonAndTapeIn.ZXKEY_8;
import static com.igormaznitsa.zxpoly.components.KeyboardKempstonAndTapeIn.ZXKEY_9;
import static com.igormaznitsa.zxpoly.components.KeyboardKempstonAndTapeIn.ZXKEY_A;
import static com.igormaznitsa.zxpoly.components.KeyboardKempstonAndTapeIn.ZXKEY_B;
import static com.igormaznitsa.zxpoly.components.KeyboardKempstonAndTapeIn.ZXKEY_C;
import static com.igormaznitsa.zxpoly.components.KeyboardKempstonAndTapeIn.ZXKEY_CS;
import static com.igormaznitsa.zxpoly.components.KeyboardKempstonAndTapeIn.ZXKEY_D;
import static com.igormaznitsa.zxpoly.components.KeyboardKempstonAndTapeIn.ZXKEY_E;
import static com.igormaznitsa.zxpoly.components.KeyboardKempstonAndTapeIn.ZXKEY_EN;
import static com.igormaznitsa.zxpoly.components.KeyboardKempstonAndTapeIn.ZXKEY_F;
import static com.igormaznitsa.zxpoly.components.KeyboardKempstonAndTapeIn.ZXKEY_G;
import static com.igormaznitsa.zxpoly.components.KeyboardKempstonAndTapeIn.ZXKEY_H;
import static com.igormaznitsa.zxpoly.components.KeyboardKempstonAndTapeIn.ZXKEY_I;
import static com.igormaznitsa.zxpoly.components.KeyboardKempstonAndTapeIn.ZXKEY_J;
import static com.igormaznitsa.zxpoly.components.KeyboardKempstonAndTapeIn.ZXKEY_K;
import static com.igormaznitsa.zxpoly.components.KeyboardKempstonAndTapeIn.ZXKEY_L;
import static com.igormaznitsa.zxpoly.components.KeyboardKempstonAndTapeIn.ZXKEY_M;
import static com.igormaznitsa.zxpoly.components.KeyboardKempstonAndTapeIn.ZXKEY_N;
import static com.igormaznitsa.zxpoly.components.KeyboardKempstonAndTapeIn.ZXKEY_NONE;
import static com.igormaznitsa.zxpoly.components.KeyboardKempstonAndTapeIn.ZXKEY_O;
import static com.igormaznitsa.zxpoly.components.KeyboardKempstonAndTapeIn.ZXKEY_P;
import static com.igormaznitsa.zxpoly.components.KeyboardKempstonAndTapeIn.ZXKEY_Q;
import static com.igormaznitsa.zxpoly.components.KeyboardKempstonAndTapeIn.ZXKEY_R;
import static com.igormaznitsa.zxpoly.components.KeyboardKempstonAndTapeIn.ZXKEY_S;
import static com.igormaznitsa.zxpoly.components.KeyboardKempstonAndTapeIn.ZXKEY_SP;
import static com.igormaznitsa.zxpoly.components.KeyboardKempstonAndTapeIn.ZXKEY_SS;
import static com.igormaznitsa.zxpoly.components.KeyboardKempstonAndTapeIn.ZXKEY_T;
import static com.igormaznitsa.zxpoly.components.KeyboardKempstonAndTapeIn.ZXKEY_U;
import static com.igormaznitsa.zxpoly.components.KeyboardKempstonAndTapeIn.ZXKEY_V;
import static com.igormaznitsa.zxpoly.components.KeyboardKempstonAndTapeIn.ZXKEY_W;
import static com.igormaznitsa.zxpoly.components.KeyboardKempstonAndTapeIn.ZXKEY_X;
import static com.igormaznitsa.zxpoly.components.KeyboardKempstonAndTapeIn.ZXKEY_Y;
import static com.igormaznitsa.zxpoly.components.KeyboardKempstonAndTapeIn.ZXKEY_Z;

import com.igormaznitsa.zxpoly.components.KeyboardKempstonAndTapeIn;
import com.igormaznitsa.zxpoly.components.Motherboard;
import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics2D;
import java.awt.MouseInfo;
import java.awt.Point;
import java.awt.PointerInfo;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.util.Objects;
import javax.swing.SwingUtilities;

public final class VirtualKeyboardRender {

  private static final long VKB_STICKY_KEYS = ZXKEY_CS | ZXKEY_SS;
  private static final long[] KEY_TABLE = new long[] {
      ZXKEY_1, ZXKEY_2, ZXKEY_3, ZXKEY_4, ZXKEY_5, ZXKEY_6, ZXKEY_7, ZXKEY_8, ZXKEY_9, ZXKEY_0,
      ZXKEY_Q, ZXKEY_W, ZXKEY_E, ZXKEY_R, ZXKEY_T, ZXKEY_Y, ZXKEY_U, ZXKEY_I, ZXKEY_O, ZXKEY_P,
      ZXKEY_A, ZXKEY_S, ZXKEY_D, ZXKEY_F, ZXKEY_G, ZXKEY_H, ZXKEY_J, ZXKEY_K, ZXKEY_L, ZXKEY_EN,
      ZXKEY_CS, ZXKEY_Z, ZXKEY_X, ZXKEY_C, ZXKEY_V, ZXKEY_B, ZXKEY_N, ZXKEY_M, ZXKEY_SS, ZXKEY_SP
  };
  private static final int[] BIT2KEY;
  private static final int TICKS_BEFORE_RELEASE_STICKY = 10;

  static {
    BIT2KEY = new int[64];
    for (int keyIndex = 0; keyIndex < KEY_TABLE.length; keyIndex++) {
      long acc = KEY_TABLE[keyIndex];
      int arrayIndex = 0;
      while (acc != 0) {
        acc >>>= 1;
        arrayIndex++;
      }
      BIT2KEY[arrayIndex - 1] = keyIndex;
    }
  }

  private final KeyboardKempstonAndTapeIn mainKeyboard;
  private final VirtualKeyboardDecoration vkbdDecoration;
  private volatile int ticksTillReleaseStickyKeys = 0;
  private volatile long vkbKeysState = ZXKEY_NONE;
  private volatile MouseEvent lastMouseClickEvent = null;

  public VirtualKeyboardRender(final Motherboard motherboard,
                               final VirtualKeyboardDecoration vkbdDecoration) {
    this.mainKeyboard =
        Objects.requireNonNull(motherboard.findIoDevice(KeyboardKempstonAndTapeIn.class));
    this.vkbdDecoration = Objects.requireNonNull(vkbdDecoration);
  }

  public void setLastMouseEvent(final MouseEvent clickMouseEvent) {
    this.lastMouseClickEvent = clickMouseEvent;
  }

  public void render(final Component parent, final Graphics2D gfx, final Rectangle renderRectangle,
                     final boolean transparentIfNotFocused) {
    final PointerInfo pointerInfo = MouseInfo.getPointerInfo();
    final Point mousePoint = new Point(pointerInfo.getLocation());
    SwingUtilities.convertPointFromScreen(mousePoint, parent);

    if (transparentIfNotFocused) {
      gfx.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER,
          renderRectangle.contains(mousePoint) ? 1.0f : 0.5f));
    }
    gfx.drawImage(this.vkbdDecoration.getImage(), renderRectangle.x, renderRectangle.y,
        renderRectangle.width, renderRectangle.height, null);

    final MouseEvent lastClickEvent = this.lastMouseClickEvent;
    this.lastMouseClickEvent = null;
    processVkbMouseClick(renderRectangle, lastClickEvent);
    drawVkbState(gfx, renderRectangle);
  }

  private void drawVkbState(final Graphics2D gfx, final Rectangle keyboardArea) {
    long totalKeyboardState =
        ((this.mainKeyboard.getKeyState() & this.vkbKeysState) ^ ZXKEY_NONE) & ZXKEY_NONE;

    final double scaleX = (double) keyboardArea.width / this.vkbdDecoration.getWidth();
    final double scaleY = (double) keyboardArea.height / this.vkbdDecoration.getHeight();

    gfx.setColor(Color.GREEN);
    gfx.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.5f));
    int bitPos = 0;
    while (totalKeyboardState != 0) {
      if ((totalKeyboardState & 1L) != 0) {
        final Rectangle rectangle = this.vkbdDecoration.getKeyRectangleForBitIndex(bitPos);
        gfx.fillOval(keyboardArea.x + (int) Math.round(scaleX * rectangle.x),
            keyboardArea.y + (int) Math.round(scaleY * rectangle.y),
            (int) Math.round(scaleX * rectangle.width),
            (int) Math.round(scaleY * rectangle.height));
      }
      bitPos++;
      totalKeyboardState >>>= 1;
    }
  }

  public void preState(final boolean signalReset,
                       final boolean tstatesIntReached,
                       final boolean wallClockInt) {
    if (wallClockInt && this.ticksTillReleaseStickyKeys > 0) {
      this.ticksTillReleaseStickyKeys--;
      if (this.ticksTillReleaseStickyKeys == 0) {
        this.vkbKeysState |= VKB_STICKY_KEYS;
      }
    }
  }

  public void processVkbMouseClick(final Rectangle keyboardArea, final MouseEvent mouseEvent) {
    long result = this.vkbKeysState;

    final double scaleX = (double) keyboardArea.width / this.vkbdDecoration.getWidth();
    final double scaleY = (double) keyboardArea.height / this.vkbdDecoration.getHeight();

    if (mouseEvent != null && keyboardArea.contains(mouseEvent.getPoint())) {
      final Point normalized =
          new Point((int) Math.round((mouseEvent.getPoint().x - keyboardArea.x) / scaleX),
              (int) Math.round((mouseEvent.getPoint().y - keyboardArea.y) / scaleY));
      final int pressedKeyBits = this.vkbdDecoration.findPressedKeyBits(normalized);
      if (pressedKeyBits < 0) {
        return;
      }

      final long keyCode = KEY_TABLE[BIT2KEY[pressedKeyBits]];

      final boolean pressingEvent = mouseEvent.getID() == MouseEvent.MOUSE_PRESSED;

      if ((keyCode & ~VKB_STICKY_KEYS) != 0) {
        final long woSticky = keyCode & ~VKB_STICKY_KEYS;
        if (pressingEvent) {
          result &= ~woSticky;
        } else {
          result |= woSticky;
        }
      }

      if ((keyCode & VKB_STICKY_KEYS) != 0) {
        if (pressingEvent) {
          result ^= (keyCode & VKB_STICKY_KEYS);
          if ((result & VKB_STICKY_KEYS) == 0) {
            this.ticksTillReleaseStickyKeys = TICKS_BEFORE_RELEASE_STICKY;
          }
        }
      }
    }
    this.vkbKeysState = result;
  }

  public void doReset() {
    this.vkbKeysState = ZXKEY_NONE;
    this.ticksTillReleaseStickyKeys = 0;
    this.lastMouseClickEvent = null;
  }

  public long getKeyState() {
    return this.vkbKeysState;
  }

  public int getImageHeight() {
    return this.vkbdDecoration.getHeight();
  }

  public int getImageWidth() {
    return this.vkbdDecoration.getWidth();
  }
}
