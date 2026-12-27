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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.StringReader;
import java.io.StringWriter;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.junit.Test;

public class McpStdioServerTest {

  @Test
  public void initializesListsToolsAndReturnsTextAndImageContent() throws Exception {
    final McpTool tool = new McpTool("draw", "Render a pixel", Map.of(
        "type", "object", "properties", Map.of("color", Map.of("type", "string"))),
        call -> new McpToolResult(List.of(
            McpToolContent.text("painted " + call.arguments().get("color")),
            McpToolContent.image("cG5n", "image/png")), false));
    try (final McpStdioServer server = new McpStdioServer("sprite-corrector", "1.0",
        List.of(tool))) {
      final StringWriter output = new StringWriter();
      server.serve(new StringReader(
              "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":"
                  + "{\"protocolVersion\":\"2024-11-05\",\"clientInfo\":{\"name\":\"test\","
                  + "\"version\":\"1\"},\"capabilities\":{}}}\n"
                  + "{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}\n"
                  + "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/list\"}\n"
                  + "{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"tools/call\",\"params\":"
                  + "{\"name\":\"draw\",\"arguments\":{\"color\":\"green\"}}}\n"),
          output);

      final String[] responses = output.toString().strip().split("\\R");
      assertEquals(3, responses.length);
      final JsonObject initialize = JsonParser.parseString(responses[0]).getAsJsonObject();
      assertEquals(McpStdioServer.PROTOCOL_VERSION,
          initialize.getAsJsonObject("result").get("protocolVersion").getAsString());
      assertEquals("sprite-corrector", initialize.getAsJsonObject("result")
          .getAsJsonObject("serverInfo").get("name").getAsString());

      final JsonObject list = JsonParser.parseString(responses[1]).getAsJsonObject();
      assertEquals("draw", list.getAsJsonObject("result").getAsJsonArray("tools")
          .get(0).getAsJsonObject().get("name").getAsString());

      final JsonObject call = JsonParser.parseString(responses[2]).getAsJsonObject();
      final JsonArray content = call.getAsJsonObject("result").getAsJsonArray("content");
      assertEquals("painted green", content.get(0).getAsJsonObject().get("text").getAsString());
      assertEquals("cG5n", content.get(1).getAsJsonObject().get("data").getAsString());
      assertEquals("image/png",
          content.get(1).getAsJsonObject().get("mimeType").getAsString());
      assertFalse(call.getAsJsonObject("result").get("isError").getAsBoolean());
    }
  }

  @Test
  public void reportsMalformedRequestsUnknownToolsAndToolFailures() throws Exception {
    final McpTool tool = new McpTool("fail", "Fail the request", Map.of("type", "object"),
        _ -> {
          throw new IllegalStateException("expected failure");
        });
    try (final McpStdioServer server = new McpStdioServer("sprite-corrector", "1.0",
        List.of(tool))) {
      final StringWriter output = new StringWriter();
      this.serveWithoutHandlerWarning(server, "not-json\n"
          + "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/call\","
          + "\"params\":{\"name\":\"missing\"}}\n"
          + "{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"tools/call\","
          + "\"params\":{\"name\":\"fail\"}}\n", output);

      final String[] responses = output.toString().strip().split("\\R");
      assertEquals(3, responses.length);
      assertEquals(-32700, JsonParser.parseString(responses[0]).getAsJsonObject()
          .getAsJsonObject("error").get("code").getAsInt());
      assertEquals(-32602, JsonParser.parseString(responses[1]).getAsJsonObject()
          .getAsJsonObject("error").get("code").getAsInt());
      final JsonObject failedCall = JsonParser.parseString(responses[2]).getAsJsonObject();
      assertTrue(failedCall.getAsJsonObject("result").get("isError").getAsBoolean());
      assertEquals("expected failure", failedCall.getAsJsonObject("result")
          .getAsJsonArray("content").get(0).getAsJsonObject().get("text").getAsString());
    }
  }

  private void serveWithoutHandlerWarning(
      final McpStdioServer server,
      final String requests,
      final StringWriter output
  ) throws Exception {
    final Logger logger = Logger.getLogger(McpStdioServer.class.getName());
    final Level previous = logger.getLevel();
    logger.setLevel(Level.OFF);
    try {
      server.serve(new StringReader(requests), output);
    } finally {
      logger.setLevel(previous);
    }
  }
}
