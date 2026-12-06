/*
 * Copyright (C) 2026 Igor Maznitsa
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package com.igormaznitsa.zxpspritecorrector;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import java.util.List;
import org.junit.Test;

public class SpriteCorrectorDslTest {

  @Test
  public void parsesCommandsAndQuotedArguments() {
    final List<SpriteCorrectorDsl.Command> commands = SpriteCorrectorDsl.parse("""
        brush x=10 y=20 w=8 h=4 ink=bright_red
        open path="/tmp/my sprite.sna" format=Z80P index=1
        goto address=#4000
        """);

    assertEquals(3, commands.size());
    assertEquals("brush", commands.get(0).name());
    assertEquals("bright_red", commands.get(0).arguments().get("ink"));
    assertEquals("/tmp/my sprite.sna", commands.get(1).arguments().get("path"));
    assertEquals(2, commands.get(1).lineNumber());
    assertEquals("goto", commands.get(2).name());
    assertEquals("#4000", commands.get(2).arguments().get("address"));
  }

  @Test
  public void rejectsDuplicateArguments() {
    final IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
        () -> SpriteCorrectorDsl.parse("brush x=1 x=2"));

    assertEquals("Script line 1: duplicate argument 'x'", exception.getMessage());
  }

  @Test
  public void rejectsMalformedQuotedValues() {
    final IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
        () -> SpriteCorrectorDsl.parse("open path=\"unterminated"));

    assertEquals("Script line 1: unterminated quoted value", exception.getMessage());
  }

  @Test
  public void rejectsAnEmptyScript() {
    assertThrows(IllegalArgumentException.class, () -> SpriteCorrectorDsl.parse(" \n "));
  }
}
