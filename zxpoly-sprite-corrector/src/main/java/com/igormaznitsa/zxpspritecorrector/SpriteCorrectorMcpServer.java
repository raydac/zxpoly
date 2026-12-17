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

import com.igormaznitsa.zxpspritecorrector.components.EditorComponent;
import com.igormaznitsa.zxpspritecorrector.components.EditorComponent.ZXGraphics;
import com.igormaznitsa.zxpspritecorrector.components.EditorComponent.ZXPolyPatch;
import com.igormaznitsa.zxpspritecorrector.components.ZXPolyData;
import com.igormaznitsa.zxpspritecorrector.files.Info;
import com.igormaznitsa.zxpspritecorrector.files.McpExportOptions;
import com.igormaznitsa.zxpspritecorrector.files.SessionData;
import com.igormaznitsa.zxpspritecorrector.files.Spec256ConfigEditorPanel;
import com.igormaznitsa.zxpspritecorrector.files.plugins.AbstractFilePlugin;
import com.igormaznitsa.zxpspritecorrector.files.plugins.SCLPlugin;
import com.igormaznitsa.zxpspritecorrector.files.plugins.SCRPlugin;
import com.igormaznitsa.zxpspritecorrector.files.plugins.SZEPlugin;
import com.igormaznitsa.zxpspritecorrector.files.plugins.Spec256ZipPlugin;
import com.igormaznitsa.zxpspritecorrector.files.plugins.TAPPlugin;
import com.igormaznitsa.zxpspritecorrector.files.plugins.TRDPlugin;
import com.igormaznitsa.zxpspritecorrector.files.plugins.Z80InZXPOutPlugin;
import com.igormaznitsa.zxpspritecorrector.mcp.McpStdioServer;
import com.igormaznitsa.zxpspritecorrector.mcp.McpTool;
import com.igormaznitsa.zxpspritecorrector.mcp.McpToolCall;
import com.igormaznitsa.zxpspritecorrector.mcp.McpToolContent;
import com.igormaznitsa.zxpspritecorrector.mcp.McpToolResult;
import java.awt.Image;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import org.apache.commons.io.FilenameUtils;

public final class SpriteCorrectorMcpServer {

  private static final Logger LOGGER = Logger.getLogger(SpriteCorrectorMcpServer.class.getName());
  private static final int MAX_MEMORY_READ = 128;
  private static final int MAX_PIXEL_AREA = 4096;
  private static final int MAX_PATCH_BYTES = 64;
  private static final int MAX_DOCUMENT_BYTES = 64 * 1024 * 1024;
  private static final int MAX_NEW_DOCUMENT_BYTES = 65_536;
  private static final Duration PATCH_LIFETIME = Duration.ofMinutes(5);
  private static final String HEX_DIGITS = "0123456789ABCDEF";

  private static final Map<String, Object> EMPTY_SCHEMA =
      Map.of("type", "object", "properties", Map.of(), "additionalProperties", false);

  private static final Map<String, Object> MEMORY_SCHEMA = Map.of(
      "type", "object",
      "properties", Map.of(
          "offset", Map.of("type", "integer", "minimum", 0),
          "length", Map.of("type", "integer", "minimum", 1, "maximum", MAX_MEMORY_READ)),
      "required", List.of("offset", "length"),
      "additionalProperties", false);

  private static final Map<String, Object> PIXELS_SCHEMA = Map.of(
      "type", "object",
      "properties", Map.of(
          "x", Map.of("type", "integer", "minimum", 0),
          "y", Map.of("type", "integer", "minimum", 0),
          "width", Map.of("type", "integer", "minimum", 1, "maximum", 64),
          "height", Map.of("type", "integer", "minimum", 1, "maximum", 64)),
      "required", List.of("x", "y", "width", "height"),
      "additionalProperties", false);

  private static final Map<String, Object> SCREEN_ATTRIBUTES_SCHEMA = Map.of(
      "type", "object",
      "properties", Map.of(
          "x", Map.of("type", "integer", "minimum", 0, "maximum", 31),
          "y", Map.of("type", "integer", "minimum", 0, "maximum", 23),
          "width", Map.of("type", "integer", "minimum", 1, "maximum", 32),
          "height", Map.of("type", "integer", "minimum", 1, "maximum", 24)),
      "additionalProperties", false);

  private static final Map<String, Object> PATCH_ENTRY_SCHEMA = Map.of(
      "type", "object",
      "properties", Map.of(
          "offset", Map.of("type", "integer", "minimum", 0),
          "mask", Map.of("type", "integer", "minimum", 0, "maximum", 255),
          "cpu0", Map.of("type", "integer", "minimum", 0, "maximum", 255),
          "cpu1", Map.of("type", "integer", "minimum", 0, "maximum", 255),
          "cpu2", Map.of("type", "integer", "minimum", 0, "maximum", 255),
          "cpu3", Map.of("type", "integer", "minimum", 0, "maximum", 255)),
      "required", List.of("offset", "mask", "cpu0", "cpu1", "cpu2", "cpu3"),
      "additionalProperties", false);

  private static final Map<String, Object> PROPOSE_PATCH_SCHEMA = Map.of(
      "type", "object",
      "properties", Map.of(
          "revision", Map.of("type", "string"),
          "patches", Map.of(
              "type", "array",
              "minItems", 1,
              "maxItems", MAX_PATCH_BYTES,
              "items", PATCH_ENTRY_SCHEMA)),
      "required", List.of("revision", "patches"),
      "additionalProperties", false);

  private static final Map<String, Object> APPLY_PATCH_SCHEMA = Map.of(
      "type", "object",
      "properties", Map.of("proposalId", Map.of("type", "string")),
      "required", List.of("proposalId"),
      "additionalProperties", false);

  private static final Map<String, Object> PAINT_SCHEMA = Map.of(
      "type", "object",
      "properties", Map.ofEntries(
          Map.entry("tool",
              Map.of("type", "string", "enum", List.of("pencil", "eraser", "colorizer"))),
          Map.entry("x", Map.of("type", "integer", "minimum", 0)),
          Map.entry("y", Map.of("type", "integer", "minimum", 0)),
          Map.entry("width", Map.of("type", "integer", "minimum", 1, "maximum", 64)),
          Map.entry("height", Map.of("type", "integer", "minimum", 1, "maximum", 64)),
          Map.entry("button", Map.of("type", "string", "enum", List.of("left", "right"))),
          Map.entry("colorIndex", Map.of("type", "integer", "minimum", 0, "maximum", 15)),
          Map.entry("control", Map.of("type", "boolean"))),
      "required", List.of("tool", "x", "y", "width", "height", "button"),
      "additionalProperties", false);

  private static final Map<String, Object> VIEW_SCHEMA = Map.of(
      "type", "object",
      "properties", Map.ofEntries(
          Map.entry("locked", Map.of("type", "boolean")),
          Map.entry("showGrid", Map.of("type", "boolean")),
          Map.entry("showColumns", Map.of("type", "boolean")),
          Map.entry("invertBase", Map.of("type", "boolean")),
          Map.entry("zxScreenAddressing", Map.of("type", "boolean")),
          Map.entry("mode512", Map.of("type", "boolean")),
          Map.entry("attributeMode", Map.of("type", "string",
              "enum", List.of("DONT_SHOW", "SHOW_BASE", "SHOW_512x384_ZXPOLY_PLANES"))),
          Map.entry("columnMode", Map.of("type", "string", "enum", List.of("ALL", "ODD", "EVEN"))),
          Map.entry("columns", Map.of("type", "integer", "minimum", 1, "maximum", 32)),
          Map.entry("viewAddressOffset", Map.of("type", "integer", "minimum", 0)),
          Map.entry("zoom", Map.of("type", "integer", "minimum", 1, "maximum", 10)),
          Map.entry("ink", Map.of("type", "integer", "minimum", 0, "maximum", 15)),
          Map.entry("paint", Map.of("type", "integer", "minimum", 0, "maximum", 15))),
      "additionalProperties", false);

  private static final Map<String, Object> DOCUMENT_ACTION_SCHEMA = Map.of(
      "type", "object",
      "properties", Map.of(
          "action", Map.of("type", "string",
              "enum", List.of("undo", "redo", "clear", "copy_base_to_planes", "clear_selection")),
          "confirm", Map.of("type", "boolean")),
      "required", List.of("action"),
      "additionalProperties", false);

  private static final Map<String, Object> SELECT_AREA_SCHEMA = Map.of(
      "type", "object",
      "properties", Map.of(
          "x", Map.of("type", "integer", "minimum", 0),
          "y", Map.of("type", "integer", "minimum", 0),
          "width", Map.of("type", "integer", "minimum", 1, "maximum", 512),
          "height", Map.of("type", "integer", "minimum", 1, "maximum", 384)),
      "required", List.of("x", "y", "width", "height"),
      "additionalProperties", false);

  private static final Map<String, Object> COPY_SELECTION_SCHEMA = Map.of(
      "type", "object",
      "properties", Map.of("source", Map.of("type", "string", "enum", List.of("base", "zxpoly"))),
      "required", List.of("source"),
      "additionalProperties", false);

  private static final Map<String, Object> PASTE_IMAGE_SCHEMA = Map.of(
      "type", "object",
      "properties", Map.of(
          "pngBase64", Map.of("type", "string"),
          "x", Map.of("type", "integer", "minimum", 0),
          "y", Map.of("type", "integer", "minimum", 0)),
      "required", List.of("pngBase64", "x", "y"),
      "additionalProperties", false);

  private static final Map<String, Object> OPEN_DOCUMENT_SCHEMA = Map.of(
      "type", "object",
      "properties", Map.of(
          "path", Map.of("type", "string"),
          "pluginUid", Map.of("type", "string"),
          "index", Map.of("type", "integer", "minimum", -1),
          "confirmReplace", Map.of("type", "boolean")),
      "required", List.of("path", "pluginUid"),
      "additionalProperties", false);

  private static final Map<String, Object> CREATE_DOCUMENT_SCHEMA = Map.of(
      "type", "object",
      "properties", Map.ofEntries(
          Map.entry("pluginUid", Map.of("type", "string")),
          Map.entry("name", Map.of("type", "string")),
          Map.entry("type", Map.of("type", "string", "minLength", 1, "maxLength", 1)),
          Map.entry("startAddress", Map.of("type", "integer")),
          Map.entry("baseDataBase64", Map.of("type", "string")),
          Map.entry("maskBase64", Map.of("type", "string")),
          Map.entry("cpu0Base64", Map.of("type", "string")),
          Map.entry("cpu1Base64", Map.of("type", "string")),
          Map.entry("cpu2Base64", Map.of("type", "string")),
          Map.entry("cpu3Base64", Map.of("type", "string")),
          Map.entry("confirmReplace", Map.of("type", "boolean"))),
      "required", List.of("pluginUid", "name", "type", "startAddress", "baseDataBase64"),
      "additionalProperties", false);

  private static final Map<String, Object> SAVE_PROJECT_SCHEMA = Map.of(
      "type", "object",
      "properties", Map.of(
          "path", Map.of("type", "string"),
          "overwrite", Map.of("type", "boolean")),
      "required", List.of("path", "overwrite"),
      "additionalProperties", false);

  private static final Map<String, Object> SHEET_SCHEMA = Map.of(
      "type", "object",
      "properties", Map.of(
          "address", Map.of("type", "integer", "minimum", 0, "maximum", 65535),
          "columns",
          Map.of("type", "integer", "minimum", 1, "maximum", SpriteSheetArea.MAX_COLUMNS),
          "rows", Map.of("type", "integer", "minimum", 1, "maximum", SpriteSheetArea.MAX_BYTES),
          "mode", Map.of("type", "string", "enum", List.of("256x192", "512x384")),
          "zxScreen", Map.of("type", "boolean")),
      "required", List.of("address", "columns", "rows", "mode", "zxScreen"),
      "additionalProperties", false);

  private static final Map<String, Object> SCRIPT_SCHEMA = Map.of(
      "type", "object",
      "properties", Map.of("script", Map.of("type", "string",
          "minLength", 1, "maxLength", SpriteCorrectorDsl.MAX_SCRIPT_LENGTH)),
      "required", List.of("script"),
      "additionalProperties", false);

  private final SpriteCorrectorMainFrame frame;
  private final Map<String, PendingPatch> pendingPatches = new ConcurrentHashMap<>();
  private final AtomicBoolean patchConfirmationOpen = new AtomicBoolean();

  private SpriteCorrectorMcpServer(final SpriteCorrectorMainFrame frame) {
    this.frame = Objects.requireNonNull(frame, "Editor frame must not be null");
  }

  public static McpStdioServer create(final SpriteCorrectorMainFrame frame) {
    final SpriteCorrectorMcpServer tools = new SpriteCorrectorMcpServer(frame);
    return new McpStdioServer("zxpoly-sprite-corrector", Version.APPLICATION_VERSION, List.of(
        new McpTool("inspect_document",
            "Describe the currently loaded sprite-corrector memory block and its addressing limits.",
            EMPTY_SCHEMA, request -> tools.handle(tools::inspectDocument)),
        new McpTool("read_memory",
            "Read base bytes, edit masks, and four effective ZX-Poly CPU planes by block offset.",
            MEMORY_SCHEMA, request -> tools.handle(() -> tools.readMemory(request))),
        new McpTool("inspect_pixels",
            "Read base and ZX-Poly pixel maps using the editor's current display mapping.",
            PIXELS_SCHEMA, request -> tools.handle(() -> tools.inspectPixels(request))),
        new McpTool("inspect_screen_attributes",
            "Read decoded ZX Spectrum 32x24 screen attribute cells and their logical addresses.",
            SCREEN_ATTRIBUTES_SCHEMA,
            request -> tools.handle(() -> tools.inspectScreenAttributes(request))),
        new McpTool("propose_memory_patch",
            "Prepare up to 64 byte edits against a document revision without changing the document.",
            PROPOSE_PATCH_SCHEMA, request -> tools.handle(() -> tools.proposePatch(request))),
        new McpTool("apply_memory_patch",
            "Ask the user to confirm a prepared patch, then apply it as one undoable edit.",
            APPLY_PATCH_SCHEMA, request -> tools.handle(() -> tools.applyPatch(request))),
        new McpTool("inspect_editor_tools",
            "List available paint tools and current view/editor settings.",
            EMPTY_SCHEMA, request -> tools.handle(tools::inspectEditorTools)),
        new McpTool("paint_pixels",
            "Apply the Pencil, Eraser, or Colorizer over a bounded pixel rectangle as one edit.",
            PAINT_SCHEMA, request -> tools.handle(() -> tools.paintPixels(request))),
        new McpTool("set_view_settings",
            "Set any supplied view, layout, display mode, or palette options.",
            VIEW_SCHEMA, request -> tools.handle(() -> tools.setViewSettings(request))),
        new McpTool("perform_document_action",
            "Run undo/redo, clear, copy-base-to-planes, or clear-selection. Destructive actions require confirm=true.",
            DOCUMENT_ACTION_SCHEMA,
            request -> tools.handle(() -> tools.performDocumentAction(request))),
        new McpTool("select_area", "Select a pixel rectangle in the current display mode.",
            SELECT_AREA_SCHEMA, request -> tools.handle(() -> tools.selectArea(request))),
        new McpTool("copy_selection",
            "Return the selected base or ZX-Poly pixels as a PNG encoded in base64.",
            COPY_SELECTION_SCHEMA, request -> tools.handle(() -> tools.copySelection(request))),
        new McpTool("paste_image",
            "Stamp a supplied PNG at pixel coordinates; transparent pixels are preserved.",
            PASTE_IMAGE_SCHEMA, request -> tools.handle(() -> tools.pasteImage(request))),
        new McpTool("list_file_formats",
            "List editor file plugins and their import/export capabilities.",
            EMPTY_SCHEMA, request -> tools.handle(tools::listFileFormats)),
        new McpTool("open_document",
            "Import a document from an explicit path and plugin UID; replacing an open document requires confirmReplace=true.",
            OPEN_DOCUMENT_SCHEMA, request -> tools.handle(() -> tools.openDocument(request))),
        new McpTool("create_document",
            "Create a document from base bytes and an explicit backing file plugin.",
            CREATE_DOCUMENT_SCHEMA, request -> tools.handle(() -> tools.createDocument(request))),
        new McpTool("save_project",
            "Save the current editor project as an SZE file at an explicit path.",
            SAVE_PROJECT_SCHEMA, request -> tools.handle(() -> tools.saveProject(request))),
        new McpTool("edit_sprite_sheet",
            "Show one memory area as a sprite sheet and wait while the user paints it. Opens in the requested 256x192 or 512x384 mode. Addressing and mode stay locked. A sheet taller than one screen scrolls inside its memory. File → Done returns the whole area as a PNG. File → Cancel closes it.",
            SHEET_SCHEMA, tools::editSpriteSheet),
        new McpTool("run_editor_script",
            "Run a bounded Sprite Corrector DSL script and return the resulting editable view as a PNG image.",
            SCRIPT_SCHEMA, tools::executeScript)
    ));
  }

  static int logicalAddressToOffset(final int address, final int startAddress,
                                    final int dataLength) {
    if (address < 0 || address > 0xFFFF) {
      throw new IllegalArgumentException("address must be a 16-bit logical address");
    }
    if (startAddress < 0 || startAddress > 0xFFFF
        || dataLength < 1 || dataLength > 0x10000 - startAddress) {
      throw new IllegalStateException(
          "The open document has no valid 16-bit logical address range");
    }
    final int offset = address - startAddress;
    if (offset < 0 || offset >= dataLength) {
      throw new IllegalArgumentException("Address " + formatLogicalAddress(address)
          + " is outside the open document range " + formatLogicalAddress(startAddress) + ".."
          + formatLogicalAddress(startAddress + dataLength - 1));
    }
    return offset;
  }

  static Integer logicalAddressBase(final AbstractFilePlugin plugin, final Info info,
                                    final int dataLength) {
    if (plugin instanceof Z80InZXPOutPlugin) {
      return dataLength == 3 * Z80InZXPOutPlugin.PAGE_SIZE ? 0x4000 : null;
    }

    final int startAddress = info.getStartAddress();
    return startAddress >= 0 && startAddress <= 0xFFFF
        && dataLength > 0 && dataLength <= 0x10000 - startAddress ? startAddress : null;
  }

  private static Integer logicalAddressBase(final ZXPolyData data) {
    return logicalAddressBase(data.getPlugin(), data.getInfo(), data.length());
  }

  static int screenAttributeInkIndex(final int attribute) {
    return ((attribute & 0x40) == 0 ? 0 : 0x08) | (attribute & 0x07);
  }

  static int screenAttributePaperIndex(final int attribute) {
    return ((attribute & 0x40) == 0 ? 0 : 0x08) | ((attribute >>> 3) & 0x07);
  }

  private static String revision(final ZXPolyData data) {
    try {
      final MessageDigest digest = MessageDigest.getInstance("SHA-256");
      final Info info = data.getInfo();
      final byte[] name = info.getName().getBytes(StandardCharsets.UTF_8);
      final byte[] extra = info.getExtra();
      updateInt(digest, name.length);
      digest.update(name);
      updateInt(digest, info.getType());
      updateInt(digest, info.getStartAddress());
      updateInt(digest, info.getOffset());
      updateInt(digest, extra.length);
      digest.update(extra);
      updateInt(digest, data.length());

      for (int offset = 0; offset < data.length(); offset++) {
        digest.update((byte) data.getBaseData(offset));
        digest.update((byte) data.getMask(offset));
        final int packed = data.getPackedZxPolyData3012(offset);
        updateInt(digest, packed);
      }

      return HexFormat.of().formatHex(digest.digest());
    } catch (final NoSuchAlgorithmException ex) {
      throw new IllegalStateException("SHA-256 is unavailable", ex);
    }
  }

  private static void updateInt(final MessageDigest digest, final int value) {
    digest.update((byte) (value >>> 24));
    digest.update((byte) (value >>> 16));
    digest.update((byte) (value >>> 8));
    digest.update((byte) value);
  }

  private static int planeValue(final int packedPlanes, final int cpu) {
    return switch (cpu) {
      case 0 -> (packedPlanes >>> 16) & 0xFF;
      case 1 -> (packedPlanes >>> 8) & 0xFF;
      case 2 -> packedPlanes & 0xFF;
      case 3 -> (packedPlanes >>> 24) & 0xFF;
      default -> throw new IllegalArgumentException("Unknown ZX-Poly CPU index: " + cpu);
    };
  }

  private static String formatByte(final int value) {
    return String.format(Locale.ROOT, "%02X", value & 0xFF);
  }

  static String formatAddress(final int value) {
    return String.format(Locale.ROOT, "%04X", value);
  }

  private static String formatOffset(final int value) {
    return String.format(Locale.ROOT, "%08X", value);
  }

  private static String formatLogicalAddress(final long value) {
    return value >= 0 && value <= 0xFFFF ? "#" + formatAddress((int) value) : "unmapped";
  }

  private McpToolResult handle(final Supplier<String> operation) {
    try {
      return McpToolResult.text(operation.get());
    } catch (final RuntimeException ex) {
      LOGGER.log(Level.WARNING, "MCP tool request failed", ex);
      return McpToolResult.error(
          ex.getMessage() == null ? "MCP tool request failed" : ex.getMessage());
    }
  }

  private McpToolResult editSpriteSheet(final McpToolCall request) {
    final CountDownLatch finished = new CountDownLatch(1);
    try {
      final Map<String, Object> arguments = this.arguments(request);
      final String mode = this.requireString(arguments, "mode");
      final boolean mode512 = switch (mode) {
        case "256x192" -> false;
        case "512x384" -> true;
        default -> throw new IllegalArgumentException("mode must be 256x192 or 512x384");
      };
      final boolean zxScreen = this.optionalBoolean(arguments, "zxScreen", false);
      if (!arguments.containsKey("zxScreen")) {
        throw new IllegalArgumentException("zxScreen is required");
      }
      final SpriteSheetArea sheet = SpriteSheetArea.of(
          this.requireInteger(arguments, "address"),
          this.requireInteger(arguments, "columns"),
          this.requireInteger(arguments, "rows"),
          mode512);
      this.callOnEdt(() -> {
        final ZXPolyData data = this.requireData();
        final Integer base = logicalAddressBase(data);
        if (base == null) {
          throw new IllegalStateException("The open document has no logical address range");
        }
        final int offset = logicalAddressToOffset(sheet.address(), base, data.length());
        this.frame.beginSpriteSheetEdit(sheet, offset, zxScreen, finished::countDown);
        return null;
      });
      finished.await();
      if (this.callOnEdt(this.frame::consumeSpriteSheetCancellation)) {
        this.callOnEdt(() -> {
          this.frame.discardFinishedSpriteSheet();
          return null;
        });
        return McpToolResult.error("Sprite sheet edit was cancelled");
      }

      final BufferedImage image = this.callOnEdt(this.frame::takeFinishedSpriteSheet);
      final String documentRevision = this.callOnEdt(() -> revision(this.requireData()));
      final List<McpToolContent> content = new ArrayList<>();
      content.add(McpToolContent.text(
          "spriteSheet=edited\naddress=" + formatLogicalAddress(sheet.address())
              + "\ncolumns=" + sheet.columns()
              + "\nrows=" + sheet.rows()
              + "\nimageWidth=" + image.getWidth()
              + "\nimageHeight=" + image.getHeight()
              + "\nmode=" + sheet.modeName()
              + "\nzxScreen=" + zxScreen
              + "\nrevision=" + documentRevision
              + "\nThe PNG is the whole sheet memory after the user chose File → Done. "
              +
              "Addressing and video mode stayed fixed. Attributes are off, so the colors are the ZX-Poly pixel indexes."));
      content.add(this.makeImageContent(image));
      return new McpToolResult(content, false);
    } catch (final InterruptedException ex) {
      Thread.currentThread().interrupt();
      this.callOnEdt(() -> {
        this.frame.cancelSpriteSheetEdit();
        this.frame.discardFinishedSpriteSheet();
        return null;
      });
      return McpToolResult.error("Sprite sheet edit was interrupted");
    } catch (final RuntimeException ex) {
      LOGGER.log(Level.WARNING, "MCP sprite sheet edit failed", ex);
      return McpToolResult.error(
          ex.getMessage() == null ? "MCP sprite sheet edit failed" : ex.getMessage());
    }
  }

  private McpToolResult executeScript(final McpToolCall request) {
    try {
      final String script = this.requireString(this.arguments(request), "script");
      final List<SpriteCorrectorDsl.Command> commands = SpriteCorrectorDsl.parse(script);
      final List<String> results = new ArrayList<>();
      final List<BufferedImage> copiedImages = new ArrayList<>();
      String failure = null;
      for (final SpriteCorrectorDsl.Command command : commands) {
        try {
          results.add("line " + command.lineNumber() + ": "
              + this.executeScriptCommand(command, copiedImages));
        } catch (final RuntimeException ex) {
          failure = "Script stopped at line " + command.lineNumber() + " after "
              + results.size() + " completed command(s): " + ex.getMessage();
          break;
        }
      }

      final ScriptImage image = this.callOnEdt(() -> {
        final ZXPolyData data = this.requireData();
        final EditorComponent editor = this.frame.getMcpEditor();
        return new ScriptImage(editor.makeMcpImage(), revision(data),
            this.frame.getMcpViewState());
      });
      final List<McpToolContent> content = new ArrayList<>();
      content.add(McpToolContent.text(String.join("\n", results)
          + (failure == null ? "" : "\n" + failure) + "\n"
          + "image=editor-view\nimageWidth=" + image.image().getWidth()
          + "\nimageHeight=" + image.image().getHeight()
          + "\nimageScope=visible-column-area"
          + "\nrevision=" + image.revision()
          + "\nviewSettings=" + image.viewSettings()
          + "\nThe PNG is rendered with the listed view settings. Set view attributes=off "
          + "to inspect ZX-Poly overlay colors without Spectrum attribute coloring."));
      content.add(this.makeImageContent(image.image()));
      for (final BufferedImage copiedImage : copiedImages) {
        content.add(this.makeImageContent(copiedImage));
      }
      return new McpToolResult(content, failure != null);
    } catch (final RuntimeException ex) {
      LOGGER.log(Level.WARNING, "MCP editor script failed", ex);
      return McpToolResult.error(
          ex.getMessage() == null ? "MCP editor script failed" : ex.getMessage());
    }
  }

  private McpToolContent makeImageContent(final BufferedImage image) {
    try (ByteArrayOutputStream output = new ByteArrayOutputStream()) {
      if (!ImageIO.write(image, "png", output)) {
        throw new IllegalStateException("PNG image encoding is unavailable");
      }
      return McpToolContent.image(Base64.getEncoder().encodeToString(output.toByteArray()),
          "image/png");
    } catch (final IOException ex) {
      throw new IllegalStateException("Unable to encode editor image", ex);
    }
  }

  private String executeScriptCommand(final SpriteCorrectorDsl.Command command,
                                      final List<BufferedImage> copiedImages) {
    final Map<String, String> arguments = command.arguments();
    return switch (command.name()) {
      case "brush" -> this.executeBrush(arguments);
      case "colorize" -> this.executeColorize(arguments);
      case "erase" -> this.executeErase(arguments);
      case "paint" -> this.executePaint(arguments);
      case "view" -> this.executeView(arguments);
      case "goto" -> this.executeGoto(arguments);
      case "select" -> this.executeSelect(arguments);
      case "copy" -> this.executeCopy(arguments, copiedImages);
      case "paste" -> this.executePaste(arguments);
      case "action" -> this.executeAction(arguments);
      case "undo", "redo", "clear" -> {
        this.requireOnlyArguments(command, Set.of("confirm"));
        yield this.executeAction(Map.of("name", command.name(), "confirm",
            arguments.getOrDefault("confirm", "false")));
      }
      case "open" -> this.executeOpen(arguments);
      case "new" -> this.executeNew(arguments);
      case "save" -> this.executeSave(arguments);
      case "export" -> this.executeExport(arguments);
      case "snapshot" -> this.executeSnapshotParameters(arguments);
      case "memory" -> this.executeMemoryRead(arguments);
      case "pixels" -> this.executePixelRead(arguments);
      case "attributes" -> this.executeScreenAttributes(arguments);
      case "patch" -> this.executeMemoryPatch(arguments);
      case "formats" -> {
        this.requireOnlyArguments(command, Set.of());
        yield this.listFileFormats();
      }
      case "status" -> {
        this.requireOnlyArguments(command, Set.of());
        yield this.inspectDocument() + '\n' + this.inspectEditorTools();
      }
      case "inspect" -> {
        this.requireOnlyArguments(command, Set.of());
        yield this.inspectDocument();
      }
      default -> throw new IllegalArgumentException("Unknown command '" + command.name() + '\'');
    };
  }

  private String executeBrush(final Map<String, String> arguments) {
    this.requireOnlyArguments(arguments, Set.of("x", "y", "w", "h", "ink", "paper", "color"));
    final Rectangle area = this.scriptRectangle(arguments);
    final String color = arguments.get("color");
    if (color != null && (arguments.containsKey("ink") || arguments.containsKey("paper"))) {
      throw new IllegalArgumentException("Use either color or ink/paper, not both");
    }
    final String ink = color == null ? arguments.get("ink") : color;
    final String paper = arguments.get("paper");
    if (ink == null && paper == null) {
      throw new IllegalArgumentException("brush requires color, ink, or paper");
    }
    if (ink != null) {
      this.applyScriptPaint("pencil", area, true, false, this.parseColor(ink));
    }
    if (paper != null) {
      this.applyScriptPaint("pencil", area, false, false, this.parseColor(paper));
    }
    return "painted " + area.width + 'x' + area.height + " at " + area.x + ',' + area.y;
  }

  private String executeColorize(final Map<String, String> arguments) {
    this.requireOnlyArguments(arguments, Set.of("x", "y", "w", "h", "ink", "paper"));
    final Rectangle area = this.scriptRectangle(arguments);
    final String ink = arguments.get("ink");
    final String paper = arguments.get("paper");
    if (ink == null && paper == null) {
      throw new IllegalArgumentException("colorize requires ink, paper, or both");
    }
    if (ink != null) {
      this.applyScriptPaint("colorizer", area, true, false, this.parseColor(ink));
    }
    if (paper != null) {
      this.applyScriptPaint("colorizer", area, false, false, this.parseColor(paper));
    }
    return "colorized " + area.width + 'x' + area.height + " at " + area.x + ',' + area.y;
  }

  private String executeErase(final Map<String, String> arguments) {
    this.requireOnlyArguments(arguments, Set.of("x", "y", "w", "h", "control"));
    final Rectangle area = this.scriptRectangle(arguments);
    this.applyScriptPaint("eraser", area, true,
        this.parseBoolean(arguments.getOrDefault("control", "false")), null);
    return "erased " + area.width + 'x' + area.height + " at " + area.x + ',' + area.y;
  }

  private String executePaint(final Map<String, String> arguments) {
    this.requireOnlyArguments(arguments,
        Set.of("tool", "x", "y", "w", "h", "button", "color", "control"));
    final String tool = this.requireArgument(arguments, "tool").toLowerCase(Locale.ROOT);
    final String button = this.requireArgument(arguments, "button").toLowerCase(Locale.ROOT);
    if (!Set.of("pencil", "eraser", "colorizer").contains(tool)) {
      throw new IllegalArgumentException("tool must be pencil, eraser, or colorizer");
    }
    final boolean leftButton = switch (button) {
      case "left", "ink" -> true;
      case "right", "paper" -> false;
      default -> throw new IllegalArgumentException("button must be left/ink or right/paper");
    };
    final Rectangle area = this.scriptRectangle(arguments);
    final Integer color = arguments.containsKey("color")
        ? this.parseColor(arguments.get("color")) : null;
    this.applyScriptPaint(tool, area, leftButton,
        this.parseBoolean(arguments.getOrDefault("control", "false")), color);
    return "applied " + tool + " to " + area.width + 'x' + area.height
        + " at " + area.x + ',' + area.y;
  }

  private String executeView(final Map<String, String> arguments) {
    this.requireOnlyArguments(arguments, Set.of("locked", "grid", "columns_visible", "invert_base",
        "zx_screen", "mode512", "attributes", "column_mode", "column_count", "offset",
        "zoom", "ink", "paint"));
    if (arguments.isEmpty()) {
      throw new IllegalArgumentException("view requires at least one setting");
    }
    final Map<String, Object> settings = new java.util.LinkedHashMap<>();
    this.putScriptBoolean(arguments, settings, "locked", "locked");
    this.putScriptBoolean(arguments, settings, "grid", "showGrid");
    this.putScriptBoolean(arguments, settings, "columns_visible", "showColumns");
    this.putScriptBoolean(arguments, settings, "invert_base", "invertBase");
    this.putScriptBoolean(arguments, settings, "zx_screen", "zxScreenAddressing");
    this.putScriptBoolean(arguments, settings, "mode512", "mode512");
    if (arguments.containsKey("attributes")) {
      settings.put("attributeMode", this.parseAttributeMode(arguments.get("attributes")));
    }
    if (arguments.containsKey("column_mode")) {
      settings.put("columnMode", arguments.get("column_mode").toUpperCase(Locale.ROOT));
    }
    this.putScriptInteger(arguments, settings, "column_count", "columns");
    this.putScriptInteger(arguments, settings, "offset", "viewAddressOffset");
    this.putScriptInteger(arguments, settings, "zoom", "zoom");
    this.putScriptInteger(arguments, settings, "ink", "ink");
    this.putScriptInteger(arguments, settings, "paint", "paint");
    return this.setViewSettings(settings);
  }

  private String executeGoto(final Map<String, String> arguments) {
    this.requireOnlyArguments(arguments, Set.of("address"));
    final int address = this.parseInteger(this.requireArgument(arguments, "address"));
    final int offset = this.callOnEdt(() -> {
      final ZXPolyData data = this.requireData();
      final Integer addressBase = logicalAddressBase(data);
      if (addressBase == null) {
        throw new IllegalStateException(
            "The open document does not provide an unambiguous logical address mapping");
      }
      return this.logicalAddressToOffset(address, addressBase, data.length());
    });
    this.setViewSettings(Map.of("viewAddressOffset", offset));
    return "scrolled to " + formatLogicalAddress(address) + " at block offset "
        + formatOffset(offset);
  }

  private String executeSelect(final Map<String, String> arguments) {
    this.requireOnlyArguments(arguments, Set.of("x", "y", "w", "h"));
    final Rectangle area = this.scriptRectangle(arguments);
    return this.callOnEdt(() -> {
      final EditorComponent editor = this.frame.getMcpEditor();
      if (!editor.hasData()) {
        throw new IllegalStateException("Open a document first");
      }
      editor.setSelectedArea(area);
      this.frame.updateAndResetEditMenu();
      return "selected " + area.width + 'x' + area.height + " at " + area.x + ',' + area.y;
    });
  }

  private String executeCopy(final Map<String, String> arguments,
                             final List<BufferedImage> copiedImages) {
    this.requireOnlyArguments(arguments, Set.of("source"));
    final String source = this.requireArgument(arguments, "source").toLowerCase(Locale.ROOT);
    if (!"base".equals(source) && !"zxpoly".equals(source)) {
      throw new IllegalArgumentException("source must be base or zxpoly");
    }
    return this.callOnEdt(() -> {
      final Image selected =
          this.frame.getMcpEditor().getSelectedAreaAsImage("base".equals(source));
      if (!(selected instanceof BufferedImage selectedImage)) {
        throw new IllegalStateException("Select an area before copying it");
      }
      copiedImages.add(selectedImage);
      return "copied " + source + " selection as an additional PNG result";
    });
  }

  private String executePaste(final Map<String, String> arguments) {
    this.requireOnlyArguments(arguments, Set.of("png", "base64", "x", "y"));
    if (arguments.containsKey("png") == arguments.containsKey("base64")) {
      throw new IllegalArgumentException("paste requires exactly one of png or base64");
    }
    final int x = this.requireScriptInteger(arguments, "x");
    final int y = this.requireScriptInteger(arguments, "y");
    final byte[] imageBytes;
    try {
      if (arguments.containsKey("png")) {
        final Path imagePath = this.requirePathValue(arguments.get("png"));
        if (!Files.isRegularFile(imagePath) || Files.size(imagePath) > 6 * 1024 * 1024) {
          throw new IllegalArgumentException(
              "Paste PNG must be a regular file no larger than 6 MiB");
        }
        imageBytes = Files.readAllBytes(imagePath);
      } else {
        if (arguments.get("base64").length() > 8 * 1024 * 1024) {
          throw new IllegalArgumentException("Paste PNG exceeds the maximum encoded size");
        }
        imageBytes = Base64.getDecoder().decode(arguments.get("base64"));
      }
    } catch (final IOException | IllegalArgumentException ex) {
      throw new IllegalArgumentException("Unable to read paste PNG: " + ex.getMessage(), ex);
    }
    if (imageBytes.length > 6 * 1024 * 1024) {
      throw new IllegalArgumentException("PNG image exceeds the maximum encoded size");
    }
    final BufferedImage image;
    try {
      image = ImageIO.read(new ByteArrayInputStream(imageBytes));
    } catch (final IOException ex) {
      throw new IllegalArgumentException("Unable to decode paste PNG", ex);
    }
    if (image == null || image.getWidth() > 512 || image.getHeight() > 384
        || (long) image.getWidth() * image.getHeight() > 512L * 384L) {
      throw new IllegalArgumentException("PNG image must be no larger than 512x384");
    }
    return this.callOnEdt(() -> {
      this.frame.getMcpEditor().stampImage(image, x, y);
      this.frame.updateAndResetEditMenu();
      return "pasted " + image.getWidth() + 'x' + image.getHeight() + " at " + x + ',' + y;
    });
  }

  private String executeAction(final Map<String, String> arguments) {
    this.requireOnlyArguments(arguments, Set.of("name", "confirm"));
    final String action = this.requireArgument(arguments, "name").toLowerCase(Locale.ROOT);
    final boolean confirmed = this.parseBoolean(arguments.getOrDefault("confirm", "false"));
    final McpToolCall actionRequest = new McpToolCall("perform_document_action",
        Map.of("action", action, "confirm", confirmed));
    return this.performDocumentAction(actionRequest);
  }

  private String executeOpen(final Map<String, String> arguments) {
    this.requireOnlyArguments(arguments, Set.of("path", "format", "index", "confirm_replace"));
    final Map<String, Object> requestArguments = new java.util.LinkedHashMap<>();
    requestArguments.put("path", this.requireArgument(arguments, "path"));
    requestArguments.put("pluginUid", this.requireArgument(arguments, "format"));
    if (arguments.containsKey("index")) {
      requestArguments.put("index", this.parseInteger(arguments.get("index")));
    }
    requestArguments.put("confirmReplace",
        this.parseBoolean(arguments.getOrDefault("confirm_replace", "false")));
    return this.openDocument(new McpToolCall("open_document", requestArguments));
  }

  private String executeNew(final Map<String, String> arguments) {
    this.requireOnlyArguments(arguments,
        Set.of("format", "name", "type", "start", "base64", "confirm_replace"));
    final Map<String, Object> requestArguments = new java.util.LinkedHashMap<>();
    requestArguments.put("pluginUid", this.requireArgument(arguments, "format"));
    requestArguments.put("name", this.requireArgument(arguments, "name"));
    requestArguments.put("type", this.requireArgument(arguments, "type"));
    requestArguments.put("startAddress", this.requireScriptInteger(arguments, "start"));
    requestArguments.put("baseDataBase64", this.requireArgument(arguments, "base64"));
    requestArguments.put("confirmReplace",
        this.parseBoolean(arguments.getOrDefault("confirm_replace", "false")));
    return this.createDocument(new McpToolCall("create_document", requestArguments));
  }

  private String executeSave(final Map<String, String> arguments) {
    this.requireOnlyArguments(arguments, Set.of("path", "overwrite"));
    final Map<String, Object> requestArguments = Map.of(
        "path", this.requireArgument(arguments, "path"),
        "overwrite", this.parseBoolean(arguments.getOrDefault("overwrite", "false")));
    return this.saveProject(new McpToolCall("save_project", requestArguments));
  }

  private String executeExport(final Map<String, String> arguments) {
    final Set<String> allowedArguments = new HashSet<>(Set.of(
        "format", "path", "overwrite", "video_mode",
        "zx_name", "type", "cpu0_name", "cpu1_name", "cpu2_name", "cpu3_name",
        "cpu0_type", "cpu1_type", "cpu2_type", "cpu3_type"));
    allowedArguments.addAll(Spec256ExportOptions.getArgumentNames());
    this.requireOnlyArguments(arguments, allowedArguments);
    final String pluginUid = this.requireArgument(arguments, "format");
    final Path target = this.requirePathValue(this.requireArgument(arguments, "path"));
    final boolean overwrite = this.parseBoolean(arguments.getOrDefault("overwrite", "false"));
    final Integer requestedVideoMode = arguments.containsKey("video_mode")
        ? ZxPolyExportVideoMode.parse(arguments.get("video_mode")) : null;
    final AbstractFilePlugin plugin =
        this.callOnEdt(() -> this.frame.findMcpFilePlugin(pluginUid));
    if (!plugin.isExportable()) {
      throw new IllegalArgumentException("File plugin is not exportable: " + pluginUid);
    }
    if (!(plugin instanceof Spec256ZipPlugin)
        &&
        arguments.keySet().stream().anyMatch(Spec256ExportOptions.getArgumentNames()::contains)) {
      throw new IllegalArgumentException("SPEC256 options require the SPEC256 export format");
    }
    if (!(plugin instanceof Z80InZXPOutPlugin) && arguments.containsKey("video_mode")) {
      throw new IllegalArgumentException("video_mode requires the Z80S ZX-Poly export format");
    }
    final Path targetWithExtension = this.addPluginExtension(target, plugin.getExtension(true));
    if (plugin instanceof SCRPlugin) {
      return this.exportScr(targetWithExtension, overwrite);
    }
    this.callOnEdt(() -> {
      final ZXPolyData data = this.requireData();
      final SessionData sessionData = this.frame.makeMcpSessionData();
      final Object[] options;
      if (plugin instanceof Z80InZXPOutPlugin) {
        options = new Object[] {requestedVideoMode == null ? 4 : requestedVideoMode};
      } else if (plugin instanceof Spec256ZipPlugin) {
        final Properties savedProperties = SpriteCorrectorMainFrame.deserializeProperties(
            sessionData.getExtraProperty(SpriteCorrectorMainFrame.EXTRA_PROPERTY_DATA_ID));
        final Properties properties = Spec256ConfigEditorPanel.makeDefault();
        if (savedProperties != null) {
          properties.putAll(savedProperties);
        }
        options = new Object[] {
            Spec256ExportOptions.withOverrides(properties, arguments)
        };
      } else if (plugin instanceof SCLPlugin || plugin instanceof TRDPlugin
          || plugin instanceof TAPPlugin) {
        options = new Object[] {this.makeExportOptions(arguments, data, plugin)};
      } else {
        options = new Object[0];
      }
      this.writeAtomically(targetWithExtension, overwrite, temporaryPath -> {
        try {
          plugin.writeTo(temporaryPath.toFile(), data, sessionData, options);
        } catch (final IOException ex) {
          throw new IllegalStateException("Unable to export with plugin " + pluginUid, ex);
        }
      });
      return null;
    });
    return "exported with " + pluginUid + " to " + targetWithExtension;
  }

  private String exportScr(final Path target, final boolean overwrite) {
    final byte[][] cpuData = this.callOnEdt(() -> {
      final ZXPolyData data = this.requireData();
      final byte[][] result = new byte[4][];
      for (int cpuIndex = 0; cpuIndex < result.length; cpuIndex++) {
        result[cpuIndex] = data.getDataForCPU(cpuIndex);
      }
      return result;
    });
    final String baseName = FilenameUtils.getBaseName(target.getFileName().toString());
    final String extension = FilenameUtils.getExtension(target.getFileName().toString());
    final List<Path> targets = new ArrayList<>();
    for (int cpuIndex = 0; cpuIndex < cpuData.length; cpuIndex++) {
      targets.add(target.resolveSibling(baseName + '_' + cpuIndex + '.' + extension));
    }
    if (!overwrite) {
      for (final Path output : targets) {
        if (Files.exists(output)) {
          throw new IllegalStateException("Target exists; pass overwrite=true to replace it: "
              + output);
        }
      }
    }
    for (int cpuIndex = 0; cpuIndex < cpuData.length; cpuIndex++) {
      final byte[] bytes = cpuData[cpuIndex];
      this.writeAtomically(targets.get(cpuIndex), overwrite, temporaryPath -> {
        try {
          Files.write(temporaryPath, bytes);
        } catch (final IOException ex) {
          throw new IllegalStateException("Unable to export SCR CPU plane", ex);
        }
      });
    }
    return "exported four SCR CPU planes to " + targets;
  }

  private McpExportOptions makeExportOptions(final Map<String, String> arguments,
                                             final ZXPolyData data,
                                             final AbstractFilePlugin plugin) {
    final int maxNameLength = plugin instanceof TAPPlugin ? 10 : 8;
    final String sharedName = arguments.getOrDefault("zx_name",
        FilenameUtils.getBaseName(data.getInfo().getName()));
    final String sharedType = arguments.getOrDefault("type",
        Character.toString(data.getInfo().getType()));
    if (sharedType.length() != 1) {
      throw new IllegalArgumentException("type must contain exactly one character");
    }
    final List<String> names = new ArrayList<>(4);
    final List<Character> types = new ArrayList<>(4);
    for (int cpuIndex = 0; cpuIndex < 4; cpuIndex++) {
      final String parameterName = "cpu" + cpuIndex + "_name";
      final String name = arguments.getOrDefault(parameterName,
          this.makeCpuFileName(sharedName, cpuIndex, maxNameLength));
      if (name.isBlank() || name.length() > maxNameLength) {
        throw new IllegalArgumentException(parameterName + " must contain 1 to "
            + maxNameLength + " characters");
      }
      final String type = arguments.getOrDefault("cpu" + cpuIndex + "_type", sharedType);
      if (type.length() != 1) {
        throw new IllegalArgumentException("cpu" + cpuIndex + "_type must be one character");
      }
      names.add(name + "_".repeat(maxNameLength - name.length()));
      types.add(type.charAt(0));
    }
    return new McpExportOptions(names, types);
  }

  private String makeCpuFileName(final String name, final int cpuIndex, final int maxLength) {
    final String prefix = name.length() >= maxLength
        ? name.substring(0, maxLength - 1) : name + "_".repeat(maxLength - name.length() - 1);
    return prefix + cpuIndex;
  }

  private String executeSnapshotParameters(final Map<String, String> arguments) {
    if (arguments.isEmpty()) {
      throw new IllegalArgumentException("snapshot requires at least one register=value");
    }
    this.callOnEdt(() -> {
      this.frame.setMcpSnapshotParameters(arguments);
      return null;
    });
    return "updated snapshot CPU parameter overrides: " + arguments.keySet();
  }

  private String executeMemoryRead(final Map<String, String> arguments) {
    this.requireOnlyArguments(arguments, Set.of("offset", "length"));
    final Map<String, Object> toolArguments = Map.of(
        "offset", this.requireScriptInteger(arguments, "offset"),
        "length", this.requireScriptInteger(arguments, "length"));
    return this.readMemory(new McpToolCall("read_memory", toolArguments));
  }

  private String executePixelRead(final Map<String, String> arguments) {
    this.requireOnlyArguments(arguments, Set.of("x", "y", "w", "h"));
    final Rectangle area = this.scriptRectangle(arguments);
    final Map<String, Object> toolArguments = Map.of(
        "x", area.x, "y", area.y, "width", area.width, "height", area.height);
    return this.inspectPixels(new McpToolCall("inspect_pixels", toolArguments));
  }

  private String executeScreenAttributes(final Map<String, String> arguments) {
    this.requireOnlyArguments(arguments, Set.of("x", "y", "w", "h"));
    final int x = arguments.containsKey("x") ? this.requireScriptInteger(arguments, "x") : 0;
    final int y = arguments.containsKey("y") ? this.requireScriptInteger(arguments, "y") : 0;
    final int width = arguments.containsKey("w")
        ? this.requireScriptInteger(arguments, "w") : 32 - x;
    final int height = arguments.containsKey("h")
        ? this.requireScriptInteger(arguments, "h") : 24 - y;
    return this.inspectScreenAttributes(x, y, width, height);
  }

  private String executeMemoryPatch(final Map<String, String> arguments) {
    this.requireOnlyArguments(arguments, Set.of("offset", "mask", "cpu0", "cpu1", "cpu2", "cpu3"));
    final ZXPolyPatch patch = new ZXPolyPatch(
        this.requireScriptInteger(arguments, "offset"),
        this.requireByte(arguments, "mask"),
        this.requireByte(arguments, "cpu0"),
        this.requireByte(arguments, "cpu1"),
        this.requireByte(arguments, "cpu2"),
        this.requireByte(arguments, "cpu3"));
    return this.callOnEdt(() -> {
      final ZXPolyData data = this.requireData();
      if (patch.offset() >= data.length()) {
        throw new IllegalArgumentException("Patch offset is outside the open document");
      }
      final int packedPlanes = data.getPackedZxPolyData3012(patch.offset());
      final String preview = "offset=" + formatOffset(patch.offset())
          + " address=" + formatLogicalAddress((long) data.getInfo().getStartAddress()
          + patch.offset())
          + " mask=" + formatByte(data.getMask(patch.offset())) + "->" + formatByte(patch.mask())
          + " cpu0=" + formatByte(planeValue(packedPlanes, 0)) + "->" + formatByte(patch.cpu0())
          + " cpu1=" + formatByte(planeValue(packedPlanes, 1)) + "->" + formatByte(patch.cpu1())
          + " cpu2=" + formatByte(planeValue(packedPlanes, 2)) + "->" + formatByte(patch.cpu2())
          + " cpu3=" + formatByte(planeValue(packedPlanes, 3)) + "->" + formatByte(patch.cpu3());
      if (!this.frame.confirmMcpPatch(preview)) {
        throw new IllegalStateException("Memory patch was canceled by the user");
      }
      this.frame.applyMcpPatch(List.of(patch));
      return "applied confirmed patch at offset " + formatOffset(patch.offset());
    });
  }

  private int requireByte(final Map<String, String> arguments, final String name) {
    final int value = this.parseInteger(this.requireArgument(arguments, name));
    if (value < 0 || value > 0xFF) {
      throw new IllegalArgumentException(name + " must be between 0 and 255");
    }
    return value;
  }

  private void applyScriptPaint(final String tool, final Rectangle area, final boolean leftButton,
                                final boolean control, final Integer colorIndex) {
    this.callOnEdt(() -> {
      final EditorComponent editor = this.frame.getMcpEditor();
      final int maxWidth = editor.isMode512() ? 512 : 256;
      final int maxHeight = editor.isMode512() ? 384 : 192;
      if (area.width > 64 || area.height > 64 || (long) area.width * area.height > MAX_PIXEL_AREA) {
        throw new IllegalArgumentException("Paint area exceeds " + MAX_PIXEL_AREA + " pixels");
      }
      if (area.x > maxWidth - area.width || area.y > maxHeight - area.height) {
        throw new IllegalArgumentException("Paint area is outside the current display mode");
      }
      this.frame.applyMcpPaint(tool, area, leftButton, control, colorIndex);
      return null;
    });
  }

  private Rectangle scriptRectangle(final Map<String, String> arguments) {
    final int x = this.requireScriptInteger(arguments, "x");
    final int y = this.requireScriptInteger(arguments, "y");
    final int width = this.requireScriptInteger(arguments, "w");
    final int height = this.requireScriptInteger(arguments, "h");
    if (width < 1 || height < 1) {
      throw new IllegalArgumentException("w and h must be positive");
    }
    return new Rectangle(x, y, width, height);
  }

  private int parseColor(final String value) {
    final String normalized = value.toLowerCase(Locale.ROOT);
    final Integer namedColor = Map.ofEntries(
            Map.entry("black", 0), Map.entry("blue", 1), Map.entry("red", 2),
            Map.entry("magenta", 3), Map.entry("green", 4), Map.entry("cyan", 5),
            Map.entry("yellow", 6), Map.entry("white", 7),
            Map.entry("bright_black", 8), Map.entry("bright_blue", 9),
            Map.entry("bright_red", 10), Map.entry("bright_magenta", 11),
            Map.entry("bright_green", 12), Map.entry("bright_cyan", 13),
            Map.entry("bright_yellow", 14), Map.entry("bright_white", 15))
        .get(normalized);
    final int color = namedColor == null ? this.parseInteger(value) : namedColor;
    if (color < 0 || color > 15) {
      throw new IllegalArgumentException(
          "Color must be a ZX palette name or a number from 0 to 15");
    }
    return color;
  }

  private String parseAttributeMode(final String value) {
    return switch (value.toLowerCase(Locale.ROOT)) {
      case "off", "none" -> "DONT_SHOW";
      case "base" -> "SHOW_BASE";
      case "planes", "zxpoly" -> "SHOW_512x384_ZXPOLY_PLANES";
      default -> throw new IllegalArgumentException("attributes must be off, base, or planes");
    };
  }

  private void putScriptBoolean(final Map<String, String> arguments,
                                final Map<String, Object> settings,
                                final String source, final String target) {
    if (arguments.containsKey(source)) {
      settings.put(target, this.parseBoolean(arguments.get(source)));
    }
  }

  private void putScriptInteger(final Map<String, String> arguments,
                                final Map<String, Object> settings,
                                final String source, final String target) {
    if (arguments.containsKey(source)) {
      settings.put(target, this.parseInteger(arguments.get(source)));
    }
  }

  private void requireOnlyArguments(final SpriteCorrectorDsl.Command command,
                                    final Set<String> allowed) {
    this.requireOnlyArguments(command.arguments(), allowed);
  }

  private void requireOnlyArguments(final Map<String, String> arguments,
                                    final Set<String> allowed) {
    final Set<String> unexpected = new HashSet<>(arguments.keySet());
    unexpected.removeAll(allowed);
    if (!unexpected.isEmpty()) {
      throw new IllegalArgumentException("Unexpected arguments: " + unexpected);
    }
  }

  private String requireArgument(final Map<String, String> arguments, final String name) {
    final String result = arguments.get(name);
    if (result == null || result.isBlank()) {
      throw new IllegalArgumentException("Missing required argument '" + name + '\'');
    }
    return result;
  }

  private int requireScriptInteger(final Map<String, String> arguments, final String name) {
    final int value = this.parseInteger(this.requireArgument(arguments, name));
    if (value < 0) {
      throw new IllegalArgumentException(name + " must not be negative");
    }
    return value;
  }

  private int parseInteger(final String value) {
    final String normalized = value.trim();
    try {
      if (normalized.startsWith("#")) {
        return Integer.parseInt(normalized.substring(1), 16);
      }
      if (normalized.startsWith("0x") || normalized.startsWith("0X")) {
        return Integer.parseInt(normalized.substring(2), 16);
      }
      return Integer.parseInt(normalized);
    } catch (final NumberFormatException ex) {
      throw new IllegalArgumentException("Not an integer: " + value, ex);
    }
  }

  private boolean parseBoolean(final String value) {
    return switch (value.toLowerCase(Locale.ROOT)) {
      case "true", "on", "yes" -> true;
      case "false", "off", "no" -> false;
      default -> throw new IllegalArgumentException("Expected true/on/yes or false/off/no");
    };
  }

  private Path requirePathValue(final String value) {
    final Path result = Path.of(value).toAbsolutePath().normalize();
    if (result.getFileName() == null) {
      throw new IllegalArgumentException("Path must name a file");
    }
    return result;
  }

  private Path addPluginExtension(final Path target, final String extension) {
    if (extension == null || extension.isBlank()
        || !FilenameUtils.getExtension(target.getFileName().toString()).isEmpty()) {
      return target;
    }
    return target.resolveSibling(target.getFileName() + "." + extension);
  }

  private String inspectDocument() {
    return this.callOnEdt(() -> {
      final ZXPolyData data = this.requireData();
      final Info info = data.getInfo();
      final EditorComponent editor = this.frame.getMcpEditor();
      final int startAddress = info.getStartAddress();
      final Integer addressBase = logicalAddressBase(data);
      final String addressRange = addressBase == null ? "unmapped"
          : formatLogicalAddress(addressBase) + ".."
          + formatLogicalAddress((long) addressBase + data.length() - 1);
      final long viewLogicalAddress = addressBase == null ? -1L
          : (long) addressBase + editor.getAddress();
      final java.awt.Rectangle selectedArea = editor.getSelectedArea();

      return "document=" + info.getName() + '\n'
          + "type=" + info.getType() + '\n'
          + "blockOffsetRange=0.." + (data.length() - 1) + '\n'
          + "startAddress=" + formatLogicalAddress(startAddress) + '\n'
          + "startAddressMeaning=" + (data.getPlugin() instanceof Z80InZXPOutPlugin
          ? "snapshot program counter" : "document metadata") + '\n'
          + "logicalAddressRange=" + addressRange + '\n'
          + "bankMapping=not represented by this editor document\n"
          + "viewAddressOffset=" + editor.getAddress() + '\n'
          + "viewLogicalAddress=" + formatLogicalAddress(viewLogicalAddress) + '\n'
          + "selection=" + (selectedArea == null ? "none"
          : selectedArea.x + "," + selectedArea.y + " "
          + selectedArea.width + "x" + selectedArea.height) + '\n'
          + "viewColumns=" + editor.getColumns() + '\n'
          + "columnMode=" + editor.getColumnMode() + '\n'
          + "zxScreenAddressing=" + editor.isZXScreenMode() + '\n'
          + "mode512x384=" + editor.isMode512() + '\n'
          + "revision=" + revision(data);
    });
  }

  private String inspectEditorTools() {
    return this.callOnEdt(() -> "paintTools=" + this.frame.getMcpToolNames() + '\n'
        + "viewSettings=" + this.frame.getMcpViewState());
  }

  private String paintPixels(final McpToolCall request) {
    final Map<String, Object> arguments = this.arguments(request);
    final String tool = this.requireString(arguments, "tool");
    final int x = this.requireInteger(arguments, "x");
    final int y = this.requireInteger(arguments, "y");
    final int width = this.requireInteger(arguments, "width");
    final int height = this.requireInteger(arguments, "height");
    final String button = this.requireString(arguments, "button");
    final Integer colorIndex = this.optionalInteger(arguments, "colorIndex");
    final boolean control = this.optionalBoolean(arguments, "control", false);

    if (width > 64 || height > 64 || (long) width * height > MAX_PIXEL_AREA) {
      throw new IllegalArgumentException("Paint rectangle exceeds " + MAX_PIXEL_AREA + " pixels");
    }

    this.callOnEdt(() -> {
      final EditorComponent editor = this.frame.getMcpEditor();
      final int maxWidth = editor.isMode512() ? 512 : 256;
      final int maxHeight = editor.isMode512() ? 384 : 192;
      if (x > maxWidth - width || y > maxHeight - height) {
        throw new IllegalArgumentException("Paint rectangle is outside the current display mode");
      }
      this.frame.applyMcpPaint(tool, new Rectangle(x, y, width, height),
          "left".equals(button), control, colorIndex);
      return null;
    });

    return "Applied " + tool + " to " + x + ',' + y + ' ' + width + 'x' + height;
  }

  private String setViewSettings(final McpToolCall request) {
    return this.setViewSettings(this.arguments(request));
  }

  private String setViewSettings(final Map<String, Object> arguments) {
    if (arguments.isEmpty()) {
      throw new IllegalArgumentException("At least one view setting must be supplied");
    }

    final Boolean showGrid = this.optionalBooleanValue(arguments, "showGrid");
    final Boolean showColumns = this.optionalBooleanValue(arguments, "showColumns");
    final Boolean invertBase = this.optionalBooleanValue(arguments, "invertBase");
    final Boolean zxScreenAddressing =
        this.optionalBooleanValue(arguments, "zxScreenAddressing");
    final Boolean mode512 = this.optionalBooleanValue(arguments, "mode512");
    final String attributeMode = this.optionalString(arguments, "attributeMode");
    final String columnMode = this.optionalString(arguments, "columnMode");
    final Integer columns = this.optionalInteger(arguments, "columns");
    final Integer viewAddressOffset = this.optionalInteger(arguments, "viewAddressOffset");
    final Integer zoom = this.optionalInteger(arguments, "zoom");
    final Integer ink = this.optionalInteger(arguments, "ink");
    final Integer paint = this.optionalInteger(arguments, "paint");
    final Boolean locked = this.optionalBooleanValue(arguments, "locked");

    this.callOnEdt(() -> {
      final EditorComponent editor = this.frame.getMcpEditor();
      final String resultingColumnMode = columnMode == null
          ? editor.getColumnMode().name() : columnMode;
      final Integer resultingColumnCount =
          columns == null ? editor.getColumns() : columns;
      if (!"ALL".equals(resultingColumnMode) && (resultingColumnCount & 1) != 0) {
        throw new IllegalArgumentException("ODD and EVEN column counts must be even");
      }
      if (viewAddressOffset != null && editor.getProcessingData() == null) {
        throw new IllegalStateException("Open a document before setting its view address");
      }
      if (viewAddressOffset != null && viewAddressOffset >= editor.getProcessingData().length()) {
        throw new IllegalArgumentException("View address offset is outside the open document");
      }
      this.frame.setMcpViewSettings(showGrid, showColumns, invertBase, zxScreenAddressing,
          mode512, attributeMode, columnMode, columns, viewAddressOffset, zoom, ink, paint,
          locked);
      return null;
    });
    return "View settings updated: " + this.callOnEdt(this.frame::getMcpViewState);
  }

  private String performDocumentAction(final McpToolCall request) {
    final Map<String, Object> arguments = this.arguments(request);
    final String action = this.requireString(arguments, "action");
    final boolean confirmed = this.optionalBoolean(arguments, "confirm", false);
    return this.callOnEdt(() -> {
      final EditorComponent editor = this.frame.getMcpEditor();
      if (!editor.hasData()) {
        throw new IllegalStateException("Open a document first");
      }
      switch (action) {
        case "undo" -> editor.undo();
        case "redo" -> editor.redo();
        case "clear" -> {
          if (!confirmed) {
            throw new IllegalArgumentException("clear requires confirm=true");
          }
          editor.clear();
          editor.setChanged(true);
        }
        case "copy_base_to_planes" -> {
          if (!confirmed) {
            throw new IllegalArgumentException("copy_base_to_planes requires confirm=true");
          }
          editor.copyPlansFromBase();
          editor.setChanged(true);
        }
        case "clear_selection" -> editor.resetSelectArea();
        default -> throw new IllegalArgumentException("Unknown document action: " + action);
      }
      this.frame.updateAndResetEditMenu();
      return "Completed document action: " + action;
    });
  }

  private String selectArea(final McpToolCall request) {
    final Map<String, Object> arguments = this.arguments(request);
    final int x = this.requireInteger(arguments, "x");
    final int y = this.requireInteger(arguments, "y");
    final int width = this.requireInteger(arguments, "width");
    final int height = this.requireInteger(arguments, "height");
    return this.callOnEdt(() -> {
      final EditorComponent editor = this.frame.getMcpEditor();
      if (!editor.hasData()) {
        throw new IllegalStateException("Open a document first");
      }
      editor.setSelectedArea(new Rectangle(x, y, width, height));
      this.frame.updateAndResetEditMenu();
      return "Selected " + x + ',' + y + ' ' + width + 'x' + height;
    });
  }

  private String copySelection(final McpToolCall request) {
    final String source = this.requireString(this.arguments(request), "source");
    return this.callOnEdt(() -> {
      final var image = this.frame.getMcpEditor().getSelectedAreaAsImage("base".equals(source));
      if (image == null) {
        throw new IllegalStateException("Select an area before copying it");
      }
      if (!(image instanceof BufferedImage bufferedImage)) {
        throw new IllegalStateException("Selection image is not available as a buffered image");
      }
      try (ByteArrayOutputStream output = new ByteArrayOutputStream()) {
        if (!ImageIO.write(bufferedImage, "png", output)) {
          throw new IllegalStateException("PNG image encoding is unavailable");
        }
        return "mimeType=image/png\nwidth=" + bufferedImage.getWidth()
            + "\nheight=" + bufferedImage.getHeight()
            + "\npngBase64=" + Base64.getEncoder().encodeToString(output.toByteArray());
      } catch (final IOException ex) {
        throw new IllegalStateException("Unable to encode selected image", ex);
      }
    });
  }

  private String pasteImage(final McpToolCall request) {
    final Map<String, Object> arguments = this.arguments(request);
    final String imageData = this.requireString(arguments, "pngBase64");
    final int x = this.requireInteger(arguments, "x");
    final int y = this.requireInteger(arguments, "y");
    if (imageData.length() > 8 * 1024 * 1024) {
      throw new IllegalArgumentException("PNG image exceeds the maximum encoded size");
    }

    final byte[] imageBytes;
    try {
      imageBytes = Base64.getDecoder().decode(imageData);
    } catch (final IllegalArgumentException ex) {
      throw new IllegalArgumentException("pngBase64 must contain valid base64", ex);
    }
    final BufferedImage image;
    try {
      image = ImageIO.read(new ByteArrayInputStream(imageBytes));
    } catch (final IOException ex) {
      throw new IllegalArgumentException("Unable to read supplied image", ex);
    }
    if (image == null || image.getWidth() > 512 || image.getHeight() > 384
        || (long) image.getWidth() * image.getHeight() > 512L * 384L) {
      throw new IllegalArgumentException("Image must be a supported image no larger than 512x384");
    }

    return this.callOnEdt(() -> {
      this.frame.getMcpEditor().stampImage(image, x, y);
      this.frame.updateAndResetEditMenu();
      return "Stamped " + image.getWidth() + 'x' + image.getHeight() + " image at " + x + ',' + y;
    });
  }

  private String listFileFormats() {
    return this.callOnEdt(() -> this.frame.getMcpFilePlugins().stream()
        .map(plugin -> "pluginUid=" + plugin.getPluginUID()
            + " importable=" + plugin.isImportable()
            + " exportable=" + plugin.isExportable()
            + " importExtension=" + plugin.getExtension(false)
            + " exportExtension=" + plugin.getExtension(true)
            + " description=" + plugin.getPluginDescription(false))
        .sorted()
        .collect(java.util.stream.Collectors.joining("\n")));
  }

  private String openDocument(final McpToolCall request) {
    final Map<String, Object> arguments = this.arguments(request);
    final Path sourcePath = this.requirePath(arguments, "path");
    final String pluginUid = this.requireString(arguments, "pluginUid");
    final Integer requestedIndex = this.optionalInteger(arguments, "index");
    final int index = requestedIndex == null ? -1 : requestedIndex;
    final boolean confirmReplace = this.optionalBoolean(arguments, "confirmReplace", false);

    final AbstractFilePlugin plugin =
        this.callOnEdt(() -> this.frame.findMcpFilePlugin(pluginUid));
    if (!plugin.isImportable()) {
      throw new IllegalArgumentException("File plugin is not importable: " + pluginUid);
    }

    try {
      final long fileSize = Files.size(sourcePath);
      if (!Files.isRegularFile(sourcePath) || fileSize > MAX_DOCUMENT_BYTES) {
        throw new IllegalArgumentException("Document must be a regular file no larger than "
            + MAX_DOCUMENT_BYTES + " bytes");
      }
      final byte[] bytes = Files.readAllBytes(sourcePath);
      this.callOnEdt(() -> {
        try {
          this.frame.openMcpDocument(plugin, sourcePath.toFile(), bytes, index, confirmReplace);
          return null;
        } catch (final IOException ex) {
          throw new IllegalStateException("Unable to import document", ex);
        }
      });
      return "Opened " + sourcePath + " with plugin " + pluginUid;
    } catch (final IOException ex) {
      throw new IllegalStateException("Unable to read document: " + sourcePath, ex);
    }
  }

  private String createDocument(final McpToolCall request) {
    final Map<String, Object> arguments = this.arguments(request);
    final String pluginUid = this.requireString(arguments, "pluginUid");
    final String name = this.requireString(arguments, "name");
    final String type = this.requireString(arguments, "type");
    if (type.length() != 1) {
      throw new IllegalArgumentException("type must contain exactly one character");
    }
    final int startAddress = this.requireInteger(arguments, "startAddress");
    if (startAddress < -1 || startAddress > 0xFFFF) {
      throw new IllegalArgumentException("startAddress must be -1 or a 16-bit address");
    }
    final String encodedBase = this.requireStringOrEmpty(arguments, "baseDataBase64");
    if (encodedBase.length() > 4 * ((MAX_NEW_DOCUMENT_BYTES + 2) / 3)) {
      throw new IllegalArgumentException("Base data exceeds " + MAX_NEW_DOCUMENT_BYTES + " bytes");
    }
    final byte[] baseData;
    try {
      baseData = Base64.getDecoder().decode(encodedBase);
    } catch (final IllegalArgumentException ex) {
      throw new IllegalArgumentException("baseDataBase64 must contain valid base64", ex);
    }
    if (baseData.length > MAX_NEW_DOCUMENT_BYTES) {
      throw new IllegalArgumentException("Base data exceeds " + MAX_NEW_DOCUMENT_BYTES + " bytes");
    }
    if (baseData.length == 0) {
      throw new IllegalArgumentException("baseDataBase64 must contain at least one byte");
    }
    final byte[] mask = this.optionalPlane(arguments, "maskBase64", baseData.length);
    final byte[] cpu0 = this.optionalPlane(arguments, "cpu0Base64", baseData.length);
    final byte[] cpu1 = this.optionalPlane(arguments, "cpu1Base64", baseData.length);
    final byte[] cpu2 = this.optionalPlane(arguments, "cpu2Base64", baseData.length);
    final byte[] cpu3 = this.optionalPlane(arguments, "cpu3Base64", baseData.length);
    final boolean planesPresent =
        mask != null || cpu0 != null || cpu1 != null || cpu2 != null || cpu3 != null;
    if (planesPresent && (mask == null || cpu0 == null || cpu1 == null || cpu2 == null
        || cpu3 == null)) {
      throw new IllegalArgumentException(
          "maskBase64 and cpu0Base64..cpu3Base64 must be provided together");
    }
    final boolean confirmReplace = this.optionalBoolean(arguments, "confirmReplace", false);
    final AbstractFilePlugin plugin =
        this.callOnEdt(() -> this.frame.findMcpFilePlugin(pluginUid));
    this.callOnEdt(() -> {
      this.frame.createMcpDocument(plugin, name, type.charAt(0), startAddress, baseData,
          planesPresent ? mask : null,
          planesPresent ? new byte[][] {cpu0, cpu1, cpu2, cpu3} : null,
          confirmReplace);
      return null;
    });
    return "Created document " + name + " with " + baseData.length + " base bytes";
  }

  private byte[] optionalPlane(final Map<?, ?> arguments, final String name, final int length) {
    if (!arguments.containsKey(name)) {
      return null;
    }
    final byte[] decoded;
    try {
      decoded = Base64.getDecoder().decode(this.requireStringOrEmpty(arguments, name));
    } catch (final IllegalArgumentException ex) {
      throw new IllegalArgumentException(name + " must contain valid base64", ex);
    }
    if (decoded.length != length) {
      throw new IllegalArgumentException(name + " must contain " + length + " bytes");
    }
    return decoded;
  }

  private String saveProject(final McpToolCall request) {
    final Map<String, Object> arguments = this.arguments(request);
    Path targetPath = this.requirePath(arguments, "path");
    final boolean overwrite = this.optionalBoolean(arguments, "overwrite", false);
    if (!targetPath.getFileName().toString().contains(".")) {
      targetPath = targetPath.resolveSibling(targetPath.getFileName() + ".sze");
    }
    final Path resolvedTarget = targetPath;
    this.callOnEdt(() -> {
      final ZXPolyData data = this.requireData();
      final SessionData sessionData = this.frame.makeMcpSessionData();
      final SZEPlugin plugin = (SZEPlugin) this.frame.findMcpFilePlugin("SZEP");
      this.writeAtomically(resolvedTarget, overwrite, temporaryPath -> {
        try {
          plugin.writeTo(temporaryPath.toFile(), data, sessionData);
        } catch (final IOException ex) {
          throw new IllegalStateException("Unable to save SZE project", ex);
        }
      });
      return null;
    });
    return "Saved SZE project to " + resolvedTarget;
  }

  private void writeAtomically(final Path target, final boolean overwrite,
                               final TemporaryFileWriter writer) {
    final Path normalizedTarget = target.toAbsolutePath().normalize();
    final Path parent = normalizedTarget.getParent();
    if (parent == null || !Files.isDirectory(parent)) {
      throw new IllegalArgumentException("Target directory does not exist: " + parent);
    }
    if (Files.exists(normalizedTarget) && !overwrite) {
      throw new IllegalStateException("Target exists; pass overwrite=true to replace it");
    }
    final Path temporaryPath = parent.resolve('.' + normalizedTarget.getFileName().toString()
        + '.' + UUID.randomUUID() + ".tmp");
    try {
      writer.write(temporaryPath);
      if (!Files.isRegularFile(temporaryPath)) {
        throw new IllegalStateException("The selected file plugin did not create an output file");
      }
      if (overwrite) {
        try {
          Files.move(temporaryPath, normalizedTarget, StandardCopyOption.ATOMIC_MOVE,
              StandardCopyOption.REPLACE_EXISTING);
        } catch (final AtomicMoveNotSupportedException ex) {
          Files.move(temporaryPath, normalizedTarget, StandardCopyOption.REPLACE_EXISTING);
        }
      } else {
        Files.move(temporaryPath, normalizedTarget);
      }
    } catch (final IOException ex) {
      throw new IllegalStateException("Unable to write file: " + normalizedTarget, ex);
    } finally {
      try {
        Files.deleteIfExists(temporaryPath);
      } catch (final IOException ex) {
        LOGGER.log(Level.WARNING, "Unable to remove temporary MCP output file " + temporaryPath,
            ex);
      }
    }
  }

  private String readMemory(final McpToolCall request) {
    final Map<String, Object> arguments = this.arguments(request);
    final int offset = this.requireInteger(arguments, "offset");
    final int length = this.requireInteger(arguments, "length");

    if (length < 1 || length > MAX_MEMORY_READ) {
      throw new IllegalArgumentException("length must be between 1 and " + MAX_MEMORY_READ);
    }

    return this.callOnEdt(() -> {
      final ZXPolyData data = this.requireData();
      if (offset < 0 || offset > data.length() - length) {
        throw new IllegalArgumentException("Requested memory range is outside the open document");
      }

      final StringBuilder output = new StringBuilder(128 + length * 72);
      output.append("revision=").append(revision(data)).append('\n');
      output.append("offset address base mask cpu0 cpu1 cpu2 cpu3\n");

      final Integer addressBase = logicalAddressBase(data);
      for (int index = offset; index < offset + length; index++) {
        final int base = data.getBaseData(index);
        final int mask = data.getMask(index);
        final int packedPlanes = data.getPackedZxPolyData3012(index);

        output.append(formatOffset(index)).append(' ')
            .append(addressBase == null ? "unmapped"
                : formatLogicalAddress((long) addressBase + index))
            .append(' ').append(formatByte(base))
            .append(' ').append(formatByte(mask));
        for (int cpu = 0; cpu < 4; cpu++) {
          final int plane = planeValue(packedPlanes, cpu);
          final int effective = (base & ~mask) | (plane & mask);
          output.append(' ').append(formatByte(effective));
        }
        output.append('\n');
      }

      return output.toString();
    });
  }

  private String inspectScreenAttributes(final McpToolCall request) {
    final Map<String, Object> arguments = this.arguments(request);
    final Integer requestedX = this.optionalInteger(arguments, "x");
    final Integer requestedY = this.optionalInteger(arguments, "y");
    final int x = requestedX == null ? 0 : requestedX;
    final int y = requestedY == null ? 0 : requestedY;
    final Integer requestedWidth = this.optionalInteger(arguments, "width");
    final Integer requestedHeight = this.optionalInteger(arguments, "height");
    final int width = requestedWidth == null ? 32 - x : requestedWidth;
    final int height = requestedHeight == null ? 24 - y : requestedHeight;
    return this.inspectScreenAttributes(x, y, width, height);
  }

  private String inspectScreenAttributes(final int x, final int y, final int width,
                                         final int height) {
    if (x < 0 || y < 0 || width < 1 || height < 1
        || x > 32 - width || y > 24 - height) {
      throw new IllegalArgumentException("Attribute cell rectangle must fit within 32x24 cells");
    }

    return this.callOnEdt(() -> {
      final ZXPolyData data = this.requireData();
      final Integer addressBase = logicalAddressBase(data);
      if (addressBase == null || addressBase != 0x4000 || data.length() < 0x1B00) {
        throw new IllegalStateException(
            "The open document does not contain a mappable ZX Spectrum screen at #4000");
      }

      final StringBuilder output = new StringBuilder(512 + width * height * 12);
      output.append("revision=").append(revision(data)).append('\n')
          .append("grid=32x24 cells, each cell covers 8x8 pixels at x*8,y*8\n")
          .append("attributeAddress=#5800+y*32+x; blockOffset=0x1800+y*32+x\n")
          .append("cell=raw:inkIndex/paperIndex:brightBit/flashBit; base attributes\n")
          .append("palette=0:black,1:blue,2:red,3:magenta,4:green,5:cyan,6:yellow,7:white,")
          .append("8:bright_black,9:bright_blue,10:bright_red,11:bright_magenta,")
          .append("12:bright_green,13:bright_cyan,14:bright_yellow,15:bright_white\n");

      for (int row = y; row < y + height; row++) {
        final int firstAttributeOffset = 0x1800 + row * 32 + x;
        output.append("row y=").append(formatByte(row))
            .append(" pixelsY=").append(row * 8).append("..").append(row * 8 + 7)
            .append(" address=").append(formatLogicalAddress(
                (long) addressBase + firstAttributeOffset)).append(" cells=");
        for (int column = x; column < x + width; column++) {
          if (column > x) {
            output.append(' ');
          }
          final int attribute = data.getBaseData(0x1800 + row * 32 + column);
          output.append(formatByte(attribute)).append(':')
              .append(HEX_DIGITS.charAt(screenAttributeInkIndex(attribute)))
              .append('/')
              .append(HEX_DIGITS.charAt(screenAttributePaperIndex(attribute)))
              .append(':').append((attribute >>> 6) & 1)
              .append('/').append((attribute >>> 7) & 1);
        }
        output.append('\n');
      }
      return output.toString();
    });
  }

  private String inspectPixels(final McpToolCall request) {
    final Map<String, Object> arguments = this.arguments(request);
    final int x = this.requireInteger(arguments, "x");
    final int y = this.requireInteger(arguments, "y");
    final int width = this.requireInteger(arguments, "width");
    final int height = this.requireInteger(arguments, "height");

    if (x < 0 || y < 0 || width < 1 || width > 64 || height < 1 || height > 64
        || (long) width * height > MAX_PIXEL_AREA) {
      throw new IllegalArgumentException(
          "Pixel rectangle is invalid or exceeds " + MAX_PIXEL_AREA + " pixels");
    }

    return this.callOnEdt(() -> {
      final ZXPolyData data = this.requireData();
      final EditorComponent editor = this.frame.getMcpEditor();
      final int maxWidth = editor.isMode512() ? 512 : 256;
      final int maxHeight = editor.isMode512() ? 384 : 192;
      if (x > maxWidth - width || y > maxHeight - height) {
        throw new IllegalArgumentException("Pixel rectangle is outside the current display mode");
      }

      final ZXGraphics graphics = editor.getZXGraphics();
      final StringBuilder output = new StringBuilder(128 + height * (width * 10 + 1) * 3);
      output.append("revision=").append(revision(data)).append('\n');
      output.append("coordinates=").append(x).append(',').append(y).append(" ")
          .append(width).append('x').append(height).append('\n');
      output.append("pixelEncoding=").append(editor.isMode512()
          ? "binary ZX-Poly plane pixels" : "4-bit ZX-Poly color indices").append('\n');
      output.append("base\n");

      for (int row = y; row < y + height; row++) {
        for (int column = x; column < x + width; column++) {
          final int address = graphics.coordToAddress(column, row);
          output.append(address < 0 ? '.' : graphics.isBaseBitSet(column, row) ? '1' : '0');
        }
        output.append('\n');
      }

      output.append("blockOffsets\n");
      for (int row = y; row < y + height; row++) {
        for (int column = x; column < x + width; column++) {
          if (column > x) {
            output.append(' ');
          }
          final int address = graphics.coordToAddress(column, row);
          output.append(address < 0 ? "--------" : String.format(Locale.ROOT, "%08X", address));
        }
        output.append('\n');
      }

      output.append("zxpoly\n");
      for (int row = y; row < y + height; row++) {
        for (int column = x; column < x + width; column++) {
          final int address = graphics.coordToAddress(column, row);
          if (address < 0) {
            output.append('.');
          } else if (editor.isMode512()) {
            output.append(graphics.isPointSetIn512(column, row) ? '1' : '0');
          } else {
            output.append(HEX_DIGITS.charAt(graphics.getPoint3012(column, row)));
          }
        }
        output.append('\n');
      }

      return output.toString();
    });
  }

  private String proposePatch(final McpToolCall request) {
    final Map<String, Object> arguments = this.arguments(request);
    final String expectedRevision = this.requireString(arguments, "revision");
    final List<ZXPolyPatch> patches = this.parsePatches(arguments.get("patches"));
    if (patches.isEmpty() || patches.size() > MAX_PATCH_BYTES) {
      throw new IllegalArgumentException(
          "patches must contain between 1 and " + MAX_PATCH_BYTES + " bytes");
    }

    final Set<Integer> offsets = new HashSet<>();
    for (final ZXPolyPatch patch : patches) {
      if (!offsets.add(patch.offset())) {
        throw new IllegalArgumentException("Patch contains a duplicate offset");
      }
    }

    final String proposalId = UUID.randomUUID().toString();
    final PendingPatch proposal =
        this.callOnEdt(() -> this.createPendingPatch(expectedRevision, patches));

    synchronized (this.pendingPatches) {
      this.pendingPatches.entrySet()
          .removeIf(entry -> entry.getValue().expiresAt().isBefore(Instant.now()));
      if (this.pendingPatches.size() >= 16) {
        throw new IllegalStateException(
            "Too many pending patches; apply or discard one before proposing another");
      }
      this.pendingPatches.put(proposalId, proposal);
    }

    return "proposalId=" + proposalId + '\n'
        + "revision=" + proposal.revision() + '\n'
        + "expiresAt=" + proposal.expiresAt() + '\n'
        + this.formatProposal(proposal);
  }

  private String applyPatch(final McpToolCall request) {
    if (!this.patchConfirmationOpen.compareAndSet(false, true)) {
      throw new IllegalStateException("Another memory patch is awaiting confirmation");
    }

    try {
      return this.applyConfirmedPatch(request);
    } finally {
      this.patchConfirmationOpen.set(false);
    }
  }

  private String applyConfirmedPatch(final McpToolCall request) {
    final String proposalId = this.requireString(this.arguments(request), "proposalId");
    final PendingPatch proposal = this.pendingPatches.remove(proposalId);
    if (proposal == null) {
      throw new IllegalArgumentException("Unknown or already used patch proposal");
    }
    if (proposal.expiresAt().isBefore(Instant.now())) {
      throw new IllegalStateException("Patch proposal has expired");
    }

    this.callOnEdt(() -> {
      if (!proposal.revision().equals(revision(this.requireData()))) {
        throw new IllegalStateException("The document changed after this patch was proposed");
      }
      return null;
    });

    final boolean accepted = this.callOnEdt(
        () -> this.frame.confirmMcpPatch(this.formatProposal(proposal)));
    if (!accepted) {
      return "Patch was declined by the user; no memory was changed.";
    }

    final List<ZXPolyPatch> patches =
        proposal.patches().stream().map(PatchByteSnapshot::patch).toList();
    this.callOnEdt(() -> {
      if (!proposal.revision().equals(revision(this.requireData()))) {
        throw new IllegalStateException(
            "The document changed while the patch was awaiting confirmation");
      }
      this.frame.applyMcpPatch(patches);
      return null;
    });

    return "Applied " + patches.size() + " byte edits. The edit is available in Undo.";
  }

  private PendingPatch createPendingPatch(final String expectedRevision,
                                          final List<ZXPolyPatch> patches) {
    final ZXPolyData data = this.requireData();
    final String currentRevision = revision(data);
    if (!currentRevision.equals(expectedRevision)) {
      throw new IllegalStateException("The document revision is stale; inspect the document again");
    }

    final List<PatchByteSnapshot> snapshots = new ArrayList<>(patches.size());
    for (final ZXPolyPatch patch : patches) {
      if (patch.offset() >= data.length()) {
        throw new IllegalArgumentException("Patch offset is outside the open document");
      }
      final int packedPlanes = data.getPackedZxPolyData3012(patch.offset());
      snapshots.add(new PatchByteSnapshot(patch, data.getMask(patch.offset()),
          planeValue(packedPlanes, 0), planeValue(packedPlanes, 1),
          planeValue(packedPlanes, 2), planeValue(packedPlanes, 3)));
    }

    return new PendingPatch(currentRevision, data.getInfo().getStartAddress(),
        List.copyOf(snapshots), Instant.now().plus(PATCH_LIFETIME));
  }

  private String formatProposal(final PendingPatch proposal) {
    final StringBuilder output = new StringBuilder();
    output.append("documentRevision=").append(proposal.revision()).append('\n');
    output.append("Changes are block offsets; addresses are logical only, not bank mappings.\n");

    for (final PatchByteSnapshot snapshot : proposal.patches()) {
      final ZXPolyPatch patch = snapshot.patch();
      final long address = (long) proposal.startAddress() + patch.offset();
      output.append("offset=").append(formatOffset(patch.offset()))
          .append(" address=")
          .append(formatLogicalAddress(address))
          .append(" mask=").append(formatByte(snapshot.mask())).append("->")
          .append(formatByte(patch.mask()))
          .append(" cpu0=").append(formatByte(snapshot.cpu0())).append("->")
          .append(formatByte(patch.cpu0()))
          .append(" cpu1=").append(formatByte(snapshot.cpu1())).append("->")
          .append(formatByte(patch.cpu1()))
          .append(" cpu2=").append(formatByte(snapshot.cpu2())).append("->")
          .append(formatByte(patch.cpu2()))
          .append(" cpu3=").append(formatByte(snapshot.cpu3())).append("->")
          .append(formatByte(patch.cpu3()))
          .append('\n');
    }

    return output.toString();
  }

  private List<ZXPolyPatch> parsePatches(final Object value) {
    if (!(value instanceof List<?> patchList)) {
      throw new IllegalArgumentException("patches must be an array");
    }

    return patchList.stream()
        .map(entry -> {
          if (!(entry instanceof Map<?, ?> patch)) {
            throw new IllegalArgumentException("Every patch entry must be an object");
          }
          return new ZXPolyPatch(
              this.requireInteger(patch, "offset"),
              this.requireInteger(patch, "mask"),
              this.requireInteger(patch, "cpu0"),
              this.requireInteger(patch, "cpu1"),
              this.requireInteger(patch, "cpu2"),
              this.requireInteger(patch, "cpu3"));
        })
        .toList();
  }

  private Map<String, Object> arguments(final McpToolCall request) {
    return request.arguments() == null ? Map.of() : request.arguments();
  }

  private int requireInteger(final Map<?, ?> arguments, final String name) {
    final Object value = arguments.get(name);
    if (!(value instanceof Number number)) {
      throw new IllegalArgumentException(name + " must be an integer");
    }

    final double numericValue = number.doubleValue();
    if (!Double.isFinite(numericValue) || numericValue != Math.rint(numericValue)
        || numericValue < Integer.MIN_VALUE || numericValue > Integer.MAX_VALUE) {
      throw new IllegalArgumentException(name + " must be an integer");
    }

    return (int) numericValue;
  }

  private String requireString(final Map<?, ?> arguments, final String name) {
    final Object value = arguments.get(name);
    if (!(value instanceof String text) || text.isBlank()) {
      throw new IllegalArgumentException(name + " must be a non-empty string");
    }
    return text;
  }

  private String requireStringOrEmpty(final Map<?, ?> arguments, final String name) {
    final Object value = arguments.get(name);
    if (!(value instanceof String text)) {
      throw new IllegalArgumentException(name + " must be a string");
    }
    return text;
  }

  private Path requirePath(final Map<?, ?> arguments, final String name) {
    final String value = this.requireString(arguments, name);
    try {
      return Path.of(value).toAbsolutePath().normalize();
    } catch (final RuntimeException ex) {
      throw new IllegalArgumentException(name + " must be a valid file path", ex);
    }
  }

  private Integer optionalInteger(final Map<?, ?> arguments, final String name) {
    return arguments.containsKey(name) ? this.requireInteger(arguments, name) : null;
  }

  private Boolean optionalBooleanValue(final Map<?, ?> arguments, final String name) {
    if (!arguments.containsKey(name)) {
      return null;
    }
    final Object value = arguments.get(name);
    if (!(value instanceof Boolean flag)) {
      throw new IllegalArgumentException(name + " must be a boolean");
    }
    return flag;
  }

  private boolean optionalBoolean(final Map<?, ?> arguments, final String name,
                                  final boolean defaultValue) {
    final Boolean value = this.optionalBooleanValue(arguments, name);
    return value == null ? defaultValue : value;
  }

  private String optionalString(final Map<?, ?> arguments, final String name) {
    return arguments.containsKey(name) ? this.requireString(arguments, name) : null;
  }

  private ZXPolyData requireData() {
    final ZXPolyData data = this.frame.getMcpEditor().getProcessingData();
    if (data == null) {
      throw new IllegalStateException("Open a snapshot or sprite-corrector document first");
    }
    return data;
  }

  private <T> T callOnEdt(final Supplier<T> operation) {
    if (SwingUtilities.isEventDispatchThread()) {
      return operation.get();
    }

    final FutureTask<T> task = new FutureTask<>(operation::get);
    try {
      SwingUtilities.invokeAndWait(task);
      return task.get();
    } catch (final InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Interrupted while accessing the editor", ex);
    } catch (final InvocationTargetException ex) {
      throw new IllegalStateException("Unable to access the editor", ex.getCause());
    } catch (final ExecutionException ex) {
      final Throwable cause = ex.getCause();
      if (cause instanceof RuntimeException runtimeException) {
        throw runtimeException;
      }
      throw new IllegalStateException("Editor operation failed", cause);
    }
  }

  @FunctionalInterface
  private interface TemporaryFileWriter {

    void write(Path path);
  }

  private record PatchByteSnapshot(ZXPolyPatch patch, int mask, int cpu0, int cpu1, int cpu2,
                                   int cpu3) {
  }

  private record PendingPatch(String revision, int startAddress,
                              List<PatchByteSnapshot> patches, Instant expiresAt) {
  }

  private record ScriptImage(BufferedImage image, String revision,
                             Map<String, Object> viewSettings) {
  }
}
