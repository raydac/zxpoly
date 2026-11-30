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

import static java.util.Locale.ROOT;
import static javax.swing.JOptionPane.ERROR_MESSAGE;
import static javax.swing.JOptionPane.INFORMATION_MESSAGE;
import static javax.swing.JOptionPane.WARNING_MESSAGE;
import static javax.swing.JOptionPane.YES_NO_OPTION;
import static javax.swing.JOptionPane.YES_OPTION;
import static javax.swing.JOptionPane.showConfirmDialog;
import static javax.swing.JOptionPane.showMessageDialog;

import com.igormaznitsa.zxpoly.components.Motherboard;
import com.igormaznitsa.zxpoly.trainers.PokApplier;
import com.igormaznitsa.zxpoly.trainers.PokFile;
import com.igormaznitsa.zxpoly.trainers.PokFile.Poke;
import com.igormaznitsa.zxpoly.trainers.PokeEditorSession;
import com.igormaznitsa.zxpoly.trainers.PokeEditorSession.EditableCheat;
import com.igormaznitsa.zxpoly.trainers.TrainerPok;
import com.igormaznitsa.zxpoly.utils.Utils;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Frame;
import java.awt.Toolkit;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.io.IOException;
import java.text.ParseException;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.IntStream;
import javax.swing.AbstractAction;
import javax.swing.AbstractCellEditor;
import javax.swing.Action;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.ImageIcon;
import javax.swing.InputMap;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingConstants;
import javax.swing.UIManager;
import javax.swing.border.EmptyBorder;
import javax.swing.border.TitledBorder;
import javax.swing.event.MouseInputAdapter;
import javax.swing.filechooser.FileFilter;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.JTableHeader;
import javax.swing.table.TableCellEditor;

public final class PokeEditorDialog extends JDialog {
  private static final long serialVersionUID = 4817263540192837465L;

  private final Motherboard board;
  private final PokeEditorSession session = new PokeEditorSession();
  private final CheatModel cheatModel = new CheatModel();
  private final LineModel lineModel = new LineModel();
  private final JTable cheatTable = this.cheatTable();
  private final JTable lineTable = this.lineTable();
  private final JLabel status = new JLabel("New file");
  private final JButton applyButton =
      this.button("Apply", "ok.png", "Write checked cheats into memory", KeyEvent.VK_A);
  private final JButton saveButton =
      this.button("Save", "save_snapshot.png", "Save the .pok file as", KeyEvent.VK_S);
  private final JButton loadButton =
      this.button("Load", "poke.png", "Load a .pok file", KeyEvent.VK_L);
  private final JButton closeButton =
      this.button("Close", "cancel.png", "Close the editor", KeyEvent.VK_C);
  private final JButton removeCheatButton =
      this.button("Remove", null, "Remove the selected cheat", -1);
  private final JButton addLineButton = this.button("Add", null, "Add a poke line", -1);
  private final JButton removeLineButton =
      this.button("Remove", null, "Remove the selected poke lines", -1);
  private File folder;

  public PokeEditorDialog(final Frame owner, final Motherboard board, final File folder) {
    super(owner, "Edit poke", true);
    this.board = board;
    this.folder = folder;
    this.buildUi();
    this.wireSelection();
    this.bindKeys();
    this.setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
    this.addWindowListener(new WindowAdapter() {
      @Override
      public void windowClosing(final WindowEvent event) {
        closeEditor();
      }
    });
    this.refreshChrome();
    this.pack();
    this.setMinimumSize(new Dimension(760, 440));
    this.setLocationRelativeTo(owner);
  }

  private static void sameWidth(final JButton... buttons) {
    final int width = Arrays.stream(buttons)
        .mapToInt(button -> button.getPreferredSize().width)
        .max()
        .orElse(0);
    final Dimension size = new Dimension(width + 12, buttons[0].getPreferredSize().height);
    Arrays.stream(buttons).forEach(button -> button.setPreferredSize(size));
  }

  private static void headerTips(final JTable table, final String... tips) {
    table.getTableHeader().addMouseMotionListener(new MouseInputAdapter() {
      @Override
      public void mouseMoved(final MouseEvent event) {
        final JTableHeader header = table.getTableHeader();
        final int column = header.columnAtPoint(event.getPoint());
        header.setToolTipText(column < 0 || column >= tips.length ? null : tips[column]);
      }
    });
  }

  private static Action action(final Consumer<ActionEvent> consumer) {
    return new AbstractAction() {
      @Override
      public void actionPerformed(final ActionEvent event) {
        consumer.accept(event);
      }
    };
  }

  public Optional<File> folder() {
    return Optional.ofNullable(this.folder);
  }

  private void buildUi() {
    final JPanel root = new JPanel(new BorderLayout(0, 12));
    root.setBorder(new EmptyBorder(12, 14, 12, 14));
    root.add(this.header(), BorderLayout.NORTH);
    root.add(this.split(), BorderLayout.CENTER);
    root.add(this.footer(), BorderLayout.SOUTH);
    this.setContentPane(root);

    this.applyButton.addActionListener(event -> this.applyPokes());
    this.saveButton.addActionListener(event -> this.savePokeFile());
    this.loadButton.addActionListener(event -> this.loadPokeFile());
    this.closeButton.addActionListener(event -> this.closeEditor());
  }

  private JComponent header() {
    final JLabel hint = new JLabel(
        "<html><body style='width:720px'>Tick <b>On</b>, then Apply writes those cheats into memory. "
            +
            "Value <b>256</b> asks for a byte. Bank <b>8</b> is the current address.</body></html>");
    final Color hintColor = UIManager.getColor("Label.disabledForeground");
    if (hintColor != null) {
      hint.setForeground(hintColor);
    }
    return hint;
  }

  private JSplitPane split() {
    final JSplitPane split =
        new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, this.cheatPanel(), this.linePanel());
    split.setResizeWeight(0.38);
    split.setContinuousLayout(true);
    split.setBorder(BorderFactory.createEmptyBorder());
    split.setDividerSize(8);
    return split;
  }

  private JComponent cheatPanel() {
    final JPanel panel = this.titled("Cheats");
    panel.add(this.scroll(this.cheatTable, 300, 280), BorderLayout.CENTER);
    final JButton add = this.button("Add", null, "Add a cheat", -1);
    add.addActionListener(event -> this.addCheat());
    this.removeCheatButton.addActionListener(event -> this.removeCheat());
    panel.add(this.tools(add, this.removeCheatButton), BorderLayout.SOUTH);
    return panel;
  }

  private JComponent linePanel() {
    final JPanel panel = this.titled("Poke lines");
    panel.add(this.scroll(this.lineTable, 460, 280), BorderLayout.CENTER);
    this.addLineButton.addActionListener(event -> this.addLine());
    this.removeLineButton.addActionListener(event -> this.removeLines());
    panel.add(this.tools(this.addLineButton, this.removeLineButton), BorderLayout.SOUTH);
    return panel;
  }

  private JPanel titled(final String title) {
    final JPanel panel = new JPanel(new BorderLayout(0, 8));
    panel.setBorder(BorderFactory.createCompoundBorder(
        new TitledBorder(title),
        new EmptyBorder(4, 6, 6, 6)));
    return panel;
  }

  private JScrollPane scroll(final JTable table, final int width, final int height) {
    final JScrollPane scroll = new JScrollPane(table);
    scroll.setPreferredSize(new Dimension(width, height));
    return scroll;
  }

  private JPanel tools(final JButton add, final JButton remove) {
    final JPanel tools = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
    tools.setOpaque(false);
    tools.add(add);
    tools.add(remove);
    return tools;
  }

  private JPanel footer() {
    sameWidth(this.applyButton, this.saveButton, this.loadButton, this.closeButton);
    final JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
    actions.setOpaque(false);
    actions.add(this.applyButton);
    actions.add(this.saveButton);
    actions.add(this.loadButton);
    actions.add(Box.createHorizontalStrut(12));
    actions.add(this.closeButton);

    final JPanel footer = new JPanel(new BorderLayout(12, 0));
    footer.setOpaque(false);
    final Color line = UIManager.getColor("Separator.foreground");
    footer.setBorder(BorderFactory.createCompoundBorder(
        BorderFactory.createMatteBorder(1, 0, 0, 0, line == null ? Color.GRAY : line),
        new EmptyBorder(10, 0, 0, 0)));
    this.status.setFont(this.status.getFont().deriveFont(Font.PLAIN));
    footer.add(this.status, BorderLayout.CENTER);
    footer.add(actions, BorderLayout.EAST);
    return footer;
  }

  private JTable cheatTable() {
    final JTable table = this.table(this.cheatModel, false);
    table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
    table.getColumnModel().getColumn(0).setPreferredWidth(64);
    table.getColumnModel().getColumn(0).setMaxWidth(72);
    table.getColumnModel().getColumn(1).setPreferredWidth(220);
    headerTips(table, "Write this cheat when Apply is pressed",
        "Cheat name written to the .pok file");
    return table;
  }

  private JTable lineTable() {
    final JTable table = this.table(this.lineModel, true);
    table.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
    table.getColumnModel().getColumn(0).setCellEditor(new NumberCellEditor(0, PokFile.ANY_BANK));
    table.getColumnModel().getColumn(1).setCellEditor(new NumberCellEditor(0, 0xFFFF));
    table.getColumnModel().getColumn(2).setCellEditor(new NumberCellEditor(0, PokFile.USER_VALUE));
    table.getColumnModel().getColumn(3).setCellEditor(new NumberCellEditor(0, 255));
    final int[] widths = {72, 110, 90, 100};
    for (int column = 0; column < widths.length; column++) {
      table.getColumnModel().getColumn(column).setPreferredWidth(widths[column]);
    }
    headerTips(
        table,
        "0–7 is a 128K page, 8 is the current address",
        "Address 0–65535",
        "Byte to write, or 256 to ask when applied",
        "Byte restored when the cheat is turned off");
    return table;
  }

  private void wireSelection() {
    this.cheatTable.getSelectionModel().addListSelectionListener(event -> {
      if (!event.getValueIsAdjusting()) {
        this.commit(this.lineTable);
        this.showSelectedCheat();
      }
    });
    this.lineTable.getSelectionModel().addListSelectionListener(event -> {
      if (!event.getValueIsAdjusting()) {
        this.refreshChrome();
      }
    });
  }

  private JTable table(final AbstractTableModel model, final boolean monospaced) {
    final JTable table = new JTable(model);
    table.setRowHeight(24);
    table.setFillsViewportHeight(true);
    table.setAutoCreateRowSorter(false);
    table.getTableHeader().setReorderingAllowed(false);
    table.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
    if (monospaced) {
      table.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
    }
    return table;
  }

  private void bindKeys() {
    final JComponent root = this.getRootPane();
    final InputMap input = root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW);
    input.put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "close-poke");
    input.put(
        KeyStroke.getKeyStroke(KeyEvent.VK_S,
            Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx()),
        "save-poke");
    root.getActionMap().put("close-poke", action(event -> this.cancelOrClose()));
    root.getActionMap().put("save-poke", action(event -> this.savePokeFile()));
  }

  private void showSelectedCheat() {
    final int index = this.cheatTable.getSelectedRow();
    this.lineModel.show(index < 0 ? List.of() : this.session.cheatAt(index).lines());
    this.refreshChrome();
  }

  private void addCheat() {
    if (!this.commitEditors()) {
      return;
    }
    final int index = this.session.addCheat();
    this.cheatModel.fireTableRowsInserted(index, index);
    this.cheatTable.setRowSelectionInterval(index, index);
    this.editCheatName(index);
    this.refreshChrome();
  }

  private void removeCheat() {
    final int index = this.cheatTable.getSelectedRow();
    if (index < 0 || !this.commitEditors()) {
      return;
    }
    this.session.removeCheat(index);
    this.cheatModel.fireTableRowsDeleted(index, index);
    if (this.session.cheatCount() == 0) {
      this.showSelectedCheat();
      return;
    }
    final int next = Math.min(index, this.session.cheatCount() - 1);
    this.cheatTable.setRowSelectionInterval(next, next);
    this.refreshChrome();
  }

  private void addLine() {
    final int cheat = this.cheatTable.getSelectedRow();
    if (cheat < 0 || !this.commitEditors()) {
      return;
    }
    this.session.addLine(cheat);
    final int row = this.session.cheatAt(cheat).lines().size() - 1;
    this.lineModel.fireTableRowsInserted(row, row);
    this.lineTable.setRowSelectionInterval(row, row);
    this.editAddress(row);
    this.refreshChrome();
  }

  private void removeLines() {
    final int cheat = this.cheatTable.getSelectedRow();
    final int[] rows = this.lineTable.getSelectedRows();
    if (cheat < 0 || rows.length == 0 || !this.commitEditors()) {
      return;
    }
    for (int index = rows.length - 1; index >= 0; index--) {
      this.session.removeLine(cheat, rows[index]);
    }
    this.lineModel.fireTableDataChanged();
    this.refreshChrome();
  }

  private void applyPokes() {
    if (!this.commitEditors()) {
      return;
    }
    final Optional<PokFile> chosen;
    try {
      chosen = this.session.checkedFile();
    } catch (final IllegalArgumentException ex) {
      this.showError("Can't apply pokes", ex);
      return;
    }
    if (chosen.isEmpty()) {
      showMessageDialog(this, "Check the cheats to apply.", "Apply pokes", INFORMATION_MESSAGE);
      return;
    }
    final int applied = PokApplier.apply(this, this.board, chosen.orElseThrow().cheats());
    this.status.setText(String.format(ROOT, "Applied pokes: %d", applied));
  }

  private void savePokeFile() {
    if (!this.commitEditors()) {
      return;
    }
    final PokFile pok;
    try {
      pok = this.session.toPokFile();
    } catch (final IllegalArgumentException ex) {
      this.showError("Can't save poke file", ex);
      return;
    }
    final Optional<File> target = this.chooseFile(true);
    if (target.isEmpty()) {
      return;
    }
    try {
      pok.write(target.get());
    } catch (final IOException ex) {
      this.showError("Can't save poke file", ex);
      return;
    }
    this.session.rememberSaved(target.get());
    this.folder = target.get().getParentFile();
    this.refreshChrome();
  }

  private void loadPokeFile() {
    if (!this.commitEditors()) {
      return;
    }
    if (this.session.isDirty()
        &&
        !this.confirm("The poke file has unsaved changes. Discard them and load another file?")) {
      return;
    }
    final Optional<File> selected = this.chooseFile(false);
    if (selected.isEmpty()) {
      return;
    }
    try {
      this.session.load(selected.get(), PokFile.read(selected.get()));
    } catch (final IOException | IllegalArgumentException ex) {
      this.showError("Can't read poke file", ex);
      return;
    }
    this.folder = selected.get().getParentFile();
    this.cheatModel.fireTableDataChanged();
    if (this.session.cheatCount() > 0) {
      this.cheatTable.setRowSelectionInterval(0, 0);
    } else {
      this.showSelectedCheat();
    }
    this.refreshChrome();
  }

  private void cancelOrClose() {
    if (this.cancelEditing(this.cheatTable) || this.cancelEditing(this.lineTable)) {
      return;
    }
    this.closeEditor();
  }

  private void closeEditor() {
    if (!this.commitEditors()) {
      return;
    }
    if (this.session.isDirty()
        && !this.confirm("The poke file has unsaved changes. Close without saving?")) {
      return;
    }
    this.dispose();
  }

  private Optional<File> chooseFile(final boolean save) {
    final JFileChooser chooser = new JFileChooser(this.folder);
    chooser.setDialogTitle(save ? "Save poke file" : "Load poke file");
    if (save) {
      this.session.file().ifPresent(chooser::setSelectedFile);
    }
    chooser.setMultiSelectionEnabled(false);
    chooser.setFileSelectionMode(JFileChooser.FILES_ONLY);
    chooser.setAcceptAllFileFilterUsed(false);
    final FileFilter filter = new TrainerPok();
    chooser.addChoosableFileFilter(filter);
    chooser.setFileFilter(filter);
    final int option = save ? chooser.showSaveDialog(this) : chooser.showOpenDialog(this);
    if (option != JFileChooser.APPROVE_OPTION) {
      return Optional.empty();
    }

    File selected = chooser.getSelectedFile();
    this.folder = selected.getParentFile();
    if (save && !selected.getName().toLowerCase(ROOT).endsWith(".pok")) {
      selected = new File(selected.getParentFile(), selected.getName() + ".pok");
    }
    return Optional.of(selected);
  }

  private void refreshChrome() {
    final String name = this.session.file().map(File::getName).orElse("Untitled");
    final boolean dirty = this.session.isDirty();
    this.setTitle(dirty ? "Edit poke - " + name + " *" : "Edit poke - " + name);
    final String path = this.session.file().map(File::getAbsolutePath).orElse("New file");
    this.status.setText(dirty ? path + "   ·   unsaved changes" : path);
    this.status.setToolTipText(path);
    this.applyButton.setEnabled(this.hasCheckedCheat());
    this.removeCheatButton.setEnabled(this.cheatTable.getSelectedRow() >= 0);
    this.addLineButton.setEnabled(this.cheatTable.getSelectedRow() >= 0);
    this.removeLineButton.setEnabled(this.lineTable.getSelectedRow() >= 0);
  }

  private boolean hasCheckedCheat() {
    return IntStream.range(0, this.session.cheatCount())
        .mapToObj(this.session::cheatAt)
        .anyMatch(EditableCheat::isChecked);
  }

  private void editCheatName(final int row) {
    if (!this.cheatTable.editCellAt(row, 1)) {
      return;
    }
    final Component editor = this.cheatTable.getEditorComponent();
    editor.requestFocusInWindow();
    if (editor instanceof JTextField field) {
      field.selectAll();
    }
  }

  private void editAddress(final int row) {
    if (!this.lineTable.editCellAt(row, 1)) {
      return;
    }
    final Component editor = this.lineTable.getEditorComponent();
    if (editor instanceof JSpinner spinner) {
      ((JSpinner.DefaultEditor) spinner.getEditor()).getTextField().requestFocusInWindow();
      return;
    }
    editor.requestFocusInWindow();
  }

  private boolean commitEditors() {
    return this.commit(this.cheatTable) && this.commit(this.lineTable);
  }

  private boolean commit(final JTable table) {
    return !table.isEditing() || table.getCellEditor().stopCellEditing();
  }

  private boolean cancelEditing(final JTable table) {
    if (!table.isEditing()) {
      return false;
    }
    table.getCellEditor().cancelCellEditing();
    return true;
  }

  private void showError(final String title, final Exception ex) {
    showMessageDialog(this, ex.getMessage() == null ? title : ex.getMessage(), title,
        ERROR_MESSAGE);
  }

  private boolean confirm(final String message) {
    return showConfirmDialog(this, message, "Unsaved changes", YES_NO_OPTION, WARNING_MESSAGE)
        == YES_OPTION;
  }

  private JButton button(final String text, final String iconName, final String tip,
                         final int mnemonic) {
    final JButton button = iconName == null
        ? new JButton(text)
        : new JButton(text, new ImageIcon(Utils.loadIcon(iconName)));
    button.setToolTipText(tip);
    if (mnemonic >= 0) {
      button.setMnemonic(mnemonic);
    }
    return button;
  }

  private static final class NumberCellEditor extends AbstractCellEditor
      implements TableCellEditor {
    private final JSpinner spinner;

    private NumberCellEditor(final int min, final int max) {
      this.spinner = new JSpinner(new SpinnerNumberModel(min, min, max, 1));
      this.spinner.setBorder(BorderFactory.createEmptyBorder());
      final JSpinner.DefaultEditor editor = (JSpinner.DefaultEditor) this.spinner.getEditor();
      editor.getTextField().setHorizontalAlignment(SwingConstants.RIGHT);
    }

    @Override
    public boolean stopCellEditing() {
      try {
        this.spinner.commitEdit();
      } catch (final ParseException ex) {
        return false;
      }
      return super.stopCellEditing();
    }

    @Override
    public Object getCellEditorValue() {
      return this.spinner.getValue();
    }

    @Override
    public Component getTableCellEditorComponent(
        final JTable table,
        final Object value,
        final boolean isSelected,
        final int row,
        final int column
    ) {
      this.spinner.setFont(table.getFont());
      ((JSpinner.DefaultEditor) this.spinner.getEditor()).getTextField().setFont(table.getFont());
      this.spinner.setValue(value == null ? 0 : value);
      return this.spinner;
    }
  }

  private final class CheatModel extends AbstractTableModel {
    private static final long serialVersionUID = 1L;
    private final String[] names = {"On", "Name"};

    @Override
    public int getRowCount() {
      return session.cheatCount();
    }

    @Override
    public int getColumnCount() {
      return this.names.length;
    }

    @Override
    public String getColumnName(final int column) {
      return this.names[column];
    }

    @Override
    public Class<?> getColumnClass(final int column) {
      return column == 0 ? Boolean.class : String.class;
    }

    @Override
    public boolean isCellEditable(final int row, final int column) {
      return true;
    }

    @Override
    public Object getValueAt(final int row, final int column) {
      final EditableCheat cheat = session.cheatAt(row);
      return column == 0 ? cheat.isChecked() : cheat.title();
    }

    @Override
    public void setValueAt(final Object value, final int row, final int column) {
      final EditableCheat cheat = session.cheatAt(row);
      if (column == 0) {
        cheat.setChecked((Boolean) value);
      } else {
        cheat.setTitle((String) value);
      }
      this.fireTableCellUpdated(row, column);
      refreshChrome();
    }
  }

  private final class LineModel extends AbstractTableModel {
    private static final long serialVersionUID = 1L;
    private final String[] names = {"Bank", "Address", "Value", "Original"};
    private List<Poke> lines = List.of();

    void show(final List<Poke> lines) {
      this.lines = lines;
      this.fireTableDataChanged();
    }

    @Override
    public int getRowCount() {
      return this.lines.size();
    }

    @Override
    public int getColumnCount() {
      return this.names.length;
    }

    @Override
    public String getColumnName(final int column) {
      return this.names[column];
    }

    @Override
    public Class<?> getColumnClass(final int column) {
      return Integer.class;
    }

    @Override
    public boolean isCellEditable(final int row, final int column) {
      return true;
    }

    @Override
    public Object getValueAt(final int row, final int column) {
      final Poke poke = this.lines.get(row);
      return switch (column) {
        case 0 -> poke.bank();
        case 1 -> poke.address();
        case 2 -> poke.value();
        case 3 -> poke.original();
        default -> throw new IllegalArgumentException("Column " + column);
      };
    }

    @Override
    public void setValueAt(final Object value, final int row, final int column) {
      final Poke current = this.lines.get(row);
      final int number = (Integer) value;
      final Poke updated = switch (column) {
        case 0 -> new Poke(number, current.address(), current.value(), current.original());
        case 1 -> new Poke(current.bank(), number, current.value(), current.original());
        case 2 -> new Poke(current.bank(), current.address(), number, current.original());
        case 3 -> new Poke(current.bank(), current.address(), current.value(), number);
        default -> throw new IllegalArgumentException("Column " + column);
      };
      this.lines.set(row, updated);
      this.fireTableCellUpdated(row, column);
      refreshChrome();
    }
  }
}
