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

package de.splatgames.parison.translation.agent.tool;

import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.translation.TranslationModule;
import de.splatgames.parison.translation.table.TranslationChecks;
import de.splatgames.parison.translation.table.TranslationTable;
import de.splatgames.parison.translation.table.owned.ActiveRows;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * What the Translation tools share: finding tables and strings the caller may read, the places of a table's values,
 * and its values as the table stores them.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Tables {

    /**
     * Orders tables by name, ignoring case, then by id, so pages come in the same order on every call.
     */
    @NotNull
    private static final Comparator<ProjectDocument<TranslationTable>> ORDER = Comparator
            .comparing((ProjectDocument<TranslationTable> table) -> table.name().toLowerCase(Locale.ROOT))
            .thenComparing(ProjectDocument::id);

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private Tables() {
    }

    /**
     * Returns the tables the caller may read, ordered by name.
     *
     * @param documents the caller's documents
     * @return the tables
     * @throws NullPointerException if {@code documents} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public static List<ProjectDocument<TranslationTable>> all(@NotNull final ProjectDocuments documents) {
        final List<ProjectDocument<TranslationTable>> tables =
                new ArrayList<>(documents.documents(TranslationModule.TABLE));
        tables.sort(ORDER);
        return List.copyOf(tables);
    }

    /**
     * Returns one table the caller may read.
     *
     * @param documents the caller's documents
     * @param id        the table's id
     * @return the table
     * @throws ToolFailure          if the caller may read no table of that id
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static ProjectDocument<TranslationTable> one(@NotNull final ProjectDocuments documents,
                                                        @NotNull final String id) throws ToolFailure {
        Objects.requireNonNull(id, "id");
        return documents.documents(TranslationModule.TABLE).stream()
                .filter(table -> table.id().equals(id))
                .findFirst()
                .orElseThrow(() -> new ToolFailure("There is no translation table " + id
                        + "; strings_read lists the tables"));
    }

    /**
     * Returns a string in use of a table by its id.
     *
     * @param table the table
     * @param id    the string's id
     * @return the string, or empty if the table has none of that id or its document is in the trash
     */
    @NotNull
    public static Optional<TranslationTable.Entry> entry(@NotNull final TranslationTable table,
                                                        @NotNull final String id) {
        return ActiveRows.of(table).stream().filter(entry -> entry.id().equals(id)).findFirst();
    }

    /**
     * Says why {@link #entry} finds no string of an id, for the caller's answer.
     *
     * @param table the table
     * @param id    the id it did not find
     * @return a clause naming the string if its document is in the trash, or saying that there is none
     */
    @NotNull
    static String notFound(@NotNull final TranslationTable table, @NotNull final String id) {
        return table.entries().stream().filter(entry -> entry.id().equals(id)).findFirst()
                .map(entry -> "the string " + entry.key() + " belongs to a document in the trash; restore the document "
                        + "to work on its texts")
                .orElseGet(() -> "there is no string " + id + " in the table; strings_read lists them");
    }

    /**
     * Returns the place of a string in a table.
     *
     * @param entry the string's id
     * @return {@code /entries/{entry}}
     */
    @NotNull
    public static DocumentPath entryPath(@NotNull final String entry) {
        return DocumentPath.ROOT.property("entries").element(entry);
    }

    /**
     * Returns the place of a string's text in one language.
     *
     * @param entry    the string's id
     * @param language the language code
     * @return {@code /entries/{entry}/texts/<language>}
     */
    @NotNull
    public static DocumentPath textPath(@NotNull final String entry, @NotNull final String language) {
        return entryPath(entry).property("texts").property(language);
    }

    /**
     * Returns the place of a string's earlier source texts, or of one of them.
     *
     * @param entry the string's id
     * @param hash  the hash of the earlier source text, or {@code null} for all of them
     * @return {@code /entries/{entry}/earlierSources} or {@code /entries/{entry}/earlierSources/<hash>}
     */
    @NotNull
    public static DocumentPath earlierSourcePath(@NotNull final String entry, @Nullable final String hash) {
        final DocumentPath all = entryPath(entry).property("earlierSources");
        return hash == null ? all : all.property(hash);
    }

    /**
     * Writes a text as the table stores it.
     *
     * @param text the text
     * @return its JSON
     * @throws IllegalStateException if the text cannot be written, which a valid text never is
     */
    @NotNull
    public static JsonNode json(@NotNull final TranslationTable.Text text) {
        return TranslationTable.Text.CODEC.encodeStart(JsonNodeOps.INSTANCE, text)
                .getOrThrow(IllegalStateException::new);
    }

    /**
     * Writes a string as the table stores it.
     *
     * @param entry the string
     * @return its JSON
     * @throws IllegalStateException if the string cannot be written, which a valid string never is
     */
    @NotNull
    public static JsonNode json(@NotNull final TranslationTable.Entry entry) {
        return TranslationTable.Entry.CODEC.encodeStart(JsonNodeOps.INSTANCE, entry)
                .getOrThrow(IllegalStateException::new);
    }

    /**
     * Returns the ids of the checks a text fails, leaving out warnings dismissed for it.
     *
     * @param findings the findings of the checks
     * @param text     the text, whose dismissed warnings are left out
     * @return the ids, in the order of the checks
     */
    @NotNull
    @Unmodifiable
    public static List<String> problems(@NotNull final List<TranslationChecks.Finding> findings,
                                        @NotNull final TranslationTable.Text text) {
        return findings.stream()
                .filter(finding -> finding.isError() || !text.dismissed().contains(finding.check().id()))
                .map(finding -> finding.check().id())
                .toList();
    }

    /**
     * Returns a languages' list for messages, such as {@code en, de, ja}.
     *
     * @param table the table
     * @return its languages, joined
     */
    @NotNull
    static String languages(@NotNull final TranslationTable table) {
        return String.join(", ", table.locales());
    }
}
