package com.igormaznitsa.zxpoly.components.sound;

import static org.junit.Assert.assertEquals;

import com.igormaznitsa.zxpoly.components.Motherboard;
import com.igormaznitsa.zxpoly.components.TestBoards;
import java.io.IOException;
import org.junit.Test;

public class TurboSoundNedoPcTest {

  private static final int PORT_SELECT = 0xFFFD;
  private static final int FIRST_CHIP = 0xFF;
  private static final int SECOND_CHIP = 0xFE;

  @Test
  public void testRegistersAreWrittenToTheChipTheyAreReadFrom() throws IOException {
    final Motherboard board = TestBoards.newTurboSoundBoard();
    final TurboSoundNedoPc turboSound = board.findIoDevice(TurboSoundNedoPc.class);

    turboSound.writeIo(board.getModules()[0], PORT_SELECT, SECOND_CHIP);
    turboSound.setAyRegister(0, 0x55);
    assertEquals(0x55, turboSound.getAyRegister(0));

    turboSound.writeIo(board.getModules()[0], PORT_SELECT, FIRST_CHIP);
    assertEquals(0, turboSound.getAyRegister(0));
  }
}
