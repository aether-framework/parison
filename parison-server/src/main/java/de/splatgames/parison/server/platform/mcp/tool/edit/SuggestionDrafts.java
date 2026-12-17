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

package de.splatgames.parison.server.platform.mcp.tool.edit;

import de.splatgames.parison.module.api.parts.grid.GridChunk;
import de.splatgames.parison.module.api.tool.edit.Edit;
import de.splatgames.parison.server.content.document.guard.EditSources;
import de.splatgames.parison.server.content.suggestion.service.SuggestionDraft;
import de.splatgames.parison.server.content.suggestion.service.SuggestionKind;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.MissingNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Turns the edits that must wait for review into suggestion drafts, in the shapes the suggestions store keeps.
 *
 * <p>Each kind of edit becomes its kind of suggestion: a path edit a {@code PATH} suggestion, an object edit an
 * {@code OBJECT} suggestion carrying the live operation, a document edit a {@code DOCUMENT} suggestion. Cells become
 * one {@code CELLS} suggestion per 32 by 32 chunk, with the chunk's cells in chunk-local coordinates, so one later
 * stroke stales only the chunk it touches. A path edit that removes a value proposes JSON {@code null}, because the
 * draft's proposal is never absent. Every draft of one call carries the call's reason, the one line the agent gave
 * for the people who review it. An object suggestion names the object as Parison knew it when the call came in, so the
 * people who review it read "Move House B" rather than an id. Stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.content.suggestion.service.Suggestions
 */
public final class SuggestionDrafts {

    /**
     * Not instantiable.
     */
    private SuggestionDrafts() {
    }

    /**
     * Translates edits without a reason and without object names.
     *
     * @param projectId the project
     * @param edits     the edits with the documents they name, in order
     * @return the drafts, as {@link #of(UUID, List, String, Map)} returns them
     * @throws NullPointerException if an argument or an element is {@code null}
     */
    @NotNull
    @Unmodifiable
    public static List<SuggestionDraft> of(@NotNull final UUID projectId, @NotNull final List<RoutedEdit> edits) {
        return of(projectId, edits, null, Map.of());
    }

    /**
     * Translates edits.
     *
     * @param projectId the project
     * @param edits     the edits with the documents they name, in order
     * @param reason    the call's one-line reason for the people who review it, or {@code null} for none
     * @param names     the names of the objects the edits change, by {@link #objectKey(UUID, String, String, String)};
     *                  an object missing here is named by nothing but its id
     * @return the drafts: those of non-cell edits in the order of their edits, then one per chunk in the order each
     *         chunk first appears
     * @throws NullPointerException if an argument other than {@code reason}, or an element, is {@code null}
     */
    @NotNull
    @Unmodifiable
    public static List<SuggestionDraft> of(@NotNull final UUID projectId,
                                           @NotNull final List<RoutedEdit> edits,
                                           @Nullable final String reason,
                                           @NotNull final Map<String, String> names) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(names, "names");
        final List<SuggestionDraft> drafts = new ArrayList<>();
        final Map<String, Chunk> chunks = new LinkedHashMap<>();
        for (final RoutedEdit routed : edits) {
            final UUID document = routed.place().documentId();
            switch (routed.edit()) {
                case final Edit.PathEdit path -> drafts.add(new SuggestionDraft(projectId, document,
                        SuggestionKind.PATH, pathTarget(path), copy(path.base()), path.value() == null
                        ? MissingNode.getInstance() : path.value().deepCopy(), reason));
                case final Edit.ObjectEdit object -> drafts.add(object(projectId, document, object, reason,
                        names.get(objectKey(document, object.part(), object.layer(), object.id()))));
                case final Edit.CellEdit cell -> {
                    final int chunkX = Math.floorDiv(cell.x(), GridChunk.SIZE);
                    final int chunkY = Math.floorDiv(cell.y(), GridChunk.SIZE);
                    chunks.computeIfAbsent(document + "\n" + cell.part() + "\n" + cell.layer() + "\n" + chunkX + "\n"
                            + chunkY, key -> new Chunk(document, cell.part(), cell.layer(), chunkX, chunkY)).add(cell);
                }
                case final Edit.DocumentEdit whole -> drafts.add(document(projectId, routed, whole, reason));
            }
        }
        for (final Chunk chunk : chunks.values()) {
            drafts.add(chunk.draft(projectId, reason));
        }
        return List.copyOf(drafts);
    }

    /**
     * Returns the key of an object in the names {@link #of(UUID, List, String, Map)} takes.
     *
     * @param document the document
     * @param part     the object kind
     * @param layer    the layer
     * @param id       the object's id
     * @return the key
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static String objectKey(@NotNull final UUID document,
                                   @NotNull final String part,
                                   @NotNull final String layer,
                                   @NotNull final String id) {
        return Objects.requireNonNull(document, "document") + "\n" + Objects.requireNonNull(part, "part") + "\n"
                + Objects.requireNonNull(layer, "layer") + "\n" + Objects.requireNonNull(id, "id");
    }

    /**
     * Translates an object edit.
     *
     * @param projectId the project
     * @param document  the document
     * @param edit      the edit
     * @param reason    the call's reason, or {@code null}
     * @param name      the object's name, or {@code null} when it has none Parison knows
     * @return the draft
     */
    @NotNull
    private static SuggestionDraft object(@NotNull final UUID projectId,
                                          @NotNull final UUID document,
                                          @NotNull final Edit.ObjectEdit edit,
                                          @Nullable final String reason,
                                          @Nullable final String name) {
        final ObjectNode target = JsonNodeFactory.instance.objectNode();
        target.put("part", edit.part());
        target.put("layer", edit.layer());
        target.put("id", edit.id());
        if (name != null && !name.isBlank()) {
            target.put("name", name);
        }
        final ObjectNode proposed = JsonNodeFactory.instance.objectNode();
        proposed.put("kind", edit.action().liveKind());
        proposed.set("data", LiveOps.payload(edit));
        return new SuggestionDraft(projectId, document, SuggestionKind.OBJECT, target, copy(edit.base()), proposed,
                reason);
    }

    /**
     * Translates a document edit.
     *
     * @param projectId the project
     * @param routed    the edit with its place
     * @param edit      the edit
     * @param reason    the call's reason, or {@code null}
     * @return the draft; a creation names no document
     */
    @NotNull
    private static SuggestionDraft document(@NotNull final UUID projectId,
                                            @NotNull final RoutedEdit routed,
                                            @NotNull final Edit.DocumentEdit edit,
                                            @Nullable final String reason) {
        final ObjectNode target = JsonNodeFactory.instance.objectNode()
                // A suggestion is accepted once, so a creation that happens at most once is a creation there.
                .put("action", (edit.action().creates() ? Edit.DocumentAction.CREATE : edit.action()).name()
                        .toLowerCase(Locale.ROOT));
        final ObjectNode proposed = JsonNodeFactory.instance.objectNode();
        switch (edit.action()) {
            case CREATE, CREATE_ONCE -> {
                if (edit.document() != null) {
                    // The id the module chose; the accepted document gets it, so the module's references hold.
                    proposed.put("id", routed.place().documentId().toString());
                }
                // The module whose action or tool proposed it; the type's guard judges the creation as its.
                EditSources.current().module().ifPresent(module -> target.put("module", module.value()));
                proposed.put("type", Objects.requireNonNull(edit.type(), "type").id());
                proposed.put("folder", edit.folder());
                proposed.put("name", edit.name());
                proposed.set("content", Objects.requireNonNull(edit.content(), "content").deepCopy());
            }
            case RENAME -> proposed.put("name", edit.name());
            case MOVE -> proposed.put("folder", edit.folder());
            case DELETE -> {
                // A deletion proposes nothing beyond itself.
            }
        }
        final boolean create = edit.action().creates();
        return new SuggestionDraft(projectId, create ? null : routed.place().documentId(), SuggestionKind.DOCUMENT,
                target, create ? null : JsonNodeFactory.instance.objectNode().put("version", edit.version()),
                proposed, reason);
    }

    /**
     * Returns the target of a value suggestion: its path, and the module whose action or tool proposed it, so the
     * document's guard judges the accepted change as that module's.
     *
     * @param path the edit
     * @return the target
     */
    @NotNull
    private static ObjectNode pathTarget(@NotNull final Edit.PathEdit path) {
        final ObjectNode target = JsonNodeFactory.instance.objectNode().put("path", path.path().toString());
        EditSources.current(path.document().id()).module().ifPresent(module -> target.put("module", module.value()));
        return target;
    }

    /**
     * Copies a value.
     *
     * @param value the value, or {@code null}
     * @return a copy, or {@code null}
     */
    @Nullable
    private static JsonNode copy(@Nullable final JsonNode value) {
        return value == null ? null : value.deepCopy();
    }

    /**
     * The cells of one chunk, collected in the order they were painted.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Chunk {

        /**
         * The document.
         */
        @NotNull
        private final UUID document;

        /**
         * The grid kind.
         */
        @NotNull
        private final String part;

        /**
         * The layer.
         */
        @NotNull
        private final String layer;

        /**
         * The chunk's column.
         */
        private final int x;

        /**
         * The chunk's row.
         */
        private final int y;

        /**
         * The cells as they were, {@code [x, y, value, ...]} in chunk-local coordinates.
         */
        @NotNull
        private final ArrayNode base = JsonNodeFactory.instance.arrayNode();

        /**
         * The cells as proposed, in the same order.
         */
        @NotNull
        private final ArrayNode proposed = JsonNodeFactory.instance.arrayNode();

        /**
         * Creates an empty chunk.
         *
         * @param document the document
         * @param part     the grid kind
         * @param layer    the layer
         * @param x        the chunk's column
         * @param y        the chunk's row
         */
        Chunk(@NotNull final UUID document,
              @NotNull final String part,
              @NotNull final String layer,
              final int x,
              final int y) {
            this.document = document;
            this.part = part;
            this.layer = layer;
            this.x = x;
            this.y = y;
        }

        /**
         * Adds a cell of this chunk.
         *
         * @param cell the cell
         */
        void add(@NotNull final Edit.CellEdit cell) {
            final int localX = Math.floorMod(cell.x(), GridChunk.SIZE);
            final int localY = Math.floorMod(cell.y(), GridChunk.SIZE);
            this.base.add(localX).add(localY).add(cell.base());
            this.proposed.add(localX).add(localY).add(cell.value());
        }

        /**
         * Returns the chunk's draft.
         *
         * @param projectId the project
         * @param reason    the call's reason, or {@code null}
         * @return the draft
         */
        @NotNull
        SuggestionDraft draft(@NotNull final UUID projectId, @Nullable final String reason) {
            final ObjectNode target = JsonNodeFactory.instance.objectNode();
            target.put("part", this.part);
            target.put("layer", this.layer);
            target.put("x", this.x);
            target.put("y", this.y);
            return new SuggestionDraft(projectId, this.document, SuggestionKind.CELLS, target, this.base,
                    this.proposed, reason);
        }
    }
}
