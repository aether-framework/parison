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

import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.edit.ToolEdits;
import de.splatgames.parison.translation.table.TextHash;
import de.splatgames.parison.translation.table.TranslationTable;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * The texts one call writes into one string, turned into edits the host applies against what the call read.
 *
 * <p>Each text is one edit of its whole place {@code /entries/{id}/texts/<language>}: the base is the text as the
 * call read it (with the text the item names, so an item built on a text that is no longer stored never matches) or
 * nothing for a text the item says is missing, and the value is the whole new text. Since the base covers every field
 * of the text, a review, an approval or a dismissal someone made after the read refuses the edit as well.
 *
 * <p>Changing the source text does what a person's edit does: a translation without a known basis is taken as written
 * from the old source, and the old source is kept as an earlier source text for the translations written from it. An
 * earlier source text the new texts name and the string does not keep yet is added, so an outdated translation always
 * shows what it was written from.
 *
 * <p>Instances are confined to the call that makes them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class EntryEdits {

    /**
     * The table the string is in.
     */
    @NotNull
    private final TranslationTable table;

    /**
     * The string as the call read it.
     */
    @NotNull
    private final TranslationTable.Entry entry;

    /**
     * The texts written, by language: the base and the new text.
     */
    @NotNull
    private final Map<String, Write> writes = new LinkedHashMap<>();

    /**
     * The texts of earlier sources the call knows, by hash.
     */
    @NotNull
    private final Map<String, String> known = new LinkedHashMap<>();

    /**
     * Starts the edits of one string.
     *
     * @param table the table the string is in
     * @param entry the string as read
     */
    EntryEdits(@NotNull final TranslationTable table, @NotNull final TranslationTable.Entry entry) {
        this.table = Objects.requireNonNull(table, "table");
        this.entry = Objects.requireNonNull(entry, "entry");
    }

    /**
     * Returns the string as the call read it.
     *
     * @return the string
     */
    @NotNull
    TranslationTable.Entry entry() {
        return this.entry;
    }

    /**
     * Returns the text a language has after the writes so far.
     *
     * @param language the language code
     * @return the text, or {@code null} if it has none
     */
    @Nullable
    TranslationTable.Text text(@NotNull final String language) {
        final Write write = this.writes.get(language);
        return write != null ? write.value() : this.entry.texts().get(language);
    }

    /**
     * Writes a text of the string.
     *
     * @param language the language code
     * @param base     the text the write builds on, or {@code null} for a text the item says is missing
     * @param value    the new text
     */
    void write(@NotNull final String language,
               @Nullable final TranslationTable.Text base,
               @NotNull final TranslationTable.Text value) {
        this.writes.put(language, new Write(base, value));
    }

    /**
     * Notes the text of an earlier source a written translation may name.
     *
     * @param source the source text
     */
    void knowSource(@NotNull final String source) {
        this.known.putIfAbsent(TextHash.of(source), source);
    }

    /**
     * Tells whether the call writes a text of a language.
     *
     * @param language the language code
     * @return {@code true} if it does
     */
    boolean writes(@NotNull final String language) {
        return this.writes.containsKey(language);
    }

    /**
     * Takes the translations without a basis as written from the old source text, when the call changes the source.
     *
     * @param oldSource the source text the string had
     */
    void outdateFrom(@NotNull final String oldSource) {
        final String hash = TextHash.of(oldSource);
        this.knowSource(oldSource);
        for (final Map.Entry<String, TranslationTable.Text> text : this.entry.texts().entrySet()) {
            final String language = text.getKey();
            if (language.equals(this.table.sourceLocale()) || this.writes.containsKey(language)
                    || text.getValue().basis().isPresent()) {
                continue;
            }
            final TranslationTable.Text current = text.getValue();
            this.write(language, current, new TranslationTable.Text(current.text(), Optional.of(hash),
                    current.draft(), current.approved(), current.dismissed(), current.returned(),
                    current.unknownFields()));
        }
    }

    /**
     * Adds the edits of the string to a call's edits.
     *
     * @param edits    the call's edits
     * @param document the table
     */
    void emit(@NotNull final ToolEdits edits, @NotNull final DocumentRef document) {
        for (final Map.Entry<String, Write> write : this.writes.entrySet()) {
            final Write each = write.getValue();
            edits.set(document, Tables.textPath(this.entry.id(), write.getKey()),
                    each.base() == null ? null : Tables.json(each.base()), Tables.json(each.value()));
        }
        final Map<String, String> earlier = this.missingEarlierSources();
        if (earlier.isEmpty()) {
            return;
        }
        if (this.entry.earlierSources().isEmpty()) {
            final ObjectNode all = JsonNodeFactory.instance.objectNode();
            earlier.forEach(all::put);
            edits.set(document, Tables.earlierSourcePath(this.entry.id(), null), null, all);
        } else {
            earlier.forEach((hash, text) -> edits.setText(document, Tables.earlierSourcePath(this.entry.id(), hash),
                    null, text));
        }
    }

    /**
     * Returns the earlier source texts the new texts name that the string does not keep yet.
     *
     * @return the texts by hash
     */
    @NotNull
    @Unmodifiable
    private Map<String, String> missingEarlierSources() {
        final TranslationTable.Text source = this.text(this.table.sourceLocale());
        final String current = source == null ? null : TextHash.of(source.text());
        final Map<String, String> missing = new LinkedHashMap<>();
        for (final String language : this.table.locales()) {
            final TranslationTable.Text text = this.text(language);
            if (text == null || text.basis().isEmpty()) {
                continue;
            }
            final String basis = text.basis().get();
            final String known = this.known.get(basis);
            if (!basis.equals(current) && known != null && !this.entry.earlierSources().containsKey(basis)) {
                missing.put(basis, known);
            }
        }
        return missing;
    }

    /**
     * One text written.
     *
     * @param base  the text the write builds on, or {@code null} for none
     * @param value the new text
     */
    private record Write(@Nullable TranslationTable.Text base, @NotNull TranslationTable.Text value) {
    }

    /**
     * Returns the text an item claims to replace: the text as read, holding the text the item names.
     *
     * @param read    the text as read, or {@code null} if there was none
     * @param claimed the text the item names
     * @return the text with the claimed text, so a base check fails when the claim is not what is stored
     */
    @NotNull
    static TranslationTable.Text claimed(@Nullable final TranslationTable.Text read, @NotNull final String claimed) {
        if (read == null) {
            return TranslationTable.Text.of(claimed);
        }
        return new TranslationTable.Text(claimed, read.basis(), read.draft(), read.approved(), read.dismissed(),
                read.returned(), read.unknownFields());
    }
}
