package com.igormaznitsa.zxpoly.components.sound;

import static java.lang.Math.min;
import static javax.sound.sampled.AudioFormat.Encoding.PCM_SIGNED;

import com.igormaznitsa.zxpoly.components.video.timings.TimingProfile;
import javax.sound.sampled.AudioFormat;

final class SndBufferContainer {
  public static final int SND_FREQ = 48000;
  public static final int FRAME_SIZE = 4;
  public static final int CHANNELS_NUM = 2;
  public static final int SAMPLE_SIZE_BITS = 16;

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

  private final int frameTstates;
  private byte[] soundBuffer = new byte[SND_BUFFER_SIZE];
  private int cursor;
  private int sample;
  private int sampleStart;
  private int sampleEnd;
  private int sumLeft;
  private int sumRight;

  public SndBufferContainer(final TimingProfile timingProfile) {
    this.frameTstates = timingProfile.tstatesFrame;
    this.reset();
  }

  static int average(final long sum, final long width) {
    return (int) ((2L * sum + width) / (2L * width));
  }

  public byte[] nextBuffer(final int fillLevelLeft, final int fillLevelRight) {
    this.setValue(this.frameTstates - this.cursor, fillLevelLeft, fillLevelRight);

    final byte[] rendered = this.soundBuffer;
    this.soundBuffer = new byte[SND_BUFFER_SIZE];
    this.reset();
    return rendered;
  }

  public void setValue(final int deltaTiStates, final int levelLeft, final int levelRight) {
    int remaining = min(deltaTiStates, this.frameTstates - this.cursor);
    while (remaining > 0) {
      final int part = min(remaining, this.sampleEnd - this.cursor);
      this.sumLeft += levelLeft * part;
      this.sumRight += levelRight * part;
      this.cursor += part;
      remaining -= part;

      if (this.cursor == this.sampleEnd) {
        this.completeSample();
      }
    }
  }

  public void reset() {
    this.cursor = 0;
    this.openSample(0);
  }

  private void completeSample() {
    final int width = this.sampleEnd - this.sampleStart;
    this.writeFrame(
        this.sample * FRAME_SIZE,
        average(this.sumLeft, width),
        average(this.sumRight, width));
    this.openSample(this.sample + 1);
  }

  private void openSample(final int index) {
    this.sample = index;
    this.sampleStart = this.sampleEdge(index);
    this.sampleEnd = this.sampleEdge(index + 1);
    this.sumLeft = 0;
    this.sumRight = 0;
  }

  private int sampleEdge(final int index) {
    return index * this.frameTstates / SAMPLES_PER_INT;
  }

  private void writeFrame(final int offset, final int left, final int right) {
    this.soundBuffer[offset] = (byte) left;
    this.soundBuffer[offset + 1] = (byte) (left >> 8);
    this.soundBuffer[offset + 2] = (byte) right;
    this.soundBuffer[offset + 3] = (byte) (right >> 8);
  }
}
