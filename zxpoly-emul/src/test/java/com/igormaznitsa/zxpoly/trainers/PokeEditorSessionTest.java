package com.igormaznitsa.zxpoly.trainers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import com.igormaznitsa.zxpoly.trainers.PokFile.Poke;
import java.io.File;
import java.util.Optional;
import org.junit.Test;

public class PokeEditorSessionTest {

  @Test
  public void testNewSessionIsClean() {
    final PokeEditorSession session = new PokeEditorSession();

    assertFalse(session.isDirty());
    assertTrue(session.file().isEmpty());
    assertEquals(Optional.of(""), session.text());
    assertTrue(session.checkedFile().isEmpty());
  }

  @Test
  public void testEditsStayDirtyUntilSaved() {
    final PokeEditorSession session = new PokeEditorSession();
    final int index = session.addCheat();

    assertTrue(session.isDirty());
    assertEquals("New poke", session.cheatAt(index).title());
    assertEquals(Poke.fresh(), session.cheatAt(index).lines().get(0));

    session.cheatAt(index).setTitle("Lives");
    session.cheatAt(index).lines().set(0, new Poke(8, 45525, 0, 25));
    final File file = new File("lives.pok");
    session.rememberSaved(file);

    assertFalse(session.isDirty());
    assertEquals(file, session.file().orElseThrow());
    assertEquals("NLives\nZ 8 45525 0 25\nY\n", session.text().orElseThrow());

    session.addLine(index);
    assertTrue(session.isDirty());
    session.removeLine(index, 1);
    assertFalse(session.isDirty());
  }

  @Test
  public void testLoadIsCleanUntilTheTitleChanges() {
    final PokFile pok = PokFile.parse("NLives\r\nZ 8 45525 0 25\r\nY\r\n");
    final PokeEditorSession session = new PokeEditorSession();
    session.load(new File("lives.pok"), pok);

    assertFalse(session.isDirty());
    assertEquals(pok, session.toPokFile());

    session.cheatAt(0).setTitle("Infinite lives");
    assertTrue(session.isDirty());
  }

  @Test
  public void testCheckingACheatDoesNotChangeTheFile() {
    final PokeEditorSession session = new PokeEditorSession();
    session.addCheat();
    session.addCheat();
    session.cheatAt(1).setTitle("Energy");
    final String text = session.text().orElseThrow();

    session.cheatAt(1).setChecked(true);

    assertEquals(text, session.text().orElseThrow());
    assertEquals("Energy", session.checkedFile().orElseThrow().cheats().get(0).title());
    assertEquals(1, session.checkedFile().orElseThrow().cheats().size());
  }

  @Test
  public void testCheatWithoutLinesCannotBeSaved() {
    final PokeEditorSession session = new PokeEditorSession();
    session.addCheat();
    session.removeLine(0, 0);

    assertTrue(session.isDirty());
    assertTrue(session.text().isEmpty());
    final IllegalArgumentException error =
        assertThrows(IllegalArgumentException.class, session::toPokFile);
    assertTrue(error.getMessage().contains("no poke lines"));
  }

  @Test
  public void testRemovingTheLastCheatIsCleanAgain() {
    final PokeEditorSession session = new PokeEditorSession();
    session.addCheat();
    session.removeCheat(0);

    assertEquals(0, session.cheatCount());
    assertFalse(session.isDirty());
  }
}
