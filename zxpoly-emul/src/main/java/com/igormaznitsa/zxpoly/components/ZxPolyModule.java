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

package com.igormaznitsa.zxpoly.components;

import static java.nio.ByteOrder.LITTLE_ENDIAN;

import com.igormaznitsa.z80.MemoryAccessProvider;
import com.igormaznitsa.z80.Utils;
import com.igormaznitsa.z80.Z80;
import com.igormaznitsa.z80.Z80CPUBus;
import com.igormaznitsa.z80.Z80Gfx;
import com.igormaznitsa.z80.Z80Instruction;
import com.igormaznitsa.z80.disasm.Z80Disasm;
import com.igormaznitsa.zxpoly.components.video.timings.TimingProfile;
import com.igormaznitsa.zxpoly.formats.Spec256Arch;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicIntegerArray;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import java.util.logging.Logger;

@SuppressWarnings("WeakerAccess")
public final class ZxPolyModule implements IoDevice, Z80CPUBus, MemoryAccessProvider {

  private static final int GFX_PAGE_SIZE = 0x4000 * 8;
  private static final int OPCODE_NOP = 0x00;
  private static final int OPCODE_AND_HL = 0xA6;
  private static final int OPCODE_XOR_HL = 0xAE;
  private static final byte TABLE_UNKNOWN = 0;
  private static final byte TABLE_NONE = 1;
  private static final byte TABLE_SHIFT_ZERO = 2;
  private static final byte TABLE_SHIFT_INVERTED = 3;
  private static final VarHandle LONG_LE =
      MethodHandles.byteArrayViewVarHandle(long[].class, LITTLE_ENDIAN);

  private final Logger logger;
  private final Motherboard board;
  private final int moduleIndex;
  private final Z80 cpu;
  private final int PORT_REG0;
  private final int PORT_REG1;
  private final int PORT_REG2;
  private final int PORT_REG3;
  private final AtomicIntegerArray zxPolyRegsWritten = new AtomicIntegerArray(4);
  private final AtomicInteger port7FFD = new AtomicInteger();
  private final AtomicReference<RomData> romData = new AtomicReference<>();
  private final byte[] gfxRam;
  private final byte[] gfxRom;
  private final byte[] ramPageTableCache;
  private final boolean trdosEnabled;
  private final TimingProfile timingProfile;
  private final Lock gfxRomLock = new ReentrantLock();
  private final Lock gfxRamLock = new ReentrantLock();
  private int intTiStatesCounter = -1;
  private int nmiTiStatesCounter = -1;
  private int lastM1Address;
  private boolean activeRegisterReading;
  private int registerReadingCounter = 0;
  private boolean localInt;
  private boolean localNmi;
  private boolean waitSignal;
  private boolean stopAddressWait;
  private int localResetCounter;
  private long mcyclesOfActivityBetweenInt;
  private volatile boolean trdosRomActive;

  public ZxPolyModule(final TimingProfile timingProfile, final Motherboard board,
                      final RomData romData, final int index) {
    this.timingProfile = timingProfile;
    this.romData.set(Objects.requireNonNull(romData));
    this.trdosEnabled = romData.isTrdosPresented();
    this.board = Objects.requireNonNull(board);
    this.moduleIndex = index;

    this.PORT_REG0 = calcPortForRegister(index, 0);
    this.PORT_REG1 = calcPortForRegister(index, 1);
    this.PORT_REG2 = calcPortForRegister(index, 2);
    this.PORT_REG3 = calcPortForRegister(index, 3);

    this.cpu = new Z80(this);

    this.logger = Logger.getLogger(ZxPolyModule.class.getName() + "_" + index);

    if (index == 0) {
      this.gfxRam = new byte[128 * 8 * 1024];
      this.gfxRom = new byte[32 * 8 * 1024];
      this.ramPageTableCache = new byte[8 * 64];
    } else {
      this.gfxRam = null;
      this.gfxRom = null;
      this.ramPageTableCache = null;
    }

    this.logger.info("Inited");
  }

  private static int calcPortForRegister(final int moduleIndex, final int registerIndex) {
    return (moduleIndex << 12) | (registerIndex << 8) | 0xFF;
  }

  private static int packAddress(final int address) {
    return ((address >> 1) & 0x1)
        | ((address >> 1) & 0x2)
        | ((address >> 5) & 0x4)
        | ((address >> 8) & 0x8)
        | ((address >> 10) & 0x10)
        | ((address >> 9) & 0x20);
  }

  private static int resolveGfxRamOffset(final int valueAt7ffd, final int address) {
    final int page;
    final int offsetInPage;
    if (address < 0x8000) {
      page = 5;
      offsetInPage = address - 0x4000;
    } else if (address < 0xC000) {
      page = 2;
      offsetInPage = address - 0x8000;
    } else {
      page = valueAt7ffd & 7;
      offsetInPage = address - 0xC000;
    }
    return (page * GFX_PAGE_SIZE) + (offsetInPage << 3);
  }

  public RomData getRomData() {
    return this.romData.get();
  }

  public void setRomData(final RomData romData) {
    this.romData.set(Objects.requireNonNull(romData));
  }

  public int getHeapOffset() {
    return (this.zxPolyRegsWritten.get(0) & 7) * 0x10000;
  }

  private int getHeapRamOffset() {
    return (this.zxPolyRegsWritten.get(0) & 7) * 0x10000;
  }

  public Z80 getCpu() {
    return this.cpu;
  }

  public void fillArrayByPortValues(final byte[] fiveElementArray) {
    fiveElementArray[0] = (byte) this.port7FFD.get();
    fiveElementArray[1] = (byte) this.zxPolyRegsWritten.get(0);
    fiveElementArray[2] = (byte) this.zxPolyRegsWritten.get(1);
    fiveElementArray[3] = (byte) this.zxPolyRegsWritten.get(2);
    fiveElementArray[4] = (byte) this.zxPolyRegsWritten.get(3);
  }

  public void fillPortByValues(final int port7ffd, final int reg0, final int reg1, final int reg2,
                               final int reg3) {
    this.port7FFD.set(port7ffd & 0xFF);
    this.zxPolyRegsWritten.set(0, reg0 & 0xFF);
    this.zxPolyRegsWritten.set(1, reg1 & 0xFF);
    this.zxPolyRegsWritten.set(2, reg2 & 0xFF);
    this.zxPolyRegsWritten.set(3, reg3 & 0xFF);
  }

  @Override
  public int readIo(final ZxPolyModule module, final int port) {
    final int result;
    if (this.board.getBoardMode() == BoardMode.ZXPOLY) {
      final int mappedModuleIndex = this.board.getMappedCpuIndex();

      if (module.isTrdosActive()) {
        result = -1;
      } else {
        if (module != this && this.moduleIndex > 0 && this.moduleIndex == mappedModuleIndex) {
          // reading memory for IO offset and make notification through INT
          result = this.board.readRam(module, getHeapRamOffset() + port);
          prepareLocalInt();
        } else {
          if (!isTrdosActive() && port == PORT_REG0) {
            final int cpuState = this.cpu.getState();
            final int address = packAddress(this.lastM1Address);

            result = ((cpuState & Z80.SIGNAL_OUT_nHALT) == 0 ? ZXPOLY_rREG0_HALTMODE : 0)
                | (this.waitSignal ? ZXPOLY_rREG0_WAITMODE : 0) | (address << 2);
          } else {
            result = -1;
          }
        }
      }
    } else {
      result = -1;
    }
    return result;
  }

  public boolean isActiveRegistersAsMemorySource() {
    return this.activeRegisterReading;
  }

  public boolean isTrdosActive() {
    return this.trdosEnabled && this.trdosRomActive;
  }

  public void setTrdosActive(final boolean active) {
    if (active && !this.trdosEnabled) {
      throw new IllegalStateException(
          "Can't activate TR-DOS mode because TR-DOS ROM not presented");
    } else {
      this.trdosRomActive = active;
    }
  }

  @Override
  public void writeIo(final ZxPolyModule module, final int port, final int value) {
    if (this.board.getBoardMode() == BoardMode.ZXPOLY) {
      if (this.board.isNotLockedPort3D00()
          && module.moduleIndex <= this.moduleIndex
          && !module.isTrdosActive()
      ) {
        if (port == PORT_REG0) {
          this.zxPolyRegsWritten.set(0, value);
          if ((value & ZXPOLY_wREG0_RESET) != 0) {
            prepareLocalReset();
          }
          if ((value & ZXPOLY_wREG0_NMI) != 0) {
            prepareLocalNmi();
          }
          if ((value & ZXPOLY_wREG0_INT) != 0) {
            prepareLocalInt();
          }
        } else if (port == PORT_REG1) {
          this.zxPolyRegsWritten.set(1, value);
        } else if (port == PORT_REG2) {
          this.zxPolyRegsWritten.set(2, value);
        } else if (port == PORT_REG3) {
          this.zxPolyRegsWritten.set(3, value);
        }
      }
      if (port == PORTw_ZX128) {
        this.write7FFD(value, false);
      }
    } else {
      if ((port & PORTw_ZX128_ZXMODE_ADDRESS_MASK) == 0) {
        this.write7FFD(value, false);
      }
    }
  }

  public long getActiveMCyclesBetweenInt() {
    return Math.max(0L, this.mcyclesOfActivityBetweenInt);
  }

  @Override
  public Motherboard getMotherboard() {
    return this.board;
  }

  public void prepareLocalReset() {
    this.localResetCounter = 3;
    this.registerReadingCounter = 3;
    this.activeRegisterReading = false;
  }

  public void prepareLocalNmi() {
    this.localNmi = true;
  }

  public void prepareLocalInt() {
    this.localInt = true;
  }

  public boolean step(
      final BoardMode boardMode,
      final boolean signalReset,
      final boolean commonInt,
      final boolean commonNmi,
      final boolean resetStatistic
  ) {
    final boolean doInt;
    final boolean doNmi;

    final int sigWait;
    final int sigReset;

    if (resetStatistic) {
      this.mcyclesOfActivityBetweenInt = 0L;
    }

    if (boardMode == BoardMode.ZXPOLY) {
      if (this.moduleIndex == 0) {
        if (this.board.isNotLockedPort3D00() && !is7FFDLocked()) {
          doInt = (this.port7FFD.get() & PORTw_ZX128_INTCPU0) == 0 && (commonInt || this.localInt);
        } else {
          doInt = commonInt || this.localInt;
        }
      } else {
        doInt = (!this.activeRegisterReading && this.registerReadingCounter <= 0) &&
            ((!this.board.isNotLockedPort3D00() && commonInt) || this.localInt);
      }
      this.localInt = false;

      doNmi = commonNmi ||
          ((this.zxPolyRegsWritten.get(1) & ZXPOLY_wREG1_DISABLE_NMI) == 0 && this.localNmi);
      this.localNmi = false;
    } else {
      this.localInt = false;
      this.localNmi = false;
      doInt = commonInt;
      doNmi = commonNmi;
    }

    this.intTiStatesCounter =
        doInt && this.intTiStatesCounter < 0 ?
            this.timingProfile.tstatesInt : this.intTiStatesCounter;
    this.nmiTiStatesCounter = doNmi && this.nmiTiStatesCounter < 0 ?
        this.timingProfile.tstatesNmi : this.nmiTiStatesCounter;

    sigReset = signalReset || (this.localResetCounter > 0) ? 0 : Z80.SIGNAL_IN_nRESET;
    if (this.localResetCounter > 0) {
      this.localResetCounter--;
    }

    sigWait = this.waitSignal ? 0 : Z80.SIGNAL_IN_nWAIT;

    final int oldCpuState = this.cpu.getState();
    final int cpuBusSignals =
        sigReset | sigWait
            | (this.intTiStatesCounter >= 0 &&
            this.intTiStatesCounter <= this.timingProfile.tstatesInt ? 0 : Z80.SIGNAL_IN_nINT)
            | (this.nmiTiStatesCounter >= 0 &&
            this.nmiTiStatesCounter <= this.timingProfile.tstatesNmi ? 0 : Z80.SIGNAL_IN_nNMI);

    this.cpu.step(this.moduleIndex, cpuBusSignals);
    final int spentTiStates = this.cpu.getStepTstates();

    if (this.nmiTiStatesCounter >= 0) {
      this.nmiTiStatesCounter -= spentTiStates;
    }

    if (this.intTiStatesCounter >= 0) {
      this.intTiStatesCounter -= spentTiStates;
    }

    final int newCpuState = this.cpu.getState();

    final boolean isHaltDetected =
        (newCpuState & Z80.SIGNAL_OUT_nHALT) == 0 && (oldCpuState & Z80.SIGNAL_OUT_nHALT) != 0;

    final boolean cpuIsActive =
        (sigWait | sigReset) == (Z80.SIGNAL_IN_nWAIT | Z80.SIGNAL_IN_nRESET) &&
            !(isHaltDetected || doInt);

    this.mcyclesOfActivityBetweenInt +=
        cpuIsActive ? this.cpu.getStepTstates() : -15000L;
    return isHaltDetected;
  }

  public boolean is7FFDLocked() {
    return (this.port7FFD.get() & PORTw_ZX128_LOCK) != 0;
  }

  public boolean is48mode() {
    return (this.port7FFD.get() & (PORTw_ZX128_LOCK | PORTw_ZX128_48ROM)) !=
        (PORTw_ZX128_LOCK | PORTw_ZX128_48ROM);
  }

  static long planesToPixels(final long planes) {
    // 8x8 bit transpose: bit x of plane p becomes bit p of pixel x.
    long bits = planes;
    long swap = (bits ^ (bits >>> 7)) & 0x00AA_00AA_00AA_00AAL;
    bits ^= swap ^ (swap << 7);
    swap = (bits ^ (bits >>> 14)) & 0x0000_CCCC_0000_CCCCL;
    bits ^= swap ^ (swap << 14);
    swap = (bits ^ (bits >>> 28)) & 0x0000_0000_F0F0_F0F0L;
    return bits ^ swap ^ (swap << 28);
  }

  public long readGfxVideo(final int videoOffset) {
    int offset;
    if ((this.port7FFD.get() & PORTw_ZX128_SCREEN) == 0) {
      // RAM 5
      offset = 5 * GFX_PAGE_SIZE + (videoOffset << 3);
    } else {
      // RAM 7
      offset = 7 * GFX_PAGE_SIZE + (videoOffset << 3);
    }

    return planesToPixels((long) LONG_LE.get(this.gfxRam, offset));
  }

  public long readGfxVideo16(final int videoOffset) {
    int offset;
    if ((this.port7FFD.get() & PORTw_ZX128_SCREEN) == 0) {
      // RAM 5
      offset = 5 * GFX_PAGE_SIZE + (videoOffset << 3);
    } else {
      // RAM 7
      offset = 7 * GFX_PAGE_SIZE + (videoOffset << 3);
    }

    long result = 0L;
    for (int pixIndex = 0; pixIndex < 8; pixIndex++) {
      result <<= 5;
      int acc = 0;
      final int msk = 1 << (7 - pixIndex);
      for (int bitIndex = 0; bitIndex < 5; bitIndex++) {
        if ((this.gfxRam[offset + bitIndex] & msk) != 0) {
          acc |= (1 << bitIndex);
        }
      }
      result |= acc;
    }
    return result;
  }

  public int readVideo(final int videoOffset) {
    final int moduleRamOffsetInHeap = getHeapOffset();

    final int result;
    if ((this.port7FFD.get() & PORTw_ZX128_SCREEN) == 0) {
      // RAM 5
      result = this.board.readRam(this, 0x14000 + moduleRamOffsetInHeap + videoOffset);
    } else {
      // RAM 7
      result = this.board.readRam(this, 0x1C000 + moduleRamOffsetInHeap + videoOffset);
    }
    return result;
  }

  public byte[] makeCopyOfRomPage(final int page) {
    return this.romData.get().makeCopyPage(page);
  }

  public byte[] makeCopyOfHeapPage(final int page) {
    final byte[] result = new byte[0x4000];
    final int offset = 0x4000 * page;
    for (int i = 0; i < 0x4000; i++) {
      result[i] = (byte) this.readHeap(i + offset);
    }
    return result;
  }

  public byte[] makeCopyOfZxMemPage(final int page) {
    final byte[] result = new byte[0x4000];
    final int offset = 0x4000 * page;
    for (int i = 0; i < 0x4000; i++) {
      result[i] = this.readAddress(i + offset);
    }
    return result;
  }

  public int readHeap(final int offset) {
    if (offset < 0 || offset > 0x1FFFF) {
      throw new IllegalArgumentException("Outbound memory offset [" + offset + ']');
    }
    return this.board.readRam(this, getHeapOffset() + offset);
  }

  @Override
  public byte readAddress(final int address) {
    return readMemoryAddress(this.port7FFD.get(), this.trdosRomActive, address);
  }

  @Override
  public byte readMemory(
      final Z80 cpu,
      final int ctx,
      final int address,
      final boolean m1,
      final boolean cmdOrPrefix
  ) {
    final byte result;

    final int valueAt7ffd = this.port7FFD.get();
    final boolean basic48selected = (valueAt7ffd & PORTw_ZX128_48ROM) != 0;

    if (m1) {
      this.lastM1Address = address;
      this.alignM1ToEvenTstate(cpu);
      final int address_h = address >>> 8;

      if (this.trdosEnabled) {
        if (this.trdosRomActive) {
          this.trdosRomActive = address_h < 0x40;
        } else {
          this.trdosRomActive = basic48selected && address_h == 0x3D;
        }
      }
    }

    switch (this.board.getBoardMode()) {
      case ZXPOLY: {
        if (m1 && this.board.isNotLockedPort3D00() && this.registerReadingCounter == 0) {
          final int moduleStopAddress =
              this.zxPolyRegsWritten.get(2) | (this.zxPolyRegsWritten.get(3) << 8);
          this.stopAddressWait = address != 0 && address == moduleStopAddress;
        }

        if (this.registerReadingCounter > 0 && !this.activeRegisterReading && m1 && address == 0) {
          this.activeRegisterReading = true;
        }

        if (this.activeRegisterReading) {
          // read local registers R1-R3 instead of memory
          result = (byte) this.zxPolyRegsWritten.get(4 - this.registerReadingCounter);
          this.registerReadingCounter--;
          if (this.registerReadingCounter == 0) {
            this.zxPolyRegsWritten.set(1, 0);
            this.zxPolyRegsWritten.set(2, 0);
            this.zxPolyRegsWritten.set(3, 0);
            this.activeRegisterReading = false;
          }
        } else {
          result = readMemoryAddress(valueAt7ffd, this.trdosRomActive, address);
        }
      }
      break;
      case ZX128: {
        result = this.readMemoryAddress(valueAt7ffd, this.trdosRomActive, address);
      }
      break;
      case SPEC256: {
        final byte raw = this.readMemoryAddress(valueAt7ffd, this.trdosRomActive, address);
        result = !m1 && !cmdOrPrefix && address >= 0x4000
            && this.isPatchedInvertedShiftTableXor(cpu, valueAt7ffd, address)
            ? (byte) ~raw
            : raw;
      }
      break;
      default:
        throw new Error("Unexpected mode");
    }

    this.cpu.addTstates(this.board.getContendedDelay(
        valueAt7ffd,
        address,
        this.accessCpuTstate()));

    return result;
  }

  @Override
  public void contendNoMreq(final Z80 cpu, final int ctx, final int address) {
    cpu.addTstates(this.board.getContendedDelay(
        this.port7FFD.get(),
        address,
        this.accessCpuTstate(cpu)));
  }

  @Override
  public long readGfxMemory(
      final Z80 cpu,
      final int ctx,
      final int address,
      final int mainByte,
      final long gfxAddressHigh,
      final long gfxAddressLow,
      final boolean indexedByPair
  ) {
    final int valueAt7ffd = this.port7FFD.get();
    if (address < 0x4000) {
      if (this.trdosRomActive) {
        return Z80Gfx.broadcastByte(this.romData.get().readAdress(address + 0x8000));
      }
      final int romOffset = (((valueAt7ffd >> 4) & 1) * GFX_PAGE_SIZE) + (address << 3);
      return (long) LONG_LE.get(this.gfxRom, romOffset);
    }

    final int gfxOffset = resolveGfxRamOffset(valueAt7ffd, address);
    final long mainWord = (long) LONG_LE.get(this.gfxRam, gfxOffset);

    if (!indexedByPair) {
      return mainWord;
    }

    final boolean invertPatchedXor =
        this.isPatchedInvertedShiftTableXor(cpu, valueAt7ffd, address);
    final int rawMainByte = invertPatchedXor ? (~mainByte & 0xFF) : mainByte;
    if (mainWord != Z80Gfx.broadcastByte(rawMainByte)) {
      return mainWord;
    }

    if (Z80Gfx.isUniformPair(gfxAddressHigh, gfxAddressLow)) {
      return invertPatchedXor ? ~mainWord : mainWord;
    }

    final byte tableKind = this.resolvePageTableKind(valueAt7ffd, address);
    if (tableKind == TABLE_NONE
        || (tableKind == TABLE_SHIFT_INVERTED && cpu.getLastM1InstructionByte() == OPCODE_AND_HL)) {
      return mainWord;
    }

    final int addressHigh = (address >>> 8) & 0xFF;
    final boolean uniformHigh = Z80Gfx.isUniform(gfxAddressHigh);
    final int pageGfxBase = gfxOffset & ~0x7FF;
    long resolved = 0L;
    for (int plane = 0; plane < Z80Gfx.LANES; plane++) {
      final int laneHigh = Z80Gfx.extractPlaneByte(gfxAddressHigh, plane);
      final int laneLow = Z80Gfx.extractPlaneByte(gfxAddressLow, plane);
      final int planeOffset = uniformHigh || laneHigh == addressHigh
          ? pageGfxBase + (laneLow << 3) + plane
          : gfxOffset + plane;
      resolved |= (this.gfxRam[planeOffset] & 0xFFL) << (plane << 3);
    }
    return invertPatchedXor ? ~resolved : resolved;
  }

  private boolean isPatchedInvertedShiftTableXor(
      final Z80 cpu,
      final int valueAt7ffd,
      final int address
  ) {
    return cpu.getLastM1InstructionByte() == OPCODE_XOR_HL
        && this.resolvePageTableKind(valueAt7ffd, address) == TABLE_SHIFT_INVERTED
        && (this.readMemoryAddress(valueAt7ffd, this.trdosRomActive, cpu.getPC() & 0xFFFF) & 0xFF)
        == OPCODE_NOP;
  }

  @Override
  public void writeGfxMemory(final Z80 cpu, final int ctx, final int address, final long data) {
    if (address >= 0x4000) {
      LONG_LE.set(this.gfxRam, resolveGfxRamOffset(this.port7FFD.get(), address), data);
    }
  }

  private void invalidateRamPageTableCache(final int ramOffsetInHeap) {
    if (this.ramPageTableCache != null) {
      final int localOffset = ramOffsetInHeap - this.getHeapOffset();
      if (localOffset >= 0 && localOffset < 0x20000) {
        this.ramPageTableCache[localOffset >>> 8] = TABLE_UNKNOWN;
      }
    }
  }

  private byte resolvePageTableKind(final int valueAt7ffd, final int address) {
    final int heapPageBase = this.ramOffset2HeapAddress(valueAt7ffd, address & 0xFF00);
    final int cacheIndex = (heapPageBase - this.getHeapOffset()) >>> 8;
    final byte cached = this.ramPageTableCache[cacheIndex];
    if (cached != TABLE_UNKNOWN) {
      return cached;
    }
    final byte classified = this.classifyRamPageAsShiftTable(heapPageBase);
    this.ramPageTableCache[cacheIndex] = classified;
    return classified;
  }

  private byte classifyRamPageAsShiftTable(final int heapPageBase) {
    final int baseByte = this.board.readRam(this, heapPageBase);
    if (baseByte != 0x00 && baseByte != 0xFF) {
      return TABLE_NONE;
    }

    final int[] basis = new int[8];
    int activeBits = 0;
    for (int bit = 0; bit < 8; bit++) {
      final int mapped = this.board.readRam(this, heapPageBase + (1 << bit)) ^ baseByte;
      if (Integer.bitCount(mapped) > 1) {
        return TABLE_NONE;
      }
      if (mapped != 0) {
        activeBits++;
      }
      basis[bit] = mapped;
    }
    if (activeBits == 0) {
      return TABLE_NONE;
    }

    for (int entry = 0; entry < 256; entry++) {
      int expected = baseByte;
      for (int bit = 0; bit < 8; bit++) {
        if (((entry >>> bit) & 1) != 0) {
          expected ^= basis[bit];
        }
      }
      if (this.board.readRam(this, heapPageBase + entry) != expected) {
        return TABLE_NONE;
      }
    }
    return baseByte == 0x00 ? TABLE_SHIFT_ZERO : TABLE_SHIFT_INVERTED;
  }

  public void makeCopyOfRomToGfxRom() {
    this.gfxRomLock.lock();
    try {
      final byte[] data = this.romData.get().getAsArray();
      final int limit = Math.min(0x8000, data.length);
      for (int i = 0; i < limit; i++) {
        LONG_LE.set(this.gfxRom, i << 3, Z80Gfx.broadcastByte(data[i]));
      }
    } finally {
      this.gfxRomLock.unlock();
    }
  }

  public void writeHeapPage(final int heapPageIndex, final byte[] data) {
    if (data.length != 0x4000) {
      throw new IllegalArgumentException("Page size must be 0x4000:" + data.length);
    }
    final int pageOffset = heapPageIndex * 0x4000;
    for (int i = 0; i < data.length; i++) {
      this.board.writeRam(this, this.getHeapOffset() + pageOffset + i, data[i]);
    }
    if (this.ramPageTableCache != null) {
      Arrays.fill(
          this.ramPageTableCache,
          heapPageIndex << 6,
          (heapPageIndex + 1) << 6,
          TABLE_UNKNOWN);
    }
  }

  public void writeGfxRomPage(final Spec256Arch.Spec256GfxOrigPage page) {
    this.gfxRomLock.lock();
    try {
      final int startOffset = page.getPageIndex() * GFX_PAGE_SIZE;
      final byte[] data = page.getGfxData();
      for (int offset = 0; offset + 8 <= data.length; offset += 8) {
        final long planes = (long) LONG_LE.get(data, offset);
        if (planes != 0L) {
          LONG_LE.set(this.gfxRom, startOffset + offset, planes);
        }
      }
    } finally {
      this.gfxRomLock.unlock();
    }
  }

  public Spec256Arch.Spec256GfxPage getGfxRamPage(final int page) {
    this.gfxRamLock.lock();
    try {
      final byte[] data = new byte[GFX_PAGE_SIZE];
      System.arraycopy(this.gfxRam, page * GFX_PAGE_SIZE, data, 0, GFX_PAGE_SIZE);
      return new Spec256Arch.Spec256GfxPage(page, data);
    } finally {
      this.gfxRamLock.unlock();
    }
  }

  public void writeGfxRamPage(final Spec256Arch.Spec256GfxOrigPage page) {
    this.gfxRamLock.lock();
    try {
      final byte[] gfxData = page.getGfxData();
      System.arraycopy(gfxData, 0, this.gfxRam, page.getPageIndex() * GFX_PAGE_SIZE,
          gfxData.length);
    } finally {
      this.gfxRamLock.unlock();
    }
  }

  public void fillGfxRamPageFromMainRam(final int pageIndex, final byte[] mainRamPage) {
    if (mainRamPage.length != 0x4000) {
      throw new IllegalArgumentException("Page size must be 0x4000:" + mainRamPage.length);
    }
    this.gfxRamLock.lock();
    try {
      final int startOffset = pageIndex * GFX_PAGE_SIZE;
      for (int i = 0; i < 0x4000; i++) {
        LONG_LE.set(this.gfxRam, startOffset + (i << 3), Z80Gfx.broadcastByte(mainRamPage[i]));
      }
    } finally {
      this.gfxRamLock.unlock();
    }
  }

  private byte readMemoryAddress(
      final int valueAt7FFD,
      final boolean trDosActive,
      final int address) {
    final int ramAddress = ramOffset2HeapAddress(valueAt7FFD, address);

    final byte result;
    if (address < 0x4000) {
      if ((valueAt7FFD & PORTw_ZX128_ROMRAM) != 0 &&
          this.board.getBoardMode() == BoardMode.ZXPOLY) {
        //RAM0
        result = (byte) this.board.readRam(this, ramAddress);
      } else {
        if (this.trdosEnabled && trDosActive) {
          result = (byte) this.romData.get().readAdress(address + 0x8000);
        } else {
          result =
              (byte) this.romData.get().readAdress(address + ((valueAt7FFD >> 4) & 1) * 0x4000);
        }
      }
    } else {
      result = (byte) this.board.readRam(this, ramAddress);
    }
    return result;
  }

  public int ramOffset2HeapAddress(final int value7FFD, final int address) {
    final int page = (address >>> 14) & 3;
    final int offset = address & 0x3FFF;
    final int result;
    switch (page) {
      case 0: {
        //RAM0
        result = 0;
      }
      break;
      case 1: {
        // CPU1, RAM5
        result = 0x14000;
      }
      break;
      case 2: {
        // CPU2, RAM2
        result = 0x8000;
      }
      break;
      case 3: {
        //CPU3, top page
        result = 0x4000 * (value7FFD & 0x7);
      }
      break;
      default: {
        throw new IllegalArgumentException("Unexpected page index:" + page);
      }
    }
    return getHeapOffset() + (result | offset);
  }

  public String toHexStringSinceAddress(final int address, final int length) {
    final StringBuilder hex = new StringBuilder();
    final StringBuilder chars = new StringBuilder();

    for (int i = 0; i < length; i++) {
      final int b = readAddress(address + i) & 0xFF;
      final String h = Integer.toHexString(b).toUpperCase(Locale.ENGLISH);
      if (!hex.isEmpty()) {
        hex.append(' ');
      }
      if (h.length() == 1) {
        hex.append('0');
      }
      hex.append(h);

      if (!Character.isISOControl(b) && b <= 0x80) {
        chars.append((char) b);
      } else {
        chars.append('.');
      }
    }

    return Utils.toHex(address) + ' ' + hex + "  " + chars;
  }

  public List<DisasmLine> disasmSinceAddress(final int address, final int itemsToDecode) {
    final List<DisasmLine> result = new ArrayList<>();

    int addr = address;
    for (final Z80Instruction i : Z80Disasm.decodeList(this, null, address, itemsToDecode)) {
      result.add(new DisasmLine(addr, i == null ? null : i.decode(this, addr, addr)));
      addr += i == null ? 1 : i.getLength();
    }

    return result;
  }

  public void poke(final int page, final int offset, final int value) {
    final int addr = this.getHeapOffset() + page * 0x4000 + (offset & 0x3FFF);
    this.board.writeRam(this, addr, value);
    this.invalidateRamPageTableCache(addr);
  }

  public void pokeAddress(final int address, final int value) {
    final int cell = address & 0xFFFF;
    final int stored = value & 0xFF;
    final int value7FFD = this.port7FFD.get();
    switch (this.board.getBoardMode()) {
      case ZXPOLY: {
        if (cell < 0x4000
            && !(this.board.isNotLockedPort3D00() && (value7FFD & PORTw_ZX128_ROMRAM) != 0)) {
          return;
        }
        this.storeVisibleRam(value7FFD, cell, stored);
      }
      break;
      case ZX128:
      case SPEC256: {
        if (cell < 0x4000) {
          return;
        }
        this.storeVisibleRam(value7FFD, cell, stored);
      }
      break;
      default:
        throw new IllegalStateException("Unexpected mode " + this.board.getBoardMode());
    }
  }

  private void storeVisibleRam(final int value7FFD, final int address, final int value) {
    final int ramOffsetInHeap = this.ramOffset2HeapAddress(value7FFD, address);
    this.board.writeRam(this, ramOffsetInHeap, value);
    this.invalidateRamPageTableCache(ramOffsetInHeap);
  }

  private int accessCpuTstate() {
    return this.accessCpuTstate(this.cpu);
  }

  private int accessCpuTstate(final Z80 cpu) {
    return this.board.getFrameTiStates() + cpu.getStepTstates();
  }

  private void alignM1ToEvenTstate(final Z80 cpu) {
    if (!this.timingProfile.evenM1) {
      return;
    }

    if ((this.accessCpuTstate(cpu) & 1) != 0) {
      cpu.addTstates(1);
    }
  }

  @Override
  public void writeMemory(final Z80 cpu, final int ctx, final int address, final byte data) {
    final int val = data & 0xFF;

    final int value7FFD = this.port7FFD.get();

    switch (this.board.getBoardMode()) {
      case ZXPOLY: {
        final int reg0 = this.zxPolyRegsWritten.get(0);
        if ((reg0 & REG0w_MEMORY_WRITING_DISABLED) == 0) {
          final int ramOffsetInHeap = ramOffset2HeapAddress(value7FFD, address);

          if (address < 0x4000) {
            if (this.board.isNotLockedPort3D00() && (value7FFD & PORTw_ZX128_ROMRAM) != 0) {
              //RAM0
              this.board.writeRam(this, ramOffsetInHeap, val);
            }
          } else {
            this.board.writeRam(this, ramOffsetInHeap, val);
          }
        }
      }
      break;
      case ZX128:
      case SPEC256: {
        if (address >= 0x4000) {
          final int ramOffsetInHeap = this.ramOffset2HeapAddress(value7FFD, address);
          this.board.writeRam(this, ramOffsetInHeap, val);
          this.invalidateRamPageTableCache(ramOffsetInHeap);
        }
      }
      break;
      default:
        throw new Error("Unexpected mode");
    }
    this.cpu.addTstates(this.board.getContendedDelay(
        value7FFD,
        address,
        this.accessCpuTstate()));
  }

  @Override
  public byte readPort(final Z80 cpu, final int ctx, final int port) {
    final int value7ffd = this.port7FFD.get();
    cpu.addTstates(this.board.contendPort(value7ffd, port, this.accessCpuTstate(cpu)));

    byte result = 0;
    boolean readFromBus = true;
    if (this.board.getBoardMode() == BoardMode.ZXPOLY) {
      if (port == PORTrw_ZXPOLY) {
        if (this.moduleIndex == 0 && this.board.getMappedCpuIndex() > 0) {
          // reading mapped CPU cell
          result = (byte) this.board.readBusIo(this, port, this.accessCpuTstate(cpu));
        } else {
          // form #3D00 result value
          readFromBus = false;
          final int reg0 = zxPolyRegsWritten.get(0);
          final int outForCpu0 =
              this.moduleIndex == this.board.getMappedCpuIndex() ? PORTr_ZXPOLY_IOFORCPU0 : 0;
          final int memDisabled =
              (reg0 & ZXPOLY_wREG0_MEMWR_DISABLED) == 0 ? 0 : PORTr_ZXPOLY_MEMDISABLED;
          final int ioDisabled =
              (reg0 & ZXPOLY_wREG0_OUT_DISABLED) == 0 ? 0 : PORTr_ZXPOLY_IODISABLED;
          result = (byte) (this.moduleIndex | ((reg0 & 7) << 5) | outForCpu0 | memDisabled
              | ioDisabled);
        }
      }
    }
    return readFromBus ? (byte) this.board.readBusIo(this, port, this.accessCpuTstate(cpu)) :
        result;
  }

  public int read7FFD() {
    return this.port7FFD.get();
  }

  public void write7FFD(final int value, final boolean writeEvenIfLocked) {
    if (writeEvenIfLocked || ((this.port7FFD.get() & PORTw_ZX128_LOCK) == 0)) {
      this.port7FFD.set(value);
    }
  }

  @Override
  public void writePort(final Z80 cpu, final int ctx, final int port, final byte data) {
    final int value7ffd = this.port7FFD.get();
    cpu.addTstates(this.board.contendPort(value7ffd, port, this.accessCpuTstate(cpu)));

    final int val = data & 0xFF;
    if (this.board.getBoardMode() == BoardMode.ZXPOLY) {
      final int reg0 = this.zxPolyRegsWritten.get(0);
      if ((reg0 & ZXPOLY_wREG0_OUT_DISABLED) == 0 || port == PORTw_ZX128) {
        if (port == PORTw_ZX128) { // full port decode
          if (this.isMaster()
              && this.board.getMappedCpuIndex() != 0
              && (this.zxPolyRegsWritten.get(1) & ZXPOLY_wREG1_WRITE_MAPPED_IO_7FFD) != 0) {
            this.board.writeBusIo(this, port, val);
          } else {
            write7FFD(val, false);
          }
        } else {
          this.board.writeBusIo(this, port, val);
        }
      }
    } else {
      if ((port & PORTw_ZX128_ZXMODE_ADDRESS_MASK) == 0) {
        write7FFD(val, false);
      } else {
        this.board.writeBusIo(this, port, val);
      }
    }
  }

  @Override
  public byte onCPURequestDataLines(final Z80 cpu, final int ctx) {
    return (byte) 0xFF;
  }

  @Override
  public void onRETI(final Z80 cpu, final int ctx) {
  }

  @Override
  public int getNotificationFlags() {
    return NOTIFICATION_PRESTEP;
  }

  @Override
  public void onInterrupt(Z80 cpu, int ctx, boolean nmi) {

  }

  @Override
  public void preStep(final int frameTiStates, final boolean signalReset,
                      final boolean tstatesIntReached,
                      boolean wallClockInt) {
    if (signalReset) {
      setStateForSystemReset();
    }
    prepareWaitSignal();
  }

  @Override
  public void postStep(int spentTstates) {
  }

  private void prepareWaitSignal() {
    if (this.board.getBoardMode() == BoardMode.ZXPOLY) {
      this.waitSignal =
          this.stopAddressWait || (this.moduleIndex != 0 && this.board.isSlaveModulesInWaitMode());
    } else {
      this.waitSignal = false;
    }
  }

  @Override
  public String getName() {
    return "ZXM#" + moduleIndex;
  }

  public int getReg1WrittenData() {
    return this.zxPolyRegsWritten.get(1);
  }

  private void setStateForSystemReset() {
    logger.info("Reset state module: " + this.moduleIndex);
    this.intTiStatesCounter = -1;
    this.nmiTiStatesCounter = -1;
    this.write7FFD(0, true);
    this.trdosRomActive = false;
    this.registerReadingCounter = 0;
    this.activeRegisterReading = false;
    this.localResetCounter = 3;
    this.lastM1Address = 0;
    this.localInt = false;
    this.localNmi = false;

    for (int i = 0; i < this.zxPolyRegsWritten.length(); i++) {
      this.zxPolyRegsWritten.set(i, i == 0 ? this.moduleIndex << 1 : 0);
    }
    if (this.ramPageTableCache != null) {
      Arrays.fill(this.ramPageTableCache, TABLE_UNKNOWN);
    }
  }

  public int getLastM1Address() {
    return this.lastM1Address;
  }

  public int getModuleIndex() {
    return this.moduleIndex;
  }

  @Override
  public String toString() {
    return "ZXM#" + this.moduleIndex;
  }

  public boolean isMaster() {
    return this.moduleIndex == 0;
  }

  public void makeAndLockZx48Mode() {
    this.port7FFD.set(0b00_1_1_0_000);
    this.trdosRomActive = false;
  }

  @Override
  public void doReset() {
    setStateForSystemReset();
    this.localResetCounter = 0;
    this.cpu.doReset();
  }
}
