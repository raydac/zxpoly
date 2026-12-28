package com.igormaznitsa.zxpoly.components.sound;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.igormaznitsa.zxpoly.components.video.timings.TimingProfile;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.function.Consumer;
import java.util.stream.IntStream;
import org.junit.Test;

public class BeeperWavWriterTest {

  @Test
  public void testStartKeepsRecordingAssignedWhileFileDialogWouldBeOpen() throws IOException {
    final Beeper beeper = this.newBeeper();
    final File wavFile = this.newTempWavFile();

    try {
      beeper.suspendWavWriter();
      beeper.replaceSuspendedWriter(beeper.makeTargetWavWriter(wavFile));

      assertTrue(beeper.hasActiveWavFile());

      beeper.resumeWavWriter();

      assertTrue(beeper.hasActiveWavFile());
      beeper.updateState(false, false, TimingProfile.SPECTRUM48.tstatesFrame);
    } finally {
      beeper.dispose();
    }

    assertTrue(wavFile.length() > 0L);
  }

  @Test
  public void testStopClearsRecordingAfterResume() throws IOException {
    final Beeper beeper = this.newBeeper();
    final File wavFile = this.newTempWavFile();

    try {
      beeper.suspendWavWriter();
      beeper.replaceSuspendedWriter(beeper.makeTargetWavWriter(wavFile));
      beeper.resumeWavWriter();

      beeper.suspendWavWriter();
      beeper.stopSuspendedWavWriter();

      assertFalse(beeper.hasActiveWavFile());

      beeper.resumeWavWriter();

      assertFalse(beeper.hasActiveWavFile());
    } finally {
      beeper.dispose();
    }
  }

  @Test
  public void testCancelLeavesRecordingOff() {
    final Beeper beeper = this.newBeeper();

    try {
      beeper.suspendWavWriter();
      beeper.resumeWavWriter();

      assertFalse(beeper.hasActiveWavFile());
    } finally {
      beeper.dispose();
    }
  }

  @Test
  public void testFastSpeakerSquareIsAveragedInTheFile() throws IOException {
    final int clockFreq = TimingProfile.SPECTRUM48.clockFreq;
    final int halfPeriod = 20;
    final int[] samples = this.record(beeper -> {
      for (int i = 0; i < clockFreq / halfPeriod; i++) {
        beeper.setChannelValue(Beeper.CHANNEL_BEEPER, (i & 1) == 0 ? 0 : 255);
        beeper.updateState(false, false, halfPeriod);
      }
    });

    final int loudest = MixerUtilsABC.mixLeft(new int[] {255, 0, 0, 0, 0, 0, 0, 0});
    assertEquals(44100, samples.length);
    assertEquals(loudest / 2.0d, IntStream.of(samples).average().orElseThrow(), 1.0d);
    assertTrue(IntStream.of(samples).allMatch(x -> x > loudest / 4 && x < loudest * 3 / 4));
  }

  @Test
  public void testFileStoppedBeforeTheFirstSampleIsStillWav() throws IOException {
    assertEquals(0, this.record(beeper -> {
    }).length);
  }

  private int[] record(final Consumer<Beeper> player) throws IOException {
    final Beeper beeper = this.newBeeper();
    final File wavFile = this.newTempWavFile();
    try {
      beeper.suspendWavWriter();
      beeper.replaceSuspendedWriter(beeper.makeTargetWavWriter(wavFile));
      beeper.resumeWavWriter();
      player.accept(beeper);
    } finally {
      beeper.dispose();
    }

    final ByteBuffer wav =
        ByteBuffer.wrap(Files.readAllBytes(wavFile.toPath())).order(ByteOrder.LITTLE_ENDIAN);
    assertEquals("RIFF", new String(wav.array(), 0, 4, StandardCharsets.US_ASCII));
    assertEquals("data", new String(wav.array(), 36, 4, StandardCharsets.US_ASCII));
    assertEquals(wav.capacity() - 8, wav.getInt(4));
    assertEquals(wav.capacity() - 44, wav.getInt(40));
    return IntStream.range(0, (wav.capacity() - 44) / 4)
        .map(i -> wav.getShort(44 + i * 4))
        .toArray();
  }

  private Beeper newBeeper() {
    return new Beeper(
        TimingProfile.SPECTRUM48,
        SoundChannelLowPassFilter.OFF,
        false,
        false,
        false,
        false);
  }

  private File newTempWavFile() throws IOException {
    final File wavFile = Files.createTempFile("zxpoly-beeper-", ".wav").toFile();
    wavFile.deleteOnExit();
    return wavFile;
  }
}
