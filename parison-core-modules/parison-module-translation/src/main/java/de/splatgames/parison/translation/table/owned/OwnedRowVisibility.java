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

package de.splatgames.parison.translation.table.owned;

import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.document.write.RowVisibility;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.translation.table.TranslationTable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;

/**
 * Lets the rows a table holds for other documents follow the visibility of those documents.
 *
 * <p>A person who may not read a character does not see the strings of that character in any table, and saving a
 * table they saw only in part never removes, changes or moves those strings. {@link #shown} leaves them out of what a
 * person reads; {@link #kept} puts them back, exactly as they are stored, into whatever the person writes. A row the
 * writer sends under the id of a row they do not see is dropped, and a new row that takes the key of such a row is
 * refused.
 *
 * <p>Where a hidden row goes back: after the nearest row before it in the stored table that is still written, or at
 * the start if there is none; hidden rows keep their order among themselves.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class OwnedRowVisibility implements RowVisibility<TranslationTable> {

    /**
     * Creates the visibility of owned rows.
     */
    public OwnedRowVisibility() {
        // The rules hold no state.
    }

    /**
     * Returns the owner of the row a place lies in.
     *
     * @param content the table
     * @param place   a place of the table
     * @return the owner document of the row at {@code place}, also if it is gone, or empty for a place outside an
     *         owned row
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Override
    public Optional<DocumentRef> governedBy(@NotNull final TranslationTable content,
                                            @NotNull final DocumentPath place) {
        final List<DocumentPath.Segment> segments = place.segments();
        if (segments.size() < 2 || !segments.get(0).equals(new DocumentPath.Segment("entries", false))
                || !segments.get(1).element()) {
            return Optional.empty();
        }
        return content.row(segments.get(1).name()).flatMap(TranslationTable.Entry::owner)
                .map(owner -> owner.ref().document());
    }

    /**
     * Returns the table without the rows the reader does not see.
     *
     * @param content the stored table
     * @param mayRead whether the reader may read a document
     * @return the table with only the rows {@link OwnedRows#visible} admits, or {@code content} if it hides none
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Override
    public TranslationTable shown(@NotNull final TranslationTable content,
                                  @NotNull final Predicate<DocumentRef> mayRead) {
        Objects.requireNonNull(mayRead, "mayRead");
        final List<TranslationTable.Entry> visible = content.entries().stream()
                .filter(entry -> OwnedRows.visible(entry, mayRead)).toList();
        return visible.size() == content.entries().size() ? content : content.withEntries(visible);
    }

    /**
     * Returns what a writer wrote with every stored row they do not see put back as it is stored.
     *
     * @param stored  the table as it is stored
     * @param written the table as the writer sent it
     * @param mayRead whether the writer may read a document
     * @return the table to store
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if a written row takes the key of a row the writer does not see
     */
    @NotNull
    @Override
    public TranslationTable kept(@NotNull final TranslationTable stored,
                                 @NotNull final TranslationTable written,
                                 @NotNull final Predicate<DocumentRef> mayRead) {
        Objects.requireNonNull(mayRead, "mayRead");
        final List<TranslationTable.Entry> hidden = new ArrayList<>();
        final Set<String> hiddenIds = new HashSet<>();
        final Set<String> hiddenKeys = new HashSet<>();
        for (final TranslationTable.Entry entry : stored.entries()) {
            if (!OwnedRows.visible(entry, mayRead)) {
                hidden.add(entry);
                hiddenIds.add(entry.id());
                hiddenKeys.add(entry.key());
            }
        }
        if (hidden.isEmpty()) {
            return written;
        }
        final List<TranslationTable.Entry> own = new ArrayList<>();
        final Map<String, Integer> writtenAt = new HashMap<>();
        for (final TranslationTable.Entry entry : written.entries()) {
            if (hiddenIds.contains(entry.id())) {
                continue;
            }
            if (hiddenKeys.contains(entry.key())) {
                throw new IllegalArgumentException("The key " + entry.key() + " is taken by a string you do not see; "
                        + "choose another key. Nothing was changed.");
            }
            writtenAt.put(entry.id(), own.size());
            own.add(entry);
        }
        // Each hidden row goes after the nearest earlier stored row that is still written; never before a hidden row
        // that came before it.
        final List<List<TranslationTable.Entry>> after = new ArrayList<>();
        for (int slot = 0; slot <= own.size(); slot++) {
            after.add(new ArrayList<>());
        }
        int floor = 0;
        for (int index = 0; index < stored.entries().size(); index++) {
            final TranslationTable.Entry entry = stored.entries().get(index);
            if (!hiddenIds.contains(entry.id())) {
                continue;
            }
            int slot = 0;
            for (int earlier = index - 1; earlier >= 0; earlier--) {
                final Integer at = writtenAt.get(stored.entries().get(earlier).id());
                if (at != null) {
                    slot = at + 1;
                    break;
                }
            }
            floor = Math.max(floor, slot);
            after.get(floor).add(entry);
        }
        final List<TranslationTable.Entry> result = new ArrayList<>(own.size() + hidden.size());
        result.addAll(after.get(0));
        for (int at = 0; at < own.size(); at++) {
            result.add(own.get(at));
            result.addAll(after.get(at + 1));
        }
        return written.withEntries(result);
    }

    /**
     * Returns the owner a removed row had, from the history: the document of its owner, as recorded when the row was
     * made, imported or restored, leaf by leaf or as a whole.
     *
     * @param row      the place of the removed row
     * @param recorded tells the value last recorded at a place
     * @return the owner if the history has one; a former row without owner if it records the row's key but no owner;
     *         empty if it records nothing of the row
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Override
    public Optional<Former> formerGovernor(@NotNull final DocumentPath row,
                                           @NotNull final Function<DocumentPath, Optional<JsonNode>> recorded) {
        Objects.requireNonNull(row, "row");
        Objects.requireNonNull(recorded, "recorded");
        final Optional<JsonNode> leaf = recorded.apply(row.property("owner").property("document"));
        if (leaf.isPresent() && leaf.get().isString()) {
            return Optional.of(new Former(Optional.of(DocumentRef.of(leaf.get().stringValue()))));
        }
        final Optional<JsonNode> owner = recorded.apply(row.property("owner"));
        if (owner.isPresent() && owner.get().path("document").isString()) {
            return Optional.of(new Former(Optional.of(DocumentRef.of(owner.get().path("document").stringValue()))));
        }
        final Optional<JsonNode> whole = recorded.apply(row);
        if (whole.isPresent() && whole.get().path("owner").path("document").isString()) {
            return Optional.of(new Former(Optional.of(DocumentRef.of(
                    whole.get().path("owner").path("document").stringValue()))));
        }
        return recorded.apply(row.property("key")).isPresent() || whole.isPresent()
                ? Optional.of(new Former(Optional.empty())) : Optional.empty();
    }
}
