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

package de.splatgames.parison.server.content.document.service;

import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.work.ProgressFacet;
import de.splatgames.parison.module.api.work.WorkCount;
import de.splatgames.parison.module.api.work.WorkScope;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The stored form of a document's open work, in the column {@code work} next to its progress.
 *
 * <p>The form is a compact JSON array of {@code {"queue":"unplaced-spawns","count":2}} objects in the module's order;
 * a count within a part of the document carries {@code "scope":{"kind":"PLAIN","id":"Cave"}} as well. Only counts
 * above 0 are stored, so {@value #NONE} means "nothing open", and also stands for a work function that failed.
 * {@link DocumentProgress} computes the value whenever it computes the progress.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see WorkCount
 */
public final class DocumentWork {

    /**
     * The stored form of "no work".
     */
    static final String NONE = "[]";

    /**
     * Reads and writes the stored JSON text.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * Prevents instantiation; the class only offers the stored form.
     */
    private DocumentWork() {
    }

    /**
     * Writes counts in the stored form.
     *
     * @param counts the counts, as {@link DocumentDefinition#workOf(Object,
     *               java.util.function.Consumer)} returns them
     * @return the compact JSON array
     */
    @NotNull
    static String write(@NotNull final List<WorkCount> counts) {
        final ArrayNode array = MAPPER.createArrayNode();
        for (final WorkCount count : counts) {
            final ObjectNode node = array.addObject();
            node.put("queue", count.queue());
            count.scope().ifPresent(scope -> {
                final ObjectNode stored = node.putObject("scope");
                stored.put("kind", scope.kind().name());
                stored.put("id", scope.id());
            });
            node.put("count", count.count());
        }
        return MAPPER.writeValueAsString(array);
    }

    /**
     * Reads counts from the stored form.
     *
     * @param stored the compact JSON array
     * @return the counts, or empty if the text is not a valid stored form, which makes the caller compute it anew
     */
    @NotNull
    static Optional<@Unmodifiable List<WorkCount>> read(@NotNull final String stored) {
        try {
            final JsonNode tree = MAPPER.readTree(stored);
            if (!tree.isArray()) {
                return Optional.empty();
            }
            final List<WorkCount> counts = new ArrayList<>();
            for (final JsonNode node : tree) {
                final JsonNode queue = node.get("queue");
                final JsonNode count = node.get("count");
                if (queue == null || !queue.isString() || count == null || !count.isInt()) {
                    return Optional.empty();
                }
                final JsonNode scope = node.get("scope");
                counts.add(scope == null || scope.isNull()
                        ? WorkCount.of(queue.stringValue(), count.intValue())
                        : WorkCount.of(queue.stringValue(), scope(scope), count.intValue()));
            }
            return Optional.of(List.copyOf(counts));
        } catch (final JacksonException | IllegalArgumentException exception) {
            return Optional.empty();
        }
    }

    /**
     * Reads the scope of a stored count.
     *
     * @param node the scope object
     * @return the scope
     * @throws IllegalArgumentException if the scope is not an object with a known kind and a valid id
     */
    @NotNull
    private static WorkScope scope(@NotNull final JsonNode node) {
        final JsonNode kind = node.get("kind");
        final JsonNode id = node.get("id");
        if (kind == null || !kind.isString() || id == null || !id.isString()) {
            throw new IllegalArgumentException("The stored work has a scope without kind or id");
        }
        return new WorkScope(ProgressFacet.Kind.valueOf(kind.stringValue()), id.stringValue());
    }
}
