package com.igormaznitsa.zxpoly.tracer;

import static java.lang.Math.clamp;
import static javax.swing.JOptionPane.WARNING_MESSAGE;
import static javax.swing.JOptionPane.showMessageDialog;

import com.igormaznitsa.z80.MemoryAccessProvider;
import com.igormaznitsa.z80.Z80;
import com.igormaznitsa.z80.Z80Instruction;
import com.igormaznitsa.z80.disasm.Z80Disasm;
import com.igormaznitsa.zxpoly.MainForm;
import com.igormaznitsa.zxpoly.components.Motherboard;
import com.igormaznitsa.zxpoly.components.ZxPolyModule;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.Point;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.stream.IntStream;
import javax.swing.BorderFactory;
import javax.swing.DefaultButtonModel;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JViewport;
import javax.swing.ListModel;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.border.TitledBorder;

public class TraceCpuForm extends JFrame implements MemoryAccessProvider {

  private static final int DISASM_ROWS = 16;
  private static final int DISASM_ROW_CAP = 64;
  private static final int[] FLAG_MASKS = {
      Z80.FLAG_S, Z80.FLAG_Z, Z80.FLAG_Y, Z80.FLAG_H,
      Z80.FLAG_X, Z80.FLAG_PV, Z80.FLAG_N, Z80.FLAG_C
  };
  private static final String[] FLAG_NAMES = {"S", "Z", "F5", "H", "F3", "P/V", "N", "C"};

  private final MainForm mainForm;
  private final ZxPolyModule module;
  private final int moduleIndex;
  private final FlagBox[] mainFlagBoxes = this.newFlagBoxes();
  private final FlagBox[] altFlagBoxes = this.newFlagBoxes();
  private final FlagBox checkBoxIff1 = new FlagBox("IFF1");
  private final FlagBox checkBoxIff2 = new FlagBox("IFF2");
  private final FlagBox checkBoxTrDos = new FlagBox("TR-DOS");
  private final FlagBox checkBoxHalt = new FlagBox("HALT");
  private final DefaultListModel<String> disasmModel = new DefaultListModel<>();
  private final DefaultListModel<String> registerSourceModel = new DefaultListModel<>();
  private final JList<String> disasmList = new JList<>(this.disasmModel);
  private final HexValue2Field fieldAltRegA = this.byteField();
  private final HexValue2Field fieldAltRegB = this.byteField();
  private final HexValue2Field fieldAltRegC = this.byteField();
  private final HexValue2Field fieldAltRegD = this.byteField();
  private final HexValue2Field fieldAltRegE = this.byteField();
  private final HexValue2Field fieldAltRegF = this.byteField();
  private final HexValue2Field fieldAltRegH = this.byteField();
  private final HexValue2Field fieldAltRegL = this.byteField();
  private final HexValue2Field fieldI = this.byteField();
  private final HexValue2Field fieldIm = this.byteField();
  private final HexValue4Field fieldIx = this.wordField();
  private final HexValue4Field fieldIy = this.wordField();
  private final HexValue4Field fieldPc = this.wordField();
  private final HexValue2Field fieldR = this.byteField();
  private final HexValue2Field fieldRegA = this.byteField();
  private final HexValue2Field fieldRegB = this.byteField();
  private final HexValue2Field fieldRegC = this.byteField();
  private final HexValue2Field fieldRegD = this.byteField();
  private final HexValue2Field fieldRegE = this.byteField();
  private final HexValue2Field fieldRegF = this.byteField();
  private final HexValue2Field fieldRegH = this.byteField();
  private final HexValue2Field fieldRegL = this.byteField();
  private final HexValue2Field field7ffd = this.byteField();
  private final HexValue4Field fieldSp = this.wordField();

  public TraceCpuForm(final MainForm mainForm, final Motherboard motherboard,
                      final int moduleIndex) {
    super(mainForm.getGraphicsConfiguration());
    this.mainForm = mainForm;
    this.moduleIndex = moduleIndex;
    this.module = motherboard.getModules()[moduleIndex];
    this.registerSourceModel.addElement("Registers as data source");
    this.fieldIm.setToolTipText("Interrupt mode");
    this.field7ffd.setToolTipText("Memory paging port #7FFD");
    this.checkBoxHalt.setToolTipText("CPU is halted");

    final JPanel content = new JPanel(new BorderLayout(0, 8));
    content.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
    content.add(this.buildBody(), BorderLayout.CENTER);
    content.add(this.buildButtons(), BorderLayout.SOUTH);

    this.setTitle("Trace CPU" + moduleIndex);
    this.setDefaultCloseOperation(DISPOSE_ON_CLOSE);
    this.setContentPane(content);
    this.pack();
    this.placeBeside(mainForm, moduleIndex);
    this.addWindowListener(new WindowAdapter() {
      @Override
      public void windowActivated(final WindowEvent e) {
        TraceCpuForm.this.mainForm.onTracerActivated(TraceCpuForm.this);
      }

      @Override
      public void windowClosed(final WindowEvent e) {
        TraceCpuForm.this.mainForm.onTracerDeactivated(TraceCpuForm.this);
      }
    });
  }

  private static void present(final AbstractHexValueField field, final int columns) {
    field.setEditable(false);
    field.setFocusable(false);
    field.setColumns(columns);
    field.setHorizontalAlignment(SwingConstants.CENTER);
  }

  private static JLabel centeredLabel(final String text) {
    final JLabel label = new JLabel(text);
    label.setHorizontalAlignment(SwingConstants.CENTER);
    return label;
  }

  private static void appendHex(final StringBuilder line, final int value, final int digits) {
    final String hex =
        Integer.toHexString(value & ((1 << (digits * 4)) - 1)).toUpperCase(Locale.ENGLISH);
    if (hex.length() < digits) {
      line.repeat("0", digits - hex.length());
    }
    line.append(hex);
  }

  private static String bit(final FlagBox box) {
    return box.isSelected() ? "1" : "0";
  }

  private static String shown(final AbstractHexValueField field) {
    final String text = field.getText();
    return text == null ? "" : text.strip();
  }

  public int getModuleIndex() {
    return this.moduleIndex;
  }

  public void refresh() {
    if (this.module.isActiveRegistersAsMemorySource()) {
      this.showRegistersAsData();
    } else {
      this.showDisassembly();
    }
    this.refreshRegisters();
  }

  @Override
  public byte readAddress(final int address) {
    return this.module.readAddress(address & 0xFFFF);
  }

  private JPanel buildBody() {
    final JPanel body = new JPanel(new GridBagLayout());
    final GridBagConstraints gbc = new GridBagConstraints();
    gbc.insets = new Insets(4, 4, 4, 4);
    gbc.gridx = 0;
    gbc.gridy = 0;
    gbc.gridheight = 3;
    gbc.weightx = 1;
    gbc.weighty = 1;
    gbc.fill = GridBagConstraints.BOTH;
    body.add(this.buildDisassembly(), gbc);

    gbc.gridx = 1;
    gbc.gridheight = 1;
    gbc.weightx = 0;
    gbc.weighty = 0;
    gbc.fill = GridBagConstraints.HORIZONTAL;
    body.add(this.buildFlags(), gbc);

    gbc.gridy = 1;
    gbc.fill = GridBagConstraints.BOTH;
    body.add(this.buildRegisterSets(), gbc);

    gbc.gridy = 2;
    gbc.fill = GridBagConstraints.HORIZONTAL;
    body.add(this.buildPointers(), gbc);
    return body;
  }

  private JScrollPane buildDisassembly() {
    this.disasmList.setFont(
        new Font(Font.MONOSPACED, Font.PLAIN, this.disasmList.getFont().getSize()));
    this.disasmList.setPrototypeCellValue("0000  00 00 00 00  LD (IX+00),#0000");
    this.disasmList.setVisibleRowCount(DISASM_ROWS);
    this.disasmList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
    final JScrollPane scroll = new JScrollPane(this.disasmList);
    scroll.setBorder(new TitledBorder("Disassembler"));
    return scroll;
  }

  private JPanel buildFlags() {
    final JPanel flags = new JPanel(new GridLayout(3, FLAG_NAMES.length + 1, 4, 2));
    flags.setBorder(new TitledBorder("Flags"));
    flags.add(new JLabel());
    Arrays.stream(FLAG_NAMES).map(TraceCpuForm::centeredLabel).forEach(flags::add);
    flags.add(centeredLabel("F"));
    Arrays.stream(this.mainFlagBoxes).forEach(flags::add);
    flags.add(centeredLabel("F'"));
    Arrays.stream(this.altFlagBoxes).forEach(flags::add);
    return flags;
  }

  private JPanel buildRegisterSets() {
    final JPanel registers = new JPanel(new GridLayout(1, 2, 8, 0));
    registers.add(this.registerColumn("Main",
        new String[] {"A:", "F:", "B:", "C:", "D:", "E:", "H:", "L:"},
        new JComponent[] {
            this.fieldRegA, this.fieldRegF, this.fieldRegB, this.fieldRegC,
            this.fieldRegD, this.fieldRegE, this.fieldRegH, this.fieldRegL
        }));
    registers.add(this.registerColumn("Alternate",
        new String[] {"A':", "F':", "B':", "C':", "D':", "E':", "H':", "L':"},
        new JComponent[] {
            this.fieldAltRegA, this.fieldAltRegF, this.fieldAltRegB, this.fieldAltRegC,
            this.fieldAltRegD, this.fieldAltRegE, this.fieldAltRegH, this.fieldAltRegL
        }));
    return registers;
  }

  private JPanel registerColumn(final String title, final String[] names,
                                final JComponent[] fields) {
    final JPanel column = new JPanel(new GridBagLayout());
    column.setBorder(new TitledBorder(title));
    final GridBagConstraints gbc = new GridBagConstraints();
    gbc.insets = new Insets(1, 4, 1, 4);
    IntStream.range(0, names.length).forEach(row -> {
      gbc.gridy = row;
      gbc.gridx = 0;
      gbc.weightx = 0;
      gbc.fill = GridBagConstraints.NONE;
      gbc.anchor = GridBagConstraints.EAST;
      column.add(new JLabel(names[row]), gbc);

      gbc.gridx = 1;
      gbc.weightx = 1;
      gbc.fill = GridBagConstraints.HORIZONTAL;
      gbc.anchor = GridBagConstraints.WEST;
      column.add(fields[row], gbc);
    });
    return column;
  }

  private JPanel buildPointers() {
    final JPanel pointers = new JPanel(new GridBagLayout());
    pointers.setBorder(new TitledBorder("Pointers"));
    this.placePair(pointers, 0, "PC:", this.fieldPc, "SP:", this.fieldSp);
    this.placePair(pointers, 1, "IX:", this.fieldIx, "IY:", this.fieldIy);
    this.placePair(pointers, 2, "I:", this.fieldI, "R:", this.fieldR);
    this.placePair(pointers, 3, "IM:", this.fieldIm, "7FFD:", this.field7ffd);

    final JPanel status = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
    status.add(this.checkBoxIff1);
    status.add(this.checkBoxIff2);
    status.add(this.checkBoxTrDos);
    status.add(this.checkBoxHalt);

    final GridBagConstraints gbc = new GridBagConstraints();
    gbc.gridx = 0;
    gbc.gridy = 4;
    gbc.gridwidth = 4;
    gbc.weightx = 1;
    gbc.fill = GridBagConstraints.HORIZONTAL;
    gbc.insets = new Insets(6, 0, 0, 0);
    pointers.add(status, gbc);
    return pointers;
  }

  private void placePair(
      final JPanel panel,
      final int row,
      final String leftLabel,
      final JComponent leftField,
      final String rightLabel,
      final JComponent rightField) {
    final GridBagConstraints gbc = new GridBagConstraints();
    gbc.gridy = row;
    gbc.insets = new Insets(2, 4, 2, 4);
    gbc.anchor = GridBagConstraints.EAST;
    gbc.gridx = 0;
    panel.add(new JLabel(leftLabel), gbc);

    gbc.anchor = GridBagConstraints.WEST;
    gbc.fill = GridBagConstraints.HORIZONTAL;
    gbc.weightx = 1;
    gbc.gridx = 1;
    panel.add(leftField, gbc);

    gbc.fill = GridBagConstraints.NONE;
    gbc.weightx = 0;
    gbc.anchor = GridBagConstraints.EAST;
    gbc.insets = new Insets(2, 16, 2, 4);
    gbc.gridx = 2;
    panel.add(new JLabel(rightLabel), gbc);

    gbc.anchor = GridBagConstraints.WEST;
    gbc.fill = GridBagConstraints.HORIZONTAL;
    gbc.weightx = 1;
    gbc.insets = new Insets(2, 4, 2, 4);
    gbc.gridx = 3;
    panel.add(rightField, gbc);
  }

  private JPanel buildButtons() {
    final JButton memory = new JButton("Memory…");
    memory.addActionListener(event -> this.mainForm.withCpuPaused(() -> {
      new MemoryDialog(this, this.module).setVisible(true);
      this.refresh();
    }));

    final JButton enableInterrupts = new JButton("Enable interrupts");
    enableInterrupts.addActionListener(event -> {
      this.module.getCpu().setIFF(true, true);
      this.refresh();
    });

    final JButton copyState = new JButton("Copy state to clipboard");
    copyState.addActionListener(event -> {
      this.mainForm.refreshTracerWhilePaused(this);
      this.copyStateToClipboard();
    });

    final JButton close = new JButton("Close");
    close.addActionListener(event -> this.dispose());

    final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
    buttons.add(memory);
    buttons.add(enableInterrupts);
    buttons.add(copyState);
    buttons.add(close);
    return buttons;
  }

  private void copyStateToClipboard() {
    final StringSelection selection = new StringSelection(this.formatStateAsMarkdown());
    try {
      Toolkit.getDefaultToolkit().getSystemClipboard().setContents(selection, null);
    } catch (final IllegalStateException ex) {
      showMessageDialog(this, "Clipboard is busy", "Copy CPU state", WARNING_MESSAGE);
    }
  }

  private String formatStateAsMarkdown() {
    final StringBuilder markdown = new StringBuilder(1024);
    markdown.append("#CPU ").append(this.moduleIndex).append("\n\n");
    this.appendDisassembly(markdown);
    this.appendFlags(markdown);
    this.appendRegisters(markdown);
    this.appendPointers(markdown);
    return markdown.toString();
  }

  private void appendDisassembly(final StringBuilder markdown) {
    markdown.append("## Disassembly\n\n```\n");
    final ListModel<String> lines = this.disasmList.getModel();
    IntStream.range(0, lines.getSize())
        .forEach(row -> markdown.append(lines.getElementAt(row)).append('\n'));
    markdown.append("```\n\n");
  }

  private void appendFlags(final StringBuilder markdown) {
    markdown.append("## Flags\n\n| |");
    Arrays.stream(FLAG_NAMES).forEach(name -> markdown.append(' ').append(name).append(" |"));
    markdown.append("\n| --- |");
    Arrays.stream(FLAG_NAMES).forEach(name -> markdown.append(" --- |"));
    markdown.append('\n');
    this.appendFlagBits(markdown, "F", this.mainFlagBoxes);
    this.appendFlagBits(markdown, "F'", this.altFlagBoxes);
    markdown.append("\n| IFF1 | IFF2 | TR-DOS | HALT |\n");
    markdown.append("| --- | --- | --- | --- |\n| ")
        .append(bit(this.checkBoxIff1)).append(" | ")
        .append(bit(this.checkBoxIff2)).append(" | ")
        .append(bit(this.checkBoxTrDos)).append(" | ")
        .append(bit(this.checkBoxHalt)).append(" |\n\n");
  }

  private void appendFlagBits(final StringBuilder markdown, final String name,
                              final FlagBox[] boxes) {
    markdown.append("| ").append(name).append(" |");
    Arrays.stream(boxes).forEach(box -> markdown.append(' ').append(bit(box)).append(" |"));
    markdown.append('\n');
  }

  private void appendRegisters(final StringBuilder markdown) {
    markdown.append("## Registers\n\n| | Main | Alternate |\n| --- | --- | --- |\n");
    this.appendRegister(markdown, "A", this.fieldRegA, this.fieldAltRegA);
    this.appendRegister(markdown, "F", this.fieldRegF, this.fieldAltRegF);
    this.appendRegister(markdown, "B", this.fieldRegB, this.fieldAltRegB);
    this.appendRegister(markdown, "C", this.fieldRegC, this.fieldAltRegC);
    this.appendRegister(markdown, "D", this.fieldRegD, this.fieldAltRegD);
    this.appendRegister(markdown, "E", this.fieldRegE, this.fieldAltRegE);
    this.appendRegister(markdown, "H", this.fieldRegH, this.fieldAltRegH);
    this.appendRegister(markdown, "L", this.fieldRegL, this.fieldAltRegL);
    markdown.append('\n');
  }

  private void appendRegister(final StringBuilder markdown, final String name,
                              final AbstractHexValueField main,
                              final AbstractHexValueField alternate) {
    markdown.append("| ").append(name)
        .append(" | ").append(shown(main))
        .append(" | ").append(shown(alternate))
        .append(" |\n");
  }

  private void appendPointers(final StringBuilder markdown) {
    markdown.append("## Pointers\n\n");
    markdown.append("| PC | SP | IX | IY | I | R | IM | 7FFD |\n");
    markdown.append("| --- | --- | --- | --- | --- | --- | --- | --- |\n| ")
        .append(shown(this.fieldPc)).append(" | ")
        .append(shown(this.fieldSp)).append(" | ")
        .append(shown(this.fieldIx)).append(" | ")
        .append(shown(this.fieldIy)).append(" | ")
        .append(shown(this.fieldI)).append(" | ")
        .append(shown(this.fieldR)).append(" | ")
        .append(shown(this.fieldIm)).append(" | ")
        .append(shown(this.field7ffd)).append(" |\n");
  }

  private void showRegistersAsData() {
    if (this.disasmList.getModel() != this.registerSourceModel) {
      this.disasmList.setModel(this.registerSourceModel);
    }
  }

  private void showDisassembly() {
    if (this.disasmList.getModel() != this.disasmModel) {
      this.disasmList.setModel(this.disasmModel);
    }

    final int pc = this.module.getCpu().getInstructionAddress();
    final List<Z80Instruction> instructions =
        Z80Disasm.decodeList(this, null, pc, this.visibleDisasmRows());
    int address = pc;
    for (int row = 0; row < instructions.size(); row++) {
      final Z80Instruction instruction = instructions.get(row);
      final String line = this.formatInstruction(instruction, address);
      if (row < this.disasmModel.getSize()) {
        if (!line.equals(this.disasmModel.getElementAt(row))) {
          this.disasmModel.set(row, line);
        }
      } else {
        this.disasmModel.addElement(line);
      }
      address = (address + (instruction == null ? 1 : instruction.getLength())) & 0xFFFF;
    }
    while (this.disasmModel.getSize() > instructions.size()) {
      this.disasmModel.remove(this.disasmModel.getSize() - 1);
    }
    if (!this.disasmModel.isEmpty() && this.disasmList.getSelectedIndex() != 0) {
      this.disasmList.setSelectedIndex(0);
      this.disasmList.ensureIndexIsVisible(0);
    }
  }

  private int visibleDisasmRows() {
    final int fixedHeight = this.disasmList.getFixedCellHeight();
    final int rowHeight = fixedHeight > 0
        ? fixedHeight
        : Math.max(1, this.disasmList.getFontMetrics(this.disasmList.getFont()).getHeight());
    final Component parent = this.disasmList.getParent();
    if (parent instanceof JViewport viewport && viewport.getHeight() > 0) {
      return clamp(viewport.getHeight() / rowHeight, DISASM_ROWS, DISASM_ROW_CAP);
    }
    return DISASM_ROWS;
  }

  private String formatInstruction(final Z80Instruction instruction, final int address) {
    final StringBuilder line = new StringBuilder(48);
    appendHex(line, address, 4);
    line.append("  ");
    final int length = instruction == null ? 1 : instruction.getLength();
    for (int byteIndex = 0; byteIndex < 4; byteIndex++) {
      if (byteIndex < length) {
        appendHex(line, this.readAddress(address + byteIndex), 2);
        line.append(' ');
      } else {
        line.append("   ");
      }
    }
    line.append(' ');
    if (instruction == null) {
      line.append("---");
      return line.toString();
    }

    final String mnemonic = instruction.decode(this, address, address);
    line.append(mnemonic == null ? "---" : mnemonic);
    return line.toString();
  }

  private void refreshRegisters() {
    final Z80 cpu = this.module.getCpu();
    this.fieldPc.setValue(cpu.getPC());
    this.fieldSp.setValue(cpu.getSP());
    this.fieldIx.setValue(cpu.getRegister(Z80.REG_IX));
    this.fieldIy.setValue(cpu.getRegister(Z80.REG_IY));
    this.fieldI.setValue(cpu.getRegister(Z80.REG_I));
    this.fieldIm.setValue(cpu.getIM());
    this.fieldR.setValue(cpu.getRegister(Z80.REG_R));
    this.field7ffd.setValue(this.module.read7FFD());

    this.fieldRegA.setValue(cpu.getRegister(Z80.REG_A));
    this.fieldRegF.setValue(cpu.getRegister(Z80.REG_F));
    this.fieldRegB.setValue(cpu.getRegister(Z80.REG_B));
    this.fieldRegC.setValue(cpu.getRegister(Z80.REG_C));
    this.fieldRegD.setValue(cpu.getRegister(Z80.REG_D));
    this.fieldRegE.setValue(cpu.getRegister(Z80.REG_E));
    this.fieldRegH.setValue(cpu.getRegister(Z80.REG_H));
    this.fieldRegL.setValue(cpu.getRegister(Z80.REG_L));

    this.fieldAltRegA.setValue(cpu.getRegister(Z80.REG_A, true));
    this.fieldAltRegF.setValue(cpu.getRegister(Z80.REG_F, true));
    this.fieldAltRegB.setValue(cpu.getRegister(Z80.REG_B, true));
    this.fieldAltRegC.setValue(cpu.getRegister(Z80.REG_C, true));
    this.fieldAltRegD.setValue(cpu.getRegister(Z80.REG_D, true));
    this.fieldAltRegE.setValue(cpu.getRegister(Z80.REG_E, true));
    this.fieldAltRegH.setValue(cpu.getRegister(Z80.REG_H, true));
    this.fieldAltRegL.setValue(cpu.getRegister(Z80.REG_L, true));

    this.applyFlags(this.mainFlagBoxes, cpu.getRegister(Z80.REG_F));
    this.applyFlags(this.altFlagBoxes, cpu.getRegister(Z80.REG_F, true));
    this.checkBoxIff1.setFlag(cpu.isIFF1());
    this.checkBoxIff2.setFlag(cpu.isIFF2());
    this.checkBoxTrDos.setFlag(this.module.isTrdosActive());
    this.checkBoxHalt.setFlag((cpu.getState() & Z80.SIGNAL_OUT_nHALT) == 0);
  }

  private void applyFlags(final FlagBox[] boxes, final int flags) {
    IntStream.range(0, FLAG_MASKS.length)
        .forEach(index -> boxes[index].setFlag((flags & FLAG_MASKS[index]) != 0));
  }

  private void placeBeside(final MainForm owner, final int cpuIndex) {
    final Point origin = owner.getLocation();
    this.setLocation(origin.x + 32 + cpuIndex * 28, origin.y + 32 + cpuIndex * 28);
  }

  private FlagBox[] newFlagBoxes() {
    return IntStream.range(0, FLAG_MASKS.length)
        .mapToObj(index -> new FlagBox(null))
        .toArray(FlagBox[]::new);
  }

  private HexValue2Field byteField() {
    final HexValue2Field field = new HexValue2Field();
    present(field, 2);
    return field;
  }

  private HexValue4Field wordField() {
    final HexValue4Field field = new HexValue4Field();
    present(field, 4);
    return field;
  }

  private static final class FlagBox extends JCheckBox {
    private final DisplayModel flagModel = new DisplayModel();

    private FlagBox(final String text) {
      super(text);
      this.setModel(this.flagModel);
      this.setFocusable(false);
      this.setHorizontalAlignment(SwingConstants.CENTER);
      this.setMargin(new Insets(0, 2, 0, 2));
    }

    private void setFlag(final boolean selected) {
      this.flagModel.show(selected);
    }
  }

  private static final class DisplayModel extends DefaultButtonModel {
    private boolean accept;

    private void show(final boolean selected) {
      this.accept = true;
      this.setSelected(selected);
      this.accept = false;
    }

    @Override
    public void setSelected(final boolean selected) {
      if (this.accept) {
        super.setSelected(selected);
      }
    }

    @Override
    public void setArmed(final boolean armed) {
    }

    @Override
    public void setPressed(final boolean pressed) {
    }
  }
}
