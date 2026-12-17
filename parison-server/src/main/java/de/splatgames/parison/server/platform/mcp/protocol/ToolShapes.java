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

import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.server.platform.mcp.tool.EditCount;
import de.splatgames.parison.server.platform.mcp.tool.FormatCharacters;
import de.splatgames.parison.server.platform.mcp.tool.RegisteredTool;
import de.splatgames.parison.server.platform.mcp.tool.ToolOutcome;
import io.modelcontextprotocol.modern.McpSchema;
import io.modelcontextprotocol.spec.McpSchema.TextContent;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * Writes Parison's tools and tool results in the shapes of both protocol generations.
 *
 * <h2>Annotations</h2>
 * Every tool carries its title and the hints clients use to decide whether to ask the person before a call. They are
 * derived from the tool's declared intent, never set by hand, so they are truthful:
 * <ul>
 *   <li>a reading tool is {@code readOnlyHint: true};</li>
 *   <li>an adding tool is {@code readOnlyHint: false, destructiveHint: false}: it only creates;</li>
 *   <li>a changing or deleting tool is {@code readOnlyHint: false, destructiveHint: true};</li>
 *   <li>{@code idempotentHint} is the tool's own declaration, and {@code openWorldHint} is always {@code false}:
 *       Parison's tools touch only the project's own data.</li>
 * </ul>
 *
 * <h2>Results</h2>
 * A structured result goes into {@code structuredContent} unchanged and, for clients that read only text, into a
 * text block as JSON in which invisible format characters are escaped; such a result also carries
 * {@value #FORMAT_FLAG} {@code true} in its {@code _meta}. A call that stored or suggested edits gets a second text
 * block saying how many, so the model knows whether its changes wait for review. Clients that pass only
 * {@code structuredContent} to the model, as Claude Code does, would never see that block, so a structured object
 * result of such a call also carries it as the property {@value #OUTCOME}: {@code stored} and {@code suggested}
 * count the edits, {@code summary} is the same sentence. A writing tool's published output schema declares the
 * property, unless the module's own schema already uses the name, in which case the property is left out of the
 * result as well. A failure is a result with {@code isError: true} and the dispatcher's sentence.
 *
 * <p>Thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ToolShapes {

    /**
     * The {@code _meta} key that flags a result holding invisible format characters.
     */
    @NotNull
    public static final String FORMAT_FLAG = "de.splatgames.parison/formatCharacters";

    /**
     * The property of a structured result that says what became of the call's edits in Parison.
     */
    @NotNull
    public static final String OUTCOME = "inParison";

    /**
     * Creates the converter.
     */
    public ToolShapes() {
    }

    /**
     * Writes a tool for the modern generation.
     *
     * @param tool the tool
     * @return the SDK's tool
     */
    @NotNull
    public McpSchema.Tool modern(@NotNull final RegisteredTool tool) {
        final McpSchema.ToolAnnotations annotations = McpSchema.ToolAnnotations.builder()
                .title(tool.title())
                .readOnlyHint(tool.intent() == ToolIntent.READ)
                .destructiveHint(destructive(tool.intent()))
                .idempotentHint(tool.idempotent())
                .openWorldHint(false)
                .build();
        return new McpSchema.Tool(tool.name(), tool.title(), tool.description(), map(tool.inputSchema()),
                outputSchema(tool), annotations, null, null);
    }

    /**
     * Writes a tool for the legacy generation.
     *
     * @param tool the tool
     * @return the SDK's tool
     */
    @NotNull
    public io.modelcontextprotocol.spec.McpSchema.Tool legacy(@NotNull final RegisteredTool tool) {
        final io.modelcontextprotocol.spec.McpSchema.ToolAnnotations annotations =
                new io.modelcontextprotocol.spec.McpSchema.ToolAnnotations(tool.title(),
                        tool.intent() == ToolIntent.READ, destructive(tool.intent()), tool.idempotent(), false,
                        null);
        return new io.modelcontextprotocol.spec.McpSchema.Tool(tool.name(), tool.title(), tool.description(),
                map(tool.inputSchema()), outputSchema(tool), annotations, null, null);
    }

    /**
     * Writes a tool result for the modern generation.
     *
     * @param outcome the dispatcher's outcome
     * @return the SDK's result
     */
    @NotNull
    public McpSchema.CallToolResult modern(@NotNull final ToolOutcome outcome) {
        final List<McpSchema.Content> content = new ArrayList<>();
        for (final String text : texts(outcome)) {
            content.add(McpSchema.TextContent.builder(text).build());
        }
        final McpSchema.CallToolResult.Builder result = McpSchema.CallToolResult.builder().content(content)
                .isError(outcome.error());
        if (outcome.structured() != null) {
            result.structuredContent(structured(outcome));
        }
        final Map<String, Object> meta = meta(outcome);
        if (meta != null) {
            result.meta(meta);
        }
        return result.build();
    }

    /**
     * Writes a tool result for the legacy generation.
     *
     * @param outcome the dispatcher's outcome
     * @return the SDK's result
     */
    @NotNull
    public io.modelcontextprotocol.spec.McpSchema.CallToolResult legacy(@NotNull final ToolOutcome outcome) {
        final List<io.modelcontextprotocol.spec.McpSchema.Content> content = new ArrayList<>();
        for (final String text : texts(outcome)) {
            content.add(new TextContent(null, text, null));
        }
        return new io.modelcontextprotocol.spec.McpSchema.CallToolResult(content, outcome.error(),
                outcome.structured() == null ? null : structured(outcome), meta(outcome));
    }

    /**
     * Returns the text blocks of a result.
     *
     * @param outcome the outcome
     * @return the dispatcher's text, and a summary of stored and suggested edits if there were any
     */
    @NotNull
    static List<String> texts(@NotNull final ToolOutcome outcome) {
        final List<String> texts = new ArrayList<>(List.of(outcome.text()));
        final EditCount edits = outcome.edits();
        if (!outcome.error() && edits.stored() + edits.suggested() > 0) {
            texts.add(summary(edits));
        }
        return texts;
    }

    /**
     * Summarizes what became of a successful call's edits.
     *
     * @param edits the counts
     * @return the sentence
     */
    @NotNull
    static String summary(@NotNull final EditCount edits) {
        final StringBuilder sentence = new StringBuilder();
        if (edits.stored() > 0) {
            sentence.append("Stored ").append(edits.stored()).append(edits.stored() == 1 ? " change." : " changes.");
        }
        if (edits.suggested() > 0) {
            sentence.append(sentence.isEmpty() ? "" : " ").append(edits.suggested())
                    .append(edits.suggested() == 1 ? " change waits" : " changes wait")
                    .append(" for review as suggestions in Parison; they are not part of the documents until "
                            + "someone accepts them.");
        }
        return sentence.toString();
    }

    /**
     * Returns the {@code _meta} of a result.
     *
     * @param outcome the outcome
     * @return the flag of invisible format characters, or {@code null} if the result holds none
     */
    @Nullable
    private static Map<String, Object> meta(@NotNull final ToolOutcome outcome) {
        return outcome.structured() != null && FormatCharacters.in(outcome.structured())
                ? Map.of(FORMAT_FLAG, true) : null;
    }

    /**
     * Returns a tool's published output schema: the module's own, with the {@value #OUTCOME} property declared for a
     * writing tool whose schema describes an object and does not use the name itself.
     *
     * @param tool the tool
     * @return the schema, or {@code null} if the tool declares none
     */
    @Nullable
    static Map<String, Object> outputSchema(@NotNull final RegisteredTool tool) {
        if (tool.outputSchema() == null) {
            return null;
        }
        final Map<String, Object> schema = map(tool.outputSchema());
        if (tool.intent() == ToolIntent.READ || !(schema.get("properties") instanceof final Map<?, ?> declared)
                || declared.containsKey(OUTCOME)) {
            return schema;
        }
        final Map<String, Object> properties = new LinkedHashMap<>();
        declared.forEach((name, property) -> properties.put(String.valueOf(name), property));
        final Map<String, Object> count = Map.of("type", "integer", "minimum", 0);
        final Map<String, Object> outcome = new LinkedHashMap<>();
        outcome.put("type", "object");
        outcome.put("description", "Added by Parison to a call that stored or suggested changes: how many it stored, "
                + "how many wait for review as suggestions, and the same as a sentence. Absent when the call "
                + "changed nothing.");
        outcome.put("properties", Map.of("stored", count, "suggested", count, "summary", Map.of("type", "string")));
        outcome.put("required", List.of("stored", "suggested", "summary"));
        properties.put(OUTCOME, outcome);
        schema.put("properties", properties);
        return schema;
    }

    /**
     * Returns a result's structured content: the tool's own, with the {@value #OUTCOME} property added when the call
     * stored or suggested edits and the result is an object that does not use the name itself.
     *
     * @param outcome the outcome, with a structured result
     * @return the plain structured content
     */
    @Nullable
    static Object structured(@NotNull final ToolOutcome outcome) {
        final Object plain = value(Objects.requireNonNull(outcome.structured(), "structured"));
        final EditCount edits = outcome.edits();
        if (outcome.error() || edits.stored() + edits.suggested() == 0
                || !(plain instanceof final Map<?, ?> object) || object.containsKey(OUTCOME)) {
            return plain;
        }
        final Map<String, Object> result = new LinkedHashMap<>();
        object.forEach((name, property) -> result.put(String.valueOf(name), property));
        final Map<String, Object> said = new LinkedHashMap<>();
        said.put("stored", edits.stored());
        said.put("suggested", edits.suggested());
        said.put("summary", summary(edits));
        result.put(OUTCOME, said);
        return result;
    }

    /**
     * Tells whether a tool of an intent may replace or remove what someone wrote.
     *
     * @param intent the intent
     * @return {@code null} for a reading tool, where the hint has no meaning; else whether it changes or deletes
     */
    @Nullable
    private static Boolean destructive(@NotNull final ToolIntent intent) {
        return intent == ToolIntent.READ ? null : intent != ToolIntent.ADD;
    }

    /**
     * Converts a JSON object to a map.
     *
     * @param node the object
     * @return the map
     */
    @NotNull
    private static Map<String, Object> map(@NotNull final JsonNode node) {
        return PlainJson.object(node);
    }

    /**
     * Converts any JSON value to plain Java values.
     *
     * @param node the value
     * @return maps, lists, strings, numbers, booleans or {@code null}
     */
    @Nullable
    private static Object value(@NotNull final JsonNode node) {
        return PlainJson.value(node);
    }
}
