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

package com.igormaznitsa.zxpspritecorrector.mcp;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.Strictness;
import com.google.gson.reflect.TypeToken;
import com.google.gson.stream.JsonReader;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.StringReader;
import java.io.Writer;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class McpStdioServer implements AutoCloseable {

  public static final String PROTOCOL_VERSION = "2024-11-05";
  private static final Logger LOGGER = Logger.getLogger(McpStdioServer.class.getName());
  private static final int MAX_MESSAGE_CHARS = 16 * 1024 * 1024;
  private static final int JSON_RPC_PARSE_ERROR = -32700;
  private static final int JSON_RPC_INVALID_REQUEST = -32600;
  private static final int JSON_RPC_METHOD_NOT_FOUND = -32601;
  private static final int JSON_RPC_INVALID_PARAMS = -32602;
  private static final Type ARGUMENTS_TYPE = new TypeToken<Map<String, Object>>() {
  }.getType();
  private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

  private final String serverName;
  private final String serverVersion;
  private final Map<String, McpTool> tools;
  private final AtomicBoolean closed = new AtomicBoolean();
  private Thread worker;

  public McpStdioServer(final String serverName, final String serverVersion,
                        final List<McpTool> tools) {
    this.serverName = Objects.requireNonNull(serverName);
    this.serverVersion = Objects.requireNonNull(serverVersion);
    final Map<String, McpTool> toolsByName = new LinkedHashMap<>();
    for (final McpTool tool : tools) {
      if (toolsByName.putIfAbsent(tool.name(), tool) != null) {
        throw new IllegalArgumentException("Duplicate MCP tool name: " + tool.name());
      }
    }
    this.tools = Collections.unmodifiableMap(new LinkedHashMap<>(toolsByName));
  }

  public synchronized void start() {
    if (this.worker != null) {
      throw new IllegalStateException("MCP stdio server has already been started");
    }
    this.worker = new Thread(() -> {
      try {
        this.serve(new InputStreamReader(System.in, StandardCharsets.UTF_8),
            new OutputStreamWriter(System.out, StandardCharsets.UTF_8));
      } catch (final IOException ex) {
        if (!this.closed.get()) {
          LOGGER.log(Level.SEVERE, "MCP stdio transport failed", ex);
        }
      } finally {
        this.closed.set(true);
      }
    }, "sprite-corrector-mcp-stdio");
    this.worker.setDaemon(true);
    this.worker.start();
  }

  void serve(final Reader input, final Writer output) throws IOException {
    final BufferedReader reader = input instanceof BufferedReader bufferedReader
        ? bufferedReader : new BufferedReader(input);
    final BufferedWriter writer = output instanceof BufferedWriter bufferedWriter
        ? bufferedWriter : new BufferedWriter(output);
    String line;
    while (!this.closed.get() && (line = this.readMessage(reader)) != null) {
      final JsonObject request;
      try {
        final JsonReader jsonReader = new JsonReader(new StringReader(line));
        jsonReader.setStrictness(Strictness.STRICT);
        final JsonElement parsed = GSON.fromJson(jsonReader, JsonElement.class);
        if (parsed == null || !parsed.isJsonObject()) {
          this.writeError(writer, JsonNull.INSTANCE, JSON_RPC_INVALID_REQUEST,
              "Invalid JSON-RPC request");
          continue;
        }
        request = parsed.getAsJsonObject();
      } catch (final JsonParseException ex) {
        this.writeError(writer, JsonNull.INSTANCE, JSON_RPC_PARSE_ERROR, "Parse error");
        continue;
      }
      this.processRequest(request, writer);
    }
  }

  @Override
  public void close() {
    this.closed.set(true);
    final Thread activeWorker = this.worker;
    if (activeWorker != null) {
      activeWorker.interrupt();
    }
  }

  private String readMessage(final BufferedReader reader) throws IOException {
    final StringBuilder message = new StringBuilder();
    while (true) {
      final int nextCharacter = reader.read();
      if (nextCharacter < 0) {
        return message.isEmpty() ? null : message.toString();
      }
      if (nextCharacter == '\n') {
        if (!message.isEmpty() && message.charAt(message.length() - 1) == '\r') {
          message.deleteCharAt(message.length() - 1);
        }
        return message.toString();
      }
      if (message.length() >= MAX_MESSAGE_CHARS) {
        throw new IOException("MCP message exceeds the maximum length");
      }
      message.append((char) nextCharacter);
    }
  }

  private void processRequest(final JsonObject request, final BufferedWriter writer)
      throws IOException {
    final JsonElement id = request.get("id");
    final boolean notification = id == null;
    if (!"2.0".equals(this.stringValue(request.get("jsonrpc")))
        || !request.has("method") || !request.get("method").isJsonPrimitive()
        || !request.get("method").getAsJsonPrimitive().isString()) {
      if (!notification) {
        this.writeError(writer, id, JSON_RPC_INVALID_REQUEST, "Invalid JSON-RPC request");
      }
      return;
    }

    final String method = request.get("method").getAsString();
    final JsonObject params = this.objectValue(request.get("params"));
    switch (method) {
      case "initialize" -> this.initialize(id, params, writer);
      case "notifications/initialized" -> {
      }
      case "ping" -> this.writeResult(writer, id, new JsonObject());
      case "tools/list" -> this.listTools(id, writer);
      case "tools/call" -> this.callTool(id, params, writer);
      default -> {
        if (!notification) {
          this.writeError(writer, id, JSON_RPC_METHOD_NOT_FOUND,
              "Method not found: " + method);
        }
      }
    }
  }

  private void initialize(final JsonElement id, final JsonObject params,
                          final BufferedWriter writer) throws IOException {
    if (id == null) {
      return;
    }
    if (params.isEmpty()) {
      this.writeError(writer, id, JSON_RPC_INVALID_PARAMS,
          "initialize requires protocolVersion and clientInfo");
      return;
    }
    final String requestedVersion = this.stringValue(params.get("protocolVersion"));
    if (requestedVersion == null || !params.has("clientInfo")
        || !params.get("clientInfo").isJsonObject()) {
      this.writeError(writer, id, JSON_RPC_INVALID_PARAMS,
          "initialize requires protocolVersion and clientInfo");
      return;
    }
    final JsonObject result = new JsonObject();
    result.addProperty("protocolVersion", PROTOCOL_VERSION);
    final JsonObject capabilities = new JsonObject();
    capabilities.add("tools", new JsonObject());
    result.add("capabilities", capabilities);
    final JsonObject serverInfo = new JsonObject();
    serverInfo.addProperty("name", this.serverName);
    serverInfo.addProperty("version", this.serverVersion);
    result.add("serverInfo", serverInfo);
    this.writeResult(writer, id, result);
  }

  private void listTools(final JsonElement id, final BufferedWriter writer) throws IOException {
    if (id == null) {
      return;
    }
    final JsonArray listedTools = new JsonArray();
    for (final McpTool tool : this.tools.values()) {
      final JsonObject item = new JsonObject();
      item.addProperty("name", tool.name());
      item.addProperty("description", tool.description());
      item.add("inputSchema", GSON.toJsonTree(tool.inputSchema()));
      listedTools.add(item);
    }
    final JsonObject result = new JsonObject();
    result.add("tools", listedTools);
    this.writeResult(writer, id, result);
  }

  private void callTool(final JsonElement id, final JsonObject params,
                        final BufferedWriter writer) throws IOException {
    if (id == null) {
      return;
    }
    final String name = this.stringValue(params.get("name"));
    if (name == null) {
      this.writeError(writer, id, JSON_RPC_INVALID_PARAMS, "tools/call requires a tool name");
      return;
    }
    final McpTool tool = this.tools.get(name);
    if (tool == null) {
      this.writeError(writer, id, JSON_RPC_INVALID_PARAMS, "Unknown MCP tool: " + name);
      return;
    }
    final JsonElement argumentsElement = params.get("arguments");
    if (argumentsElement != null && !argumentsElement.isJsonObject()) {
      this.writeError(writer, id, JSON_RPC_INVALID_PARAMS,
          "Tool arguments must be a JSON object");
      return;
    }
    final Map<String, Object> arguments = argumentsElement == null
        ? Map.of() : GSON.fromJson(argumentsElement, ARGUMENTS_TYPE);
    final McpToolResult toolResult;
    try {
      toolResult = tool.handler().apply(new McpToolCall(name, arguments));
    } catch (final RuntimeException ex) {
      LOGGER.log(Level.WARNING, "MCP tool handler failed: " + name, ex);
      this.writeResult(writer, id, this.toolError(
          ex.getMessage() == null ? "MCP tool request failed" : ex.getMessage()));
      return;
    }
    this.writeToolResult(writer, id, toolResult);
  }

  private JsonObject toolError(final String message) {
    final JsonObject result = new JsonObject();
    final JsonArray content = new JsonArray();
    final JsonObject text = new JsonObject();
    text.addProperty("type", "text");
    text.addProperty("text", message);
    content.add(text);
    result.add("content", content);
    result.addProperty("isError", true);
    return result;
  }

  private void writeToolResult(final BufferedWriter writer, final JsonElement id,
                               final McpToolResult toolResult) throws IOException {
    final JsonObject result = new JsonObject();
    final JsonArray content = new JsonArray();
    toolResult.content().stream()
        .map(McpToolContent::asMap)
        .map(GSON::toJsonTree)
        .forEach(content::add);
    result.add("content", content);
    result.addProperty("isError", toolResult.isError());
    this.writeResult(writer, id, result);
  }

  private void writeResult(final BufferedWriter writer, final JsonElement id,
                           final JsonObject result) throws IOException {
    final JsonObject response = new JsonObject();
    response.addProperty("jsonrpc", "2.0");
    response.add("id", id.deepCopy());
    response.add("result", result);
    this.writeResponse(writer, response);
  }

  private void writeError(final BufferedWriter writer, final JsonElement id,
                          final int code, final String message) throws IOException {
    final JsonObject response = new JsonObject();
    response.addProperty("jsonrpc", "2.0");
    response.add("id", id.deepCopy());
    final JsonObject error = new JsonObject();
    error.addProperty("code", code);
    error.addProperty("message", message);
    response.add("error", error);
    this.writeResponse(writer, response);
  }

  private void writeResponse(final BufferedWriter writer, final JsonObject response)
      throws IOException {
    writer.write(GSON.toJson(response));
    writer.newLine();
    writer.flush();
  }

  private JsonObject objectValue(final JsonElement element) {
    return element != null && element.isJsonObject() ? element.getAsJsonObject()
        : new JsonObject();
  }

  private String stringValue(final JsonElement element) {
    return element != null && element.isJsonPrimitive()
        && element.getAsJsonPrimitive().isString() ? element.getAsString() : null;
  }

}
