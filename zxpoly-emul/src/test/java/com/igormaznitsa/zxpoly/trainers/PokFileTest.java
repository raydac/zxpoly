package com.igormaznitsa.zxpoly.trainers;

import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static java.util.Locale.ROOT;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import com.igormaznitsa.zxpoly.trainers.PokFile.Poke;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.Test;

public class PokFileTest {

  private static void assertFaithful(final Path path) {
    final String raw;
    try {
      raw = Files.readString(path, ISO_8859_1);
    } catch (final IOException ex) {
      throw new AssertionError(path.toString(), ex);
    }

    final List<String> expectedTitles = new ArrayList<>();
    final List<String> expectedPokes = new ArrayList<>();
    for (final String rawLine : raw.split("\\R")) {
      final String line = rawLine.strip();
      if (line.isEmpty()) {
        continue;
      }
      if (line.charAt(0) == 'Y') {
        break;
      }
      if (line.charAt(0) == 'N') {
        expectedTitles.add(line.substring(1).strip());
      } else if (line.charAt(0) == 'M' || line.charAt(0) == 'Z') {
        expectedPokes.add(line.substring(1).strip().replaceAll("\\s+", " "));
      }
    }

    try {
      final PokFile file = PokFile.parse(raw);
      assertEquals(path.toString(), expectedTitles,
          file.cheats().stream().map(PokFile.Cheat::title).toList());
      assertEquals(path.toString(), expectedPokes, file.cheats().stream()
          .flatMap(cheat -> cheat.pokes().stream())
          .map(poke -> String.format(ROOT, "%d %d %d %d", poke.bank(), poke.address(), poke.value(),
              poke.original()))
          .toList());
      assertEquals(path.toString(), file, PokFile.parse(file.text()));
    } catch (final AssertionError ex) {
      throw ex;
    } catch (final RuntimeException ex) {
      throw new AssertionError(path.toString(), ex);
    }
  }

  @Test
  public void testRoundTripKeepsCheatsAndMarksTheLastLine() {
    final String source = """
        NInfinite Lives
        M 8 45523 5 0
        M 8 45524 1 0
        Z 8 45525 66 0
        NLives = 9
        Z 8 23485 9 9
        Y
        """;

    final PokFile file = PokFile.parse(source);

    assertEquals(source, file.text());
    assertEquals(file, PokFile.parse(file.text()));
    assertEquals(66, file.cheats().get(0).pokes().get(2).value());
    assertEquals(9, file.cheats().get(1).pokes().get(0).original());
  }

  @Test
  public void testMarkersAreNormalizedInsideOneCheat() {
    final PokFile file = PokFile.parse("NLives\nZ 8 1 2 0\nM 8 3 4 5\nY\n");

    assertEquals(1, file.cheats().size());
    assertEquals("NLives\nM 8 1 2 0\nZ 8 3 4 5\nY\n", file.text());
  }

  @Test
  public void testBlankLinesAreIgnoredAndTextAfterEndIsDropped() {
    final PokFile file = PokFile.parse("\nNLives\n\nZ 8 10 1 2\nY\nthis is not a poke\n");

    assertEquals(1, file.cheats().size());
    assertEquals(10, file.cheats().get(0).pokes().get(0).address());
  }

  @Test
  public void testUserValueAndPagedBank() {
    final Poke ask = new Poke(PokFile.ANY_BANK, 40000, PokFile.USER_VALUE, 0);
    final Poke paged = new Poke(3, 0xC010, 1, 0);
    final Poke visible = new Poke(3, 1000, 1, 0);

    assertTrue(ask.needsUserValue());
    assertFalse(ask.isPaged());
    assertTrue(paged.isPaged());
    assertEquals(0x10, paged.pagedOffset());
    assertFalse(visible.isPaged());
    assertFalse(new Poke(PokFile.ANY_BANK, 0xC010, 1, 0).isPaged());
  }

  @Test
  public void testLatin1TitleRoundTrips() throws IOException {
    final Path path = Files.createTempFile("poke", ".pok");
    try {
      final PokFile file = PokFile.parse("NCaf\u00e9\nZ 8 100 1 0\nY\n");
      file.write(path.toFile());

      assertEquals((byte) 0xE9, Files.readAllBytes(path)[4]);
      assertEquals(file, PokFile.read(path.toFile()));
    } finally {
      Files.deleteIfExists(path);
    }
  }

  @Test
  public void testRejectsBrokenFiles() {
    assertThrows(IllegalArgumentException.class, () -> PokFile.parse("Y\n"));
    assertThrows(IllegalArgumentException.class, () -> PokFile.parse("M 8 1 2 3\nY\n"));
    assertThrows(IllegalArgumentException.class, () -> PokFile.parse("NOnly a title\nY\n"));
    assertThrows(IllegalArgumentException.class, () -> PokFile.parse("NLives\nZ 9 1 2 3\nY\n"));
    assertThrows(IllegalArgumentException.class, () -> PokFile.parse("NLives\nZ 8 1 257 0\nY\n"));
    assertThrows(IllegalArgumentException.class, () -> PokFile.parse("NLives\nZ 8 1 1 256\nY\n"));
    assertThrows(IllegalArgumentException.class, () -> PokFile.parse("Q something\n"));
    assertThrows(IllegalArgumentException.class, () -> new Poke(-1, 0, 0, 0));
  }

  @Test
  public void testTipshopArchiveWhenPresent() throws IOException {
    final Path root = Path.of(
        System.getProperty("user.home"),
        "Misc",
        "SpecGames",
        "all-tipshop-pokes-master");
    if (!Files.isDirectory(root)) {
      return;
    }

    try (Stream<Path> files = Files.walk(root)) {
      final List<Path> pokes = files
          .filter(path -> path.getFileName().toString().toLowerCase(ROOT).endsWith(".pok"))
          .toList();
      assertFalse(pokes.isEmpty());
      pokes.forEach(PokFileTest::assertFaithful);
    }
  }
}
