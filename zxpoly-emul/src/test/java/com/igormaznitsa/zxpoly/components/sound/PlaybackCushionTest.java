package com.igormaznitsa.zxpoly.components.sound;

import static com.igormaznitsa.zxpoly.components.sound.PlaybackCushion.BUFFER_FRAMES;
import static com.igormaznitsa.zxpoly.components.sound.PlaybackCushion.FRAME_NANOS;
import static com.igormaznitsa.zxpoly.components.sound.PlaybackCushion.PREFILL_FRAMES;
import static com.igormaznitsa.zxpoly.components.sound.PlaybackCushion.Step.IDLE;
import static com.igormaznitsa.zxpoly.components.sound.PlaybackCushion.Step.PLAY;
import static com.igormaznitsa.zxpoly.components.sound.PlaybackCushion.Step.REOPEN;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class PlaybackCushionTest {

  @Test
  public void testSteadyFramesStayOnThePrimedCushion() {
    final PlaybackCushion cushion = new PlaybackCushion();
    cushion.arm(0L, PREFILL_FRAMES);

    long now = 0L;
    for (int i = 0; i < 250; i++) {
      now += FRAME_NANOS;
      assertEquals(PLAY, cushion.choose(now, true));
      cushion.commitFrame(now);
    }
    assertEquals(IDLE, cushion.choose(now, false));
  }

  @Test
  public void testWaitingInsideTheCushionDoesNotReopen() {
    final PlaybackCushion cushion = new PlaybackCushion();
    cushion.arm(0L, PREFILL_FRAMES);

    assertEquals(IDLE, cushion.choose(FRAME_NANOS, false));
    assertEquals(PLAY, cushion.choose(FRAME_NANOS * 2, true));
  }

  @Test
  public void testShortRemainderReopensWhenAFrameArrives() {
    final PlaybackCushion cushion = new PlaybackCushion();
    cushion.arm(0L, PREFILL_FRAMES);

    final long almostDrained = (PREFILL_FRAMES * FRAME_NANOS) - (FRAME_NANOS / 2);
    assertEquals(IDLE, cushion.choose(almostDrained, false));
    assertEquals(REOPEN, cushion.choose(almostDrained, true));
  }

  @Test
  public void testDrainedLineReopensOnlyWhenAFrameArrives() {
    final PlaybackCushion cushion = new PlaybackCushion();
    cushion.arm(0L, PREFILL_FRAMES);

    assertEquals(IDLE, cushion.choose(PREFILL_FRAMES * FRAME_NANOS, false));
    assertEquals(REOPEN, cushion.choose(PREFILL_FRAMES * FRAME_NANOS, true));
  }

  @Test
  public void testUnstartedLineReopens() {
    assertEquals(REOPEN, new PlaybackCushion().choose(0L, true));
  }

  @Test
  public void testStoppedLineReopens() {
    final PlaybackCushion cushion = new PlaybackCushion();
    cushion.arm(0L, PREFILL_FRAMES);
    cushion.stop();

    assertEquals(REOPEN, cushion.choose(FRAME_NANOS, true));
  }

  @Test
  public void testCushionStaysWithinLineBuffer() {
    final PlaybackCushion cushion = new PlaybackCushion();
    cushion.arm(0L, PREFILL_FRAMES);
    for (int i = 0; i < 10; i++) {
      cushion.commitFrame(0L);
    }

    assertEquals(REOPEN, cushion.choose(BUFFER_FRAMES * FRAME_NANOS, true));
  }

  @Test
  public void testBackwardClockDoesNotDrainTheCushion() {
    final PlaybackCushion cushion = new PlaybackCushion();
    cushion.arm(1_000L, PREFILL_FRAMES);

    assertEquals(IDLE, cushion.choose(0L, false));
  }
}
