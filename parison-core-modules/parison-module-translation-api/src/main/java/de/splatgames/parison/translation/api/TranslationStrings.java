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

package de.splatgames.parison.translation.api;

import de.splatgames.parison.module.api.action.HeldElsewhere;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.module.api.reference.DocumentRef;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The strings of a project's translation tables, for other modules: look up a key's source text and how far its
 * translations are, published as {@link TranslationApi#STRINGS}.
 *
 * <h2>Usage</h2>
 * A module finds the service in the context Parison passes it, stating the versions it was written for, and works on
 * without it when Translation is not there:
 * {@snippet lang=java id=findTranslationStrings :
 * final List<StringInfo> greetings = context.services().find(TranslationApi.STRINGS, "^1.0")
 *         .map(strings -> strings.find("quest.greeting"))
 *         .orElse(List.of());
 * }
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li><b>What the person sees.</b> The service answers from the tables the person on whose behalf the caller runs
 *       may see. A table in a folder hidden from the person does not exist for it: its strings are never found, by key
 *       or by id, and nothing in an answer tells that it exists.</li>
 *   <li><b>Order.</b> Strings of several tables are ordered by table name, then by table id; within a table, a key
 *       is unique.</li>
 *   <li><b>Own data only.</b> {@link #payload(String, String, PayloadType)} hands a module only payloads of its own
 *       types; asked for another module's type, it answers as if there were none. This keeps modules apart by
 *       convention: modules share the server's process, so it is no protection against a module that means harm.</li>
 *   <li><b>Versions.</b> Version 1.0 has the methods below. A later 1.x may add methods with defaults and
 *       states to {@link StringStatus}; callers state the range they need.</li>
 * </ul>
 *
 * <h2>Thread safety</h2>
 * A service is bound to one call and used on one thread; the values it returns are immutable.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TranslationApi#STRINGS
 * @see StringInfo
 */
@ApiStatus.NonExtendable
public interface TranslationStrings {

    /**
     * Returns every string with a key, in every table the person may see.
     *
     * @param key the key, for example {@code quest.greeting}
     * @return the strings, ordered by table name and then table id; empty if no visible table has the key
     */
    @NotNull
    @Unmodifiable
    List<StringInfo> find(@NotNull final String key);

    /**
     * Returns one string by the ids of its table and entry.
     *
     * @param table the stable id of the table
     * @param entry the stable id of the string within the table
     * @return the string, or empty if the table does not exist, the person may not see it, or it has no such string
     */
    @NotNull
    Optional<StringInfo> string(@NotNull final String table, @NotNull final String entry);

    /**
     * Returns the text of one string in every language that has one, for a caller that measures or checks the
     * texts themselves, such as a check that a text fits the game's dialog box.
     *
     * <p>The source language is included. A translation counts as soon as it has text, a draft or one written for
     * an older source text included, because the game shows what is there; a language without text is left out.
     *
     * <pre>{@code
     * Map<String, String> texts = strings.texts(name.table().id(), name.entry());
     * texts.forEach((language, text) -> measure(language, text));
     * }</pre>
     *
     * @param table the stable id of the table
     * @param entry the stable id of the string within the table
     * @return the texts by language tag; empty if the table does not exist, the caller may not see it, or it has no
     *         such string. A service older than this method answers the source text alone.
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.4.0
     */
    @NotNull
    @Unmodifiable
    default Map<String, String> texts(@NotNull final String table, @NotNull final String entry) {
        Objects.requireNonNull(table, "table");
        Objects.requireNonNull(entry, "entry");
        return this.string(table, entry)
                .flatMap(info -> info.source().map(source -> Map.of(info.sourceLocale(), source)))
                .orElse(Map.of());
    }

    /**
     * Returns the texts the calling module owns in one of its documents, in every language that has one, such as for
     * a check that finds the lines of a conversation nobody has written yet.
     *
     * <p>Texts whose place in the document is gone, or whose document is in the trash, are left out, and so are the
     * texts of other modules. A text without any words is there with no language; a place in the document that has no
     * text yet is missing.
     *
     * <pre>{@code
     * strings.owned(dialog).ifPresent(texts -> texts.forEach((slot, words) -> measure(slot, words)));
     * }</pre>
     *
     * @param document the document that owns the texts
     * @return the texts by language tag, by their places in the document, or empty if a service older than this method
     *         cannot tell
     * @throws NullPointerException if {@code document} is {@code null}
     * @since 0.4.0
     */
    @NotNull
    default Optional<Map<String, Map<String, String>>> owned(@NotNull final DocumentRef document) {
        Objects.requireNonNull(document, "document");
        return Optional.empty();
    }

    /**
     * Returns the places of one of the calling module's documents that have a text in more than one row, such as in
     * two tables, where {@link #owned(DocumentRef)} joins them. An export that has to write one text for each place
     * refuses these, so that neither text is dropped without a word.
     *
     * <p>Only the rows {@link #owned(DocumentRef)} hands out count.
     *
     * <pre>{@code
     * strings.ownedTwice(dialog).filter(twice -> !twice.isEmpty()).ifPresent(twice -> refuse(twice));
     * }</pre>
     *
     * @param document the document that owns the texts
     * @return the places, or empty if a service older than this method cannot tell
     * @throws NullPointerException if {@code document} is {@code null}
     * @since 0.4.0
     */
    @NotNull
    default Optional<Set<String>> ownedTwice(@NotNull final DocumentRef document) {
        Objects.requireNonNull(document, "document");
        return Optional.empty();
    }

    /**
     * Tells where the project holds texts of one of the calling module's documents, also in tables the person cannot
     * read and in tables in the trash, without naming a table or a text.
     *
     * <p>{@link #owned(DocumentRef)} hands out only the rows of tables the person may read. An export that has to
     * write every text of a document refuses when this answers {@link HeldElsewhere#HIDDEN}: some of its texts sit in
     * a table the person cannot read, so the export would leave them out without a word. Only rows that
     * {@link #owned(DocumentRef)} would hand out from a readable table count, and a table in the trash counts as long
     * as it can be restored. If several tables hold texts, {@link HeldElsewhere#HIDDEN} goes before
     * {@link HeldElsewhere#SEEN} and that before {@link HeldElsewhere#TRASHED}.
     *
     * <pre>{@code
     * if (strings.ownedHeld(dialog).filter(HeldElsewhere.HIDDEN::equals).isPresent()) {
     *     refuse("Some texts of this conversation sit where you cannot read them.");
     * }
     * }</pre>
     *
     * @param document the document that owns the texts
     * @return where its texts are held, or empty if a service older than this method cannot tell
     * @throws NullPointerException if {@code document} is {@code null}
     * @since 0.4.0
     */
    @NotNull
    default Optional<HeldElsewhere> ownedHeld(@NotNull final DocumentRef document) {
        Objects.requireNonNull(document, "document");
        return Optional.empty();
    }

    /**
     * Returns the data the calling module keeps on one string.
     *
     * <p>The payload is in the data version Parison last migrated it to: the calling module's current version when the
     * module was installed while the table was read, otherwise the version it was written in. A caller checks
     * {@link ContributedPayload#version()} before it reads the data.
     *
     * @param table the stable id of the table
     * @param entry the stable id of the string within the table
     * @param type  the payload type, one of the calling module's own
     * @return the payload, or empty if the string cannot be found, has no payload of the type, or the type belongs to
     *         another module than the caller
     */
    @NotNull
    Optional<ContributedPayload> payload(@NotNull final String table,
                                         @NotNull final String entry,
                                         @NotNull final PayloadType type);
}
