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

import static java.lang.Math.floorMod;

import com.igormaznitsa.zxpoly.components.betadisk.TrDosDisk.Sector;
import com.igormaznitsa.zxpoly.components.video.timings.TimingProfile;
import java.util.Arrays;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class K1818VG93 {

  public static final int STATUS_BUSY = 0b0000_0001;
  public static final int STATUS_INDEXMARK_DRQ = 0b0000_0010;
  public static final int STATUS_TR00_DATALOST = 0b0000_0100;
  public static final int STATUS_CRCERROR = 0b0000_1000;
  public static final int STATUS_SEEKERROR_NOTFOUNF = 0b0001_0000;
  public static final int STATUS_HEADLOADED_RECTYPE_WRITEFAULT = 0b0010_0000;
  public static final int STATUS_WRITE_PROTECT = 0b0100_0000;
  public static final int STATUS_NOT_READY = 0b1000_0000;

  static final int ADDR_COMMAND_STATE = 0;
  static final int ADDR_TRACK = 1;
  static final int ADDR_SECTOR = 2;
  static final int ADDR_DATA = 3;

  private static final long MOTOR_ON_NS = 2_000_000_000L;
  private static final int DRIVES = 4;
  private static final int RESTORE_PULSE_LIMIT = 255;
  private static final int VERIFY_REVOLUTIONS = 5;
  private static final int HEAD_IDLE_INDEXES = 15;
  private static final int MAX_PHYSICAL_CYLINDER = 86;
  private static final Level LOG_LEVEL = Level.FINE;

  private final Logger logger;
  private final long tstatesFrame;
  private final long tstatesPerRevolution;
  private final long tstatesIndex;
  private final int[] headPosition = new int[DRIVES];
  private final AtomicReference<TrDosDisk> disk = new AtomicReference<>();
  private int selectedDrive;
  private int command;
  private int status;
  private int trackRegister;
  private int sectorRegister = 1;
  private int dataRegister;
  private boolean directionInward;
  private boolean headLoaded;
  private boolean dataRequest;
  private boolean interruptRequest;
  private boolean resetAsserted;
  private boolean mfm;
  private boolean busy;
  private boolean pendingCommand;
  private boolean pendingReleaseRestore;
  private boolean writePrimed;
  private boolean multipleRecords;
  private boolean sideCompare;
  private boolean writeShape;
  private boolean reportNotFound;
  private boolean reportCrc;
  private boolean reportType;
  private boolean reportProtect;
  private boolean reportRecordType;
  private boolean deletedRecord;
  private boolean typeOneStatus = true;
  private boolean latchedLost;
  private boolean latchedCrc;
  private boolean latchedSeek;
  private boolean latchedNotFound;
  private boolean latchedFault;
  private boolean verifyExtended;
  private boolean indexLevel;
  private boolean indexEdge;
  private boolean readyLevel;
  private boolean readyRose;
  private boolean readyFell;
  private int sideSelect;
  private int restorePulses;
  private int idleIndexPulses;
  private int seekTrack;
  private int seekTarget;
  private boolean seekInward;
  private int byteIndex;
  private int byteLimit;
  private int forceBits;
  private long deadline;
  private long nextByteAt;
  private long trackEndAt;
  private long motorOffDeadlineNano = Long.MIN_VALUE;
  private Phase phase = Phase.IDLE;
  private Motion motion = Motion.NONE;
  private Sector activeSector;
  private int[] addressField = new int[6];
  private byte[] trackImage = new byte[0];
  private TrackFormatter formatter;

  public K1818VG93(final TimingProfile profile, final Logger logger) {
    this.logger = Objects.requireNonNull(logger, "logger");
    this.tstatesFrame = Objects.requireNonNull(profile, "profile").tstatesFrame;
    this.tstatesPerRevolution = this.millis(200);
    this.tstatesIndex = this.millis(4);
  }

  private static int crcByte(final int seed, final int value) {
    int next = seed ^ ((value & 0xFF) << 8);
    for (int bit = 0; bit < 8; bit++) {
      next = (next & 0x8000) == 0 ? next << 1 : (next << 1) ^ 0x1021;
      next &= 0xFFFF;
    }
    return next;
  }

  public void reset() {
    this.phase = Phase.IDLE;
    this.motion = Motion.NONE;
    this.command = 0;
    this.status = 0;
    this.trackRegister = 0;
    this.sectorRegister = 1;
    this.dataRegister = 0;
    this.busy = false;
    this.pendingCommand = false;
    this.pendingReleaseRestore = false;
    this.resetAsserted = false;
    this.dataRequest = false;
    this.interruptRequest = false;
    this.writePrimed = false;
    this.headLoaded = false;
    this.directionInward = false;
    this.typeOneStatus = true;
    this.clearLatches();
    this.activeSector = null;
    this.formatter = null;
    this.trackImage = new byte[0];
    Arrays.fill(this.headPosition, 0);
    this.selectedDrive = 0;
  }

  public void activateDisk(final int index, final TrDosDisk disk) {
    this.selectedDrive = index & (DRIVES - 1);
    this.disk.set(disk);
  }

  public void setResetIn(final boolean asserted) {
    if (asserted) {
      this.holdReset();
      this.resetAsserted = true;
      return;
    }
    if (!this.resetAsserted) {
      return;
    }
    this.resetAsserted = false;
    this.sectorRegister = 0x01;
    this.command = 0x03;
    this.pendingCommand = false;
    this.pendingReleaseRestore = true;
  }

  public boolean isMFMModulation() {
    return this.mfm;
  }

  public void setMFMModulation(final boolean flag) {
    this.mfm = flag;
  }

  public boolean isDataRequest() {
    return this.dataRequest;
  }

  public boolean isInterruptRequest() {
    return this.interruptRequest;
  }

  public boolean isMotorOn() {
    return System.nanoTime() < this.motorOffDeadlineNano;
  }

  public int read(final int address) {
    return switch (address & 0b11) {
      case ADDR_COMMAND_STATE -> {
        this.interruptRequest = false;
        yield this.status & 0xFF;
      }
      case ADDR_TRACK -> this.trackRegister & 0xFF;
      case ADDR_SECTOR -> this.sectorRegister & 0xFF;
      case ADDR_DATA -> this.readData();
      default -> 0;
    };
  }

  public void write(final int addr, final int value) {
    if (this.resetAsserted) {
      return;
    }
    final int norm = value & 0xFF;
    switch (addr & 0b11) {
      case ADDR_COMMAND_STATE -> this.writeCommand(norm);
      case ADDR_TRACK -> this.trackRegister = norm;
      case ADDR_SECTOR -> this.sectorRegister = norm;
      case ADDR_DATA -> this.writeData(norm);
      default -> {
      }
    }
  }

  public void step(final long tstatesCounter) {
    this.sampleInputs(tstatesCounter);
    if (this.resetAsserted) {
      return;
    }
    if (this.pendingReleaseRestore) {
      this.pendingReleaseRestore = false;
      this.command = 0x03;
      this.launch(tstatesCounter);
    } else if (this.pendingCommand) {
      this.pendingCommand = false;
      if ((this.command & 0xF0) == 0xD0) {
        this.launchForce(tstatesCounter);
      } else {
        this.launch(tstatesCounter);
      }
    }
    this.service(tstatesCounter);
    this.composeStatus();
    if (this.busy) {
      this.touchMotor();
    }
  }

  private int readData() {
    final int value = this.dataRegister & 0xFF;
    if (this.dataRequest && this.servingRead()) {
      this.dataRequest = false;
      this.status &= ~STATUS_INDEXMARK_DRQ;
    }
    return value;
  }

  private void writeCommand(final int value) {
    this.interruptRequest = false;
    if (this.busy && (value >>> 4) != 0xD) {
      return;
    }
    this.command = value;
    this.pendingCommand = true;
    if (this.logger.isLoggable(LOG_LEVEL)) {
      this.logger.log(LOG_LEVEL,
          "FDD cmd (" + this.toBinary(value) + "): " + this.commandName(value));
    }
  }

  private void writeData(final int value) {
    this.dataRegister = value;
    if (!this.dataRequest || !this.acceptingWrite()) {
      return;
    }
    this.dataRequest = false;
    this.writePrimed = true;
    this.status &= ~STATUS_INDEXMARK_DRQ;
  }

  private boolean servingRead() {
    return this.phase == Phase.READ_DATA || this.phase == Phase.ADDRESS_DATA ||
        this.phase == Phase.TRACK_READ;
  }

  private boolean acceptingWrite() {
    return this.phase == Phase.WRITE_ARM
        || this.phase == Phase.WRITE_DATA
        || this.phase == Phase.TRACK_WAIT
        || this.phase == Phase.TRACK_WRITE;
  }

  private void holdReset() {
    this.phase = Phase.IDLE;
    this.motion = Motion.NONE;
    this.busy = false;
    this.pendingCommand = false;
    this.pendingReleaseRestore = false;
    this.dataRequest = false;
    this.interruptRequest = false;
    this.writePrimed = false;
    this.activeSector = null;
    this.formatter = null;
    this.command = 0x03;
    this.status = 0;
    this.typeOneStatus = true;
  }

  private void launch(final long now) {
    this.clearLatches();
    this.writePrimed = false;
    this.activeSector = null;
    this.busy = true;
    this.dataRequest = false;
    this.touchMotor();
    this.multipleRecords = (this.command & 0x10) != 0;
    this.sideSelect = (this.command >>> 3) & 1;
    this.sideCompare = (this.command & 0x02) != 0;
    this.reportRecordType = false;
    this.deletedRecord = false;
    this.idleIndexPulses = 0;
    switch (this.command >>> 4) {
      case 0x0 -> this.beginRestore(now);
      case 0x1 -> this.beginSeek(now);
      case 0x2, 0x3 -> this.beginSingleStep(now);
      case 0x4, 0x5 -> {
        this.directionInward = true;
        this.beginSingleStep(now);
      }
      case 0x6, 0x7 -> {
        this.directionInward = false;
        this.beginSingleStep(now);
      }
      case 0x8, 0x9 -> this.beginRead(now);
      case 0xA, 0xB -> this.beginWrite(now);
      case 0xC -> this.beginAddress(now);
      case 0xE -> this.beginTrackRead(now);
      case 0xF -> this.beginTrackWrite(now);
      default -> this.finish();
    }
  }

  private void launchForce(final long now) {
    final int bits = this.command & 0x0F;
    final boolean wasBusy = this.busy;
    this.phase = Phase.IDLE;
    this.motion = Motion.NONE;
    this.busy = false;
    this.dataRequest = false;
    this.writePrimed = false;
    this.activeSector = null;
    if (!wasBusy) {
      this.typeOneStatus = true;
      this.latchedSeek = false;
      this.latchedCrc = false;
      this.latchedLost = false;
      this.latchedNotFound = false;
      this.latchedFault = false;
    }
    if (bits == 0) {
      return;
    }
    if ((bits & 0x08) != 0 || this.forceReady(bits)) {
      this.interruptRequest = true;
      return;
    }
    this.forceBits = bits;
    this.phase = Phase.FORCE_WAIT;
  }

  private void beginRestore(final long now) {
    this.typeOneStatus = true;
    this.applyType1Head();
    this.directionInward = false;
    this.motion = Motion.RESTORE;
    this.restorePulses = 0;
    if (this.head() == 0) {
      this.trackRegister = 0;
      this.beginVerifyOrFinish(now);
      return;
    }
    this.trackRegister = 0xFF;
    this.armMotion(now);
  }

  private void beginSeek(final long now) {
    this.typeOneStatus = true;
    this.applyType1Head();
    this.motion = Motion.SEEK;
    this.seekTrack = this.trackRegister;
    this.seekTarget = this.dataRegister;
    if (this.seekTrack == this.seekTarget) {
      this.beginVerifyOrFinish(now);
      return;
    }
    this.seekInward = this.seekTrack < this.seekTarget;
    this.armMotion(now);
  }

  private void beginSingleStep(final long now) {
    this.typeOneStatus = true;
    this.applyType1Head();
    this.motion = Motion.ONCE;
    this.armMotion(now);
  }

  private void armMotion(final long now) {
    this.phase = Phase.TYPE1_WAIT;
    this.deadline = now + this.stepInterval();
  }

  private void beginVerifyOrFinish(final long now) {
    if (this.latchedSeek || (this.command & 0x04) == 0) {
      this.finish();
      return;
    }
    this.headLoaded = true;
    this.verifyExtended = false;
    this.phase = Phase.TYPE1_VERIFY;
    this.deadline = now + this.settle();
  }

  private void beginRead(final long now) {
    if (!this.prepareTransfer(false, true, true, false, false)) {
      return;
    }
    this.reportRecordType = true;
    this.armSectorSearch(now, false);
  }

  private void beginWrite(final long now) {
    if (!this.prepareTransfer(true, true, true, true, true)) {
      return;
    }
    if (this.protectedDisk()) {
      this.finish();
      return;
    }
    this.multipleRecords = (this.command & 0x10) != 0;
    this.armSectorSearch(now, true);
  }

  private void beginAddress(final long now) {
    if (!this.prepareTransfer(false, true, true, false, false)) {
      return;
    }
    final Sector upcoming = this.nextId(now);
    if (upcoming == null) {
      this.phase = Phase.ADDRESS_WAIT;
      this.activeSector = null;
      this.deadline = now + this.tstatesPerRevolution * VERIFY_REVOLUTIONS;
      return;
    }
    this.activeSector = upcoming;
    this.phase = Phase.ADDRESS_WAIT;
    this.deadline = now + this.engage() + this.delayUntil(upcoming.getPhysicalIndex(), now);
  }

  private void beginTrackRead(final long now) {
    if (!this.prepareTransfer(false, false, false, false, false)) {
      return;
    }
    final TrDosDisk media = this.disk.get();
    this.trackImage = this.buildTrackImage(media, this.head());
    this.phase = Phase.TRACK_WAIT;
    this.deadline = now + this.engage() + this.delayUntilIndex(now);
  }

  private void beginTrackWrite(final long now) {
    if (!this.prepareTransfer(true, false, false, true, true)) {
      return;
    }
    if (this.protectedDisk()) {
      this.finish();
      return;
    }
    final TrDosDisk media = this.disk.get();
    this.formatter = new TrackFormatter(media, this.head());
    this.dataRequest = true;
    this.writePrimed = false;
    this.phase = Phase.TRACK_WAIT;
    this.deadline = now + this.engage() + this.delayUntilIndex(now);
  }

  private boolean prepareTransfer(
      final boolean write,
      final boolean notFound,
      final boolean crc,
      final boolean typeBit,
      final boolean protect
  ) {
    this.typeOneStatus = false;
    this.writeShape = write;
    this.reportNotFound = notFound;
    this.reportCrc = crc;
    this.reportType = typeBit;
    this.reportProtect = protect;
    this.headLoaded = true;
    if (this.disk.get() != null) {
      return true;
    }
    this.finish();
    return false;
  }

  private void armSectorSearch(final long now, final boolean write) {
    final Sector located = this.locateRecord();
    this.phase = write ? Phase.WRITE_SEARCH : Phase.READ_SEARCH;
    if (located == null) {
      this.activeSector = null;
      this.deadline = now + this.engage() + this.tstatesPerRevolution * VERIFY_REVOLUTIONS;
      return;
    }
    this.activeSector = located;
    this.deadline = now + this.engage() + this.delayUntil(located.getPhysicalIndex(), now);
  }

  private void service(final long now) {
    switch (this.phase) {
      case TYPE1_WAIT -> this.serviceMotion(now);
      case TYPE1_VERIFY -> this.serviceVerify(now);
      case READ_SEARCH -> this.serviceReadSearch(now);
      case READ_DATA -> this.serviceReadData(now);
      case WRITE_SEARCH -> this.serviceWriteSearch(now);
      case WRITE_ARM -> this.serviceWriteArm(now);
      case WRITE_DATA -> this.serviceWriteData(now);
      case ADDRESS_WAIT -> this.serviceAddressWait(now);
      case ADDRESS_DATA -> this.serviceAddressData(now);
      case TRACK_WAIT -> this.serviceTrackWait(now);
      case TRACK_READ -> this.serviceTrackRead(now);
      case TRACK_WRITE -> this.serviceTrackWrite(now);
      case FORCE_WAIT -> this.serviceForce();
      case IDLE -> {
      }
    }
  }

  private void serviceMotion(final long now) {
    if (now < this.deadline) {
      return;
    }
    switch (this.motion) {
      case RESTORE -> this.pulseRestore(now);
      case SEEK -> this.pulseSeek(now);
      case ONCE -> this.pulseOnce(now);
      case NONE -> this.finish();
    }
  }

  private void pulseRestore(final long now) {
    this.directionInward = false;
    this.stepHead(false);
    this.trackRegister = (this.trackRegister - 1) & 0xFF;
    this.restorePulses++;
    if (this.head() == 0) {
      this.trackRegister = 0;
      this.beginVerifyOrFinish(now);
      return;
    }
    if (this.restorePulses >= RESTORE_PULSE_LIMIT) {
      this.latchedSeek = true;
      this.finish();
      return;
    }
    this.deadline = now + this.stepInterval();
  }

  private void pulseSeek(final long now) {
    if (this.seekTrack == this.seekTarget) {
      this.beginVerifyOrFinish(now);
      return;
    }
    this.directionInward = this.seekInward;
    this.stepHead(this.seekInward);
    this.seekTrack = (this.seekTrack + (this.seekInward ? 1 : -1)) & 0xFF;
    this.trackRegister = this.seekTrack;
    if (this.seekTrack == this.seekTarget) {
      this.beginVerifyOrFinish(now);
      return;
    }
    this.deadline = now + this.stepInterval();
  }

  private void pulseOnce(final long now) {
    this.stepHead(this.directionInward);
    if ((this.command & 0x10) != 0) {
      final int delta = this.directionInward ? 1 : -1;
      this.trackRegister = (this.trackRegister + delta) & 0xFF;
    }
    this.beginVerifyOrFinish(now);
  }

  private void serviceVerify(final long now) {
    if (now < this.deadline) {
      return;
    }
    if (!this.verifyExtended && this.headIdMatches()) {
      this.finish();
      return;
    }
    if (!this.verifyExtended) {
      this.verifyExtended = true;
      this.deadline = now + this.tstatesPerRevolution * VERIFY_REVOLUTIONS;
      return;
    }
    this.latchedSeek = true;
    this.finish();
  }

  private void serviceReadSearch(final long now) {
    if (now < this.deadline) {
      return;
    }
    final Sector located = this.activeSector != null ? this.activeSector : this.locateRecord();
    if (located == null) {
      this.latchedNotFound = true;
      this.finish();
      return;
    }
    this.activeSector = located;
    this.deletedRecord = located.isDeleted();
    this.byteIndex = 0;
    this.nextByteAt = now;
    this.phase = Phase.READ_DATA;
    this.serviceReadData(now);
  }

  private void serviceReadData(final long now) {
    final int limit = TrDosDisk.SECTOR_SIZE;
    while (this.byteIndex < limit && now >= this.nextByteAt) {
      if (this.dataRequest) {
        this.latchedLost = true;
      }
      this.dataRegister = this.activeSector.readByte(this.byteIndex) & 0xFF;
      this.byteIndex++;
      this.dataRequest = true;
      this.nextByteAt += this.byteIndex == limit ? this.byteTime() * 2L : this.byteTime();
    }
    if (this.byteIndex >= limit && now >= this.nextByteAt) {
      this.completeRead(now);
    }
  }

  private void completeRead(final long now) {
    if (this.dataRequest) {
      this.latchedLost = true;
      this.dataRequest = false;
    }
    if (this.activeSector != null && !this.activeSector.isCrcOk()) {
      this.latchedCrc = true;
      this.finish();
      return;
    }
    if (!this.multipleRecords) {
      this.finish();
      return;
    }
    this.sectorRegister = (this.sectorRegister + 1) & 0xFF;
    this.activeSector = null;
    this.armSectorSearch(now, false);
  }

  private void serviceWriteSearch(final long now) {
    if (now < this.deadline) {
      return;
    }
    final Sector located = this.activeSector != null ? this.activeSector : this.locateRecord();
    if (located == null) {
      this.latchedNotFound = true;
      this.finish();
      return;
    }
    this.activeSector = located;
    this.dataRequest = true;
    this.writePrimed = false;
    this.phase = Phase.WRITE_ARM;
    this.deadline = now + this.byteTime() * (this.mfm ? 22L : 11L);
  }

  private void serviceWriteArm(final long now) {
    if (now < this.deadline) {
      return;
    }
    if (!this.writePrimed) {
      this.latchedLost = true;
      this.dataRequest = false;
      this.finish();
      return;
    }
    this.activeSector.markDeleted((this.command & 0x01) != 0);
    this.byteIndex = 0;
    this.nextByteAt = now;
    this.phase = Phase.WRITE_DATA;
    this.serviceWriteData(now);
  }

  private void serviceWriteData(final long now) {
    final int limit = TrDosDisk.SECTOR_SIZE;
    while (this.byteIndex < limit && now >= this.nextByteAt) {
      final int value;
      if (this.dataRequest) {
        this.latchedLost = true;
        value = 0;
      } else {
        value = this.dataRegister;
      }
      if (!this.activeSector.writeByte(this.byteIndex, value)) {
        this.latchedFault = true;
        this.dataRequest = false;
        this.finish();
        return;
      }
      this.byteIndex++;
      if (this.byteIndex < limit) {
        this.dataRequest = true;
        this.nextByteAt += this.byteTime();
      } else {
        this.dataRequest = false;
        this.nextByteAt += this.byteTime() * 2L;
      }
    }
    if (this.byteIndex >= limit && now >= this.nextByteAt) {
      this.completeWrite(now);
    }
  }

  private void completeWrite(final long now) {
    if (this.latchedFault || !this.multipleRecords) {
      this.finish();
      return;
    }
    this.sectorRegister = (this.sectorRegister + 1) & 0xFF;
    this.activeSector = null;
    this.armSectorSearch(now, true);
  }

  private void serviceAddressWait(final long now) {
    if (now < this.deadline) {
      return;
    }
    if (this.activeSector == null) {
      this.latchedNotFound = true;
      this.finish();
      return;
    }
    this.loadAddress(this.activeSector);
    this.byteIndex = 0;
    this.nextByteAt = now;
    this.phase = Phase.ADDRESS_DATA;
    this.serviceAddressData(now);
  }

  private void serviceAddressData(final long now) {
    while (this.byteIndex < this.addressField.length && now >= this.nextByteAt) {
      if (this.dataRequest) {
        this.latchedLost = true;
      }
      this.dataRegister = this.addressField[this.byteIndex];
      this.byteIndex++;
      this.dataRequest = true;
      this.nextByteAt +=
          this.byteIndex == this.addressField.length ? this.byteTime() * 2L : this.byteTime();
    }
    if (this.byteIndex >= this.addressField.length && now >= this.nextByteAt) {
      if (this.dataRequest) {
        this.latchedLost = true;
        this.dataRequest = false;
      }
      if (this.activeSector != null && !this.activeSector.isCrcOk()) {
        this.latchedCrc = true;
      }
      this.sectorRegister = this.addressField[0] & 0xFF;
      this.finish();
    }
  }

  private void serviceTrackWait(final long now) {
    if (now < this.deadline) {
      return;
    }
    if (this.formatter != null && !this.writePrimed) {
      this.latchedLost = true;
      this.dataRequest = false;
      this.finish();
      return;
    }
    this.byteIndex = 0;
    this.byteLimit = this.bytesPerRevolution();
    this.nextByteAt = now;
    this.trackEndAt = now + this.tstatesPerRevolution;
    if (this.formatter != null) {
      this.phase = Phase.TRACK_WRITE;
      this.acceptTrackByte(this.dataRegister);
      this.dataRequest = true;
      this.writePrimed = false;
      this.nextByteAt = now + this.byteTime();
      return;
    }
    this.phase = Phase.TRACK_READ;
    this.serviceTrackRead(now);
  }

  private void serviceTrackRead(final long now) {
    if (now >= this.trackEndAt) {
      if (this.dataRequest) {
        this.latchedLost = true;
      }
      this.dataRequest = false;
      this.finish();
      return;
    }
    while (this.byteIndex < this.byteLimit && now >= this.nextByteAt && now < this.trackEndAt) {
      if (this.dataRequest) {
        this.latchedLost = true;
      }
      this.dataRegister = this.trackByte(this.byteIndex);
      this.byteIndex++;
      this.dataRequest = true;
      this.nextByteAt += this.byteTime();
    }
  }

  private void serviceTrackWrite(final long now) {
    if (now >= this.trackEndAt || this.byteIndex >= this.byteLimit) {
      if (this.dataRequest) {
        this.latchedLost = true;
      }
      this.dataRequest = false;
      this.finish();
      return;
    }
    while (this.byteIndex < this.byteLimit && now >= this.nextByteAt && now < this.trackEndAt) {
      final int value;
      if (this.dataRequest) {
        this.latchedLost = true;
        value = 0;
      } else {
        value = this.dataRegister;
      }
      this.acceptTrackByte(value);
      if (this.latchedFault) {
        this.dataRequest = false;
        this.finish();
        return;
      }
      this.dataRequest = true;
      this.writePrimed = false;
      this.nextByteAt += this.byteTime();
    }
  }

  private void acceptTrackByte(final int value) {
    this.byteIndex++;
    if (this.formatter == null) {
      return;
    }
    this.formatter.writeByte(value);
    if (this.formatter.failed()) {
      this.latchedFault = true;
    }
  }

  private void serviceForce() {
    if (this.forceReady(this.forceBits)) {
      this.interruptRequest = true;
      this.phase = Phase.IDLE;
    }
  }

  private boolean forceReady(final int bits) {
    return ((bits & 0x04) != 0 && this.indexEdge)
        || ((bits & 0x02) != 0 && this.readyFell)
        || ((bits & 0x01) != 0 && this.readyRose);
  }

  private void finish() {
    this.phase = Phase.IDLE;
    this.motion = Motion.NONE;
    this.busy = false;
    this.dataRequest = false;
    this.writePrimed = false;
    this.interruptRequest = true;
  }

  private void clearLatches() {
    this.latchedLost = false;
    this.latchedCrc = false;
    this.latchedSeek = false;
    this.latchedNotFound = false;
    this.latchedFault = false;
  }

  private void applyType1Head() {
    final boolean load = (this.command & 0x08) != 0;
    final boolean verify = (this.command & 0x04) != 0;
    if (!load && !verify) {
      this.headLoaded = false;
      this.idleIndexPulses = 0;
    } else if (load) {
      this.headLoaded = true;
      this.idleIndexPulses = 0;
    }
  }

  private void stepHead(final boolean inward) {
    final int current = this.head();
    final int next;
    if (inward) {
      next = Math.min(MAX_PHYSICAL_CYLINDER, current + 1);
    } else {
      next = current == 0 ? 0 : current - 1;
    }
    this.headPosition[this.selectedDrive] = next;
  }

  int physicalCylinder() {
    return this.head();
  }

  private Sector locateRecord() {
    final TrDosDisk media = this.disk.get();
    if (media == null) {
      return null;
    }
    final Sector sector = media.findSector(this.head(), this.sectorRegister);
    if (sector == null || sector.getTrackNumber() != this.trackRegister) {
      return null;
    }
    if (this.sideCompare && sector.getSide() != this.sideSelect) {
      return null;
    }
    return sector;
  }

  private boolean headIdMatches() {
    final TrDosDisk media = this.disk.get();
    if (media == null) {
      return false;
    }
    final Sector id = media.findFirstSector(this.head());
    return id != null && id.getTrackNumber() == this.trackRegister && id.isCrcOk();
  }

  private Sector nextId(final long now) {
    final TrDosDisk media = this.disk.get();
    if (media == null) {
      return null;
    }
    Sector best = null;
    long bestDelay = Long.MAX_VALUE;
    for (int index = 1; index <= TrDosDisk.SECTORS_PER_TRACK; index++) {
      final Sector sector = media.findSector(this.head(), index);
      if (sector == null) {
        continue;
      }
      final long delay = this.angularDelay(index, now);
      if (delay < bestDelay) {
        bestDelay = delay;
        best = sector;
      }
    }
    return best;
  }

  private void loadAddress(final Sector sector) {
    final int sizeCode = this.sizeCode(sector.size());
    final int crc =
        this.idCrc(sector.getTrackNumber(), sector.getSide(), sector.getPhysicalIndex(), sizeCode);
    this.addressField = new int[] {
        sector.getTrackNumber() & 0xFF,
        sector.getSide() & 0xFF,
        sector.getPhysicalIndex() & 0xFF,
        sizeCode,
        (crc >>> 8) & 0xFF,
        crc & 0xFF
    };
  }

  private int idCrc(final int track, final int side, final int sector, final int sizeCode) {
    int crc = 0xFFFF;
    if (this.mfm) {
      crc = crcByte(crc, 0xA1);
      crc = crcByte(crc, 0xA1);
      crc = crcByte(crc, 0xA1);
    }
    crc = crcByte(crc, 0xFE);
    crc = crcByte(crc, track);
    crc = crcByte(crc, side);
    crc = crcByte(crc, sector);
    return crcByte(crc, sizeCode);
  }

  private int dataCrc(final Sector sector) {
    int crc = 0xFFFF;
    if (this.mfm) {
      crc = crcByte(crc, 0xA1);
      crc = crcByte(crc, 0xA1);
      crc = crcByte(crc, 0xA1);
    }
    crc = crcByte(crc, 0xFB);
    for (int index = 0; index < sector.size(); index++) {
      crc = crcByte(crc, sector.readByte(index));
    }
    return crc;
  }

  private byte[] buildTrackImage(final TrDosDisk media, final int track) {
    final TrackBytes image = new TrackBytes();
    if (this.mfm) {
      image.repeat(0x4E, 80);
      image.repeat(0x00, 12);
      image.repeat(0xC2, 3);
      image.add(0xFC);
      image.repeat(0x4E, 50);
    } else {
      image.repeat(0xFF, 40);
      image.repeat(0x00, 6);
      image.add(0xFC);
      image.repeat(0xFF, 26);
    }
    if (media != null) {
      for (int index = 1; index <= TrDosDisk.SECTORS_PER_TRACK; index++) {
        final Sector sector = media.findSector(track, index);
        if (sector != null) {
          this.appendSector(image, sector);
        }
      }
    }
    final int length = this.bytesPerRevolution();
    final int gap = this.mfm ? 0x4E : 0xFF;
    while (image.size() < length) {
      image.add(gap);
    }
    return image.toArray(length);
  }

  private void appendSector(final TrackBytes image, final Sector sector) {
    final int sizeCode = this.sizeCode(sector.size());
    final int idCrc =
        this.idCrc(sector.getTrackNumber(), sector.getSide(), sector.getPhysicalIndex(), sizeCode);
    final int dataCrc = this.dataCrc(sector);
    if (this.mfm) {
      image.repeat(0x00, 12);
      image.repeat(0xA1, 3);
      image.add(0xFE);
      image.add(sector.getTrackNumber());
      image.add(sector.getSide());
      image.add(sector.getPhysicalIndex());
      image.add(sizeCode);
      image.add(idCrc >>> 8);
      image.add(idCrc);
      image.repeat(0x4E, 22);
      image.repeat(0x00, 12);
      image.repeat(0xA1, 3);
      image.add(0xFB);
      for (int index = 0; index < sector.size(); index++) {
        image.add(sector.readByte(index));
      }
      image.add(dataCrc >>> 8);
      image.add(dataCrc);
      image.repeat(0x4E, 54);
      return;
    }
    image.repeat(0x00, 6);
    image.add(0xFE);
    image.add(sector.getTrackNumber());
    image.add(sector.getSide());
    image.add(sector.getPhysicalIndex());
    image.add(sizeCode);
    image.add(idCrc >>> 8);
    image.add(idCrc);
    image.repeat(0xFF, 11);
    image.repeat(0x00, 6);
    image.add(0xFB);
    for (int index = 0; index < sector.size(); index++) {
      image.add(sector.readByte(index));
    }
    image.add(dataCrc >>> 8);
    image.add(dataCrc);
    image.repeat(0xFF, 27);
  }

  private int trackByte(final int index) {
    if (index < 0 || index >= this.trackImage.length) {
      return this.mfm ? 0x4E : 0xFF;
    }
    return this.trackImage[index] & 0xFF;
  }

  private int sizeCode(final int size) {
    if (size <= 128) {
      return 0;
    }
    if (size <= 256) {
      return 1;
    }
    if (size <= 512) {
      return 2;
    }
    return 3;
  }

  private void composeStatus() {
    if (this.typeOneStatus) {
      int value = 0;
      if (this.busy) {
        value |= STATUS_BUSY;
      }
      if (this.indexLevel && this.disk.get() != null) {
        value |= STATUS_INDEXMARK_DRQ;
      }
      if (this.disk.get() != null && this.head() == 0) {
        value |= STATUS_TR00_DATALOST;
      }
      if (this.latchedCrc) {
        value |= STATUS_CRCERROR;
      }
      if (this.latchedSeek) {
        value |= STATUS_SEEKERROR_NOTFOUNF;
      }
      if (this.headLoaded) {
        value |= STATUS_HEADLOADED_RECTYPE_WRITEFAULT;
      }
      if (this.disk.get() != null && this.disk.get().isWriteProtect()) {
        value |= STATUS_WRITE_PROTECT;
      }
      if (this.disk.get() == null) {
        value |= STATUS_NOT_READY;
      }
      this.status = value;
      return;
    }
    int value = 0;
    if (this.busy) {
      value |= STATUS_BUSY;
    }
    if (this.dataRequest) {
      value |= STATUS_INDEXMARK_DRQ;
    }
    if (this.latchedLost) {
      value |= STATUS_TR00_DATALOST;
    }
    if (this.reportCrc && this.latchedCrc) {
      value |= STATUS_CRCERROR;
    }
    if (this.reportNotFound && this.latchedNotFound) {
      value |= STATUS_SEEKERROR_NOTFOUNF;
    }
    if (this.writeShape && this.reportType && this.latchedFault) {
      value |= STATUS_HEADLOADED_RECTYPE_WRITEFAULT;
    }
    if (this.reportRecordType && this.deletedRecord) {
      value |= STATUS_HEADLOADED_RECTYPE_WRITEFAULT;
    }
    if (this.reportProtect && this.protectedDisk()) {
      value |= STATUS_WRITE_PROTECT;
    }
    if (this.disk.get() == null) {
      value |= STATUS_NOT_READY;
    }
    this.status = value;
  }

  private void sampleInputs(final long now) {
    final boolean index =
        this.disk.get() != null && floorMod(now, this.tstatesPerRevolution) < this.tstatesIndex;
    this.indexEdge = index && !this.indexLevel;
    this.indexLevel = index;
    this.noteIdleIndex();
    final boolean ready = this.disk.get() != null;
    this.readyRose = ready && !this.readyLevel;
    this.readyFell = !ready && this.readyLevel;
    this.readyLevel = ready;
  }

  private void noteIdleIndex() {
    if (this.busy || !this.headLoaded || !this.indexEdge) {
      if (this.busy || !this.headLoaded) {
        this.idleIndexPulses = 0;
      }
      return;
    }
    this.idleIndexPulses++;
    if (this.idleIndexPulses >= HEAD_IDLE_INDEXES) {
      this.headLoaded = false;
      this.idleIndexPulses = 0;
    }
  }

  private boolean protectedDisk() {
    final TrDosDisk media = this.disk.get();
    return media != null && media.isWriteProtect();
  }

  private int head() {
    return this.headPosition[this.selectedDrive];
  }

  private long delayUntil(final int sectorIndex, final long now) {
    // TR-DOS #3FE5 streams a sector during the frame that asked for it. A sector
    // whose ID has just gone past would otherwise cost almost one full turn.
    return Math.min(this.angularDelay(sectorIndex, now), this.millis(4));
  }

  private long angularDelay(final int sectorIndex, final long now) {
    final long here = floorMod(now, this.tstatesPerRevolution);
    final long mark =
        (long) (sectorIndex - 1) * this.tstatesPerRevolution / TrDosDisk.SECTORS_PER_TRACK;
    return floorMod(mark - here, this.tstatesPerRevolution);
  }

  private long delayUntilIndex(final long now) {
    final long here = floorMod(now, this.tstatesPerRevolution);
    final long until = this.tstatesPerRevolution - here;
    return until == 0L ? this.tstatesPerRevolution : until;
  }

  private long stepInterval() {
    final int millis = switch (this.command & 0x03) {
      case 0 -> 6;
      case 1 -> 12;
      case 2 -> 20;
      default -> 30;
    };
    return this.millis(millis);
  }

  private long settle() {
    return this.millis(30);
  }

  private long engage() {
    return (this.command & 0x04) != 0 ? this.settle() : 0L;
  }

  private long byteTime() {
    final int micros = this.mfm ? 32 : 64;
    final long ticks = this.tstatesFrame * micros / 20_000L;
    return Math.max(1L, ticks);
  }

  private int bytesPerRevolution() {
    return (int) Math.max(1L, this.tstatesPerRevolution / this.byteTime());
  }

  private long millis(final int millis) {
    return Math.max(1L, this.tstatesFrame * millis / 20L);
  }

  private void touchMotor() {
    this.motorOffDeadlineNano = System.nanoTime() + MOTOR_ON_NS;
  }

  private String commandName(final int value) {
    final String place =
        "track=" + this.trackRegister + " sector=" + this.sectorRegister + " data=" +
            this.dataRegister;
    return switch (value >>> 4) {
      case 0x0 -> "RESTORE (" + place + ')';
      case 0x1 -> "SEEK (" + place + ')';
      case 0x2, 0x3 -> "STEP (" + place + ')';
      case 0x4, 0x5 -> "STEP_IN (" + place + ')';
      case 0x6, 0x7 -> "STEP_OUT (" + place + ')';
      case 0x8, 0x9 -> "RD.SECTOR (" + place + ')';
      case 0xA, 0xB -> "WR.SECTOR (" + place + ')';
      case 0xC -> "RD.ADDR (" + place + ')';
      case 0xE -> "RD.TRACK (" + place + ')';
      case 0xF -> "WR.TRACK (" + place + ')';
      case 0xD -> "FRC.INTERRUPT";
      default -> "UNKNOWN";
    };
  }

  private String toBinary(final int value) {
    final StringBuilder buffer = new StringBuilder(8);
    int bits = value & 0xFF;
    for (int index = 0; index < 8; index++) {
      buffer.append((bits & 0x80) == 0 ? '0' : '1');
      bits <<= 1;
    }
    return buffer.toString();
  }

  private enum Phase {
    IDLE,
    TYPE1_WAIT,
    TYPE1_VERIFY,
    READ_SEARCH,
    READ_DATA,
    WRITE_SEARCH,
    WRITE_ARM,
    WRITE_DATA,
    ADDRESS_WAIT,
    ADDRESS_DATA,
    TRACK_WAIT,
    TRACK_READ,
    TRACK_WRITE,
    FORCE_WAIT
  }

  private enum Motion {
    NONE,
    RESTORE,
    SEEK,
    ONCE
  }

  private static final class TrackBytes {
    private byte[] data = new byte[256];
    private int size;

    void add(final int value) {
      if (this.size == this.data.length) {
        this.data = Arrays.copyOf(this.data, this.data.length * 2);
      }
      this.data[this.size++] = (byte) value;
    }

    void repeat(final int value, final int count) {
      for (int index = 0; index < count; index++) {
        this.add(value);
      }
    }

    int size() {
      return this.size;
    }

    byte[] toArray(final int length) {
      final byte[] copy = Arrays.copyOf(this.data, Math.min(this.size, length));
      return copy.length == length ? copy : Arrays.copyOf(copy, length);
    }
  }

  private static final class TrackFormatter {
    private final TrDosDisk media;
    private final int fallbackTrack;
    private State state = State.WAIT_ADDRESS;
    private int trackIndex;
    private int sectorIndex;
    private int expected = 256;
    private int dataIndex;
    private Sector target;
    private boolean failed;

    TrackFormatter(final TrDosDisk media, final int fallbackTrack) {
      this.media = media;
      this.fallbackTrack = fallbackTrack;
    }

    void writeByte(final int dataByte) {
      if (this.failed || this.media == null) {
        this.failed = true;
        return;
      }
      switch (this.state) {
        case WAIT_ADDRESS -> {
          if (dataByte == 0xFE) {
            this.state = State.ADDR_TRACK;
          }
        }
        case ADDR_TRACK -> {
          this.trackIndex = dataByte;
          this.state = State.ADDR_HEAD;
        }
        case ADDR_HEAD -> this.state = State.ADDR_SECTOR;
        case ADDR_SECTOR -> {
          this.sectorIndex = dataByte;
          this.state = State.ADDR_SIZE;
        }
        case ADDR_SIZE -> {
          this.expected = switch (dataByte) {
            case 0 -> 128;
            case 1 -> 256;
            case 2 -> 512;
            case 3 -> 1024;
            default -> 256;
          };
          this.state = State.WAIT_DATA;
        }
        case WAIT_DATA -> {
          if (dataByte == 0xFB || dataByte == 0xF8) {
            this.target = this.media.findSector(this.trackIndex, this.sectorIndex);
            if (this.target == null) {
              this.target = this.media.findSector(this.fallbackTrack, this.sectorIndex);
            }
            if (this.target != null) {
              this.target.markDeleted(dataByte == 0xF8);
            }
            this.dataIndex = 0;
            this.state = State.DATA;
          }
        }
        case DATA -> {
          if (this.target == null || !this.target.writeByte(this.dataIndex, dataByte)) {
            this.failed = true;
            return;
          }
          this.dataIndex++;
          this.expected--;
          if (this.expected <= 0) {
            this.state = State.WAIT_ADDRESS;
          }
        }
      }
    }

    boolean failed() {
      return this.failed;
    }

    private enum State {
      WAIT_ADDRESS,
      ADDR_TRACK,
      ADDR_HEAD,
      ADDR_SECTOR,
      ADDR_SIZE,
      WAIT_DATA,
      DATA
    }
  }
}
