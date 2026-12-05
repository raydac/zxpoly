package com.igormaznitsa.zxpoly.components.betadisk;

import static com.igormaznitsa.zxpoly.components.betadisk.K1818VG93.ADDR_COMMAND_STATE;
import static com.igormaznitsa.zxpoly.components.betadisk.K1818VG93.ADDR_DATA;
import static com.igormaznitsa.zxpoly.components.betadisk.K1818VG93.ADDR_SECTOR;
import static com.igormaznitsa.zxpoly.components.betadisk.K1818VG93.ADDR_TRACK;
import static com.igormaznitsa.zxpoly.components.betadisk.K1818VG93.STATUS_BUSY;
import static com.igormaznitsa.zxpoly.components.betadisk.K1818VG93.STATUS_HEADLOADED_RECTYPE_WRITEFAULT;
import static com.igormaznitsa.zxpoly.components.betadisk.K1818VG93.STATUS_INDEXMARK_DRQ;
import static com.igormaznitsa.zxpoly.components.betadisk.K1818VG93.STATUS_SEEKERROR_NOTFOUNF;
import static com.igormaznitsa.zxpoly.components.betadisk.K1818VG93.STATUS_WRITE_PROTECT;

import com.igormaznitsa.zxpoly.components.betadisk.TrDosDisk.Sector;
import com.igormaznitsa.zxpoly.components.betadisk.TrDosDisk.SourceDataType;
import com.igormaznitsa.zxpoly.components.video.timings.TimingProfile;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;
import junit.framework.TestCase;
import org.junit.Test;

public class K1818VG93Test extends TestCase {

  private static final TimingProfile PROFILE = TimingProfile.PENTAGON128;
  private static final Logger LOGGER = Logger.getLogger(K1818VG93Test.class.getName());

  private long time;

  @Test
  public void testDataRequestStaysUntilTheByteIsRead() {
    final TrDosDisk disk = this.disk();
    this.fill(disk, 1, index -> index);
    final K1818VG93 controller = this.controller(disk);

    this.command(controller, 0x80);
    final int raised = this.stepStatus(controller);
    assertTrue((raised & STATUS_INDEXMARK_DRQ) != 0);

    this.advance(controller, 40L);
    final int held = this.stepStatus(controller);
    assertTrue((held & STATUS_INDEXMARK_DRQ) != 0);
    assertEquals(0, controller.read(ADDR_DATA));
    assertTrue((this.stepStatus(controller) & STATUS_INDEXMARK_DRQ) == 0);
  }

  @Test
  public void testReadSectorReturnsEveryByte() {
    final TrDosDisk disk = this.disk();
    this.fill(disk, 1, index -> index ^ 0x5A);
    final K1818VG93 controller = this.controller(disk);
    controller.write(ADDR_SECTOR, 1);

    this.command(controller, 0x80);
    final List<Integer> bytes = this.readBytes(controller, TrDosDisk.SECTOR_SIZE, this.millis(80));

    assertEquals(TrDosDisk.SECTOR_SIZE, bytes.size());
    for (int index = 0; index < bytes.size(); index++) {
      assertEquals(index ^ 0x5A, bytes.get(index).intValue());
    }
    final int status = this.untilIdle(controller, this.millis(20));
    assertEquals(0,
        status & (STATUS_BUSY | STATUS_SEEKERROR_NOTFOUNF | K1818VG93.STATUS_TR00_DATALOST));
  }

  @Test
  public void testSeekKeepsTheSectorRegister() {
    final K1818VG93 controller = this.controller(this.disk());
    controller.write(ADDR_SECTOR, 9);
    controller.write(ADDR_DATA, 2);

    this.command(controller, 0x10);
    this.advance(controller, this.millis(10));
    assertTrue((this.stepStatus(controller) & STATUS_BUSY) != 0);

    final int status = this.untilIdle(controller, this.millis(30));
    assertEquals(0, status & STATUS_BUSY);
    assertEquals(2, controller.read(ADDR_TRACK));
    assertEquals(9, controller.read(ADDR_SECTOR));
  }

  @Test
  public void testSectorRegisterChangesWhileSeekIsBusy() {
    final TrDosDisk disk = this.disk();
    this.fill(disk, 3, 4, index -> 0x40 + (index & 0x0F));
    final K1818VG93 controller = this.controller(disk);
    controller.write(ADDR_SECTOR, 1);
    controller.write(ADDR_DATA, 3);

    this.command(controller, 0x18);
    this.advance(controller, this.millis(10));
    assertTrue((this.stepStatus(controller) & STATUS_BUSY) != 0);
    controller.write(ADDR_SECTOR, 4);
    assertEquals(4, controller.read(ADDR_SECTOR));

    this.untilIdle(controller, this.millis(80));
    this.command(controller, 0x80);
    final List<Integer> bytes = this.readBytes(controller, 16, this.millis(40));

    assertEquals(16, bytes.size());
    assertEquals(0x40, bytes.get(0).intValue());
    assertEquals(0x41, bytes.get(1).intValue());
  }

  @Test
  public void testTrackRegisterChangesWhileSeekIsBusy() {
    final TrDosDisk disk = this.disk();
    this.fill(disk, 12, 1, index -> 0x50 + (index & 0x0F));
    final K1818VG93 controller = this.controller(disk);
    for (int step = 0; step < 11; step++) {
      this.runCommand(controller, 0x50);
    }
    controller.write(ADDR_DATA, 12);

    this.command(controller, 0x18);
    controller.step(this.time);
    controller.write(ADDR_TRACK, 12);
    this.advance(controller, this.millis(80));

    assertEquals(12, controller.physicalCylinder());
    assertEquals(12, controller.read(ADDR_TRACK));

    controller.write(ADDR_SECTOR, 1);
    this.command(controller, 0x80);
    final List<Integer> bytes = this.readBytes(controller, 16, this.millis(40));

    assertEquals(16, bytes.size());
    assertEquals(0x50, bytes.get(0).intValue());
    assertEquals(0x51, bytes.get(1).intValue());
  }

  @Test
  public void testStepInAndStepOutMoveOppositeWays() {
    final K1818VG93 controller = this.controller(this.disk());

    this.runCommand(controller, 0x50);
    assertEquals(1, controller.read(ADDR_TRACK));
    this.runCommand(controller, 0x30);
    assertEquals(2, controller.read(ADDR_TRACK));
    this.runCommand(controller, 0x70);
    assertEquals(1, controller.read(ADDR_TRACK));
    this.runCommand(controller, 0x30);
    assertEquals(0, controller.read(ADDR_TRACK));
  }

  @Test
  public void testRestoreLeavesTheSectorRegister() {
    final K1818VG93 controller = this.controller(this.disk());
    controller.write(ADDR_SECTOR, 9);

    this.runCommand(controller, 0x00);
    assertEquals(0, controller.read(ADDR_TRACK));
    assertEquals(9, controller.read(ADDR_SECTOR));
  }

  @Test
  public void testMultipleReadCrossesToTheNextSector() {
    final TrDosDisk disk = this.disk();
    this.fill(disk, 1, index -> 0x11);
    this.fill(disk, 2, index -> 0x22);
    final K1818VG93 controller = this.controller(disk);
    controller.write(ADDR_SECTOR, 1);

    this.command(controller, 0x90);
    final List<Integer> bytes =
        this.readBytes(controller, TrDosDisk.SECTOR_SIZE * 2, this.millis(200));

    assertEquals(TrDosDisk.SECTOR_SIZE * 2, bytes.size());
    assertEquals(0x11, bytes.get(0).intValue());
    assertEquals(0x11, bytes.get(255).intValue());
    assertEquals(0x22, bytes.get(256).intValue());
    assertEquals(0x22, bytes.get(511).intValue());
  }

  @Test
  public void testMultipleWriteCoversBothSectors() {
    final TrDosDisk disk = this.disk();
    final K1818VG93 controller = this.controller(disk);
    controller.write(ADDR_SECTOR, 1);
    controller.write(ADDR_TRACK, 0);

    this.command(controller, 0xB0);
    final int written =
        this.writeBytes(controller, 512, index -> index < 256 ? 0xA1 : 0xA2, this.millis(400));
    assertEquals(512, written);
    this.advance(controller, this.millis(2));
    this.command(controller, 0xD0);
    this.stepStatus(controller);

    assertEquals(0xA1, disk.findSector(0, 1).readByte(0));
    assertEquals(0xA1, disk.findSector(0, 1).readByte(255));
    assertEquals(0xA2, disk.findSector(0, 2).readByte(0));
    assertEquals(0xA2, disk.findSector(0, 2).readByte(255));
  }

  @Test
  public void testSectorReadAfterOneFrameDoesNotWaitAFullTurn() {
    final TrDosDisk disk = this.disk();
    this.fill(disk, 1, index -> 1);
    this.fill(disk, 2, index -> 2);
    final K1818VG93 controller = this.controller(disk);
    controller.write(ADDR_SECTOR, 1);
    this.command(controller, 0x80);
    assertEquals(TrDosDisk.SECTOR_SIZE,
        this.readBytes(controller, TrDosDisk.SECTOR_SIZE, this.millis(40)).size());
    this.untilIdle(controller, this.millis(20));

    this.advance(controller, this.millis(20));
    final long started = this.time;
    controller.write(ADDR_SECTOR, 2);
    this.command(controller, 0x80);
    final List<Integer> second = this.readBytes(controller, TrDosDisk.SECTOR_SIZE, this.millis(30));
    assertEquals(TrDosDisk.SECTOR_SIZE, second.size());
    assertEquals(2, second.get(0).intValue());
    assertTrue(this.time - started < this.millis(30));
  }

  @Test
  public void testReadAddressAdvancesAndStoresTheTrack() {
    final K1818VG93 controller = this.controller(this.disk());

    this.command(controller, 0xC0);
    final List<Integer> first = this.readBytes(controller, 6, this.millis(50));
    this.untilIdle(controller, this.millis(20));

    assertEquals(List.of(0, 0, 1, 1, 0xFA, 0x0C), first);
    assertEquals(0, controller.read(ADDR_SECTOR));

    this.command(controller, 0xC0);
    final List<Integer> second = this.readBytes(controller, 6, this.millis(50));
    assertEquals(6, second.size());
    assertEquals(2, second.get(2).intValue());
  }

  @Test
  public void testWriteProtectAbortsBeforeChangingTheSector() {
    final TrDosDisk disk = new TrDosDisk(null, SourceDataType.TRD, new byte[256], true);
    final K1818VG93 controller = this.controller(disk);
    controller.write(ADDR_DATA, 0x55);

    this.command(controller, 0xA0);
    controller.step(this.time);
    assertTrue(controller.isInterruptRequest());
    final int status = controller.read(ADDR_COMMAND_STATE);
    assertEquals(0, status & STATUS_BUSY);
    assertTrue((status & STATUS_WRITE_PROTECT) != 0);
    assertEquals(0, disk.findSector(0, 1).readByte(0));
  }

  @Test
  public void testTrackRegisterMustMatchTheHead() {
    final K1818VG93 controller = this.controller(this.disk());
    controller.write(ADDR_TRACK, 4);
    controller.write(ADDR_SECTOR, 1);

    this.command(controller, 0x80);
    final int status = this.untilIdle(controller, this.millis(1_100));
    assertEquals(0, status & STATUS_BUSY);
    assertTrue((status & STATUS_SEEKERROR_NOTFOUNF) != 0);
  }

  @Test
  public void testRestorePresetsTheTrackRegister() {
    final K1818VG93 controller = this.controller(this.disk());
    controller.write(ADDR_DATA, 3);
    this.command(controller, 0x18);
    this.untilIdle(controller, this.millis(80));
    assertEquals(3, controller.read(ADDR_TRACK));

    this.command(controller, 0x00);
    controller.step(this.time);
    this.time += 20L;
    assertTrue((controller.read(ADDR_COMMAND_STATE) & STATUS_BUSY) != 0);
    assertEquals(0xFF, controller.read(ADDR_TRACK));
    this.untilIdle(controller, this.millis(80));
    assertEquals(0, controller.read(ADDR_TRACK));
  }

  @Test
  public void testHeadUnloadsAfterFifteenIdleTurns() {
    final K1818VG93 controller = this.controller(this.disk());
    controller.write(ADDR_DATA, 0);
    this.command(controller, 0x08);
    final int loaded = this.untilIdle(controller, this.millis(20));
    assertTrue((loaded & STATUS_HEADLOADED_RECTYPE_WRITEFAULT) != 0);

    this.coast(controller, 16 * 200);
    assertEquals(0, controller.read(ADDR_COMMAND_STATE) & STATUS_HEADLOADED_RECTYPE_WRITEFAULT);
  }

  @Test
  public void testDeletedMarkIsReportedOnRead() {
    final TrDosDisk disk = this.disk();
    final K1818VG93 controller = this.controller(disk);
    controller.write(ADDR_TRACK, 0);
    controller.write(ADDR_SECTOR, 1);
    this.command(controller, 0xA1);
    assertEquals(TrDosDisk.SECTOR_SIZE,
        this.writeBytes(controller, TrDosDisk.SECTOR_SIZE, index -> 0x5A, this.millis(80)));
    this.untilIdle(controller, this.millis(20));
    assertTrue(disk.findSector(0, 1).isDeleted());

    controller.write(ADDR_SECTOR, 1);
    this.command(controller, 0x80);
    assertEquals(TrDosDisk.SECTOR_SIZE,
        this.readBytes(controller, TrDosDisk.SECTOR_SIZE, this.millis(40)).size());
    final int deleted = this.untilIdle(controller, this.millis(20));
    assertTrue((deleted & STATUS_HEADLOADED_RECTYPE_WRITEFAULT) != 0);

    controller.write(ADDR_SECTOR, 1);
    this.command(controller, 0xA0);
    assertEquals(TrDosDisk.SECTOR_SIZE,
        this.writeBytes(controller, TrDosDisk.SECTOR_SIZE, index -> 0x11, this.millis(80)));
    this.untilIdle(controller, this.millis(20));
    assertFalse(disk.findSector(0, 1).isDeleted());

    controller.write(ADDR_SECTOR, 1);
    this.command(controller, 0x80);
    this.readBytes(controller, TrDosDisk.SECTOR_SIZE, this.millis(40));
    final int normal = this.untilIdle(controller, this.millis(20));
    assertEquals(0, normal & STATUS_HEADLOADED_RECTYPE_WRITEFAULT);
  }

  @Test
  public void testBadCrcAbortsAMultipleRead() {
    final TrDosDisk disk = this.disk();
    this.fill(disk, 1, index -> 1);
    this.fill(disk, 2, index -> 2);
    disk.findSector(0, 1).markCrcInvalid();
    final K1818VG93 controller = this.controller(disk);
    controller.write(ADDR_SECTOR, 1);

    this.command(controller, 0x90);
    final List<Integer> bytes =
        this.readBytes(controller, TrDosDisk.SECTOR_SIZE + 1, this.millis(80));
    final int status = this.untilIdle(controller, this.millis(20));

    assertEquals(TrDosDisk.SECTOR_SIZE, bytes.size());
    assertEquals(1, bytes.get(0).intValue());
    assertTrue((status & K1818VG93.STATUS_CRCERROR) != 0);
    assertEquals(1, controller.read(ADDR_SECTOR));
  }

  @Test
  public void testResetRestoreReturnsToTrackZero() {
    final K1818VG93 controller = this.controller(this.disk());
    controller.write(ADDR_DATA, 3);
    this.command(controller, 0x10);
    this.untilIdle(controller, this.millis(40));
    assertEquals(3, controller.read(ADDR_TRACK));

    controller.setResetIn(true);
    this.advance(controller, this.millis(5));
    controller.write(ADDR_TRACK, 9);
    assertEquals(3, controller.read(ADDR_TRACK));

    controller.setResetIn(false);
    assertEquals(1, controller.read(ADDR_SECTOR));
    this.untilIdle(controller, this.millis(200));
    assertEquals(0, controller.read(ADDR_TRACK));
    assertEquals(1, controller.read(ADDR_SECTOR));
  }

  @Test
  public void testForceInterruptStopsTheCommandWithoutAnInterrupt() {
    final TrDosDisk disk = this.disk();
    this.fill(disk, 1, index -> 1);
    final K1818VG93 controller = this.controller(disk);

    this.command(controller, 0x80);
    this.stepStatus(controller);
    this.command(controller, 0xD0);
    controller.step(this.time);
    assertFalse(controller.isInterruptRequest());
    assertEquals(0, controller.read(ADDR_COMMAND_STATE) & STATUS_BUSY);
  }

  @Test
  public void testStepOnAnEmptyTrackDoesNotFail() {
    final K1818VG93 controller = this.controller(this.disk());
    controller.write(ADDR_TRACK, 200);

    this.runCommand(controller, 0x50);
    assertEquals(201, controller.read(ADDR_TRACK));
  }

  @Test
  public void testPhysicalHeadStopsAtCylinder86() {
    final K1818VG93 controller = this.controller(this.disk());
    for (int step = 0; step < 100; step++) {
      this.runCommand(controller, 0x50);
    }

    assertEquals(86, controller.physicalCylinder());
    assertEquals(100, controller.read(ADDR_TRACK));
  }

  @Test
  public void testBetaSystemPortLeavesUnusedBitsSet() {
    assertEquals(0x3F, BetaDiscInterface.systemStatus(false, false));
    assertEquals(0x7F, BetaDiscInterface.systemStatus(true, false));
    assertEquals(0xBF, BetaDiscInterface.systemStatus(false, true));
    assertEquals(0xFF, BetaDiscInterface.systemStatus(true, true));
  }

  @Test
  public void testReadTrackStartsWithTheDoubleDensityGap() {
    final K1818VG93 controller = this.controller(this.disk());

    this.command(controller, 0xE0);
    final List<Integer> bytes = this.readBytes(controller, 4, this.millis(300));
    assertEquals(List.of(0x4E, 0x4E, 0x4E, 0x4E), bytes);
  }

  @Test
  public void testWriteTrackStoresTheFormattedSector() {
    final TrDosDisk disk = this.disk();
    final K1818VG93 controller = this.controller(disk);
    final int[] script = new int[6 + TrDosDisk.SECTOR_SIZE];
    script[0] = 0xFE;
    script[3] = 1;
    script[4] = 1;
    script[5] = 0xFB;
    for (int index = 0; index < TrDosDisk.SECTOR_SIZE; index++) {
      script[6 + index] = 0x5A;
    }

    this.command(controller, 0xF0);
    final int written = this.writeScript(controller, script, this.millis(500));
    assertEquals(script.length, written);
    this.advance(controller, this.millis(2));
    this.command(controller, 0xD0);
    this.stepStatus(controller);

    assertEquals(0x5A, disk.findSector(0, 1).readByte(0));
    assertEquals(0x5A, disk.findSector(0, 1).readByte(255));
  }

  private K1818VG93 controller(final TrDosDisk disk) {
    final K1818VG93 controller = new K1818VG93(PROFILE, LOGGER);
    controller.setMFMModulation(true);
    controller.activateDisk(0, disk);
    return controller;
  }

  private TrDosDisk disk() {
    return new TrDosDisk("vg93");
  }

  private void fill(final TrDosDisk disk, final int sector,
                    final java.util.function.IntUnaryOperator value) {
    this.fill(disk, 0, sector, value);
  }

  private void fill(final TrDosDisk disk, final int track, final int sector,
                    final java.util.function.IntUnaryOperator value) {
    final Sector target = disk.findSector(track, sector);
    for (int index = 0; index < TrDosDisk.SECTOR_SIZE; index++) {
      target.writeByte(index, value.applyAsInt(index));
    }
  }

  private void command(final K1818VG93 controller, final int value) {
    controller.write(ADDR_COMMAND_STATE, value);
  }

  private void runCommand(final K1818VG93 controller, final int value) {
    this.command(controller, value);
    this.untilIdle(controller, this.millis(40));
  }

  private int stepStatus(final K1818VG93 controller) {
    controller.step(this.time);
    final int status = controller.read(ADDR_COMMAND_STATE);
    this.time += 20L;
    return status;
  }

  private void advance(final K1818VG93 controller, final long ticks) {
    final long end = this.time + ticks;
    while (this.time < end) {
      controller.step(this.time);
      this.time += 20L;
    }
  }

  private int untilIdle(final K1818VG93 controller, final long limit) {
    final long end = this.time + limit;
    int status = STATUS_BUSY;
    while (this.time < end && (status & STATUS_BUSY) != 0) {
      status = this.stepStatus(controller);
    }
    assertEquals(0, status & STATUS_BUSY);
    return status;
  }

  private List<Integer> readBytes(final K1818VG93 controller, final int count, final long limit) {
    final List<Integer> bytes = new ArrayList<>();
    final long end = this.time + limit;
    while (this.time < end && bytes.size() < count) {
      final int status = this.stepStatus(controller);
      if ((status & STATUS_INDEXMARK_DRQ) != 0) {
        bytes.add(controller.read(ADDR_DATA));
      }
    }
    return bytes;
  }

  private int writeBytes(
      final K1818VG93 controller,
      final int count,
      final java.util.function.IntUnaryOperator value,
      final long limit
  ) {
    final long end = this.time + limit;
    int written = 0;
    while (this.time < end && written < count) {
      final int status = this.stepStatus(controller);
      if ((status & STATUS_INDEXMARK_DRQ) != 0) {
        controller.write(ADDR_DATA, value.applyAsInt(written));
        written++;
      }
      if (written < count && (status & STATUS_BUSY) == 0) {
        break;
      }
    }
    return written;
  }

  private int writeScript(final K1818VG93 controller, final int[] script, final long limit) {
    return this.writeBytes(controller, script.length, index -> script[index], limit);
  }

  private long millis(final int millis) {
    return PROFILE.tstatesFrame * (long) millis / 20L;
  }

  private void coast(final K1818VG93 controller, final int millis) {
    for (int elapsed = 0; elapsed < millis; elapsed++) {
      this.time += this.millis(1);
      controller.step(this.time);
    }
  }
}
