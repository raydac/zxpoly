/*
 * Copyright (C) 2014-2026 Igor Maznitsa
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

package com.igormaznitsa.zxpoly.trainers;

import static java.util.Locale.ROOT;
import static java.util.Objects.requireNonNull;

import com.igormaznitsa.zxpoly.components.Motherboard;
import com.igormaznitsa.zxpoly.components.ZxPolyModule;
import com.igormaznitsa.zxpoly.trainers.PokFile.Cheat;
import com.igormaznitsa.zxpoly.trainers.PokFile.Poke;
import java.awt.Component;
import java.util.List;
import java.util.logging.Logger;

public final class PokApplier {
  private static final Logger LOGGER = Logger.getLogger(PokApplier.class.getName());

  private PokApplier() {
  }

  public static int apply(
      final Component parent,
      final Motherboard motherboard,
      final List<Cheat> cheats
  ) {
    requireNonNull(parent, "parent");
    requireNonNull(motherboard, "motherboard");
    requireNonNull(cheats, "cheats");

    int applied = 0;
    for (final Cheat cheat : cheats) {
      for (final Poke poke : cheat.pokes()) {
        final int data = poke.needsUserValue()
            ? PokValuePrompt.ask(parent, cheat.title(), poke.address()).orElse(-1)
            : poke.value();
        if (data < 0) {
          continue;
        }
        write(motherboard, poke, data);
        applied++;
      }
    }
    return applied;
  }

  private static void write(final Motherboard motherboard, final Poke poke, final int data) {
    LOGGER.info(poke.isPaged()
        ? String.format(ROOT, "POKE %d:%d,%d", poke.bank(), poke.pagedOffset(), data)
        : String.format(ROOT, "POKE %d,%d", poke.address(), data));
    for (final ZxPolyModule module : motherboard.getModules()) {
      if (poke.isPaged()) {
        module.poke(poke.bank(), poke.pagedOffset(), data);
      } else {
        module.writeMemory(module.getCpu(), 0, poke.address(), (byte) data);
      }
    }
  }
}
