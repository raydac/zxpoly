package com.igormaznitsa.zxpoly.components;

import com.igormaznitsa.zxpoly.components.sound.VolumeProfile;
import com.igormaznitsa.zxpoly.components.video.BorderWidth;
import com.igormaznitsa.zxpoly.components.video.VirtualKeyboardLook;
import com.igormaznitsa.zxpoly.components.video.timings.TimingProfile;
import java.io.IOException;

public final class TestBoards {

  private TestBoards() {
  }

  public static Motherboard newBoard(
      final BoardMode mode,
      final TimingProfile profile,
      final BorderWidth borderWidth
  ) throws IOException {
    return newBoard(mode, profile, borderWidth, false);
  }

  public static Motherboard newTurboSoundBoard() throws IOException {
    return newBoard(BoardMode.ZX128, TimingProfile.PENTAGON128, BorderWidth.NONE, true);
  }

  private static Motherboard newBoard(
      final BoardMode mode,
      final TimingProfile profile,
      final BorderWidth borderWidth,
      final boolean turboSound
  ) throws IOException {
    final Motherboard board = new Motherboard(
        borderWidth,
        VolumeProfile.EXPONENTIAL,
        profile,
        new RomData("test-rom", new byte[3 * 0x4000]),
        null,
        mode,
        false,
        false,
        false,
        turboSound,
        false,
        false,
        VirtualKeyboardLook.DEFAULT.load(),
        false,
        true);
    board.findIoDevices().forEach(device -> device.init(true));
    return board;
  }
}
