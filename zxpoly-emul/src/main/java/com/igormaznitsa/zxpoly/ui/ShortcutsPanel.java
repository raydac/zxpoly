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

import static com.igormaznitsa.zxpoly.ui.ShortcutStore.MODIFIER_MASK;
import static com.igormaznitsa.zxpoly.ui.ShortcutStore.displayText;
import static com.igormaznitsa.zxpoly.ui.ShortcutStore.findConflict;
import static java.awt.BorderLayout.CENTER;
import static java.awt.BorderLayout.EAST;
import static java.awt.BorderLayout.NORTH;
import static java.awt.BorderLayout.SOUTH;
import static java.awt.BorderLayout.WEST;
import static java.awt.FlowLayout.LEFT;
import static java.awt.FlowLayout.RIGHT;
import static java.awt.event.KeyEvent.KEY_PRESSED;
import static java.awt.event.KeyEvent.VK_ALT;
import static java.awt.event.KeyEvent.VK_ALT_GRAPH;
import static java.awt.event.KeyEvent.VK_BACK_SPACE;
import static java.awt.event.KeyEvent.VK_CONTROL;
import static java.awt.event.KeyEvent.VK_DELETE;
import static java.awt.event.KeyEvent.VK_ENTER;
import static java.awt.event.KeyEvent.VK_ESCAPE;
import static java.awt.event.KeyEvent.VK_META;
import static java.awt.event.KeyEvent.VK_SHIFT;
import static javax.swing.BorderFactory.createCompoundBorder;
import static javax.swing.BorderFactory.createEmptyBorder;
import static javax.swing.BorderFactory.createMatteBorder;
import static javax.swing.JOptionPane.WARNING_MESSAGE;
import static javax.swing.JOptionPane.YES_NO_OPTION;
import static javax.swing.JOptionPane.YES_OPTION;
import static javax.swing.JOptionPane.showConfirmDialog;
import static javax.swing.KeyStroke.getKeyStroke;

import com.igormaznitsa.zxpoly.ui.ShortcutStore.Action;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.FontMetrics;
import java.awt.KeyEventDispatcher;
import java.awt.KeyboardFocusManager;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.EnumMap;
import java.util.Optional;
import javax.swing.AbstractAction;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.UIManager;
import javax.swing.table.AbstractTableModel;

/**
 * Editor for {@link ShortcutStore}. It changes the saved value only.
 * Menus keep the shortcuts loaded at startup.
 */
public final class ShortcutsPanel extends JPanel {

  private static final Action[] ACTIONS = Action.values();
  private static final String STANDING_NOTE =
      "<html>Double-click a row, then press the new keys. Escape cancels, Backspace clears.<br>"
          + "Saved shortcuts are used after the emulator is restarted.</html>";

  private final EnumMap<Action, KeyStroke> strokes = new EnumMap<>(Action.class);
  private final BindingTableModel model;
  private final JTable table;
  private final JLabel note = new JLabel(STANDING_NOTE);
  private final JButton clearButton = new JButton("Clear");
  private Action selected;
  private KeyEventDispatcher recordingDispatcher;

  public ShortcutsPanel() {
    super(new BorderLayout(0, 8));
    this.setBorder(createEmptyBorder(4, 8, 4, 8));
    this.copyFrom(ShortcutStore.defaults());
    this.model = new BindingTableModel(this.strokes);
    this.table = this.createTable();
    this.note.setBorder(createEmptyBorder(0, 2, 2, 2));
    this.add(this.note, NORTH);
    this.add(this.wrapTable(), CENTER);
    this.add(this.buildButtonBar(), SOUTH);
  }

  private static boolean isChordModifier(final int keyCode) {
    return switch (keyCode) {
      case VK_SHIFT, VK_CONTROL, VK_ALT, VK_META, VK_ALT_GRAPH -> true;
      default -> false;
    };
  }

  public void showEncoded(final String encoded) {
    this.stopRecording();
    this.copyFrom(ShortcutStore.load(encoded));
    this.table.clearSelection();
    this.model.refresh();
  }

  public String encodedValue() {
    return ShortcutStore.encode(this.strokes);
  }

  @Override
  public void setVisible(final boolean visible) {
    if (!visible) {
      this.stopRecording();
    }
    super.setVisible(visible);
  }

  @Override
  public void removeNotify() {
    this.stopRecording();
    super.removeNotify();
  }

  private JTable createTable() {
    final JTable shortcutTable = new JTable(this.model) {
      @Override
      public String getToolTipText(final MouseEvent event) {
        final int row = this.rowAtPoint(event.getPoint());
        if (row < 0) {
          return null;
        }
        return ACTIONS[this.convertRowIndexToModel(row)] == Action.VIEW_FULL_SCREEN
            ? "Escape also leaves full screen"
            : null;
      }
    };
    shortcutTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
    shortcutTable.setRowSelectionAllowed(true);
    shortcutTable.setColumnSelectionAllowed(false);
    shortcutTable.setFillsViewportHeight(true);
    shortcutTable.getTableHeader().setReorderingAllowed(false);
    shortcutTable.setAutoResizeMode(JTable.AUTO_RESIZE_SUBSEQUENT_COLUMNS);

    final FontMetrics metrics = shortcutTable.getFontMetrics(shortcutTable.getFont());
    final int shortcutWidth = Math.max(
        metrics.stringWidth("Press shortcut…"),
        metrics.stringWidth("Ctrl+Shift+Alt+F12")) + 28;
    shortcutTable.getColumnModel().getColumn(0).setPreferredWidth(110);
    shortcutTable.getColumnModel().getColumn(0).setMaxWidth(140);
    shortcutTable.getColumnModel().getColumn(1).setPreferredWidth(180);
    shortcutTable.getColumnModel().getColumn(2).setPreferredWidth(shortcutWidth);

    final int bodyHeight = shortcutTable.getRowCount() * shortcutTable.getRowHeight();
    shortcutTable.setPreferredScrollableViewportSize(new Dimension(460, bodyHeight));

    shortcutTable.getSelectionModel().addListSelectionListener(event -> {
      if (!event.getValueIsAdjusting()) {
        this.syncSelection();
      }
    });
    shortcutTable.addMouseListener(new MouseAdapter() {
      @Override
      public void mouseClicked(final MouseEvent event) {
        if (event.getClickCount() == 2) {
          recordSelected();
        }
      }
    });
    shortcutTable.getInputMap(JComponent.WHEN_FOCUSED)
        .put(getKeyStroke(VK_ENTER, 0), "record-shortcut");
    shortcutTable.getActionMap().put("record-shortcut", new AbstractAction() {
      @Override
      public void actionPerformed(final ActionEvent event) {
        recordSelected();
      }
    });
    return shortcutTable;
  }

  private JScrollPane wrapTable() {
    return new JScrollPane(this.table);
  }

  private JPanel buildButtonBar() {
    this.clearButton.setEnabled(false);
    this.clearButton.setToolTipText("Remove the shortcut from the selected action");
    this.clearButton.addActionListener(event -> this.clearSelected());

    final JButton defaults = new JButton("Default");
    defaults.setToolTipText("Restore the original shortcut for every action");
    defaults.addActionListener(event -> this.resetToDefaults());

    final JPanel left = new JPanel(new FlowLayout(LEFT, 0, 0));
    left.add(this.clearButton);
    final JPanel right = new JPanel(new FlowLayout(RIGHT, 0, 0));
    right.add(defaults);

    final JPanel bar = new JPanel(new BorderLayout());
    final Color line = UIManager.getColor("Separator.foreground");
    bar.setBorder(line == null
        ? createEmptyBorder(8, 0, 0, 0)
        : createCompoundBorder(createMatteBorder(1, 0, 0, 0, line), createEmptyBorder(8, 0, 0, 0)));
    bar.add(left, WEST);
    bar.add(right, EAST);
    return bar;
  }

  private void syncSelection() {
    final int row = this.table.getSelectedRow();
    final Action action = row < 0 ? null : ACTIONS[this.table.convertRowIndexToModel(row)];
    this.selected = action;
    this.clearButton.setEnabled(action != null);
    if (this.model.recording() != null && this.model.recording() != action) {
      this.stopRecording();
    }
  }

  private void recordSelected() {
    if (this.selected != null) {
      this.choose(this.selected);
    }
  }

  private void choose(final Action action) {
    if (this.model.recording() == action) {
      this.stopRecording();
      return;
    }
    this.startRecording(action);
  }

  private void startRecording(final Action action) {
    this.stopRecording();
    this.model.setRecording(action);
    this.selected = action;
    this.showRecordingNote(action);
    final int row = this.model.rowOf(action);
    if (row >= 0 && this.table.getSelectedRow() != row) {
      this.table.setRowSelectionInterval(row, row);
    }
    this.table.scrollRectToVisible(this.table.getCellRect(row, 0, true));
    this.recordingDispatcher = this::captureRecordingKey;
    KeyboardFocusManager.getCurrentKeyboardFocusManager()
        .addKeyEventDispatcher(this.recordingDispatcher);
  }

  private void stopRecording() {
    if (this.recordingDispatcher != null) {
      KeyboardFocusManager.getCurrentKeyboardFocusManager()
          .removeKeyEventDispatcher(this.recordingDispatcher);
      this.recordingDispatcher = null;
    }
    if (this.model.recording() == null) {
      return;
    }
    this.model.setRecording(null);
    this.showStandingNote();
  }

  private boolean captureRecordingKey(final KeyEvent event) {
    if (this.model.recording() == null) {
      return false;
    }
    event.consume();
    if (event.getID() != KEY_PRESSED || isChordModifier(event.getKeyCode())) {
      return true;
    }
    if (event.getKeyCode() == VK_ESCAPE) {
      this.stopRecording();
      return true;
    }
    if (event.getKeyCode() == VK_BACK_SPACE || event.getKeyCode() == VK_DELETE) {
      this.clearSelected();
      return true;
    }
    final KeyStroke stroke =
        getKeyStroke(event.getKeyCode(), event.getModifiersEx() & MODIFIER_MASK);
    if (ShortcutStore.canEncode(stroke)) {
      this.assignStroke(stroke);
    }
    return true;
  }

  private void assignStroke(final KeyStroke stroke) {
    final Action action = this.model.recording();
    this.stopRecording();
    if (action == null) {
      return;
    }

    final Optional<Action> conflict = findConflict(this.strokes, action, stroke);
    if (conflict.isPresent()) {
      final Action other = conflict.orElseThrow();
      if (!this.confirmMove(other, stroke)) {
        this.selected = action;
        this.startRecording(action);
        return;
      }
      this.strokes.put(other, null);
    }

    this.strokes.put(action, stroke);
    this.selected = action;
    this.clearButton.setEnabled(true);
    this.model.refresh();
  }

  private boolean confirmMove(final Action other, final KeyStroke stroke) {
    return showConfirmDialog(
        this,
        displayText(stroke) + " is already used by " + other.getMenu() + " → " + other.getTitle()
            + ".\nMove it to the selected action?",
        "Shortcut already used",
        YES_NO_OPTION,
        WARNING_MESSAGE) == YES_OPTION;
  }

  private void clearSelected() {
    final Action action = this.model.recording() == null ? this.selected : this.model.recording();
    if (action == null) {
      return;
    }
    this.stopRecording();
    this.selected = action;
    this.strokes.put(action, null);
    this.clearButton.setEnabled(true);
    this.model.refresh();
  }

  private void resetToDefaults() {
    this.stopRecording();
    if (showConfirmDialog(
        this,
        "Reset all shortcuts to their defaults?\nThe change is saved when you press OK.",
        "Default shortcuts",
        YES_NO_OPTION,
        WARNING_MESSAGE) != YES_OPTION) {
      return;
    }
    this.copyFrom(ShortcutStore.defaults());
    this.model.refresh();
  }

  private void copyFrom(final ShortcutStore store) {
    for (final Action action : ACTIONS) {
      this.strokes.put(action, store.getStroke(action).orElse(null));
    }
  }

  private void showStandingNote() {
    this.note.setText(STANDING_NOTE);
  }

  private void showRecordingNote(final Action action) {
    this.note.setText("<html>Press the new shortcut for " + action.getMenu() + " → "
        + action.getTitle() + ". Escape cancels.</html>");
  }

  private static final class BindingTableModel extends AbstractTableModel {
    private final EnumMap<Action, KeyStroke> strokes;
    private Action recording;

    private BindingTableModel(final EnumMap<Action, KeyStroke> strokes) {
      this.strokes = strokes;
    }

    private Action recording() {
      return this.recording;
    }

    private void setRecording(final Action action) {
      final int previous = this.rowOf(this.recording);
      this.recording = action;
      final int current = this.rowOf(action);
      if (previous >= 0) {
        this.fireTableCellUpdated(previous, 2);
      }
      if (current >= 0 && current != previous) {
        this.fireTableCellUpdated(current, 2);
      }
    }

    private void refresh() {
      this.fireTableRowsUpdated(0, ACTIONS.length - 1);
    }

    private int rowOf(final Action action) {
      if (action == null) {
        return -1;
      }
      for (int index = 0; index < ACTIONS.length; index++) {
        if (ACTIONS[index] == action) {
          return index;
        }
      }
      return -1;
    }

    @Override
    public int getRowCount() {
      return ACTIONS.length;
    }

    @Override
    public int getColumnCount() {
      return 3;
    }

    @Override
    public String getColumnName(final int column) {
      return switch (column) {
        case 0 -> "Menu";
        case 1 -> "Action";
        case 2 -> "Shortcut";
        default -> "";
      };
    }

    @Override
    public Object getValueAt(final int row, final int column) {
      final Action action = ACTIONS[row];
      return switch (column) {
        case 0 -> action.getMenu();
        case 1 -> action.getTitle();
        case 2 ->
            action == this.recording ? "Press shortcut…" : displayText(this.strokes.get(action));
        default -> "";
      };
    }

    @Override
    public boolean isCellEditable(final int row, final int column) {
      return false;
    }
  }
}
