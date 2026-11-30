package com.igormaznitsa.zxpoly.components.sound;

import static java.lang.Math.clamp;
import static java.lang.Math.max;
import static java.lang.Math.min;
import static java.lang.Math.round;
import static java.util.Arrays.fill;
import static javax.sound.sampled.AudioFormat.Encoding.PCM_SIGNED;

import com.igormaznitsa.zxpoly.components.video.timings.TimingProfile;
import javax.sound.sampled.AudioFormat;

final class SndBufferContainer {
  public static final int SND_FREQ = 48000;
  public static final int FRAME_SIZE = 4;
  public static final int CHANNELS_NUM = 2;
  public static final int SAMPLE_SIZE_BITS = 16;

  public static final int BUFFERS_NUMBER = 5;
  static final AudioFormat AUDIO_FORMAT = new AudioFormat(
          PCM_SIGNED,
          SND_FREQ,
          SAMPLE_SIZE_BITS,
          CHANNELS_NUM,
          FRAME_SIZE,
          SND_FREQ,
          false
  );
  private static final int SAMPLES_PER_INT = SND_FREQ / 50;
  public static final int SND_BUFFER_SIZE = SAMPLES_PER_INT * FRAME_SIZE;
  private final byte[][] allSndBuffers;
  private final long frameTstates;
  private final long[] sumLeft = new long[SAMPLES_PER_INT];
  private final long[] sumRight = new long[SAMPLES_PER_INT];
  private final long[] covered = new long[SAMPLES_PER_INT];
  private byte[] soundBuffer;
  private int bufferIndex;
  private long cursor;

  public SndBufferContainer(final TimingProfile timingProfile) {
    this.frameTstates = timingProfile.tstatesFrame;
    this.allSndBuffers = new byte[BUFFERS_NUMBER][];
    for (int i = 0; i < BUFFERS_NUMBER; i++) {
      this.allSndBuffers[i] = new byte[SND_BUFFER_SIZE];
    }
    this.soundBuffer = this.allSndBuffers[this.bufferIndex];
  }

  public byte[] nextBuffer(final int fillLevelLeft, final int fillLevelRight) {
    final byte[] rendered = this.soundBuffer;
    this.render(rendered, fillLevelLeft, fillLevelRight);
    this.advanceBuffer();
    return rendered;
  }

  public void resetPosition() {
    this.cursor = 0L;
    fill(this.sumLeft, 0L);
    fill(this.sumRight, 0L);
    fill(this.covered, 0L);
  }

  public void setValue(final int deltaTiStates, final int levelLeft, final int levelRight) {
    if (deltaTiStates <= 0 || this.frameTstates <= 0L || this.cursor >= this.frameTstates) {
      return;
    }

    final long fromTstate = this.cursor;
    final long toTstate = min(this.frameTstates, fromTstate + deltaTiStates);
    this.paint(fromTstate, toTstate, levelLeft, levelRight);
    this.cursor = toTstate;
  }

  private void paint(
      final long fromTstate,
      final long toTstate,
      final int levelLeft,
      final int levelRight) {
    final int firstSample = this.sampleIndex(fromTstate);
    final int lastSample = this.sampleIndex(toTstate - 1L);
    for (int sample = firstSample; sample <= lastSample; sample++) {
      final long overlap = this.overlap(fromTstate, toTstate, sample);
      if (overlap <= 0L) {
        continue;
      }

      this.sumLeft[sample] += (long) levelLeft * overlap;
      this.sumRight[sample] += (long) levelRight * overlap;
      this.covered[sample] += overlap;
    }
  }

  private long overlap(final long fromTstate, final long toTstate, final int sample) {
    final long sampleFrom = this.sampleStart(sample);
    final long sampleTo = this.sampleStart(sample + 1);
    return min(toTstate, sampleTo) - max(fromTstate, sampleFrom);
  }

  private int sampleIndex(final long tstate) {
    final long index = tstate * SAMPLES_PER_INT / this.frameTstates;
    return (int) min(index, SAMPLES_PER_INT - 1L);
  }

  private long sampleStart(final int sample) {
    return (long) sample * this.frameTstates / SAMPLES_PER_INT;
  }

  private void render(final byte[] target, final int fillLevelLeft, final int fillLevelRight) {
    for (int sample = 0; sample < SAMPLES_PER_INT; sample++) {
      final long width = this.sampleStart(sample + 1) - this.sampleStart(sample);
      final long gap = max(0L, width - this.covered[sample]);
      this.writeFrame(
          target,
          sample * FRAME_SIZE,
          this.average(this.sumLeft[sample], fillLevelLeft, gap, width),
          this.average(this.sumRight[sample], fillLevelRight, gap, width));
    }
    this.resetPosition();
  }

  private int average(final long sum, final int fillLevel, final long gap, final long width) {
    if (width <= 0L) {
      return fillLevel;
    }
    final long total = sum + (long) fillLevel * gap;
    return (int) clamp(
        round((double) total / (double) width),
        (long) Short.MIN_VALUE,
        (long) Short.MAX_VALUE);
  }

  private void writeFrame(final byte[] target, final int offset, final int left, final int right) {
    target[offset] = (byte) left;
    target[offset + 1] = (byte) (left >> 8);
    target[offset + 2] = (byte) right;
    target[offset + 3] = (byte) (right >> 8);
  }

  private void advanceBuffer() {
    this.bufferIndex++;
    if (this.bufferIndex == BUFFERS_NUMBER) {
      this.bufferIndex = 0;
    }
    this.soundBuffer = this.allSndBuffers[this.bufferIndex];
  }

  public void reset() {
    this.resetPosition();
  }
}
