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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import de.splatgames.parison.module.api.work.ProgressState;
import de.splatgames.parison.module.api.work.WorkCount;
import de.splatgames.parison.module.api.work.WorkQueue;
import de.splatgames.parison.module.api.work.WorkScope;
import de.splatgames.parison.translation.table.TextState;
import de.splatgames.parison.translation.table.TranslationTable;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the work queues of a translation table and the function that counts them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TranslationWorkTest {

    @Test
    @DisplayName("declares the queues with their states, activities and names in three languages, in display order")
    void declaresQueues() {
        assertThat(TranslationWork.QUEUES).extracting(WorkQueue::id).containsExactly("to-translate", "outdated",
                "needs-review", "problems", "to-write", "made-outdated", "without-note", "source-problems");
        assertThat(TranslationWork.QUEUES).extracting(WorkQueue::state).containsExactly(ProgressState.MISSING,
                ProgressState.ATTENTION, ProgressState.IN_PROGRESS, ProgressState.PROBLEM, ProgressState.MISSING,
                ProgressState.ATTENTION, ProgressState.MISSING, ProgressState.PROBLEM);
        assertThat(TranslationWork.QUEUES).extracting(WorkQueue::activities).containsExactly(
                Set.of("translate"), Set.of("translate"), Set.of("review"), Set.of("translate", "review"),
                Set.of("write-source"), Set.of("write-source"), Set.of("write-source"), Set.of("write-source"));
        assertThat(TranslationWork.QUEUES).allSatisfy(queue ->
                assertThat(queue.name().translations()).containsOnlyKeys("de", "ja"));
        assertThat(TranslationWork.TO_TRANSLATE.name().text()).isEqualTo("To translate");
        assertThat(TranslationWork.TO_TRANSLATE.name().translations())
                .isEqualTo(Map.of("de", "Zu übersetzen", "ja", "未翻訳"));
    }

    @Test
    @DisplayName("counts every queue of a table with reviews, per target language and for the source")
    void countsAReviewedTable() {
        assertThat(TranslationWork.of(Fixtures.stateful())).containsExactly(
                WorkCount.of("needs-review", WorkScope.language("de"), 1),
                WorkCount.of("problems", WorkScope.language("de"), 1),
                WorkCount.of("to-translate", WorkScope.language("ja"), 2),
                WorkCount.of("outdated", WorkScope.language("ja"), 1),
                WorkCount.of("made-outdated", WorkScope.language("en"), 1),
                WorkCount.of("without-note", WorkScope.language("en"), 2));
    }

    @Test
    @DisplayName("counts missing texts and drafts, one sent back included, together as to translate")
    void countsDraftsAsToTranslate() {
        final TranslationTable table = Fixtures.stateful();
        final TranslationTable.Entry start = table.entries().getFirst();

        assertThat(start.texts().get("ja").returned()).isPresent();
        assertThat(table.state(start, "ja")).isEqualTo(TextState.DRAFT);
        assertThat(table.state(table.entries().get(1), "ja")).isEqualTo(TextState.MISSING);
        assertThat(TranslationWork.of(table))
                .contains(WorkCount.of("to-translate", WorkScope.language("ja"), 2));
    }

    @Test
    @DisplayName("counts nothing to review in a table without reviews")
    void countsNoReviewWithoutReviews() {
        assertThat(TranslationWork.of(Fixtures.table())).containsExactly(
                WorkCount.of("to-translate", WorkScope.language("de"), 1),
                WorkCount.of("to-translate", WorkScope.language("ja"), 1),
                WorkCount.of("without-note", WorkScope.language("en"), 1));
    }

    @Test
    @DisplayName("the target queues and the done texts of a language add up to the number of entries")
    void targetQueuesAreExclusive() {
        for (final TranslationTable table : List.of(Fixtures.table(), Fixtures.stateful(), sourceWork())) {
            final List<WorkCount> work = TranslationWork.of(table);
            for (final String locale : table.locales()) {
                if (locale.equals(table.sourceLocale())) {
                    continue;
                }
                final long done = table.entries().stream()
                        .filter(entry -> table.state(entry, locale) == TextState.DONE).count();
                final int open = work.stream()
                        .filter(count -> count.scope().equals(Optional.of(WorkScope.language(locale))))
                        .filter(count -> Set.of("to-translate", "outdated", "needs-review", "problems")
                                .contains(count.queue()))
                        .mapToInt(WorkCount::count).sum();
                assertThat(open + done).as("locale %s", locale).isEqualTo(table.entries().size());
            }
        }
    }

    @Test
    @DisplayName("counts the developer's queues: source to write, problems in the source, and entries without a note")
    void countsSourceWork() {
        assertThat(TranslationWork.of(sourceWork())).containsExactly(
                WorkCount.of("to-translate", WorkScope.language("de"), 3),
                WorkCount.of("problems", WorkScope.language("de"), 1),
                WorkCount.of("to-write", WorkScope.language("en"), 2),
                WorkCount.of("without-note", WorkScope.language("en"), 4),
                WorkCount.of("source-problems", WorkScope.language("en"), 2));
    }

    @Test
    @DisplayName("counts a locale that is no well-formed language tag in a plain scope, and the source likewise")
    void countsOddLocalesInPlainScopes() {
        final TranslationTable table = new TranslationTable("en-ab-cd", List.of("en-ab-cd", "de"), List.of(
                TranslationTable.Entry.create("a", Fixtures.texts("en-ab-cd", "A"), Optional.of("A note"))));

        assertThat(TranslationWork.of(table))
                .containsExactly(WorkCount.of("to-translate", WorkScope.language("de"), 1));
        final TranslationTable reversed = new TranslationTable("de", List.of("de", "en-ab-cd"), List.of(
                TranslationTable.Entry.create("a", Fixtures.texts("de", "A"), Optional.empty())));
        assertThat(TranslationWork.of(reversed)).containsExactly(
                WorkCount.of("to-translate", WorkScope.of("en-ab-cd"), 1),
                WorkCount.of("without-note", WorkScope.language("de"), 1));
    }

    @Test
    @DisplayName("counts no work for a table without entries, and only source work for one without targets")
    void countsSmallTables() {
        assertThat(TranslationWork.of(TranslationTable.empty())).isEmpty();
        assertThat(TranslationWork.of(new TranslationTable("en", List.of("en", "de"), List.of()))).isEmpty();
        assertThat(TranslationWork.of(new TranslationTable("en", List.of("en"), List.of(
                TranslationTable.Entry.create("a", Map.of(), Optional.empty())))))
                .containsExactly(WorkCount.of("to-write", WorkScope.language("en"), 1),
                        WorkCount.of("without-note", WorkScope.language("en"), 1));
    }

    @Test
    @DisplayName("rejects a null table")
    void rejectsNull() {
        assertThatNullPointerException().isThrownBy(() -> TranslationWork.of(null));
    }

    /**
     * Returns a table with English as source and German, whose entries cover the developer's queues.
     *
     * <ul>
     *   <li>{@code empty}: no text at all, so the source is to write and the translation to translate;</li>
     *   <li>{@code draft}: the source is a draft, so it is to write;</li>
     *   <li>{@code orphan}: the translation exists and the source does not, a problem on both sides;</li>
     *   <li>{@code long}: the source exceeds the maximum length and the warning is not dismissed; nothing is
     *       translated;</li>
     *   <li>{@code fine}: with a note, nothing to do in the source; {@code blank} has a note of white space only.</li>
     * </ul>
     *
     * @return the table
     */
    @NotNull
    private static TranslationTable sourceWork() {
        final TranslationTable.Text draft = new TranslationTable.Text("Draft", Optional.empty(), true,
                Optional.empty(), List.of(), Optional.empty(), Map.of());
        return new TranslationTable("en", List.of("en", "de"), List.of(
                TranslationTable.Entry.create("empty", Map.of(), Optional.empty()),
                TranslationTable.Entry.create("draft", Map.of("en", draft), Optional.of("A draft")),
                TranslationTable.Entry.create("orphan", Fixtures.texts("de", "Waise"), Optional.empty()),
                new TranslationTable.Entry(Fixtures.START_ID, "long", Fixtures.texts("en", "Far too long"),
                        Optional.empty(), Optional.empty(), OptionalInt.of(3), Map.of(), Map.of()),
                TranslationTable.Entry.create("fine", Fixtures.texts("en", "Fine", "de", "Gut"),
                        Optional.of("Said by the guard")),
                TranslationTable.Entry.create("blank", Fixtures.texts("en", "Blank", "de", "Leer"),
                        Optional.of("  "))));
    }
}
