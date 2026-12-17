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

package de.splatgames.parison.server.platform.mcp.core.document;

import de.splatgames.parison.module.api.parts.grid.Grid;
import de.splatgames.parison.module.api.parts.grid.GridChunk;
import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.server.common.actor.ActingAs;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.content.document.service.parts.PartedDocument;
import de.splatgames.parison.server.platform.mcp.core.CoreContext;
import de.splatgames.parison.server.platform.mcp.core.Schemas;
import de.splatgames.parison.server.platform.mcp.tool.ProjectReach;
import de.splatgames.parison.server.platform.mcp.tool.RegisteredTool;
import de.splatgames.parison.server.platform.mcp.tool.ToolOutcome;
import de.splatgames.parison.server.platform.mcp.tool.core.CoreTool;
import de.splatgames.parison.server.platform.mcp.tool.core.CoreToolCall;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * The core tool {@code document_parts_read}: the parts of a document stored in parts, such as the chunks and objects
 * of a map, by their keys, by a region of a grid layer, or as a page of the part index.
 *
 * <ul>
 *   <li>With {@code keys}, the parts named, at most {@value #MAX_KEYS}.</li>
 *   <li>With {@code kind}, {@code layer} and {@code region}, the chunks of that grid layer the region in cells
 *       touches, at most {@value #MAX_CHUNKS}; a chunk is {@value GridChunk#SIZE} by {@value GridChunk#SIZE}
 *       cells.</li>
 *   <li>With neither, a page of the part index without content, {@value #INDEX_PAGE} keys at a time, continued with
 *       {@code after}.</li>
 * </ul>
 * Reads are the agent's own, as every read of a document; parts that do not exist are named as absent, and parts
 * beyond what one answer holds as omitted, to be read next. The parts' revisions are the bases of later changes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class DocumentPartsReadTool implements CoreTool {

    /**
     * The tool's name.
     */
    @NotNull
    public static final String NAME = "document_parts_read";

    /**
     * The most keys one call names.
     */
    public static final int MAX_KEYS = 64;

    /**
     * The most chunks one region reads.
     */
    public static final int MAX_CHUNKS = 64;

    /**
     * The keys one page of the index holds.
     */
    public static final int INDEX_PAGE = 500;

    /**
     * The most characters of part content one answer holds, about 25,000 tokens.
     */
    public static final int MAX_CHARACTERS = 100_000;

    /**
     * The tool as agents see it.
     */
    @NotNull
    private final RegisteredTool tool = new RegisteredTool(NAME, "Read document parts",
            "Reads the parts of a document stored in parts, such as a map's chunks and object buckets: by their "
                    + "keys, by a region of one grid layer, or, with neither, a page of the keys that exist. "
                    + "Chunk keys read <kind>/<layer>/<chunkX>,<chunkY>; a chunk holds 32 by 32 cells.",
            Schemas.object().project()
                    .string("document", "The document's id, as documents_read lists it.", true, 64)
                    .strings("keys", "The keys of the parts to read.", false, MAX_KEYS, 128)
                    .string("kind", "With region: the grid kind, such as tiles.", false, 64)
                    .string("layer", "With region: the layer id.", false, 64)
                    .nested("region", "A rectangle in cells whose chunks to read.", false, Schemas.object()
                            .integer("x", "The left cell.", true, -Grid.MAX_COORDINATE, Grid.MAX_COORDINATE)
                            .integer("y", "The top cell.", true, -Grid.MAX_COORDINATE, Grid.MAX_COORDINATE)
                            .integer("width", "The width in cells.", true, 1, 8192)
                            .integer("height", "The height in cells.", true, 1, 8192))
                    .string("after", "Without keys and region: the last key of the previous index page.", false, 128)
                    .build(), null, ToolIntent.READ, true, null);

    /**
     * What every core tool needs.
     */
    @NotNull
    private final CoreContext context;

    /**
     * Reads parts as the agent.
     */
    @NotNull
    private final DocumentService documents;

    /**
     * Creates the tool.
     *
     * @param context   what every core tool needs
     * @param documents reads parts as the agent
     * @throws NullPointerException if an argument is {@code null}
     */
    public DocumentPartsReadTool(@NotNull final CoreContext context, @NotNull final DocumentService documents) {
        this.context = Objects.requireNonNull(context, "context");
        this.documents = Objects.requireNonNull(documents, "documents");
    }

    /**
     * Returns the tool as agents see it.
     *
     * @return the tool
     */
    @NotNull
    @Override
    public RegisteredTool registered() {
        return this.tool;
    }

    /**
     * Reads parts or a page of the index.
     *
     * @param call the call
     * @return the parts, or a refusal
     */
    @NotNull
    @Override
    public ToolOutcome call(@NotNull final CoreToolCall call) {
        final Optional<ProjectReach> project = this.context.project(call);
        if (project.isEmpty()) {
            return this.context.noProject(call);
        }
        final String named = Objects.requireNonNullElse(CoreContext.text(call, "document"), "");
        final Optional<UUID> id = CoreContext.id(call, "document");
        if (id.isEmpty() || this.context.readable(project.get(), id.get()).isEmpty()) {
            return CoreContext.noDocument(named);
        }
        final List<String> keys;
        try {
            keys = keys(call);
        } catch (final IllegalArgumentException refused) {
            return CoreContext.refused(Objects.requireNonNull(refused.getMessage()));
        }
        try {
            if (keys == null) {
                return this.index(call, project.get(), id.get());
            }
            final PartedDocument.Read read = ActingAs.call(call.actor(), () -> this.documents.readParts(
                    project.get().projectId(), id.get(), keys, false, call.actor().person()));
            final ObjectNode result = JsonNodeFactory.instance.objectNode();
            result.put("document", id.get().toString());
            result.put("version", read.document().version());
            final ArrayNode parts = result.putArray("parts");
            final List<String> omitted = new ArrayList<>(read.omitted());
            int characters = 0;
            for (final PartedDocument.Part part : read.parts()) {
                final int size = part.content() == null ? 0 : part.content().length();
                if (characters + size > MAX_CHARACTERS && !parts.isEmpty()) {
                    omitted.add(part.key());
                    continue;
                }
                characters += size;
                final ObjectNode entry = parts.addObject();
                entry.put("key", part.key());
                entry.put("revision", part.revision());
                entry.set("content", this.parse(part.content()));
            }
            final ArrayNode absent = result.putArray("absent");
            read.absent().forEach(absent::add);
            final ArrayNode later = result.putArray("omitted");
            omitted.forEach(later::add);
            return this.context.answer(result);
        } catch (final ApiException refused) {
            return refused.status().value() == 404 ? CoreContext.noDocument(named) : CoreContext.refused(refused);
        }
    }

    /**
     * Reads a page of the part index.
     *
     * @param call     the call
     * @param project  the project
     * @param document the document
     * @return the page
     * @throws ApiException as {@link DocumentService#partIndex} does
     */
    @NotNull
    private ToolOutcome index(@NotNull final CoreToolCall call,
                              @NotNull final ProjectReach project,
                              @NotNull final UUID document) {
        final String after = CoreContext.text(call, "after");
        final PartedDocument.Index index = ActingAs.call(call.actor(), () -> this.documents.partIndex(
                project.projectId(), document, after, INDEX_PAGE, call.actor().person()));
        final ObjectNode result = JsonNodeFactory.instance.objectNode();
        result.put("document", document.toString());
        result.put("version", index.document().version());
        final ArrayNode keys = result.putArray("keys");
        for (final PartedDocument.Part part : index.parts()) {
            final ObjectNode entry = keys.addObject();
            entry.put("key", part.key());
            entry.put("revision", part.revision());
            entry.put("bytes", part.bytes());
        }
        if (index.next() != null) {
            result.put("after", index.next());
        }
        return this.context.answer(result);
    }

    /**
     * Reads the keys a call asks for: named, or those of a region.
     *
     * @param call the call
     * @return the keys, or {@code null} for a page of the index
     * @throws IllegalArgumentException if the call names both or a region without its kind and layer, or too many
     *                                  chunks
     */
    @Nullable
    static List<String> keys(@NotNull final CoreToolCall call) {
        final JsonNode named = call.arguments().get("keys");
        final JsonNode region = call.arguments().get("region");
        if (named != null && region != null) {
            throw new IllegalArgumentException("Name keys or a region, not both.");
        }
        if (named != null) {
            final List<String> keys = new ArrayList<>();
            named.forEach(key -> keys.add(key.asString()));
            return keys;
        }
        if (region == null) {
            return null;
        }
        final String kind = CoreContext.text(call, "kind");
        final String layer = CoreContext.text(call, "layer");
        if (kind == null || layer == null || !Grid.isLayerId(layer)) {
            throw new IllegalArgumentException("A region needs the grid kind and a valid layer id.");
        }
        final long x = region.path("x").asLong();
        final long y = region.path("y").asLong();
        final long left = Math.floorDiv(x, GridChunk.SIZE);
        final long top = Math.floorDiv(y, GridChunk.SIZE);
        final long right = Math.floorDiv(x + region.path("width").asLong() - 1, GridChunk.SIZE);
        final long bottom = Math.floorDiv(y + region.path("height").asLong() - 1, GridChunk.SIZE);
        if ((right - left + 1) * (bottom - top + 1) > MAX_CHUNKS) {
            throw new IllegalArgumentException("The region touches more than " + MAX_CHUNKS + " chunks; read a "
                    + "smaller one.");
        }
        final List<String> keys = new ArrayList<>();
        for (long row = top; row <= bottom; row++) {
            for (long column = left; column <= right; column++) {
                keys.add(kind + "/" + layer + "/" + column + "," + row);
            }
        }
        return keys;
    }

    /**
     * Reads a part's stored JSON.
     *
     * @param content the JSON text, or {@code null}
     * @return the value; JSON {@code null} for none
     */
    @NotNull
    private JsonNode parse(@Nullable final String content) {
        if (content == null) {
            return JsonNodeFactory.instance.nullNode();
        }
        try {
            return this.context.json().readTree(content);
        } catch (final JacksonException malformed) {
            return JsonNodeFactory.instance.stringNode(content);
        }
    }
}
