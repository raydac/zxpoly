package com.igormaznitsa.zxpoly.components.sound;

import static org.junit.Assert.assertEquals;

import com.igormaznitsa.zxpoly.components.video.timings.TimingProfile;
import org.junit.Test;

public class SndBufferContainerTest {

  private static final int SAMPLES =
      SndBufferContainer.SND_BUFFER_SIZE / SndBufferContainer.FRAME_SIZE;

  private static int leftAt(final byte[] frame, final int sample) {
    return levelAt(frame, sample * SndBufferContainer.FRAME_SIZE);
  }

  private static int rightAt(final byte[] frame, final int sample) {
    return levelAt(frame, sample * SndBufferContainer.FRAME_SIZE + 2);
  }

  private static int levelAt(final byte[] frame, final int offset) {
    return (frame[offset] & 0xFF) | (frame[offset + 1] << 8);
  }

  @Test
  public void testSetValueIgnoresFrameSizedDeltaWithoutOverflow() {
    final SndBufferContainer buffer = new SndBufferContainer(TimingProfile.SPECTRUM128);

    buffer.setValue(TimingProfile.SPECTRUM128.tstatesFrame, 100, 100);
    buffer.setValue(TimingProfile.SPECTRUM128.tstatesFrame, 100, 100);
    buffer.setValue(Integer.MAX_VALUE / 2, 100, 100);

    final byte[] frame = buffer.nextBuffer(0, 0);
    assertEquals(SndBufferContainer.SND_BUFFER_SIZE, frame.length);
    assertEquals(100, leftAt(frame, 0));
    assertEquals(100, leftAt(frame, SAMPLES - 1));
  }

  @Test
  public void testEdgesInsideOneSampleAreAveraged() {
    final int frameTstates = TimingProfile.SPECTRUM128.tstatesFrame;
    final int width = frameTstates / SAMPLES;
    final int lowTicks = width / 2;
    final int highTicks = width - lowTicks;
    final SndBufferContainer buffer = new SndBufferContainer(TimingProfile.SPECTRUM128);

    buffer.setValue(lowTicks, 0, 0);
    buffer.setValue(highTicks, 4000, 2000);

    final byte[] frame = buffer.nextBuffer(0, 0);
    assertEquals(Math.round(4000.0d * highTicks / width), leftAt(frame, 0));
    assertEquals(Math.round(2000.0d * highTicks / width), rightAt(frame, 0));
    assertEquals(0, leftAt(frame, 1));
  }

  @Test
  public void testLaterEdgeDoesNotRewriteCompletedSample() {
    final long frameTstates = TimingProfile.PENTAGON128.tstatesFrame;
    final int firstSample = (int) (frameTstates / SAMPLES);
    final int secondSample = (int) ((2L * frameTstates) / SAMPLES - firstSample);
    final SndBufferContainer buffer = new SndBufferContainer(TimingProfile.PENTAGON128);

    buffer.setValue(firstSample, 3000, 1500);
    buffer.setValue(secondSample, 0, 9000);

    final byte[] frame = buffer.nextBuffer(0, 0);
    assertEquals(3000, leftAt(frame, 0));
    assertEquals(1500, rightAt(frame, 0));
    assertEquals(0, leftAt(frame, 1));
    assertEquals(9000, rightAt(frame, 1));
  }
}
