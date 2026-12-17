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

import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.reference.ReferenceKind;
import de.splatgames.parison.module.api.tool.ToolCall;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.module.api.tool.ToolProvider;
import de.splatgames.parison.module.api.tool.ToolResult;
import de.splatgames.parison.module.api.tool.edit.ToolEdits;
import de.splatgames.parison.translation.api.SpeakerRef;
import de.splatgames.parison.translation.api.agent.AddStrings;
import de.splatgames.parison.translation.api.agent.AddedStrings;
import de.splatgames.parison.translation.table.TextHash;
import de.splatgames.parison.translation.table.TranslationTable;
import de.splatgames.parison.translation.table.owned.ActiveRows;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import org.jetbrains.annotations.NotNull;

/**
 * {@code strings_add}: adds new strings at the end of a table, each with its source text and the translations the
 * agent knows.
 *
 * <p>Every new string gets a new id and is one edit that builds on nothing, so the host refuses it should a string of
 * that id exist. Its translations count as written from its source text. A key the table already has is left alone and
 * reported. A key named twice, a key kept for a string whose document is in the trash, a key, speaker or text that is
 * not valid, or a translation into a language the table does not have fails the whole call, with every problem named.
 *
 * <p>The tool is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class AddStringsTool implements ToolProvider<AddStrings, AddedStrings> {

    /**
     * Creates the tool.
     */
    public AddStringsTool() {
        // Stateless.
    }

    /**
     * Proposes the new strings.
     *
     * @param call the input and the edits
     * @return the strings proposed with their ids, and the keys left alone
     * @throws ToolFailure if the table does not exist or a string is not valid; nothing is proposed then
     */
    @NotNull
    @Override
    public ToolResult<AddedStrings> call(@NotNull final ToolCall<AddStrings> call) throws ToolFailure {
        final AddStrings input = call.input();
        final ProjectDocument<TranslationTable> document = Tables.one(call.documents(), input.table());
        final TranslationTable table = document.content();
        final List<String> wrong = new ArrayList<>();
        final Set<String> keys = new HashSet<>();
        for (final AddStrings.NewString string : input.strings()) {
            check(table, string, keys, wrong);
        }
        if (!wrong.isEmpty()) {
            throw new ToolFailure("Nothing was added: " + String.join("; ", wrong));
        }
        final ToolEdits edits = call.edits();
        final DocumentRef ref = DocumentRef.of(document.id());
        final List<AddedStrings.Added> added = new ArrayList<>();
        final List<String> skipped = new ArrayList<>();
        for (final AddStrings.NewString string : input.strings()) {
            if (table.entry(string.key()).isPresent()) {
                skipped.add(string.key());
                continue;
            }
            final TranslationTable.Entry entry = entry(table, string);
            edits.set(ref, Tables.entryPath(entry.id()), null, Tables.json(entry));
            added.add(new AddedStrings.Added(entry.key(), entry.id()));
        }
        return ToolResult.of(new AddedStrings(added, skipped), edits);
    }

    /**
     * Makes the new string.
     *
     * @param table  the table
     * @param string the string as the agent described it
     * @return the string with a new id
     */
    @NotNull
    private static TranslationTable.Entry entry(@NotNull final TranslationTable table,
                                                @NotNull final AddStrings.NewString string) {
        final Map<String, TranslationTable.Text> texts = new LinkedHashMap<>();
        texts.put(table.sourceLocale(), TranslationTable.Text.of(string.source()));
        final Optional<String> basis = Optional.of(TextHash.of(string.source()));
        for (final String locale : table.locales()) {
            final String text = string.translations().get(locale);
            if (text != null) {
                texts.put(locale, TranslationTable.Text.of(text).edited(text, basis, false));
            }
        }
        return new TranslationTable.Entry(StableIds.next(), string.key(), texts, string.note(), string.speaker(),
                string.maxLength().map(OptionalInt::of).orElse(OptionalInt.empty()), Map.of(), Map.of())
                .withSpeakerRef(string.speakerRef().map(SpeakerRef::of));
    }

    /**
     * Checks one new string and notes what is wrong with it.
     *
     * @param table  the table
     * @param string the string
     * @param keys   the keys named so far, extended by this string's
     * @param wrong  receives a sentence for each problem
     */
    private static void check(@NotNull final TranslationTable table,
                              @NotNull final AddStrings.NewString string,
                              @NotNull final Set<String> keys,
                              @NotNull final List<String> wrong) {
        if (!TranslationTable.isValidKey(string.key())) {
            wrong.add("the key \"" + string.key() + "\" is not valid; a key has 1 to "
                    + TranslationTable.MAX_KEY_LENGTH + " ASCII letters, digits and . _ - : /");
        } else if (!keys.add(string.key())) {
            wrong.add("the key " + string.key() + " is named twice in this call");
        } else if (table.entry(string.key()).filter(entry -> !ActiveRows.isActive(entry)).isPresent()) {
            wrong.add("the key " + string.key() + " is kept for a string whose document is in the trash; choose "
                    + "another key, or restore the document");
        }
        if (string.source().isBlank()) {
            wrong.add("the source text of " + string.key() + " is blank");
        }
        if (string.speaker().isPresent() && !TranslationTable.isValidSpeaker(string.speaker().get())) {
            wrong.add("the speaker of " + string.key() + " is not valid; a speaker has 1 to "
                    + TranslationTable.MAX_SPEAKER_LENGTH + " characters without control characters");
        }
        if (string.speakerRef().isPresent()) {
            final String ref = string.speakerRef().get();
            if (ref.isBlank() || ref.length() > ReferenceKind.MAX_TARGET_LENGTH) {
                wrong.add("the speakerRef of " + string.key() + " is not a document id; an id is not blank and has "
                        + "at most " + ReferenceKind.MAX_TARGET_LENGTH + " characters");
            } else if (string.speaker().isEmpty()) {
                wrong.add("the speakerRef of " + string.key() + " needs the speaker's name in speaker too; the "
                        + "table shows that name wherever nobody names the document");
            }
        }
        for (final Map.Entry<String, String> translation : string.translations().entrySet()) {
            final String language = translation.getKey();
            if (!table.locales().contains(language) || language.equals(table.sourceLocale())) {
                wrong.add("the translation of " + string.key() + " into " + language + " is not one of the table's "
                        + "other languages; they are " + String.join(", ", table.locales().stream()
                        .filter(locale -> !locale.equals(table.sourceLocale())).toList()));
            } else if (translation.getValue().isBlank()) {
                wrong.add("the " + language + " text of " + string.key() + " is blank");
            }
        }
    }
}
