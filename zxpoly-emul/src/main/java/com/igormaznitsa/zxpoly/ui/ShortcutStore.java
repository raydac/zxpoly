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

package com.igormaznitsa.zxpoly.ui;

import static java.awt.event.InputEvent.ALT_DOWN_MASK;
import static java.awt.event.InputEvent.ALT_GRAPH_DOWN_MASK;
import static java.awt.event.InputEvent.CTRL_DOWN_MASK;
import static java.awt.event.InputEvent.META_DOWN_MASK;
import static java.awt.event.InputEvent.SHIFT_DOWN_MASK;
import static java.awt.event.KeyEvent.VK_EQUALS;
import static java.awt.event.KeyEvent.VK_F;
import static java.awt.event.KeyEvent.VK_F1;
import static java.awt.event.KeyEvent.VK_F11;
import static java.awt.event.KeyEvent.VK_F12;
import static java.awt.event.KeyEvent.VK_F2;
import static java.awt.event.KeyEvent.VK_F3;
import static java.awt.event.KeyEvent.VK_F4;
import static java.awt.event.KeyEvent.VK_F5;
import static java.awt.event.KeyEvent.VK_F6;
import static java.awt.event.KeyEvent.VK_F8;
import static java.awt.event.KeyEvent.VK_MINUS;
import static java.awt.event.KeyEvent.VK_Q;
import static java.awt.event.KeyEvent.VK_SLASH;
import static java.awt.event.KeyEvent.VK_UNDEFINED;
import static java.util.logging.Level.WARNING;
import static javax.swing.KeyStroke.getKeyStroke;

import java.awt.Toolkit;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.logging.Logger;
import java.util.stream.Collectors;
import javax.swing.JMenuItem;
import javax.swing.KeyStroke;
import org.apache.commons.lang3.SystemUtils;

/**
 * Preference value is {@code actionId->shortcut,actionId->shortcut}.
 * A blank value, or any token that cannot be read, keeps every built-in shortcut.
 * An empty shortcut after {@code ->} clears that one action.
 */
public final class ShortcutStore {

  public static final int MODIFIER_MASK =
      SHIFT_DOWN_MASK | CTRL_DOWN_MASK | META_DOWN_MASK | ALT_DOWN_MASK | ALT_GRAPH_DOWN_MASK;

  private static final Logger LOGGER = Logger.getLogger(ShortcutStore.class.getName());
  private static final String PAIR_SEPARATOR = "->";
  private static final String ENTRY_SEPARATOR = ",";

  private final EnumMap<Action, KeyStroke> strokes;

  private ShortcutStore(final EnumMap<Action, KeyStroke> strokes) {
    this.strokes = new EnumMap<>(Action.class);
    for (final Action action : Action.values()) {
      if (!strokes.containsKey(action)) {
        throw new IllegalArgumentException("Missing shortcut for " + action.getId());
      }
      this.strokes.put(action, strokes.get(action));
    }
  }

  public static ShortcutStore defaults() {
    final EnumMap<Action, KeyStroke> strokes = new EnumMap<>(Action.class);
    for (final Action action : Action.values()) {
      strokes.put(action, action.defaultStroke());
    }
    return new ShortcutStore(strokes);
  }

  public static ShortcutStore load(final String encoded) {
    if (encoded == null || encoded.isBlank()) {
      return defaults();
    }
    try {
      return new ShortcutStore(parse(encoded));
    } catch (final IllegalArgumentException ex) {
      LOGGER.log(WARNING, "Keyboard shortcuts preference cannot be used, defaults were kept: {0}",
          ex.getMessage());
      return defaults();
    }
  }

  public static String encode(final Map<Action, KeyStroke> strokes) {
    requireComplete(strokes);
    requireUnique(strokes);
    return Arrays.stream(Action.values())
        .map(action -> action.getId() + PAIR_SEPARATOR + encodeStroke(strokes.get(action)))
        .collect(Collectors.joining(ENTRY_SEPARATOR));
  }

  public static String encodeStroke(final KeyStroke stroke) {
    if (stroke == null) {
      return "";
    }
    if (!canEncode(stroke)) {
      throw new IllegalArgumentException("Unsupported shortcut " + stroke);
    }
    return stroke.toString();
  }

  public static boolean canEncode(final KeyStroke stroke) {
    if (stroke == null || stroke.getKeyCode() == VK_UNDEFINED) {
      return false;
    }
    final KeyStroke parsed = getKeyStroke(stroke.toString());
    return parsed != null && parsed.getKeyCode() == stroke.getKeyCode();
  }

  public static String displayText(final KeyStroke stroke) {
    if (stroke == null) {
      return "None";
    }
    final String modifiers = InputEvent.getModifiersExText(stroke.getModifiers());
    final String key = KeyEvent.getKeyText(stroke.getKeyCode());
    if (modifiers == null || modifiers.isEmpty()) {
      return key;
    }
    return modifiers + "+" + key;
  }

  public static Optional<Action> findConflict(
      final Map<Action, KeyStroke> strokes,
      final Action action,
      final KeyStroke stroke) {
    if (stroke == null) {
      return Optional.empty();
    }
    return Arrays.stream(Action.values())
        .filter(other -> other != action && sameStroke(stroke, strokes.get(other)))
        .findFirst();
  }

  private static EnumMap<Action, KeyStroke> parse(final String encoded) {
    final EnumMap<Action, KeyStroke> strokes = new EnumMap<>(Action.class);
    for (final Action action : Action.values()) {
      strokes.put(action, action.defaultStroke());
    }

    final Set<Action> assigned = EnumSet.noneOf(Action.class);
    for (final String token : encoded.split(ENTRY_SEPARATOR, -1)) {
      final String entry = token.strip();
      if (!entry.isEmpty()) {
        assign(strokes, assigned, entry);
      }
    }
    requireUnique(strokes);
    return strokes;
  }

  private static void assign(
      final EnumMap<Action, KeyStroke> strokes,
      final Set<Action> assigned,
      final String entry) {
    final int separator = entry.indexOf(PAIR_SEPARATOR);
    if (separator <= 0) {
      throw new IllegalArgumentException("Expected actionId->shortcut but found '" + entry + "'");
    }

    final Action action = Action.find(entry.substring(0, separator).strip())
        .orElseThrow(() -> new IllegalArgumentException("Unknown shortcut action '" + entry + "'"));
    if (!assigned.add(action)) {
      throw new IllegalArgumentException("Shortcut repeated for " + action.getId());
    }
    strokes.put(action, parseStroke(entry.substring(separator + PAIR_SEPARATOR.length()).strip()));
  }

  private static KeyStroke parseStroke(final String text) {
    if (text.isEmpty()) {
      return null;
    }
    final KeyStroke parsed = getKeyStroke(text);
    if (parsed == null || parsed.getKeyCode() == VK_UNDEFINED || !canEncode(parsed)) {
      throw new IllegalArgumentException("Unreadable shortcut '" + text + "'");
    }
    return getKeyStroke(parsed.getKeyCode(), downModifiers(parsed.getModifiers()));
  }

  private static void requireComplete(final Map<Action, KeyStroke> strokes) {
    for (final Action action : Action.values()) {
      if (!strokes.containsKey(action)) {
        throw new IllegalArgumentException("Missing shortcut for " + action.getId());
      }
    }
  }

  private static void requireUnique(final Map<Action, KeyStroke> strokes) {
    for (final Action action : Action.values()) {
      final KeyStroke stroke = strokes.get(action);
      if (stroke != null && findConflict(strokes, action, stroke).isPresent()) {
        throw new IllegalArgumentException("Shortcut " + stroke + " is used more than once");
      }
    }
  }

  private static boolean sameStroke(final KeyStroke left, final KeyStroke right) {
    if (left == null || right == null) {
      return false;
    }
    return left.getKeyCode() == right.getKeyCode()
        && downModifiers(left.getModifiers()) == downModifiers(right.getModifiers());
  }

  private static int downModifiers(final int modifiers) {
    return modifiers & MODIFIER_MASK;
  }

  public Optional<KeyStroke> getStroke(final Action action) {
    return Optional.ofNullable(this.strokes.get(action));
  }

  public void install(final JMenuItem item, final Action action) {
    item.setAccelerator(this.getStroke(action).orElse(null));
  }

  public boolean matches(final KeyEvent event, final Action action) {
    final KeyStroke stroke = this.strokes.get(action);
    if (stroke == null || event.getKeyCode() == VK_UNDEFINED) {
      return false;
    }
    return event.getKeyCode() == stroke.getKeyCode()
        && downModifiers(event.getModifiersEx()) == downModifiers(stroke.getModifiers());
  }

  public enum Action {
    FILE_EXIT("file.exit", "File", "Exit"),
    TAPE_PLAY("tape.play", "Tape", "Play"),
    VIEW_FULL_SCREEN("view.fullScreen", "View", "Full Screen"),
    VIEW_ZOOM_IN("view.zoomIn", "View", "Zoom In"),
    VIEW_ZOOM_OUT("view.zoomOut", "View", "Zoom Out"),
    VIEW_VIRTUAL_KEYBOARD("view.virtualKeyboard", "View", "Virtual keyboard"),
    SERVICE_RESET("service.reset", "Service", "Reset"),
    SERVICE_MAGIC("service.magic", "Service", "Magic button"),
    SERVICE_SCREENSHOT("service.screenshot", "Service", "Make Screenshot"),
    OPTIONS_ZX_KEYBOARD_OFF("options.keyboardOff", "Options", "ZX-Keyboard Off"),
    OPTIONS_TURBO("options.turbo", "Options", "Turbo"),
    HELP_ABOUT("help.about", "Help", "Help");

    private final String id;
    private final String menu;
    private final String title;

    Action(final String id, final String menu, final String title) {
      this.id = id;
      this.menu = menu;
      this.title = title;
    }

    public static Optional<Action> find(final String id) {
      return Arrays.stream(values())
          .filter(action -> action.id.equals(id))
          .findFirst();
    }

    public String getId() {
      return this.id;
    }

    public String getMenu() {
      return this.menu;
    }

    public String getTitle() {
      return this.title;
    }

    public KeyStroke defaultStroke() {
      final int menuShortcut = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
      return switch (this) {
        case FILE_EXIT -> {
          if (SystemUtils.IS_OS_MAC) {
            yield getKeyStroke(VK_Q, menuShortcut);
          }
          yield getKeyStroke(VK_F4, ALT_DOWN_MASK);
        }
        case TAPE_PLAY -> getKeyStroke(VK_F4, 0);
        case VIEW_FULL_SCREEN -> {
          if (SystemUtils.IS_OS_MAC) {
            yield getKeyStroke(VK_F, CTRL_DOWN_MASK | menuShortcut);
          }
          yield getKeyStroke(VK_F11, 0);
        }
        case VIEW_ZOOM_IN -> getKeyStroke(VK_EQUALS, menuShortcut);
        case VIEW_ZOOM_OUT -> getKeyStroke(VK_MINUS, menuShortcut);
        case VIEW_VIRTUAL_KEYBOARD -> getKeyStroke(VK_F5, 0);
        case SERVICE_RESET -> getKeyStroke(VK_F12, 0);
        case SERVICE_MAGIC -> getKeyStroke(VK_F2, 0);
        case SERVICE_SCREENSHOT -> getKeyStroke(VK_F8, 0);
        case OPTIONS_ZX_KEYBOARD_OFF -> getKeyStroke(VK_F6, 0);
        case OPTIONS_TURBO -> getKeyStroke(VK_F3, 0);
        case HELP_ABOUT -> {
          if (SystemUtils.IS_OS_MAC) {
            yield getKeyStroke(VK_SLASH, SHIFT_DOWN_MASK | menuShortcut);
          }
          yield getKeyStroke(VK_F1, 0);
        }
      };
    }
  }
}
