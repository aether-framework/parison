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

package de.splatgames.parison.translation;

import de.splatgames.parison.module.api.action.HeldElsewhere;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.service.ServiceCall;
import de.splatgames.parison.translation.api.StringInfo;
import de.splatgames.parison.translation.api.StringStatus;
import de.splatgames.parison.translation.api.TranslationStrings;
import de.splatgames.parison.translation.table.TranslationTable;
import de.splatgames.parison.translation.table.owned.ActiveRows;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Translation's service {@link de.splatgames.parison.translation.api.TranslationApi#STRINGS}: the strings of the
 * tables one call may see.
 *
 * <p>It reads the tables only through {@link ServiceCall#documents()}, which lists the tables the caller's person may
 * see, in the order the service promises: by name, then by id. A hidden table is therefore never read, and every
 * answer about it is the answer about a table that does not exist. The tables are read once, on the first question,
 * and kept for the rest of the call. The states come from {@link TranslationTable#state}, the same the grid shows.
 *
 * <p>A string whose document is in the trash is answered like one that does not exist, until the document is restored:
 * no module shows, exports or plays it meanwhile.
 *
 * <p>Instances are confined to the call they were created for.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TranslationStringsService implements TranslationStrings {

    /**
     * The call the service answers.
     */
    @NotNull
    private final ServiceCall call;

    /**
     * Creates the service for one call; Parison calls it through the service's provider.
     *
     * @param call the project, the caller and the tables the caller's person may see
     */
    TranslationStringsService(@NotNull final ServiceCall call) {
        this.call = Objects.requireNonNull(call, "call");
    }

    /**
     * Returns every string with a key in the visible tables.
     *
     * @param key the key
     * @return the strings by table name and id
     * @throws NullPointerException if {@code key} is {@code null}
     */
    @NotNull
    @Override
    public List<StringInfo> find(@NotNull final String key) {
        Objects.requireNonNull(key, "key");
        final List<StringInfo> found = new ArrayList<>();
        for (final ProjectDocument<TranslationTable> table : this.tables()) {
            table.content().entry(key).filter(ActiveRows::isActive)
                    .ifPresent(entry -> found.add(info(table, entry)));
        }
        return List.copyOf(found);
    }

    /**
     * Returns one string of a visible table.
     *
     * @param table the table id
     * @param entry the entry id
     * @return the string, or empty
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Override
    public Optional<StringInfo> string(@NotNull final String table, @NotNull final String entry) {
        Objects.requireNonNull(table, "table");
        Objects.requireNonNull(entry, "entry");
        for (final ProjectDocument<TranslationTable> document : this.tables()) {
            if (document.id().equals(table)) {
                return entry(document, entry).map(found -> info(document, found));
            }
        }
        return Optional.empty();
    }

    /**
     * Returns the texts of one string in every language that has text.
     *
     * @param table the table id
     * @param entry the entry id
     * @return the texts by language tag, or empty
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    @Override
    public Map<String, String> texts(@NotNull final String table, @NotNull final String entry) {
        Objects.requireNonNull(table, "table");
        Objects.requireNonNull(entry, "entry");
        for (final ProjectDocument<TranslationTable> document : this.tables()) {
            if (document.id().equals(table)) {
                return entry(document, entry).map(TranslationStringsService::words).orElse(Map.of());
            }
        }
        return Map.of();
    }

    /**
     * Returns the texts the calling module owns in one of its documents.
     *
     * @param document the document that owns the texts
     * @return the texts by language tag, by their places in the document; never empty itself
     * @throws NullPointerException if {@code document} is {@code null}
     */
    @NotNull
    @Override
    public Optional<Map<String, Map<String, String>>> owned(@NotNull final DocumentRef document) {
        Objects.requireNonNull(document, "document");
        final Map<String, Map<String, String>> owned = new LinkedHashMap<>();
        for (final ProjectDocument<TranslationTable> table : this.tables()) {
            for (final TranslationTable.Entry entry : ActiveRows.of(table.content())) {
                entry.owner().map(TranslationTable.Owner::ref).filter(owner -> owner.document().id()
                        .equals(document.id()) && owner.module().equals(this.call.caller().module()))
                        .ifPresent(owner -> owned.merge(owner.slot(), words(entry), TranslationStringsService::both));
            }
        }
        return Optional.of(Collections.unmodifiableMap(owned));
    }

    /**
     * Returns the places of one of the caller's documents that have a text in more than one row.
     *
     * @param document the document that owns the texts
     * @return the places; never empty itself
     * @throws NullPointerException if {@code document} is {@code null}
     */
    @NotNull
    @Override
    public Optional<Set<String>> ownedTwice(@NotNull final DocumentRef document) {
        Objects.requireNonNull(document, "document");
        final Set<String> seen = new HashSet<>();
        final Set<String> twice = new TreeSet<>();
        for (final ProjectDocument<TranslationTable> table : this.tables()) {
            for (final TranslationTable.Entry entry : ActiveRows.of(table.content())) {
                entry.owner().map(TranslationTable.Owner::ref).filter(owner -> owner.document().id()
                        .equals(document.id()) && owner.module().equals(this.call.caller().module()))
                        .filter(owner -> !seen.add(owner.slot())).ifPresent(owner -> twice.add(owner.slot()));
            }
        }
        return Optional.of(Collections.unmodifiableSet(twice));
    }

    /**
     * Tells where the project holds texts of a document of the caller, also in tables the person cannot read.
     *
     * @param document the document
     * @return where they are held; never empty itself
     * @throws NullPointerException if {@code document} is {@code null}
     */
    @NotNull
    @Override
    public Optional<HeldElsewhere> ownedHeld(@NotNull final DocumentRef document) {
        Objects.requireNonNull(document, "document");
        return Optional.of(this.call.elsewhere(TranslationModule.TABLE, table -> ActiveRows.of(table).stream()
                .anyMatch(entry -> entry.owner().map(TranslationTable.Owner::ref).filter(owner -> owner.document()
                        .id().equals(document.id()) && owner.module().equals(this.call.caller().module()))
                        .isPresent())));
    }

    /**
     * Returns the caller's own payload of one string.
     *
     * @param table the table id
     * @param entry the entry id
     * @param type  the payload type
     * @return the payload, or empty
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Override
    public Optional<ContributedPayload> payload(@NotNull final String table,
                                                @NotNull final String entry,
                                                @NotNull final PayloadType type) {
        Objects.requireNonNull(table, "table");
        Objects.requireNonNull(entry, "entry");
        Objects.requireNonNull(type, "type");
        if (!type.module().equals(this.call.caller().module())) {
            return Optional.empty();
        }
        for (final ProjectDocument<TranslationTable> document : this.tables()) {
            if (document.id().equals(table)) {
                return entry(document, entry).flatMap(found -> found.contribution(type));
            }
        }
        return Optional.empty();
    }

    /**
     * Describes the service by its project and caller.
     *
     * @return for example {@code TranslationStrings[project p1 for acme.npc]}
     */
    @NotNull
    @Override
    public String toString() {
        return "TranslationStrings[project " + this.call.project() + " for " + this.call.caller().module() + "]";
    }

    /**
     * Returns the tables the call may see.
     *
     * @return the tables, ordered by name and then id
     */
    @NotNull
    private List<ProjectDocument<TranslationTable>> tables() {
        return this.call.documents().documents(TranslationModule.TABLE);
    }

    /**
     * Finds an entry in use of a table by its id.
     *
     * @param table the table
     * @param id    the entry id
     * @return the entry, or empty if the table has none of that id or its document is in the trash
     */
    @NotNull
    private static Optional<TranslationTable.Entry> entry(@NotNull final ProjectDocument<TranslationTable> table,
                                                          @NotNull final String id) {
        return ActiveRows.of(table.content()).stream().filter(entry -> entry.id().equals(id)).findFirst();
    }

    /**
     * Returns what is written in an entry.
     *
     * @param entry the entry
     * @return its texts by language tag, without the empty ones
     */
    @NotNull
    @Unmodifiable
    private static Map<String, String> words(@NotNull final TranslationTable.Entry entry) {
        final Map<String, String> words = new LinkedHashMap<>();
        entry.texts().forEach((locale, text) -> {
            if (!text.text().isEmpty()) {
                words.put(locale, text.text());
            }
        });
        return Map.copyOf(words);
    }

    /**
     * Joins the texts two tables hold for the same place.
     *
     * @param first  the texts of the first table, which count
     * @param second the texts of the other one
     * @return the texts in every language either has
     */
    @NotNull
    @Unmodifiable
    private static Map<String, String> both(@NotNull final Map<String, String> first,
                                            @NotNull final Map<String, String> second) {
        final Map<String, String> both = new LinkedHashMap<>(second);
        both.putAll(first);
        return Map.copyOf(both);
    }

    /**
     * Describes one entry for another module.
     *
     * @param table the table
     * @param entry the entry
     * @return the string with its source text and the state of each other language
     */
    @NotNull
    private static StringInfo info(@NotNull final ProjectDocument<TranslationTable> table,
                                   @NotNull final TranslationTable.Entry entry) {
        final TranslationTable content = table.content();
        final Map<String, StringStatus> status = new LinkedHashMap<>();
        for (final String locale : content.locales()) {
            if (!locale.equals(content.sourceLocale())) {
                status.put(locale, StringStatus.valueOf(content.state(entry, locale).name()));
            }
        }
        final Optional<String> source = Optional.ofNullable(entry.texts().get(content.sourceLocale()))
                .map(TranslationTable.Text::text);
        return new StringInfo(table.id(), table.name(), entry.id(), entry.key(), content.sourceLocale(), source,
                status);
    }
}
