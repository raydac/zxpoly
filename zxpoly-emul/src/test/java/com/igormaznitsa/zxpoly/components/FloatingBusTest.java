package com.igormaznitsa.zxpoly.components;

import static com.igormaznitsa.zxpoly.components.video.timings.TimingProfile.UlaTact.TYPE_BORDER_FETCH_B1;
import static com.igormaznitsa.zxpoly.components.video.timings.TimingProfile.UlaTact.TYPE_SHIFT1_AND_FETCH_B2;
import static com.igormaznitsa.zxpoly.components.video.timings.TimingProfile.UlaTact.TYPE_SHIFT2_AND_FETCH_B1;

import com.igormaznitsa.zxpoly.components.sound.VolumeProfile;
import com.igormaznitsa.zxpoly.components.video.BorderWidth;
import com.igormaznitsa.zxpoly.components.video.VirtualKeyboardLook;
import com.igormaznitsa.zxpoly.components.video.timings.TimingProfile;
import com.igormaznitsa.zxpoly.components.video.timings.TimingProfile.UlaTact;
import junit.framework.TestCase;
import org.junit.Test;

public class FloatingBusTest extends TestCase {

  @Test
  public void testIdleIoCycleStillReturnsTheNextPixelFetch() throws Exception {
    final TimingProfile profile = TimingProfile.PENTAGON128;
    final UlaTact[] frame = profile.makeUlaFrame();
    final int accessTstate = this.shiftCycleBeforePixelFetch(profile, frame);
    final UlaTact fetched = frame[profile.floatingBusTstate(accessTstate)];
    final byte[] rom = new byte[0x4000];
    rom[fetched.addressPixel & 0x3FFF] = 0x5A;

    final Motherboard board = this.newBoard(profile, rom);
    final int sample = board.readBusIo(board.getModules()[0], 0x00FF, accessTstate);

    assertEquals(0x5A, sample & 0xFF);
  }

  private int shiftCycleBeforePixelFetch(final TimingProfile profile, final UlaTact[] frame) {
    for (int tstate = 0; tstate < profile.tstatesFrame; tstate++) {
      if (!this.isPixelFetch(frame[tstate].type)
          && this.isPixelFetch(frame[profile.floatingBusTstate(tstate)].type)) {
        return tstate;
      }
    }
    fail("no idle cycle is followed by a pixel fetch");
    return -1;
  }

  private boolean isPixelFetch(final int type) {
    return type == TYPE_BORDER_FETCH_B1
        || type == TYPE_SHIFT1_AND_FETCH_B2
        || type == TYPE_SHIFT2_AND_FETCH_B1;
  }

  private Motherboard newBoard(final TimingProfile profile, final byte[] rom) throws Exception {
    return new Motherboard(
        BorderWidth.NONE,
        VolumeProfile.EXPONENTIAL,
        profile,
        new RomData("floating-bus", rom),
        null,
        BoardMode.ZX128,
        false,
        false,
        false,
        false,
        false,
        true,
        VirtualKeyboardLook.DEFAULT.load(),
        false,
        true);
  }
}
