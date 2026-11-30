/*
 * Copyright (C) 2014-2019 Igor Maznitsa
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

package com.igormaznitsa.zxpoly.tracer;

import static com.igormaznitsa.jbbp.utils.JBBPUtils.toHexString;
import static java.lang.Math.clamp;

import com.igormaznitsa.zxpoly.components.ZxPolyModule;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.EventObject;
import java.util.Locale;
import java.util.Objects;
import javax.swing.AbstractCellEditor;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.event.CellEditorListener;
import javax.swing.event.ChangeEvent;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.plaf.basic.BasicLabelUI;
import javax.swing.plaf.basic.BasicTextFieldUI;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableCellEditor;
import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableColumn;
import javax.swing.text.AbstractDocument;
import javax.swing.text.AttributeSet;
import javax.swing.text.BadLocationException;
import javax.swing.text.DocumentFilter;

public class MemoryDialog extends JDialog {

  private static final int ROW_BYTES = 16;
  private static final int ROW_COUNT = 0x10000 / ROW_BYTES;
  private static final int ADDRESS_COLUMN = 0;
  private static final int DATA_COLUMN = 17;

  private final ZxPolyModule module;
  private final MemoryTableModel model;
  private final JTable table;
  private final JTextField addressField;
  private final HexByteEditor byteEditor = new HexByteEditor();

  public MemoryDialog(final JFrame parent, final ZxPolyModule module) {
    super(parent, true);
    this.module = Objects.requireNonNull(module, "module");
    this.model = new MemoryTableModel();
    this.table = new JTable(this.model);
    this.addressField = new JTextField(5);
    this.setTitle(this.windowTitle(parent));
    this.setDefaultCloseOperation(DISPOSE_ON_CLOSE);
    this.installTable();
    this.setContentPane(this.buildContent());
    this.registerKeys();
    this.pack();
    this.setMinimumSize(new Dimension(680, 420));
    this.setLocationRelativeTo(parent);
    final int pc = this.module.getCpu().getPC() & 0xFFFF;
    SwingUtilities.invokeLater(() -> this.reveal(pc));
  }

  private static Integer parseByte(final String text) {
    if (text == null || text.isBlank() || text.strip().length() > 2) {
      return null;
    }
    try {
      return Integer.parseInt(text.strip(), 16);
    } catch (final NumberFormatException ex) {
      return null;
    }
  }

  private static void prepareHexField(final JTextField field, final int digits) {
    field.setFont(new Font(Font.MONOSPACED, Font.PLAIN, field.getFont().getSize()));
    field.setHorizontalAlignment(SwingConstants.CENTER);
    ((AbstractDocument) field.getDocument()).setDocumentFilter(new HexDigitFilter(digits));
  }

  private static char dumpChar(final int value) {
    return value >= 0x20 && value <= 0x7E ? (char) value : '.';
  }

  private static Color cellPaper(final JTable table) {
    final Color background = table.getBackground();
    return background == null ? Color.WHITE : background;
  }

  private static Color cellInk(final JTable table) {
    final Color foreground = table.getForeground();
    return foreground == null ? Color.BLACK : foreground;
  }

  private static Color highlight(final JTable table) {
    return contrasting(cellPaper(table)) == Color.WHITE ? new Color(0x3D7EFF) : new Color(0x185ABC);
  }

  private static Color contrasting(final Color background) {
    final int luminance = (background.getRed() * 299
        + background.getGreen() * 587
        + background.getBlue() * 114) / 1000;
    return luminance >= 160 ? Color.BLACK : Color.WHITE;
  }

  private static Color muted(final Color ink, final Color paper) {
    return new Color(
        (ink.getRed() + paper.getRed()) / 2,
        (ink.getGreen() + paper.getGreen()) / 2,
        (ink.getBlue() + paper.getBlue()) / 2);
  }

  private String windowTitle(final JFrame parent) {
    return parent instanceof TraceCpuForm trace
        ? "Memory — CPU" + trace.getModuleIndex()
        : "Memory";
  }

  private JPanel buildContent() {
    final JPanel content = new JPanel(new BorderLayout(0, 8));
    content.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
    content.add(this.buildGotoBar(), BorderLayout.NORTH);
    content.add(new JScrollPane(this.table), BorderLayout.CENTER);
    content.add(this.buildFooter(), BorderLayout.SOUTH);
    return content;
  }

  private JPanel buildGotoBar() {
    final JLabel label = new JLabel("Go to address");
    this.prepareHexField(this.addressField, 4);
    this.addressField.addActionListener(
        event -> this.reveal(this.parseAddress(this.addressField.getText())));

    final JButton go = new JButton("Go");
    go.addActionListener(event -> this.reveal(this.parseAddress(this.addressField.getText())));

    final JPanel bar = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
    bar.add(label);
    bar.add(this.addressField);
    bar.add(go);
    return bar;
  }

  private JPanel buildFooter() {
    final JLabel hint =
        new JLabel("CPUs paused — double-click a byte, or click a character, to edit");
    final JButton close = new JButton("Close");
    close.addActionListener(event -> this.dispose());

    final JPanel footer = new JPanel(new BorderLayout(12, 0));
    footer.add(hint, BorderLayout.CENTER);
    footer.add(close, BorderLayout.EAST);
    return footer;
  }

  private void installTable() {
    final Font uiFont = UIManager.getFont("TextField.font");
    final Font mono = new Font(Font.MONOSPACED, Font.PLAIN, uiFont == null ? 13 : uiFont.getSize());
    this.table.setFont(mono);
    this.table.setAutoResizeMode(JTable.AUTO_RESIZE_LAST_COLUMN);
    this.table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
    this.table.setCellSelectionEnabled(true);
    this.table.setShowGrid(false);
    this.table.setIntercellSpacing(new Dimension(0, 0));
    final Color mark = highlight(this.table);
    this.table.setSelectionBackground(mark);
    this.table.setSelectionForeground(contrasting(mark));
    this.table.setFillsViewportHeight(true);
    this.table.setDefaultRenderer(Object.class, new DumpRenderer(mono));
    this.table.setDefaultEditor(Object.class, this.byteEditor);
    this.byteEditor.addCellEditorListener(new CellEditorListener() {
      @Override
      public void editingStopped(final ChangeEvent event) {
        if (MemoryDialog.this.byteEditor.consumeTypedCommit()) {
          SwingUtilities.invokeLater(MemoryDialog.this::editNextByte);
        }
      }

      @Override
      public void editingCanceled(final ChangeEvent event) {
        MemoryDialog.this.byteEditor.consumeTypedCommit();
      }
    });
    this.table.addMouseListener(new MouseAdapter() {
      @Override
      public void mousePressed(final MouseEvent event) {
        MemoryDialog.this.editDataCharacter(event);
      }
    });
    this.sizeColumns(mono);
    this.alignHeader();
  }

  private void sizeColumns(final Font mono) {
    final FontMetrics metrics = this.table.getFontMetrics(mono);
    this.table.setRowHeight(metrics.getHeight() + 4);
    this.lockColumn(ADDRESS_COLUMN, metrics.stringWidth("Address") + 16);
    for (int column = 1; column <= ROW_BYTES; column++) {
      this.lockColumn(column, metrics.stringWidth("FF") + 12);
    }
    final int ascii = metrics.stringWidth("0123456789ABCDEF") + 16;
    final TableColumn data = this.table.getColumnModel().getColumn(DATA_COLUMN);
    data.setPreferredWidth(ascii);
    data.setMinWidth(ascii);
  }

  private void lockColumn(final int index, final int width) {
    final TableColumn column = this.table.getColumnModel().getColumn(index);
    column.setMinWidth(width);
    column.setMaxWidth(width);
    column.setPreferredWidth(width);
  }

  private void alignHeader() {
    final TableCellRenderer base = this.table.getTableHeader().getDefaultRenderer();
    this.table.getTableHeader().setDefaultRenderer((drawn, value, selected, focus, row, column) -> {
      final Component component = base.getTableCellRendererComponent(
          drawn, value, selected, focus, row, column);
      if (component instanceof JLabel label) {
        final boolean edge = column == ADDRESS_COLUMN || column == DATA_COLUMN;
        label.setHorizontalAlignment(edge ? SwingConstants.LEADING : SwingConstants.CENTER);
      }
      return component;
    });
  }

  private void registerKeys() {
    this.getRootPane().registerKeyboardAction(
        event -> {
          if (this.table.isEditing()) {
            this.table.getCellEditor().cancelCellEditing();
            return;
          }
          this.dispose();
        },
        KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
        JComponent.WHEN_IN_FOCUSED_WINDOW);
    this.getRootPane().registerKeyboardAction(
        event -> this.addressField.requestFocusInWindow(),
        KeyStroke.getKeyStroke(KeyEvent.VK_G, KeyEvent.CTRL_DOWN_MASK),
        JComponent.WHEN_IN_FOCUSED_WINDOW);
  }

  private void reveal(final int address) {
    if (address < 0 || address > 0xFFFF) {
      Toolkit.getDefaultToolkit().beep();
      return;
    }
    final int row = address >>> 4;
    final int column = (address & 0x0F) + 1;
    this.addressField.setText(toHexString(address, 4));
    this.table.changeSelection(row, column, false, false);
    this.table.scrollRectToVisible(this.table.getCellRect(row, column, true));
    this.table.requestFocusInWindow();
  }

  private void editDataCharacter(final MouseEvent event) {
    final int row = this.table.rowAtPoint(event.getPoint());
    final int viewColumn = this.table.columnAtPoint(event.getPoint());
    if (row < 0 || this.table.convertColumnIndexToModel(viewColumn) != DATA_COLUMN) {
      return;
    }
    final Rectangle cell = this.table.getCellRect(row, viewColumn, false);
    final int index =
        clamp((long) (event.getX() - cell.x) * ROW_BYTES / Math.max(1, cell.width), 0,
            ROW_BYTES - 1);
    final int hexColumn = index + 1;
    this.table.changeSelection(row, hexColumn, false, false);
    this.editCell(row, hexColumn);
  }

  private void editNextByte() {
    final int row = this.table.getSelectedRow();
    final int column = this.table.getSelectedColumn();
    if (row < 0 || column < 1 || column > ROW_BYTES) {
      return;
    }
    final boolean lineEnd = column == ROW_BYTES;
    final int nextRow = lineEnd ? Math.min(row + 1, ROW_COUNT - 1) : row;
    final int nextColumn = lineEnd ? 1 : column + 1;
    if (nextRow == row && nextColumn == column) {
      return;
    }
    this.table.changeSelection(nextRow, nextColumn, false, false);
    this.table.scrollRectToVisible(this.table.getCellRect(nextRow, nextColumn, true));
    this.editCell(nextRow, nextColumn);
  }

  private void editCell(final int row, final int column) {
    this.table.editCellAt(row, column);
    final Component editor = this.table.getEditorComponent();
    if (editor != null) {
      editor.requestFocusInWindow();
    }
  }

  private int parseAddress(final String text) {
    if (text == null || text.isBlank()) {
      return -1;
    }
    try {
      final int parsed = Integer.parseInt(text.strip(), 16);
      return parsed >= 0 && parsed <= 0xFFFF ? parsed : -1;
    } catch (final NumberFormatException ex) {
      return -1;
    }
  }

  private static final class DumpRenderer extends DefaultTableCellRenderer {
    private final Font mono;

    private DumpRenderer(final Font mono) {
      this.mono = mono;
    }

    @Override
    public void updateUI() {
      super.updateUI();
      this.setUI(new BasicLabelUI());
    }

    @Override
    public Component getTableCellRendererComponent(
        final JTable drawn,
        final Object value,
        final boolean selected,
        final boolean focus,
        final int row,
        final int column) {
      final Component component = super.getTableCellRendererComponent(
          drawn, value, false, false, row, column);
      component.setFont(this.mono);
      if (component instanceof JLabel label) {
        final boolean edge = column == ADDRESS_COLUMN || column == DATA_COLUMN;
        final Color paper = cellPaper(drawn);
        label.setOpaque(true);
        label.setBackground(paper);
        label.setForeground(
            column == ADDRESS_COLUMN ? muted(cellInk(drawn), paper) : cellInk(drawn));
        label.setHorizontalAlignment(edge ? SwingConstants.LEADING : SwingConstants.CENTER);
        label.setBorder(BorderFactory.createEmptyBorder(0, 1, 0, 1));
        if (selected || focus) {
          final Color mark = highlight(drawn);
          label.setBackground(mark);
          label.setForeground(contrasting(mark));
        }
      }
      return component;
    }
  }

  private static final class HexByteEditor extends AbstractCellEditor implements TableCellEditor {
    private final JTextField field = new HexField();
    private boolean armed;
    private boolean typedCommit;

    private HexByteEditor() {
      prepareHexField(this.field, 2);
      this.field.setOpaque(true);
      this.field.setBorder(BorderFactory.createEmptyBorder());
      this.field.setMargin(new Insets(0, 0, 0, 0));
      this.field.addActionListener(event -> {
        this.typedCommit = true;
        this.stopCellEditing();
      });
      this.field.getDocument().addDocumentListener(new DocumentListener() {
        @Override
        public void insertUpdate(final DocumentEvent event) {
          HexByteEditor.this.commitWhenComplete();
        }

        @Override
        public void removeUpdate(final DocumentEvent event) {
        }

        @Override
        public void changedUpdate(final DocumentEvent event) {
        }
      });
    }

    @Override
    public boolean isCellEditable(final EventObject event) {
      return !(event instanceof MouseEvent) || ((MouseEvent) event).getClickCount() >= 2;
    }

    @Override
    public Component getTableCellEditorComponent(
        final JTable drawn,
        final Object value,
        final boolean selected,
        final int row,
        final int column) {
      this.armed = false;
      this.typedCommit = false;
      final Color mark = highlight(drawn);
      final Color ink = contrasting(mark);
      this.field.setFont(drawn.getFont());
      this.field.setBackground(mark);
      this.field.setForeground(ink);
      this.field.setCaretColor(ink);
      this.field.setSelectionColor(mark);
      this.field.setSelectedTextColor(ink);
      this.field.setBorder(BorderFactory.createEmptyBorder());
      this.field.setMargin(new Insets(0, 0, 0, 0));
      this.field.setText(value == null ? "" : value.toString());
      this.field.selectAll();
      SwingUtilities.invokeLater(() -> this.armed = true);
      return this.field;
    }

    @Override
    public Object getCellEditorValue() {
      return this.field.getText();
    }

    @Override
    public boolean stopCellEditing() {
      if (parseByte(this.field.getText()) == null && !this.field.getText().isBlank()) {
        Toolkit.getDefaultToolkit().beep();
        this.typedCommit = false;
        return false;
      }
      this.fireEditingStopped();
      return true;
    }

    private boolean consumeTypedCommit() {
      final boolean commit = this.typedCommit;
      this.typedCommit = false;
      return commit;
    }

    private void commitWhenComplete() {
      if (!this.armed || this.field.getText().length() != 2) {
        return;
      }
      this.typedCommit = true;
      SwingUtilities.invokeLater(this::stopCellEditing);
    }
  }

  private static final class HexField extends JTextField {
    @Override
    public void updateUI() {
      this.setUI(new BasicTextFieldUI());
    }
  }

  private static final class HexDigitFilter extends DocumentFilter {
    private final int maxDigits;

    private HexDigitFilter(final int maxDigits) {
      this.maxDigits = maxDigits;
    }

    @Override
    public void insertString(final FilterBypass bypass, final int offset, final String text,
                             final AttributeSet attrs)
        throws BadLocationException {
      this.replace(bypass, offset, 0, text, attrs);
    }

    @Override
    public void replace(final FilterBypass bypass, final int offset, final int length,
                        final String text,
                        final AttributeSet attrs) throws BadLocationException {
      final String current = bypass.getDocument().getText(0, bypass.getDocument().getLength());
      final String addition = text == null ? "" : text;
      final String proposed =
          current.substring(0, offset) + addition + current.substring(offset + length);
      if (this.accepts(proposed)) {
        super.replace(bypass, offset, length, addition.toUpperCase(Locale.ROOT), attrs);
      }
    }

    private boolean accepts(final String proposed) {
      if (proposed.length() > this.maxDigits) {
        return false;
      }
      for (int index = 0; index < proposed.length(); index++) {
        if (Character.digit(proposed.charAt(index), 16) < 0) {
          return false;
        }
      }
      return true;
    }
  }

  private final class MemoryTableModel extends AbstractTableModel {
    @Override
    public int getRowCount() {
      return ROW_COUNT;
    }

    @Override
    public int getColumnCount() {
      return DATA_COLUMN + 1;
    }

    @Override
    public String getColumnName(final int column) {
      if (column == ADDRESS_COLUMN) {
        return "Address";
      }
      if (column == DATA_COLUMN) {
        return "Data";
      }
      return toHexString(column - 1, 1);
    }

    @Override
    public boolean isCellEditable(final int row, final int column) {
      return column >= 1 && column <= ROW_BYTES;
    }

    @Override
    public Object getValueAt(final int row, final int column) {
      final int address = row * ROW_BYTES;
      if (column == ADDRESS_COLUMN) {
        return toHexString(address, 4);
      }
      if (column == DATA_COLUMN) {
        return this.ascii(address);
      }
      return toHexString(this.byteAt(address + column - 1), 2);
    }

    @Override
    public void setValueAt(final Object value, final int row, final int column) {
      final Integer parsed = parseByte(Objects.toString(value, ""));
      if (parsed == null || column < 1 || column > ROW_BYTES) {
        return;
      }
      MemoryDialog.this.module.pokeAddress(row * ROW_BYTES + column - 1, parsed);
      this.fireTableCellUpdated(row, DATA_COLUMN);
    }

    private String ascii(final int address) {
      final StringBuilder line = new StringBuilder(ROW_BYTES);
      for (int index = 0; index < ROW_BYTES; index++) {
        line.append(dumpChar(this.byteAt(address + index)));
      }
      return line.toString();
    }

    private int byteAt(final int address) {
      return MemoryDialog.this.module.readAddress(address) & 0xFF;
    }
  }
}
