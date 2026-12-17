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
import de.splatgames.parison.module.api.tool.ToolProvider;
import de.splatgames.parison.module.api.tool.ToolResult;
import de.splatgames.parison.module.api.tool.edit.ToolEdits;
import de.splatgames.parison.translation.api.agent.ReviewTranslations;
import de.splatgames.parison.translation.api.agent.ReviewTranslations.Verdict;
import de.splatgames.parison.translation.api.agent.ReviewedTranslations;
import de.splatgames.parison.translation.table.TextHash;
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
 * {@code translations_review}: approves translations or sends them back, each against the text it judged.
 *
 * <p>Approving does what a reviewer's approval in Parison does: the approval becomes the hash of the text, the text
 * is confirmed and no longer sent back, and it counts as written from the source text the item names, so approving
 * an outdated translation against the current source makes it current. Sending back makes the text a draft again
 * without its approval, with the reason. Each edit builds on the whole text as read with the text the item judged, so
 * a text changed, approved or sent back after the read refuses the call. A verdict the text already stands as is left
 * alone.
 *
 * <p>The tool is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ReviewTranslationsTool implements ToolProvider<ReviewTranslations, ReviewedTranslations> {

    /**
     * Creates the tool.
     */
    public ReviewTranslationsTool() {
        // Stateless.
    }

    /**
     * Proposes the verdicts.
     *
     * @param call the input and the edits
     * @return how many translations the call proposed to approve and to send back, and how many stood already
     * @throws ToolFailure if the table does not exist or an item is not valid; nothing is proposed then
     */
    @NotNull
    @Override
    public ToolResult<ReviewedTranslations> call(@NotNull final ToolCall<ReviewTranslations> call)
            throws ToolFailure {
        final ReviewTranslations input = call.input();
        final ProjectDocument<TranslationTable> document = Tables.one(call.documents(), input.table());
        final TranslationTable table = document.content();
        final List<String> wrong = new ArrayList<>();
        final Set<String> named = new HashSet<>();
        for (final ReviewTranslations.Item item : input.items()) {
            check(table, item, named, wrong);
        }
        if (!wrong.isEmpty()) {
            throw new ToolFailure("Nothing was reviewed: " + String.join("; ", wrong));
        }
        final Map<String, EntryEdits> byEntry = new LinkedHashMap<>();
        int approved = 0;
        int sentBack = 0;
        int unchanged = 0;
        for (final ReviewTranslations.Item item : input.items()) {
            final TranslationTable.Entry entry = Tables.entry(table, item.entry()).orElseThrow();
            final TranslationTable.Text current = entry.texts().get(item.language());
            final TranslationTable.Text judged = EntryEdits.claimed(current, item.text());
            final TranslationTable.Text value = item.verdict() == Verdict.APPROVE
                    ? new TranslationTable.Text(judged.text(), item.source().map(TextHash::of), false,
                    Optional.of(TextHash.of(judged.text())), judged.dismissed(), Optional.empty(),
                    judged.unknownFields())
                    : new TranslationTable.Text(judged.text(), judged.basis(), true, Optional.empty(),
                    judged.dismissed(), item.reason(), judged.unknownFields());
            if (value.equals(current)) {
                unchanged++;
                continue;
            }
            final EntryEdits edits = byEntry.computeIfAbsent(entry.id(), id -> new EntryEdits(table, entry));
            edits.write(item.language(), judged, value);
            item.source().ifPresent(edits::knowSource);
            if (item.verdict() == Verdict.APPROVE) {
                approved++;
            } else {
                sentBack++;
            }
        }
        final ToolEdits edits = call.edits();
        final DocumentRef ref = DocumentRef.of(document.id());
        byEntry.values().forEach(entry -> entry.emit(edits, ref));
        return ToolResult.of(new ReviewedTranslations(approved, sentBack, unchanged), edits);
    }

    /**
     * Checks one verdict and notes what is wrong with it.
     *
     * @param table the table
     * @param item  the verdict
     * @param named the strings and languages named so far, extended by this item
     * @param wrong receives a sentence for each problem
     */
    private static void check(@NotNull final TranslationTable table,
                              @NotNull final ReviewTranslations.Item item,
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
        if (item.language().equals(table.sourceLocale())) {
            wrong.add(item.language() + " is the table's source language; source texts are not reviewed");
        }
        if (!named.add(entry.id() + '\n' + item.language())) {
            wrong.add(what + " is named twice in this call");
        }
        if (item.verdict() == Verdict.APPROVE && item.source().isEmpty()) {
            wrong.add("approving " + what + " needs the source text it was judged against, as strings_read "
                    + "returned it");
        }
    }
}
