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

import de.splatgames.parison.module.api.work.ProgressFacet;
import de.splatgames.parison.module.api.work.ProgressState;
import de.splatgames.parison.module.api.work.WorkCount;
import de.splatgames.parison.module.api.work.WorkQueue;
import de.splatgames.parison.module.api.work.WorkScope;
import de.splatgames.parison.translation.table.TextState;
import de.splatgames.parison.translation.table.TranslationTable;
import de.splatgames.parison.translation.table.owned.ActiveRows;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The activities of the Translation module and the work queues of a translation table, with the function that counts
 * them.
 *
 * <p>Three kinds of people work on a table, and each has their own questions:
 * <ul>
 *   <li>A translator ({@value #TRANSLATE}) works in one target language and asks what is left in it:
 *       {@link #TO_TRANSLATE}, {@link #OUTDATED} and {@link #PROBLEMS}.</li>
 *   <li>A reviewer ({@value #REVIEW}) works in one target language and asks what was translated and not yet checked:
 *       {@link #NEEDS_REVIEW}, and the {@link #PROBLEMS} they share with the translator.</li>
 *   <li>The developer or writer ({@value #WRITE_SOURCE}) writes and changes the source texts and asks what their
 *       changes did and what translators lack: {@link #TO_WRITE}, {@link #MADE_OUTDATED}, {@link #WITHOUT_NOTE} and
 *       {@link #SOURCE_PROBLEMS}.</li>
 * </ul>
 *
 * <h2>Counting</h2>
 * {@link #of(TranslationTable)} counts the queues of the target languages per language, from the
 * {@linkplain TranslationTable#state(TranslationTable.Entry, String) state} of each text, so a text sits in exactly
 * one of them and the counts of a language add up with its done texts to the number of entries, as its progress
 * does. A text whose document is in the trash is nobody's work: it counts in no queue and no progress until the
 * document is restored.
 * <ul>
 *   <li>{@link #TO_TRANSLATE}: {@link TextState#MISSING} and {@link TextState#DRAFT}; a text a reviewer sent back is a
 *       draft again and is counted here;</li>
 *   <li>{@link #OUTDATED}: {@link TextState#OUTDATED};</li>
 *   <li>{@link #NEEDS_REVIEW}: {@link TextState#REVIEW}, which only a table that asks for reviews has;</li>
 *   <li>{@link #PROBLEMS}: {@link TextState#PROBLEM}.</li>
 * </ul>
 * The source queues are counted per entry, in the scope of the source language, because the developer works in it:
 * <ul>
 *   <li>{@link #TO_WRITE}: the source text is a draft, or missing while no translation exists either;</li>
 *   <li>{@link #MADE_OUTDATED}: at least one translation is {@linkplain TextState#OUTDATED outdated} by a change of the
 *       source text;</li>
 *   <li>{@link #WITHOUT_NOTE}: the entry has no note, or only white space, so translators guess what it means;</li>
 *   <li>{@link #SOURCE_PROBLEMS}: a check of the source text fails and is not dismissed, or the source text is
 *       missing while a translation exists.</li>
 * </ul>
 * {@link #TO_WRITE} and {@link #SOURCE_PROBLEMS} never count the same entry; an entry can be in
 * {@link #MADE_OUTDATED} or {@link #WITHOUT_NOTE} as well as in another source queue, because those answer separate
 * questions. A scope is a {@linkplain WorkScope#language(String) language} when the locale is a well-formed language
 * tag and a {@linkplain WorkScope#of(String) plain} one with the locale as written otherwise, as the progress facets
 * are. Queues without open work are left out.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TranslationModule
 */
public final class TranslationWork {

    /**
     * The activity of translating the texts into one language.
     */
    public static final String TRANSLATE = "translate";

    /**
     * The activity of reviewing the translations of one language: approving them or sending them back.
     */
    public static final String REVIEW = "review";

    /**
     * The activity of writing and changing the source texts, usually the developer's or the writer's.
     */
    public static final String WRITE_SOURCE = "write-source";

    /**
     * Texts with no translation yet, or a draft not confirmed, including texts a reviewer sent back.
     */
    public static final WorkQueue TO_TRANSLATE = WorkQueue.of("to-translate", ProgressState.MISSING, "To translate")
            .named("de", "Zu übersetzen")
            .named("ja", "未翻訳")
            .forActivities(TRANSLATE);

    /**
     * Translations whose source text changed after they were written.
     */
    public static final WorkQueue OUTDATED = WorkQueue.of("outdated", ProgressState.ATTENTION, "Outdated")
            .named("de", "Veraltet")
            .named("ja", "要更新")
            .forActivities(TRANSLATE);

    /**
     * Confirmed translations waiting for a reviewer, in a table that asks for reviews.
     */
    public static final WorkQueue NEEDS_REVIEW = WorkQueue.of("needs-review", ProgressState.IN_PROGRESS,
                    "Needs review")
            .named("de", "Zu prüfen")
            .named("ja", "要レビュー")
            .forActivities(REVIEW);

    /**
     * Translations a check finds likely wrong, or written against a missing source text.
     */
    public static final WorkQueue PROBLEMS = WorkQueue.of("problems", ProgressState.PROBLEM, "Problems")
            .named("de", "Probleme")
            .named("ja", "問題あり")
            .forActivities(TRANSLATE, REVIEW);

    /**
     * Entries whose source text is still to be written or confirmed.
     */
    public static final WorkQueue TO_WRITE = WorkQueue.of("to-write", ProgressState.MISSING, "Source to write")
            .named("de", "Ausgangstext zu schreiben")
            .named("ja", "原文が未作成")
            .forActivities(WRITE_SOURCE);

    /**
     * Entries whose source change left at least one translation outdated.
     */
    public static final WorkQueue MADE_OUTDATED = WorkQueue.of("made-outdated", ProgressState.ATTENTION,
                    "Made translations outdated")
            .named("de", "Übersetzungen veraltet")
            .named("ja", "翻訳が要更新に")
            .forActivities(WRITE_SOURCE);

    /**
     * Entries without a note, whose meaning translators have to guess.
     *
     * <p>Only the people who write the source can write notes, so only they see this queue; to anybody else it would
     * be a chore they cannot do.
     */
    public static final WorkQueue WITHOUT_NOTE = WorkQueue.of("without-note", ProgressState.MISSING,
                    "Notes to write")
            .named("de", "Notizen zu schreiben")
            .named("ja", "メモが未作成")
            .forActivities(WRITE_SOURCE)
            .exclusiveToActivities();

    /**
     * Entries whose source text fails a check, or is missing while translations exist.
     */
    public static final WorkQueue SOURCE_PROBLEMS = WorkQueue.of("source-problems", ProgressState.PROBLEM,
                    "Problems in the source")
            .named("de", "Probleme im Ausgangstext")
            .named("ja", "原文の問題")
            .forActivities(WRITE_SOURCE);

    /**
     * Every queue in the order people see them: the translator's and the reviewer's first, then the developer's.
     */
    @NotNull
    @Unmodifiable
    public static final List<WorkQueue> QUEUES = List.of(TO_TRANSLATE, OUTDATED, NEEDS_REVIEW, PROBLEMS, TO_WRITE,
            MADE_OUTDATED, WITHOUT_NOTE, SOURCE_PROBLEMS);

    /**
     * Prevents instantiation; the class only offers constants and the counting function.
     */
    private TranslationWork() {
    }

    /**
     * Counts the open work of a table, as described on {@link TranslationWork}.
     *
     * <p>The counts come in the order of {@link TranslationTable#locales()} for the target languages, each language
     * with its queues in the order of {@link #QUEUES}, followed by the source queues. A table with only its source
     * locale has no target queues; a table without entries has no work at all.
     *
     * @param table the table
     * @return the counts above zero, each queue at most once per scope
     * @throws NullPointerException if {@code table} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public static List<WorkCount> of(@NotNull final TranslationTable table) {
        Objects.requireNonNull(table, "table");
        final String source = table.sourceLocale();
        final List<String> targets = table.locales().stream().filter(locale -> !locale.equals(source)).toList();
        final List<Map<TextState, Integer>> states = new ArrayList<>(targets.size());
        targets.forEach(locale -> states.add(new EnumMap<>(TextState.class)));
        int toWrite = 0;
        int madeOutdated = 0;
        int withoutNote = 0;
        int sourceProblems = 0;
        for (final TranslationTable.Entry entry : ActiveRows.of(table)) {
            boolean translated = false;
            boolean outdated = false;
            for (int index = 0; index < targets.size(); index++) {
                final String locale = targets.get(index);
                final TextState state = table.state(entry, locale);
                states.get(index).merge(state, 1, Integer::sum);
                translated |= !TranslationTable.isMissing(entry.texts().get(locale));
                outdated |= state == TextState.OUTDATED;
            }
            final TextState state = table.state(entry, source);
            if (state == TextState.PROBLEM || (state == TextState.MISSING && translated)) {
                sourceProblems++;
            } else if (state == TextState.MISSING || state == TextState.DRAFT) {
                toWrite++;
            }
            if (outdated) {
                madeOutdated++;
            }
            if (entry.note().filter(note -> !note.isBlank()).isEmpty()) {
                withoutNote++;
            }
        }
        final List<WorkCount> counts = new ArrayList<>();
        for (int index = 0; index < targets.size(); index++) {
            final Map<TextState, Integer> counted = states.get(index);
            final WorkScope scope = scope(targets.get(index));
            add(counts, TO_TRANSLATE, scope, counted.getOrDefault(TextState.MISSING, 0)
                    + counted.getOrDefault(TextState.DRAFT, 0));
            add(counts, OUTDATED, scope, counted.getOrDefault(TextState.OUTDATED, 0));
            add(counts, NEEDS_REVIEW, scope, counted.getOrDefault(TextState.REVIEW, 0));
            add(counts, PROBLEMS, scope, counted.getOrDefault(TextState.PROBLEM, 0));
        }
        final WorkScope scope = scope(source);
        add(counts, TO_WRITE, scope, toWrite);
        add(counts, MADE_OUTDATED, scope, madeOutdated);
        add(counts, WITHOUT_NOTE, scope, withoutNote);
        add(counts, SOURCE_PROBLEMS, scope, sourceProblems);
        return List.copyOf(counts);
    }

    /**
     * Returns how far a table is translated, over the same texts the queues count.
     *
     * @param table the table
     * @return the {@linkplain TranslationTable#progress() progress} of the table without its texts whose document is
     *         in the trash
     * @throws NullPointerException if {@code table} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public static List<ProgressFacet> progress(@NotNull final TranslationTable table) {
        return ActiveRows.only(table).progress();
    }

    /**
     * Returns the scope of a locale's work: a language when the locale is a well-formed language tag, a plain scope
     * otherwise.
     *
     * @param locale the locale
     * @return the scope
     */
    @NotNull
    private static WorkScope scope(@NotNull final String locale) {
        return ProgressFacet.isLanguageTag(locale) ? WorkScope.language(locale) : WorkScope.of(locale);
    }

    /**
     * Adds a count if anything is open.
     *
     * @param counts the counts so far
     * @param queue  the queue
     * @param scope  the scope
     * @param count  how many items are open
     */
    private static void add(@NotNull final List<WorkCount> counts,
                            @NotNull final WorkQueue queue,
                            @NotNull final WorkScope scope,
                            final int count) {
        if (count > 0) {
            counts.add(WorkCount.of(queue.id(), scope, count));
        }
    }
}
