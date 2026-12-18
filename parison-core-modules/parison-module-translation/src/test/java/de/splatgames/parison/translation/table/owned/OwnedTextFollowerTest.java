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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.document.write.OwnerChange;
import de.splatgames.parison.module.api.document.write.OwnerChange.Fate;
import de.splatgames.parison.module.api.document.write.StoredDocument;
import de.splatgames.parison.module.api.extension.Contributed;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.module.api.testing.Seeds;
import de.splatgames.parison.translation.api.OwnerRef;
import de.splatgames.parison.translation.api.TranslationApi;
import de.splatgames.parison.translation.api.owned.AsideReason;
import de.splatgames.parison.translation.api.owned.DocumentTexts;
import de.splatgames.parison.translation.api.owned.OwnedSlot;
import de.splatgames.parison.translation.api.owned.TextOwner;
import de.splatgames.parison.translation.table.TranslationTable;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Tests that the rows of a document follow the texts it has, that no text is ever lost on the way, and that a text
 * nobody can judge stays as it is.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class OwnedTextFollowerTest {

    /**
     * The module of the plays.
     */
    private static final ModuleId STAGE = ModuleId.of("acme.stage");

    /**
     * A play, whose lines have texts.
     */
    private static final DocumentType<Play> PLAYS = DocumentType.of(STAGE, "play", Play.class);

    /**
     * The play of the tests.
     */
    private static final DocumentRef PLAY = DocumentRef.of("019a0000-0000-7000-8000-0000000000aa");

    /**
     * The speaker of the tests.
     */
    private static final DocumentRef MIRA = DocumentRef.of("019a0000-0000-7000-8000-0000000000bb");

    /**
     * What a line is called whose step nobody knows.
     */
    private static final String UNKNOWN = "?";

    /**
     * What a line is called whose step breaks.
     */
    private static final String BROKEN = "!";

    /**
     * The modules of the project.
     */
    private static final Extensions EXTENSIONS = Extensions.from(List.of(Contributed.of(TranslationApi.TEXT_OWNERS,
            STAGE, TextOwner.of(PLAYS, OwnedTextFollowerTest::texts))));

    /**
     * The follower.
     */
    private final OwnedTextFollower follower = new OwnedTextFollower();

    /**
     * Creates the test.
     */
    OwnedTextFollowerTest() {
        // Nothing to initialize.
    }

    /**
     * Returns the seeds of the random plays.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        return Seeds.of(10, LongStream.range(1, 201).toArray());
    }

    @Test
    @DisplayName("words typed into a line a colleague deletes are kept in either order, and are back with the line")
    void typingWhileDeleting() {
        final Play before = new Play(Map.of("a", "Mira, gate"), List.of("a"));
        final Play deleted = new Play(Map.of(), List.of());
        final TranslationTable typedFirst = this.follow(this.follow(write(table(), "a", "Who goes there?"), before),
                deleted);
        final TranslationTable deletedFirst = this.follow(write(this.follow(write(table(), "a", ""), deleted), "a",
                "Who goes there?"), deleted);

        for (final TranslationTable table : List.of(typedFirst, deletedFirst)) {
            final TranslationTable.Entry aside = row(table, "a");
            assertThat(reasons(aside)).containsExactly(AsideReason.SLOT_GONE);
            assertThat(OwnedRows.source(table, aside)).isEqualTo("Who goes there?");
            final TranslationTable.Entry back = row(this.follow(table, before), "a");
            assertThat(reasons(back)).isEmpty();
            assertThat(OwnedRows.source(table, back)).isEqualTo("Who goes there?");
            assertThat(back.context()).hasValue("Mira, gate");
            assertThat(back.key()).isEqualTo(aside.key());
        }
    }

    @Test
    @DisplayName("a row takes speaker, context, limit and place from its document, and one in step is untouched")
    void followsTheDocument() {
        final TranslationTable.Entry own = TranslationTable.Entry.create("menu.start", Map.of(), Optional.empty());
        TranslationTable table = write(table(), "b", "Second");
        table = with(table, own);
        table = write(table, "a", "First");
        final Map<String, String> lines = new LinkedHashMap<>(Map.of("a", "one", "b", "two"));
        final TranslationTable followed = this.follow(table, new Play(lines, List.of("a", "b")));

        assertThat(followed.entries()).extracting(entry -> entry.owner().map(owner -> owner.ref().slot())
                .orElse(entry.key())).containsExactly("a", "b", "menu.start");
        assertThat(row(followed, "a").speakerRef()).hasValueSatisfying(speaker -> assertThat(speaker.speaker())
                .isEqualTo(MIRA));
        assertThat(row(followed, "a").maxLength()).hasValue(40);
        assertThat(row(followed, "b").context()).hasValue("two");
        assertThat(this.follow(followed, new Play(lines, List.of("a", "b")))).isSameAs(followed);
    }

    @Test
    @DisplayName("a step nobody knows and one that breaks keep their rows as they are")
    void keepsWhatItCannotJudge() {
        final Map<String, String> known = new LinkedHashMap<>(Map.of("x.a", "one", "y.a", "two", "z", "three"));
        TranslationTable table = table();
        for (final String line : known.keySet()) {
            table = write(table, line, "Text of " + line);
        }
        final TranslationTable followed = this.follow(table, new Play(known, List.of("x.a", "y.a", "z")));
        final TranslationTable after = this.follow(followed, new Play(Map.of("x.", UNKNOWN, "y.", BROKEN),
                List.of("x.", "y.")));

        assertThat(row(after, "x.a")).isEqualTo(row(followed, "x.a"));
        assertThat(row(after, "y.a")).isEqualTo(row(followed, "y.a"));
        assertThat(reasons(row(after, "z"))).containsExactly(AsideReason.SLOT_GONE);
    }

    @Test
    @DisplayName("a document that cannot be read throws, so that nothing is judged by it; a foreign type has no part")
    void unreadable() {
        final Extensions failing = Extensions.from(List.of(Contributed.of(TranslationApi.TEXT_OWNERS, STAGE,
                TextOwner.of(PLAYS, play -> {
                    throw new IllegalStateException("cannot be read");
                }))));
        final StoredDocument play = StoredDocument.of(PLAY, PLAYS, new Play(Map.of(), List.of()));

        assertThatIllegalStateException().isThrownBy(() -> this.follower.part(play, failing));
        assertThat(this.follower.part(play, Extensions.none())).isEmpty();
        assertThat(this.follower.part(play, Extensions.from(List.of(Contributed.of(TranslationApi.TEXT_OWNERS,
                ModuleId.of("acme.other"), TextOwner.of(PLAYS, OwnedTextFollowerTest::texts))))))
                .as("only the module of the type names its texts").isEmpty();
    }

    @Test
    @DisplayName("a play with 5,000 lines is followed within the time a save has for it")
    void large() {
        final List<TranslationTable.Entry> entries = new ArrayList<>();
        final Map<String, String> lines = new LinkedHashMap<>();
        final List<String> order = new ArrayList<>();
        for (int index = 0; index < 5_000; index++) {
            final String line = "l" + index;
            entries.add(OwnedRows.newRow(table(), owner(line), "play.l" + index, Optional.of("Line " + index)));
            lines.put(line, "Scene " + index);
            order.add(line);
        }
        TranslationTable table = this.follow(table().withEntries(entries), new Play(lines, order));
        long best = Long.MAX_VALUE;
        for (int round = 0; round < 10; round++) {
            Collections.rotate(order, 1);
            final Play play = new Play(lines, List.copyOf(order));
            final long start = System.nanoTime();
            table = this.follow(table, play);
            best = Math.min(best, System.nanoTime() - start);
        }

        assertThat(table.entries()).hasSize(5_000);
        assertThat(best / 1_000_000)
                .as("milliseconds for 5,000 rows").isLessThan(Patience.of(Duration.ofMillis(250)).toMillis());
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("whatever happens in whatever order, each typed text is kept and in use exactly while its line is")
    void anyOrder(final long seed) {
        final Random random = new Random(seed);
        final Map<String, String> lines = new LinkedHashMap<>();
        final List<Map<String, String>> past = new ArrayList<>(List.of(Map.of()));
        final Map<String, String> typed = new LinkedHashMap<>();
        boolean trashed = false;
        TranslationTable table = table();
        for (int step = 0; step < 80; step++) {
            final String line = "l" + random.nextInt(8);
            final String words = "words " + step;
            switch (random.nextInt(7)) {
                case 0, 1 -> {
                    table = write(table, line, words);
                    typed.put(line, words);
                    table = trashed ? OwnedRows.follow(table, fate(Fate.TRASHED)) : table;
                }
                case 2 -> {
                    past.add(Map.copyOf(lines));
                    lines.put(line, "context " + step);
                }
                case 3 -> {
                    past.add(Map.copyOf(lines));
                    lines.remove(line);
                }
                case 4 -> {
                    final Map<String, String> undone = past.get(random.nextInt(past.size()));
                    lines.clear();
                    lines.putAll(undone);
                }
                case 5 -> {
                    trashed = !trashed;
                    table = OwnedRows.follow(table, fate(trashed ? Fate.TRASHED
                            : Fate.RESTORED));
                }
                default -> Collections.shuffle(past, random);
            }
            final List<String> order = new ArrayList<>(lines.keySet());
            Collections.shuffle(order, random);
            table = trashed ? table : this.follow(table, new Play(Map.copyOf(lines), order));
            check(table, typed, trashed ? null : lines, trashed ? null : order, seed + "/" + step);
        }
        final TranslationTable removed = OwnedRows.follow(table, fate(Fate.REMOVED));
        assertThat(removed.entries()).allSatisfy(entry -> assertThat(reasons(entry))
                .contains(AsideReason.OWNER_REMOVED));
        assertThat(this.follow(removed, new Play(lines, List.copyOf(lines.keySet())))).isSameAs(removed);
    }

    /**
     * Checks a table against what was typed and what the play has.
     *
     * @param table the table
     * @param typed the last words typed into each line
     * @param lines the lines of the play, or {@code null} while it is in the trash
     * @param order the order of the lines, or {@code null} while it is in the trash
     * @param when  the step, for the message
     */
    private static void check(@NotNull final TranslationTable table, @NotNull final Map<String, String> typed,
                              @Nullable final Map<String, String> lines, @Nullable final List<String> order,
                              @NotNull final String when) {
        assertThat(table.entries()).as(when).hasSize(typed.size());
        typed.forEach((line, words) -> {
            final TranslationTable.Entry entry = row(table, line);
            assertThat(OwnedRows.source(table, entry)).as(when + ": words of " + line).isEqualTo(words);
            assertThat(reasons(entry).contains(AsideReason.OWNER_TRASHED)).as(when).isEqualTo(lines == null);
            if (lines != null) {
                assertThat(reasons(entry).contains(AsideReason.SLOT_GONE)).as(when + ": " + line)
                        .isEqualTo(!lines.containsKey(line));
                if (lines.containsKey(line)) {
                    assertThat(entry.context()).as(when).hasValue(lines.get(line));
                }
            }
        });
        if (order != null) {
            assertThat(ActiveRows.of(table)).as(when + ": order").extracting(entry -> entry.owner().orElseThrow()
                    .ref().slot()).containsExactlyElementsOf(order.stream().filter(typed::containsKey).toList());
        }
    }

    /**
     * Returns a change of the play's fate.
     *
     * @param fate the fate
     * @return the change
     */
    @NotNull
    private static OwnerChange fate(@NotNull final Fate fate) {
        return new OwnerChange(Set.of(PLAY), fate);
    }

    /**
     * Follows a play as Parison does.
     *
     * @param table the table
     * @param play  the play
     * @return the table in step
     */
    @NotNull
    private TranslationTable follow(@NotNull final TranslationTable table, @NotNull final Play play) {
        return this.follower.follow(table, PLAY, this.follower.part(StoredDocument.of(PLAY, PLAYS, play), EXTENSIONS)
                .orElseThrow());
    }

    /**
     * Names the texts of a play.
     *
     * @param play the play
     * @return its texts
     */
    @NotNull
    private static DocumentTexts texts(@NotNull final Play play) {
        final DocumentTexts.Builder texts = DocumentTexts.builder();
        for (final String line : play.order()) {
            final String context = play.lines().get(line);
            switch (context) {
                case UNKNOWN -> texts.keep(line);
                case BROKEN -> texts.within(line, inner -> {
                    throw new IllegalStateException("The step breaks");
                });
                default -> texts.slot(OwnedSlot.of(line).speaker(MIRA).context(context).maxLength(40));
            }
        }
        return texts.build();
    }

    /**
     * Returns an empty table.
     *
     * @return the table
     */
    @NotNull
    private static TranslationTable table() {
        return new TranslationTable("en", List.of("en", "de"), List.of());
    }

    /**
     * Returns the owner of a line's text.
     *
     * @param line the line
     * @return the owner
     */
    @NotNull
    private static OwnerRef owner(@NotNull final String line) {
        return new OwnerRef(PLAY, line, STAGE);
    }

    /**
     * Writes a line's text as the action does, whether the line is there or not.
     *
     * @param table the table
     * @param line  the line
     * @param words the words
     * @return the table with them
     */
    @NotNull
    private static TranslationTable write(@NotNull final TranslationTable table, @NotNull final String line,
                                          @NotNull final String words) {
        final Optional<TranslationTable.Entry> row = OwnedRows.find(table, owner(line));
        if (row.isEmpty()) {
            return with(table, OwnedRows.newRow(table, owner(line), OwnedRows.uniqueKey(table, "play", line),
                    Optional.of(words)));
        }
        return table.withEntries(table.entries().stream().map(entry -> entry.equals(row.get())
                ? OwnedRows.withSource(table, entry, words) : entry).toList());
    }

    /**
     * Returns a table with one more row.
     *
     * @param table the table
     * @param entry the row
     * @return the table
     */
    @NotNull
    private static TranslationTable with(@NotNull final TranslationTable table,
                                         @NotNull final TranslationTable.Entry entry) {
        final List<TranslationTable.Entry> entries = new ArrayList<>(table.entries());
        entries.add(entry);
        return table.withEntries(entries);
    }

    /**
     * Returns the row of a line.
     *
     * @param table the table
     * @param line  the line
     * @return the row
     */
    @NotNull
    private static TranslationTable.Entry row(@NotNull final TranslationTable table, @NotNull final String line) {
        return OwnedRows.find(table, owner(line)).orElseThrow();
    }

    /**
     * Returns why a row is aside.
     *
     * @param entry the row
     * @return the reasons
     */
    @NotNull
    private static Set<AsideReason> reasons(@NotNull final TranslationTable.Entry entry) {
        return new TreeSet<>(entry.owner().orElseThrow().aside());
    }

    /**
     * A play.
     *
     * @param lines the context of each line, or {@value #UNKNOWN} and {@value #BROKEN} for a step that cannot be read
     * @param order the lines in reading order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Play(@NotNull Map<String, String> lines, @NotNull List<String> order) {
    }
}
