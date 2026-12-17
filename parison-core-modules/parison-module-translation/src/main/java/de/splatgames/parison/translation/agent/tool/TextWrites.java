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

import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.ToolCall;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.module.api.tool.ToolResult;
import de.splatgames.parison.module.api.tool.edit.ToolEdits;
import de.splatgames.parison.translation.api.agent.WrittenTranslations;
import de.splatgames.parison.translation.table.TextHash;
import de.splatgames.parison.translation.table.TranslationChecks;
import de.splatgames.parison.translation.table.TranslationTable;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.NotNull;

/**
 * Writes texts of a table for {@code translations_add} and {@code translations_change}: checks the items, turns them
 * into edits against what they build on, and tells what the checks find in the new texts.
 *
 * <p>An item that names the text it replaces builds on that text; one that names none builds on nothing, so the host
 * refuses it when a text arrived meanwhile. An item whose language already holds its new text is left alone. Every
 * written text loses its approval and its reviewer's reason, keeps its dismissed warnings and the fields this version
 * does not know, and is written from the source text the item names: current while that is the string's source text,
 * outdated once it is not. A problem with any item fails the whole call before anything is proposed, with every
 * problem named.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TextWrites {

    /**
     * The check id reported for a text written from a source text that is no longer the string's.
     */
    @NotNull
    static final String OUTDATED = "outdated";

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private TextWrites() {
    }

    /**
     * Writes texts of one table.
     *
     * @param call     the call, for the caller's tables and the edits
     * @param tableId  the table's id
     * @param items    the texts to write
     * @param draft    whether the new texts are drafts
     * @return the output and the edits
     * @throws ToolFailure if the table does not exist or an item is not valid; nothing is proposed then
     */
    @NotNull
    static ToolResult<WrittenTranslations> write(@NotNull final ToolCall<?> call,
                                                 @NotNull final String tableId,
                                                 @NotNull final List<Item> items,
                                                 final boolean draft) throws ToolFailure {
        final ProjectDocument<TranslationTable> document = Tables.one(call.documents(), tableId);
        final TranslationTable table = document.content();
        final List<String> wrong = new ArrayList<>();
        final Set<String> named = new HashSet<>();
        for (final Item item : items) {
            check(table, item, named, wrong);
        }
        if (!wrong.isEmpty()) {
            throw new ToolFailure("Nothing was written: " + String.join("; ", wrong));
        }
        final Map<String, EntryEdits> byEntry = new LinkedHashMap<>();
        final List<WrittenTranslations.Problem> problems = new ArrayList<>();
        int proposed = 0;
        int unchanged = 0;
        for (final Item item : items) {
            final TranslationTable.Entry entry = Tables.entry(table, item.entry()).orElseThrow();
            final EntryEdits edits = byEntry.computeIfAbsent(entry.id(), id -> new EntryEdits(table, entry));
            final TranslationTable.Text current = entry.texts().get(item.language());
            if (current != null && current.text().equals(item.text())) {
                // The text the agent wants is there, whatever it thought it replaces: nothing to write.
                unchanged++;
                continue;
            }
            final TranslationTable.Text base = item.replaces().map(replaced -> EntryEdits.claimed(current, replaced))
                    .orElse(null);
            final boolean isSource = item.language().equals(table.sourceLocale());
            final Optional<String> basis = isSource ? Optional.empty() : item.source().map(TextHash::of);
            final TranslationTable.Text value = (base != null ? base : TranslationTable.Text.of(item.text()))
                    .edited(item.text(), basis, draft);
            edits.write(item.language(), base, value);
            item.source().ifPresent(edits::knowSource);
            if (isSource && current != null && base != null) {
                edits.outdateFrom(current.text());
            }
            proposed++;
            final List<String> checks = new ArrayList<>(Tables.problems(isSource
                    ? TranslationChecks.source(item.text(), entry.maxLength())
                    : TranslationChecks.target(item.source().orElseThrow(), item.text(), entry.maxLength()), value));
            if (!isSource && !basis.equals(table.sourceHash(entry))) {
                checks.add(OUTDATED);
            }
            if (!checks.isEmpty()) {
                problems.add(new WrittenTranslations.Problem(entry.id(), item.language(), checks));
            }
        }
        final ToolEdits edits = call.edits();
        final DocumentRef ref = DocumentRef.of(document.id());
        byEntry.values().forEach(entry -> entry.emit(edits, ref));
        return ToolResult.of(new WrittenTranslations(proposed, unchanged, problems), edits);
    }

    /**
     * Checks one item and notes what is wrong with it.
     *
     * @param table    the table
     * @param item     the item
     * @param named    the strings and languages named so far, extended by this item
     * @param wrong    receives a sentence for each problem
     */
    private static void check(@NotNull final TranslationTable table,
                              @NotNull final Item item,
                              @NotNull final Set<String> named,
                              @NotNull final List<String> wrong) {
        final TranslationTable.Entry entry = Tables.entry(table, item.entry()).orElse(null);
        if (entry == null) {
            wrong.add(Tables.notFound(table, item.entry()));
            return;
        }
        final String what = "the " + item.language() + " text of " + entry.key();
        if (!table.locales().contains(item.language())) {
            wrong.add("the table has no language " + item.language() + "; its languages are "
                    + Tables.languages(table));
            return;
        }
        if (!named.add(entry.id() + '\n' + item.language())) {
            wrong.add(what + " is named twice in this call");
        }
        if (item.text().isBlank()) {
            wrong.add("the new text for " + what + " is blank; a text needs a visible character");
        }
        final boolean isSource = item.language().equals(table.sourceLocale());
        if (!isSource && item.source().isEmpty()) {
            wrong.add(what + " names no source text; name the source text it was written from, as strings_read "
                    + "returned it");
        }
        final TranslationTable.Text current = entry.texts().get(item.language());
        if (item.replaces().isEmpty() && current != null && TranslationTable.isMissing(current)) {
            wrong.add(what + " is blank rather than missing; change it with translations_change, naming the blank "
                    + "text it replaces");
        }
    }

    /**
     * One text to write.
     *
     * @param entry    the string's id
     * @param language the language code
     * @param replaces the text it replaces, or empty for a text the item says is missing
     * @param source   the source text it was written from, or empty for the source language
     * @param text     the new text
     */
    record Item(@NotNull String entry,
                @NotNull String language,
                @NotNull Optional<String> replaces,
                @NotNull Optional<String> source,
                @NotNull String text) {
    }
}
