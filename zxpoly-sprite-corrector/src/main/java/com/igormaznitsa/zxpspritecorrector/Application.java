/*
 * Copyright (C) 2019 Igor Maznitsa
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

import com.igormaznitsa.zxpspritecorrector.cmdline.SliceImageCmd;
import com.igormaznitsa.zxpspritecorrector.mcp.McpStdioServer;
import java.awt.GraphicsEnvironment;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.lang.reflect.InvocationTargetException;
import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.UIManager.LookAndFeelInfo;

public class Application {

  public static void main(final String[] args) {
    if (args.length > 0) {
      if ("sliceImage".equals(args[0])) {
        System.exit(new SliceImageCmd().process(Arrays.copyOfRange(args, 1, args.length)));
      } else if ("--mcp".equals(args[0]) && args.length == 1) {
        configureSwing();
        startMcpEditor();
      } else {
        System.err.println("Unexpected command or arguments: " + String.join(" ", args));
        System.exit(1);
      }
      return;
    }

    configureSwing();
    SwingUtilities.invokeLater(() -> new SpriteCorrectorMainFrame(
        GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice()
            .getDefaultConfiguration(),
        true).setVisible(true));

  }

  private static void configureSwing() {
    Locale.setDefault(Locale.ROOT);

    try {
      for (final LookAndFeelInfo info : UIManager.getInstalledLookAndFeels()) {
        if ("Nimbus".equals(info.getName())) {
          UIManager.setLookAndFeel(info.getClassName());
          break;
        }
      }
    } catch (Exception e) {
      e.printStackTrace();
    }
  }

  private static void startMcpEditor() {
    final AtomicReference<SpriteCorrectorMainFrame> frameReference = new AtomicReference<>();

    try {
      SwingUtilities.invokeAndWait(() -> frameReference.set(new SpriteCorrectorMainFrame(
          GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice()
              .getDefaultConfiguration(),
          true)));
      final SpriteCorrectorMainFrame frame = frameReference.get();
      final McpStdioServer server = SpriteCorrectorMcpServer.create(frame);

      SwingUtilities.invokeAndWait(() -> {
        frame.addWindowListener(new WindowAdapter() {
          @Override
          public void windowClosed(final WindowEvent event) {
            server.close();
          }
        });
        frame.setVisible(true);
      });
      server.start();
    } catch (final InterruptedException ex) {
      Thread.currentThread().interrupt();
      reportMcpStartupFailure(ex);
    } catch (final InvocationTargetException ex) {
      reportMcpStartupFailure(ex.getCause());
    } catch (final RuntimeException ex) {
      reportMcpStartupFailure(ex);
    }
  }

  private static void reportMcpStartupFailure(final Throwable error) {
    System.err.println("Unable to start ZX-Poly Sprite Corrector MCP mode: " + error.getMessage());
    error.printStackTrace(System.err);
    System.exit(1);
  }
}
