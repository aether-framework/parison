/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package de.splatgames.parison.server.platform.mcp.protocol;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.server.platform.mcp.tool.EditCount;
import de.splatgames.parison.server.platform.mcp.tool.RegisteredTool;
import de.splatgames.parison.server.platform.mcp.tool.ToolOutcome;
import io.modelcontextprotocol.modern.McpSchema;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests that what became of a call's edits reaches clients that read only {@code structuredContent}.
 *
 * <p>Claude Code passes a tool's structured result to the model and drops its text blocks, so a module result such as
 * {@code {"proposed": 4}} alone let the model tell the person that stored changes wait for review, and that waiting
 * suggestions were stored. The outcome therefore travels in the structured result too.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ToolShapesTest {

    /**
     * Builds the JSON of the tests.
     */
    @NotNull
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * The module output schema of the tests, an object with one property.
     */
    @NotNull
    private static final String SCHEMA = "{\"type\":\"object\",\"properties\":{\"proposed\":{\"type\":\"integer\"}},"
            + "\"required\":[\"proposed\"]}";

    @Test
    @DisplayName("a call that stored and suggested edits says so in its structured result, not only in a text block")
    @SuppressWarnings("unchecked")
    void outcomeInStructuredResult() {
        final ToolOutcome outcome = new ToolOutcome(false, tree("{\"proposed\":5}"), "{\"proposed\":5}",
                new EditCount(3, 2, 0));
        final McpSchema.CallToolResult result = new ToolShapes().modern(outcome);
        final Map<String, Object> structured = (Map<String, Object>) result.structuredContent();
        assertThat(structured).containsEntry("proposed", 5);
        assertThat((Map<String, Object>) structured.get(ToolShapes.OUTCOME)).containsEntry("stored", 3)
                .containsEntry("suggested", 2)
                .containsEntry("summary", ToolShapes.summary(new EditCount(3, 2, 0)));
        assertThat(result.content()).hasSize(2);

        final Map<String, Object> legacy = (Map<String, Object>) new ToolShapes().legacy(outcome).structuredContent();
        assertThat(legacy).containsKey(ToolShapes.OUTCOME);
    }

    @Test
    @DisplayName("a call without edits, a failure, a module's own property of that name and a list stay untouched")
    void untouchedWithoutEdits() {
        assertThat(ToolShapes.structured(new ToolOutcome(false, tree("{\"proposed\":0}"), "x", EditCount.NONE)))
                .isEqualTo(Map.of("proposed", 0));
        assertThat(ToolShapes.structured(new ToolOutcome(false, tree("{\"inParison\":\"mine\"}"), "x",
                new EditCount(1, 0, 0)))).isEqualTo(Map.of("inParison", "mine"));
        assertThat(ToolShapes.structured(new ToolOutcome(false, tree("[1,2]"), "x", new EditCount(1, 0, 0))))
                .isEqualTo(java.util.List.of(1, 2));
    }

    @Test
    @DisplayName("a writing tool's output schema declares the property; a reading tool's stays the module's own")
    @SuppressWarnings("unchecked")
    void schemaDeclaresOutcome() {
        final Map<String, Object> writing = ToolShapes.outputSchema(tool(ToolIntent.CHANGE));
        assertThat((Map<String, Object>) writing.get("properties")).containsKeys("proposed", ToolShapes.OUTCOME);
        assertThat(writing.get("required")).isEqualTo(java.util.List.of("proposed"));

        final Map<String, Object> reading = ToolShapes.outputSchema(tool(ToolIntent.READ));
        assertThat((Map<String, Object>) reading.get("properties")).containsOnlyKeys("proposed");
        assertThat(new ToolShapes().modern(tool(ToolIntent.ADD)).outputSchema().get("properties"))
                .isInstanceOfSatisfying(Map.class, properties -> assertThat(properties).containsKey(
                        ToolShapes.OUTCOME));
    }

    /**
     * Reads JSON text.
     *
     * @param json the text
     * @return the tree
     */
    @NotNull
    private static JsonNode tree(@NotNull final String json) {
        return JSON.readTree(json);
    }

    /**
     * Returns a tool of the test schema.
     *
     * @param intent what the tool does
     * @return the tool
     */
    @NotNull
    private static RegisteredTool tool(@NotNull final ToolIntent intent) {
        return new RegisteredTool("strings_change", "Change strings", "Changes strings.",
                tree("{\"type\":\"object\"}"), tree(SCHEMA), intent, false, "acme.strings");
    }
}
