package com.igormaznitsa.zxpoly.components.sound;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import java.util.stream.IntStream;
import org.junit.Test;

public class Ay8910ChipTest {

  private static final int REG_TONE_A = 0;
  private static final int REG_NOISE = 6;
  private static final int REG_MIXER = 7;
  private static final int REG_VOLUME_A = 8;
  private static final int REG_ENVELOPE = 11;
  private static final int REG_SHAPE = 13;
  private static final int ONLY_TONE_A = 0b111_110;
  private static final int ONLY_NOISE_A = 0b110_111;
  private static final int NOTHING = 0b111_111;
  private static final int BY_ENVELOPE = 0x10;
  private static final int TSTATES_PER_TICK = 16;
  private static final int[] NOPS = {4};
  private static final int[] LONG_INSTRUCTIONS = {23, 21, 19};
  private static final int[] MIXED_INSTRUCTIONS = {4, 11, 19, 7, 23, 10, 13, 21, 16, 5};

  private final int[] level = new int[1];
  private final Ay8910Chip chip = new Ay8910Chip((ay, a, b, c) -> this.level[0] = a);

  private int countEdges(final long tstates, final int[] steps) {
    int edges = 0;
    int previous = this.level[0];
    int next = 0;
    for (long spent = 0; spent < tstates; next++) {
      final int step = steps[next % steps.length];
      this.chip.step(step);
      spent += step;
      if (this.level[0] != previous) {
        edges++;
        previous = this.level[0];
      }
    }
    return edges;
  }

  private int[] recordEnvelope(final int shape, final int steps) {
    this.chip.writeData(REG_MIXER, NOTHING);
    this.chip.writeData(REG_VOLUME_A, BY_ENVELOPE);
    this.chip.writeData(REG_ENVELOPE, 1);
    this.chip.writeData(REG_SHAPE, shape);
    this.chip.step(0);
    return IntStream.range(0, steps).map(i -> {
      final int current = this.level[0];
      this.chip.step(TSTATES_PER_TICK);
      this.chip.step(TSTATES_PER_TICK);
      return current;
    }).toArray();
  }

  @Test
  public void testTonePitchDoesNotDependOnInstructionLength() {
    final int period = 10;
    final long tstates = 1_000L * period * TSTATES_PER_TICK;
    this.chip.writeData(REG_MIXER, ONLY_TONE_A);
    this.chip.writeData(REG_VOLUME_A, 15);
    this.chip.writeData(REG_TONE_A, period);

    assertEquals(1_000, this.countEdges(tstates, NOPS), 1);
    assertEquals(1_000, this.countEdges(tstates, LONG_INSTRUCTIONS), 1);
    assertEquals(1_000, this.countEdges(tstates, MIXED_INSTRUCTIONS), 1);
  }

  @Test
  public void testNoiseShiftsOnceForTwoTonePeriods() {
    final int period = 16;
    final int shifts = 100_000;
    this.chip.writeData(REG_MIXER, ONLY_NOISE_A);
    this.chip.writeData(REG_VOLUME_A, 15);
    this.chip.writeData(REG_NOISE, period);

    final int edges = this.countEdges(2L * shifts * period * TSTATES_PER_TICK, NOPS);

    assertEquals(shifts / 2.0d, edges, shifts / 100.0d);
  }

  @Test
  public void testShapeWriteRestartsTheEnvelopeClock() {
    final int period = 100;
    this.chip.writeData(REG_MIXER, NOTHING);
    this.chip.writeData(REG_VOLUME_A, BY_ENVELOPE);
    this.chip.writeData(REG_ENVELOPE, period);

    for (int ticksBefore = 0; ticksBefore < 2 * period; ticksBefore += 17) {
      this.chip.writeData(REG_SHAPE, 0);
      IntStream.range(0, ticksBefore).forEach(i -> this.chip.step(TSTATES_PER_TICK));
      this.chip.writeData(REG_SHAPE, 0);

      int ticks = 0;
      do {
        this.chip.step(TSTATES_PER_TICK);
        ticks++;
      } while (this.level[0] == 15);
      assertEquals("restarted after " + ticksBefore, 2 * period, ticks);
    }
  }

  @Test
  public void testEnvelopeShapes() {
    final int[] fall = IntStream.range(0, 16).map(i -> 15 - i).toArray();
    final int[] rise = IntStream.range(0, 16).toArray();
    final int[] low = new int[16];
    final int[] high = IntStream.generate(() -> 15).limit(16).toArray();

    this.assertShape(0, fall, low, low);
    this.assertShape(4, rise, low, low);
    this.assertShape(8, fall, fall, fall);
    this.assertShape(9, fall, low, low);
    this.assertShape(10, fall, rise, fall);
    this.assertShape(11, fall, high, high);
    this.assertShape(12, rise, rise, rise);
    this.assertShape(13, rise, high, high);
    this.assertShape(14, rise, fall, rise);
    this.assertShape(15, rise, low, low);
  }

  private void assertShape(final int shape, final int[]... parts) {
    assertArrayEquals(
        "shape " + shape,
        IntStream.range(0, parts.length).flatMap(i -> IntStream.of(parts[i])).toArray(),
        this.recordEnvelope(shape, parts.length * 16));
  }

  @Test
  public void testRegisterWriteIsHeardBeforeTheNextTick() {
    this.chip.writeData(REG_MIXER, NOTHING);
    this.chip.writeData(REG_VOLUME_A, 9);
    this.chip.step(4);
    assertEquals(9, this.level[0]);

    this.chip.writeData(REG_VOLUME_A, 3);
    this.chip.step(4);
    assertEquals(3, this.level[0]);
  }
}
