package com.igormaznitsa.zxpoly.components;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import com.igormaznitsa.zxpoly.components.sound.VolumeProfile;
import com.igormaznitsa.zxpoly.components.video.BorderWidth;
import com.igormaznitsa.zxpoly.components.video.VideoController;
import com.igormaznitsa.zxpoly.components.video.timings.TimingProfile;
import java.io.IOException;
import org.junit.Test;

public class MotherboardTest {

  private static final int SPEAKER_BIT = 0b1_0000;
  private static final int NO_CELL = 0xFF;

  private static Motherboard newBoard(final BoardMode mode) throws IOException {
    return TestBoards.newBoard(mode, TimingProfile.PENTAGON128, BorderWidth.NONE);
  }

  private static void passFrames(final Motherboard board, final int frames) {
    for (int i = 0; i < frames; i++) {
      board.step(false, true, false, false, false);
    }
  }

  @Test
  public void testFlashPhaseLastsSixteenFrames() throws IOException {
    final Motherboard board = newBoard(BoardMode.ZX128);

    passFrames(board, 15);
    assertFalse(board.isFlashActive());
    passFrames(board, 1);
    assertTrue(board.isFlashActive());
    passFrames(board, 16);
    assertFalse(board.isFlashActive());
  }

  @Test
  public void testSpeakerIsAudibleInEveryVolumeProfile() {
    for (final VolumeProfile profile : VolumeProfile.values()) {
      final int[] levels = profile.getLevels();
      final int silence = Motherboard.mixSpeakerLevel(levels, 0, false);
      final int speaker = Motherboard.mixSpeakerLevel(levels, SPEAKER_BIT, false);

      assertEquals(profile.name(), levels[0], silence);
      assertEquals(profile.name(), 255, Math.abs(speaker - silence));
      assertNotEquals(profile.name(), silence, Motherboard.mixSpeakerLevel(levels, 0, true));
    }
  }

  @Test
  public void testLoudInputsStayInsideTheChannelRange() {
    for (final VolumeProfile profile : VolumeProfile.values()) {
      final int level = Motherboard.mixSpeakerLevel(profile.getLevels(), 0xFF, true);
      assertTrue(profile.name(), level >= 0 && level <= 255);
    }
  }

  @Test
  public void testBaseSevenHasNoScreen() throws IOException {
    final Motherboard board = newBoard(BoardMode.ZXPOLY);
    final ZxPolyModule module = board.getModules()[3];
    module.fillPortByValues(0, 7, 0, 0, 0);
    final byte[] heapBefore = board.getHeapRam().clone();

    assertEquals(NO_CELL, module.readVideo(0));
    assertEquals(NO_CELL, module.readAddress(0x4000) & 0xFF);
    module.writeHeapPage(5, new byte[0x4000]);
    assertArrayEquals(heapBefore, board.getHeapRam());

    final VideoController video = board.getVideoController();
    video.setVideoMode(ZxPolyConstants.VIDEOMODE_ZXPOLY_512x384);
    video.syncUpdateBuffer(0, VideoController.ZXSCREEN_ROWS, VideoController.LineRenderMode.ALL);
  }
}
