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

package com.igormaznitsa.zxpoly.components.betadisk;

import com.igormaznitsa.zxpoly.components.IoDevice;
import com.igormaznitsa.zxpoly.components.Motherboard;
import com.igormaznitsa.zxpoly.components.ZxPolyModule;
import com.igormaznitsa.zxpoly.components.video.timings.TimingProfile;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.logging.Logger;

public class BetaDiscInterface implements IoDevice {

  public static final int DRIVE_A = 0;
  public static final int DRIVE_B = 1;
  public static final int DRIVE_C = 2;
  public static final int DRIVE_D = 3;
  private static final int SYSTEM = 4;

  private static final Logger LOGGER = Logger.getLogger(BetaDiscInterface.class.getName());
  private final Motherboard board;
  private final K1818VG93 vg93;
  private final AtomicReferenceArray<TrDosDisk> diskDrives = new AtomicReferenceArray<>(4);
  private long totalTstates = 0L;
  private int ffPort;

  public BetaDiscInterface(final TimingProfile timingProfile, final Motherboard board) {
    this.board = board;
    this.vg93 = new K1818VG93(timingProfile, LOGGER);
  }

  static int systemStatus(final boolean dataRequest, final boolean interruptRequest) {
    return 0x3F | (dataRequest ? 0x40 : 0) | (interruptRequest ? 0x80 : 0);
  }

  public TrDosDisk getDiskInDrive(final int driveIndex) {
    return this.diskDrives.get(driveIndex);
  }

  public void insertDiskIntoDrive(final int driveIndex, final TrDosDisk disk) {
    this.diskDrives.set(driveIndex, disk);
    updateDiskState();
  }

  private void updateDiskState() {
    final int driveIndex = this.ffPort & 0x3;
    final TrDosDisk disk = this.diskDrives.get(driveIndex);
    if (disk != null) {
      disk.setHeadIndex((this.ffPort >> 4) ^ 1);
    }
    this.vg93.activateDisk(driveIndex, disk);
  }

  @Override
  public int readIo(final ZxPolyModule module, final int port) {
    if (!module.isTrdosActive()) {
      return -1;
    }
    return switch (this.betaRegister(port)) {
      case K1818VG93.ADDR_COMMAND_STATE -> this.vg93.read(K1818VG93.ADDR_COMMAND_STATE);
      case K1818VG93.ADDR_TRACK -> this.vg93.read(K1818VG93.ADDR_TRACK);
      case K1818VG93.ADDR_SECTOR -> this.vg93.read(K1818VG93.ADDR_SECTOR);
      case K1818VG93.ADDR_DATA -> this.vg93.read(K1818VG93.ADDR_DATA);
      case SYSTEM -> this.systemStatus();
      default -> -1;
    };
  }

  @Override
  public void writeIo(final ZxPolyModule module, final int port, final int value) {
    if (!module.isTrdosActive()) {
      return;
    }
    switch (this.betaRegister(port)) {
      case K1818VG93.ADDR_COMMAND_STATE -> this.vg93.write(K1818VG93.ADDR_COMMAND_STATE, value);
      case K1818VG93.ADDR_TRACK -> this.vg93.write(K1818VG93.ADDR_TRACK, value);
      case K1818VG93.ADDR_SECTOR -> this.vg93.write(K1818VG93.ADDR_SECTOR, value);
      case K1818VG93.ADDR_DATA -> this.vg93.write(K1818VG93.ADDR_DATA, value);
      case SYSTEM -> this.setSystemReg(value);
      default -> {
      }
    }
  }

  private int systemStatus() {
    return systemStatus(this.vg93.isDataRequest(), this.vg93.isInterruptRequest());
  }

  private int betaRegister(final int port) {
    final int address = port & 0xFF;
    if ((address & 0x1F) != 0x1F) {
      return -1;
    }
    return (address & 0x80) == 0 ? address >> 5 : SYSTEM;
  }

  private void setSystemReg(final int value) {
    this.ffPort = value;
    this.vg93.setMFMModulation((this.ffPort & 0b0100_0000) == 0);
    this.updateDiskState();
    this.vg93.setResetIn((this.ffPort & 0b0000_0100) == 0);
  }

  public boolean isActive() {
    return this.vg93.isMotorOn();
  }

  @Override
  public Motherboard getMotherboard() {
    return this.board;
  }

  @Override
  public int getNotificationFlags() {
    return NOTIFICATION_POSTSTEP | NOTIFICATION_PRESTEP;
  }

  @Override
  public void preStep(final int frameTiStates, final boolean signalReset,
                      final boolean tstatesIntReached,
                      boolean wallclockInt) {
    if (signalReset) {
      doReset();
    } else {
      this.vg93.step(this.totalTstates);
    }
  }

  @Override
  public String getName() {
    return "BetaDiscInterface";
  }

  @Override
  public void postStep(final int spentTstates) {
    this.totalTstates += spentTstates;
    if (this.totalTstates < 0L) {
      this.totalTstates = 0L;
      this.vg93.reset();
    }
  }

  @Override
  public void doReset() {
    this.totalTstates = 0L;
    this.vg93.reset();
    this.vg93.setMFMModulation((this.ffPort & 0b0100_0000) == 0);
    this.vg93.setResetIn((this.ffPort & 0b0000_0100) == 0);
  }

  @Override
  public String toString() {
    return this.getName();
  }

}
