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

package de.splatgames.parison.server.content.history.revert;

import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.server.content.document.service.DocumentContent;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * What an undo does in one document: the decision for every leaf, cell and object the agent wrote.
 *
 * <p>Units that are skipped are not kept. The maps are sorted, so the same decisions always describe themselves the
 * same way, which the preview's token relies on. Not thread-safe; a plan is built and used in one piece of work.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DocumentPlan {

    /**
     * The document as read for the plan; for a document stored in parts, its head alone.
     */
    @NotNull
    private final DocumentContent read;

    /**
     * The decisions for leaves of a whole document or of a head, by path text.
     */
    @NotNull
    private final Map<String, UnitDecision> leaves = new TreeMap<>();

    /**
     * The decisions for cells, by chunk key and cell index within the chunk.
     */
    @NotNull
    private final Map<String, Map<Integer, UnitDecision>> cells = new TreeMap<>();

    /**
     * The decisions for objects, by layer prefix ({@code kind/layer/}) and object id.
     */
    @NotNull
    private final Map<String, Map<String, UnitDecision>> objects = new TreeMap<>();

    /**
     * Where each planned object is now, by layer prefix and id: its bucket's key.
     */
    @NotNull
    private final Map<String, String> places = new TreeMap<>();

    /**
     * Creates an empty plan.
     *
     * @param read the document as read for the plan
     */
    DocumentPlan(@NotNull final DocumentContent read) {
        this.read = Objects.requireNonNull(read, "read");
    }

    /**
     * Returns the document as read.
     *
     * @return the document
     */
    @NotNull
    DocumentContent read() {
        return this.read;
    }

    /**
     * Records the decision for a leaf, unless it is skipped.
     *
     * @param path     the leaf's path
     * @param decision the decision
     */
    void leaf(@NotNull final String path, @NotNull final UnitDecision decision) {
        if (decision != UnitDecision.Skip.INSTANCE) {
            this.leaves.put(path, decision);
        }
    }

    /**
     * Records the decision for a cell, unless it is skipped.
     *
     * @param key      the chunk's key
     * @param index    the cell's index within the chunk
     * @param decision the decision
     */
    void cell(@NotNull final String key, final int index, @NotNull final UnitDecision decision) {
        if (decision != UnitDecision.Skip.INSTANCE) {
            this.cells.computeIfAbsent(key, ignored -> new TreeMap<>()).put(index, decision);
        }
    }

    /**
     * Records the decision for an object, unless it is skipped.
     *
     * @param layer    the layer prefix, {@code kind/layer/}
     * @param id       the object's id
     * @param decision the decision
     */
    void object(@NotNull final String layer, @NotNull final String id, @NotNull final UnitDecision decision) {
        if (decision != UnitDecision.Skip.INSTANCE) {
            this.objects.computeIfAbsent(layer, ignored -> new TreeMap<>()).put(id, decision);
        }
    }

    /**
     * Records where an object is now.
     *
     * @param layer the layer prefix, {@code kind/layer/}
     * @param id    the object's id
     * @param key   the key of the bucket that holds it now
     */
    void place(@NotNull final String layer, @NotNull final String id, @NotNull final String key) {
        this.places.put(layer + id, key);
    }

    /**
     * Returns where an object is now.
     *
     * @param layer the layer prefix, {@code kind/layer/}
     * @param id    the object's id
     * @return the key of the bucket that holds it, or {@code null} if no bucket does
     */
    @Nullable
    String placeOf(@NotNull final String layer, @NotNull final String id) {
        return this.places.get(layer + id);
    }

    /**
     * Returns the decisions for leaves.
     *
     * @return the decisions by path text, sorted
     */
    @NotNull
    Map<String, UnitDecision> leaves() {
        return this.leaves;
    }

    /**
     * Returns the decisions for cells.
     *
     * @return the decisions by chunk key and cell index, sorted
     */
    @NotNull
    Map<String, Map<Integer, UnitDecision>> cells() {
        return this.cells;
    }

    /**
     * Returns the decisions for objects.
     *
     * @return the decisions by layer prefix and object id, sorted
     */
    @NotNull
    Map<String, Map<String, UnitDecision>> objects() {
        return this.objects;
    }

    /**
     * Counts the units the plan undoes.
     *
     * @return the number of leaves, cells and objects undone
     */
    int undone() {
        int count = 0;
        for (final UnitDecision decision : this.all()) {
            if (decision instanceof UnitDecision.Undo) {
                count++;
            }
        }
        return count;
    }

    /**
     * Tells whether the plan does or leaves anything.
     *
     * @return {@code true} if no unit is undone or left alone
     */
    boolean isEmpty() {
        return this.leaves.isEmpty() && this.cells.isEmpty() && this.objects.isEmpty();
    }

    /**
     * Writes the plan as text, the same text for the same decisions, for the preview's token.
     *
     * @param text the text to append to
     */
    void describe(@NotNull final StringBuilder text) {
        text.append("D").append(this.read.document().id()).append('\n');
        this.leaves.forEach((path, decision) -> describe(text.append("L").append(path), decision));
        this.cells.forEach((key, cells) -> cells.forEach((index, decision) ->
                describe(text.append("C").append(key).append('#').append(index), decision)));
        this.objects.forEach((layer, objects) -> objects.forEach((id, decision) ->
                describe(text.append("O").append(layer).append(id), decision)));
    }

    /**
     * Returns every decision.
     *
     * @return the decisions
     */
    @NotNull
    private List<UnitDecision> all() {
        final List<UnitDecision> all = new ArrayList<>(this.leaves.values());
        this.cells.values().forEach(cells -> all.addAll(cells.values()));
        this.objects.values().forEach(objects -> all.addAll(objects.values()));
        return all;
    }

    /**
     * Writes one decision as text.
     *
     * @param text     the text to append to
     * @param decision the decision
     */
    private static void describe(@NotNull final StringBuilder text, @NotNull final UnitDecision decision) {
        switch (decision) {
            case final UnitDecision.Undo undo -> text.append(" U ").append(value(undo.agents())).append(" -> ")
                    .append(value(undo.target()));
            case final UnitDecision.Leave leave -> text.append(" L ").append(leave.by().person()).append(' ')
                    .append(leave.by().attribution().connectionId()).append(' ').append(leave.by().at());
            case final UnitDecision.Skip skip -> text.append(" S");
        }
        text.append('\n');
    }

    /**
     * Writes a value as text.
     *
     * @param value the value, or {@code null}
     * @return its JSON text, or {@code -} for none
     */
    @NotNull
    private static String value(@Nullable final JsonNode value) {
        return value == null ? "-" : value.toString();
    }

    /**
     * Returns the path of a leaf as the history writes it.
     *
     * @param path the path text
     * @return the path
     */
    @NotNull
    static DocumentPath path(@NotNull final String path) {
        return DocumentPath.parse(path);
    }
}
