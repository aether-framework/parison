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

package de.splatgames.parison.translation.action;

import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.edit.ToolEdits;
import de.splatgames.parison.translation.table.TranslationTable;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Writes the change of one row as edits of the places that changed: each text, each earlier source text and the
 * owner.
 *
 * <p>Each edit names the value read there as its base, so a change someone stored since is never overwritten: the
 * edit is refused instead. Places the change does not touch, such as a translation a translator writes at the same
 * time, are not part of any edit, so the two changes do not collide.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class EntryChanges {

    /**
     * Not instantiable.
     */
    private EntryChanges() {
        throw new AssertionError("No instances");
    }

    /**
     * Records the edits that turn one row into another.
     *
     * @param edits    the edits to add to
     * @param document the table
     * @param before   the row as read
     * @param after    the row as it is to be
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the two rows are not the same row
     */
    static void record(@NotNull final ToolEdits edits,
                       @NotNull final DocumentRef document,
                       @NotNull final TranslationTable.Entry before,
                       @NotNull final TranslationTable.Entry after) {
        if (!before.id().equals(after.id())) {
            throw new IllegalArgumentException("The rows " + before.id() + " and " + after.id() + " differ");
        }
        final DocumentPath entry = entryPath(before.id());
        final Set<String> locales = new LinkedHashSet<>(before.texts().keySet());
        locales.addAll(after.texts().keySet());
        for (final String locale : locales) {
            final TranslationTable.Text old = before.texts().get(locale);
            final TranslationTable.Text now = after.texts().get(locale);
            if (!Objects.equals(old, now)) {
                edits.set(document, entry.property("texts").property(locale), json(old), json(now));
            }
        }
        if (!before.earlierSources().equals(after.earlierSources())) {
            if (before.earlierSources().isEmpty()) {
                final ObjectNode all = JsonNodeFactory.instance.objectNode();
                after.earlierSources().forEach(all::put);
                edits.set(document, entry.property("earlierSources"), null, all);
            } else {
                for (final Map.Entry<String, String> source : after.earlierSources().entrySet()) {
                    if (!before.earlierSources().containsKey(source.getKey())) {
                        edits.setText(document, entry.property("earlierSources").property(source.getKey()), null,
                                source.getValue());
                    }
                }
            }
        }
        if (!before.owner().equals(after.owner())) {
            edits.set(document, entry.property("owner"), stored(before).get("owner"), stored(after).get("owner"));
        }
    }

    /**
     * Records the addition of a row.
     *
     * @param edits    the edits to add to
     * @param document the table
     * @param entry    the new row
     * @throws NullPointerException if an argument is {@code null}
     */
    static void add(@NotNull final ToolEdits edits,
                    @NotNull final DocumentRef document,
                    @NotNull final TranslationTable.Entry entry) {
        edits.set(document, entryPath(entry.id()), null, stored(entry));
    }

    /**
     * Returns the place of a row.
     *
     * @param id the row's id
     * @return the place
     */
    @NotNull
    private static DocumentPath entryPath(@NotNull final String id) {
        return DocumentPath.ROOT.property("entries").element(id);
    }

    /**
     * Returns a row as a table stores it.
     *
     * @param entry the row
     * @return the stored row
     */
    @NotNull
    private static JsonNode stored(@NotNull final TranslationTable.Entry entry) {
        return TranslationTable.Entry.CODEC.encodeStart(JsonNodeOps.INSTANCE, entry)
                .getOrThrow(IllegalStateException::new);
    }

    /**
     * Returns a text as a table stores it.
     *
     * @param text the text, or {@code null}
     * @return the stored text, or {@code null} for none
     */
    @Nullable
    private static JsonNode json(@Nullable final TranslationTable.Text text) {
        return text == null ? null : TranslationTable.Text.CODEC.encodeStart(JsonNodeOps.INSTANCE, text)
                .getOrThrow(IllegalStateException::new);
    }
}
