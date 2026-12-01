package com.igormaznitsa.zxpoly.ui;

import static com.igormaznitsa.zxpoly.ui.ShortcutStore.MODIFIER_MASK;
import static java.awt.event.InputEvent.ALT_DOWN_MASK;
import static java.awt.event.InputEvent.CTRL_DOWN_MASK;
import static java.awt.event.InputEvent.META_DOWN_MASK;
import static java.awt.event.InputEvent.SHIFT_DOWN_MASK;
import static java.awt.event.KeyEvent.VK_ENTER;
import static java.awt.event.KeyEvent.VK_EQUALS;
import static java.awt.event.KeyEvent.VK_F1;
import static java.awt.event.KeyEvent.VK_F12;
import static java.awt.event.KeyEvent.VK_F2;
import static java.awt.event.KeyEvent.VK_F4;
import static java.awt.event.KeyEvent.VK_F9;
import static javax.swing.KeyStroke.getKeyStroke;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import com.igormaznitsa.zxpoly.ui.ShortcutStore.Action;
import java.awt.Toolkit;
import java.awt.event.KeyEvent;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.Set;
import javax.swing.JMenuItem;
import javax.swing.KeyStroke;
import org.apache.commons.lang3.SystemUtils;
import org.junit.Test;

public class ShortcutStoreTest {

  private static EnumMap<Action, KeyStroke> copy(final ShortcutStore store) {
    final EnumMap<Action, KeyStroke> strokes = new EnumMap<>(Action.class);
    for (final Action action : Action.values()) {
      strokes.put(action, store.getStroke(action).orElse(null));
    }
    return strokes;
  }

  private static int down(final KeyStroke stroke) {
    return stroke.getModifiers() & MODIFIER_MASK;
  }

  private static void assertSameStroke(final KeyStroke expected, final KeyStroke actual) {
    assertEquals(expected.getKeyCode(), actual.getKeyCode());
    assertEquals(down(expected), down(actual));
  }

  @Test
  public void testDefaultsRoundTripAndStayUnique() {
    final ShortcutStore defaults = ShortcutStore.defaults();
    final ShortcutStore loaded = ShortcutStore.load(ShortcutStore.encode(copy(defaults)));
    final Set<String> seen = new HashSet<>();

    for (final Action action : Action.values()) {
      final KeyStroke stroke = loaded.getStroke(action).orElseThrow();
      assertEquals(defaults.getStroke(action).orElseThrow().getKeyCode(), stroke.getKeyCode());
      assertEquals(down(defaults.getStroke(action).orElseThrow()), down(stroke));
      assertTrue(seen.add(stroke.getKeyCode() + ":" + down(stroke)));
    }
  }

  @Test
  public void testBuiltInKeys() {
    final ShortcutStore store = ShortcutStore.defaults();
    final int menuShortcut = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
    final KeyStroke exit = store.getStroke(Action.FILE_EXIT).orElseThrow();
    final KeyStroke fullScreen = store.getStroke(Action.VIEW_FULL_SCREEN).orElseThrow();
    final KeyStroke help = store.getStroke(Action.HELP_ABOUT).orElseThrow();
    if (SystemUtils.IS_OS_MAC) {
      assertEquals(KeyEvent.VK_Q, exit.getKeyCode());
      assertEquals(menuShortcut, down(exit));
      assertEquals(KeyEvent.VK_F, fullScreen.getKeyCode());
      assertEquals(CTRL_DOWN_MASK | menuShortcut, down(fullScreen));
      assertEquals(KeyEvent.VK_SLASH, help.getKeyCode());
      assertEquals(SHIFT_DOWN_MASK | menuShortcut, down(help));
    } else {
      assertEquals(VK_F4, exit.getKeyCode());
      assertEquals(ALT_DOWN_MASK, down(exit));
      assertEquals(KeyEvent.VK_F11, fullScreen.getKeyCode());
      assertEquals(0, down(fullScreen));
      assertEquals(VK_F1, help.getKeyCode());
      assertEquals(0, down(help));
    }
    assertEquals(VK_F4, store.getStroke(Action.TAPE_PLAY).orElseThrow().getKeyCode());
    assertEquals(0, down(store.getStroke(Action.TAPE_PLAY).orElseThrow()));
    assertEquals(VK_EQUALS, store.getStroke(Action.VIEW_ZOOM_IN).orElseThrow().getKeyCode());
    assertEquals(menuShortcut, down(store.getStroke(Action.VIEW_ZOOM_IN).orElseThrow()));
    assertEquals(menuShortcut, down(store.getStroke(Action.VIEW_ZOOM_OUT).orElseThrow()));
    assertEquals("None", ShortcutStore.displayText(null));
    assertFalse(ShortcutStore.displayText(help).isBlank());
  }

  @Test
  public void testBlankOrBrokenValueKeepsDefaults() {
    final KeyStroke exit = ShortcutStore.defaults().getStroke(Action.FILE_EXIT).orElseThrow();
    final KeyStroke help = ShortcutStore.defaults().getStroke(Action.HELP_ABOUT).orElseThrow();
    assertSameStroke(exit, ShortcutStore.load(null).getStroke(Action.FILE_EXIT).orElseThrow());
    assertSameStroke(exit, ShortcutStore.load("  ").getStroke(Action.FILE_EXIT).orElseThrow());
    assertSameStroke(exit,
        ShortcutStore.load("not a map").getStroke(Action.FILE_EXIT).orElseThrow());
    assertSameStroke(exit,
        ShortcutStore.load("file.exit->pressed NO_SUCH_KEY").getStroke(Action.FILE_EXIT)
            .orElseThrow());
    assertSameStroke(exit,
        ShortcutStore.load("missing.action->pressed F9").getStroke(Action.FILE_EXIT).orElseThrow());
    assertSameStroke(help,
        ShortcutStore.load("help.about->pressed F2").getStroke(Action.HELP_ABOUT).orElseThrow());
    assertEquals(VK_F2,
        ShortcutStore.load("file.exit->pressed F9,file.exit->pressed F8")
            .getStroke(Action.SERVICE_MAGIC).orElseThrow().getKeyCode());
    assertSameStroke(exit,
        ShortcutStore.load("file.exit->pressed F9,file.exit->pressed F8")
            .getStroke(Action.FILE_EXIT).orElseThrow());
  }

  @Test
  public void testOverrideClearAndModifiers() {
    final ShortcutStore overridden = ShortcutStore.load(" file.exit -> pressed F9 ,");
    assertEquals(VK_F9, overridden.getStroke(Action.FILE_EXIT).orElseThrow().getKeyCode());
    assertEquals(
        ShortcutStore.defaults().getStroke(Action.HELP_ABOUT).orElseThrow().getKeyCode(),
        overridden.getStroke(Action.HELP_ABOUT).orElseThrow().getKeyCode());

    final EnumMap<Action, KeyStroke> cleared = copy(ShortcutStore.defaults());
    cleared.put(Action.FILE_EXIT, null);
    final KeyStroke chord = getKeyStroke(VK_F12,
        SHIFT_DOWN_MASK | CTRL_DOWN_MASK | ALT_DOWN_MASK | META_DOWN_MASK);
    cleared.put(Action.SERVICE_RESET, chord);

    final ShortcutStore loaded = ShortcutStore.load(ShortcutStore.encode(cleared));
    assertTrue(loaded.getStroke(Action.FILE_EXIT).isEmpty());
    final KeyStroke reset = loaded.getStroke(Action.SERVICE_RESET).orElseThrow();
    assertEquals(VK_F12, reset.getKeyCode());
    assertEquals(SHIFT_DOWN_MASK | CTRL_DOWN_MASK | ALT_DOWN_MASK | META_DOWN_MASK, down(reset));
  }

  @Test
  public void testNamedKeysRoundTrip() throws Exception {
    for (final Field field : KeyEvent.class.getFields()) {
      if (field.getType() != int.class
          || !Modifier.isStatic(field.getModifiers())
          || !field.getName().startsWith("VK_")) {
        continue;
      }
      final int code = field.getInt(null);
      final KeyStroke stroke = getKeyStroke(code, CTRL_DOWN_MASK);
      if (!ShortcutStore.canEncode(stroke)) {
        continue;
      }
      final KeyStroke parsed = getKeyStroke(ShortcutStore.encodeStroke(stroke));
      assertEquals(field.getName(), code, parsed.getKeyCode());
      assertEquals(field.getName(), CTRL_DOWN_MASK, parsed.getModifiers() & MODIFIER_MASK);
    }
    assertTrue(ShortcutStore.canEncode(getKeyStroke(VK_ENTER, 0)));
  }

  @Test
  public void testInstallAndRejectDuplicateMap() {
    final JMenuItem item = new JMenuItem("Reset");
    ShortcutStore.defaults().install(item, Action.SERVICE_RESET);
    assertEquals(VK_F12, item.getAccelerator().getKeyCode());

    final EnumMap<Action, KeyStroke> duplicated = copy(ShortcutStore.defaults());
    duplicated.put(Action.HELP_ABOUT, duplicated.get(Action.SERVICE_MAGIC));
    assertThrows(IllegalArgumentException.class, () -> ShortcutStore.encode(duplicated));
  }
}
