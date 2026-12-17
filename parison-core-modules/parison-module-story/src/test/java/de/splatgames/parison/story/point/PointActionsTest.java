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

package de.splatgames.parison.story.point;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.action.ActionRef;
import de.splatgames.parison.module.api.action.NewDocument;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.testing.ActionRunResult;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.story.StoryModule;
import de.splatgames.parison.story.api.KeptFields;
import de.splatgames.parison.story.api.StoryApi;
import de.splatgames.parison.story.api.point.Agreement;
import de.splatgames.parison.story.api.point.Note;
import de.splatgames.parison.story.api.point.PointContent;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests {@link PointActions}: a point is made once, a move changes only the order, and nothing that is refused
 * leaves a trace.
 *
 * @author Erik Pförtner
 */
final class PointActionsTest {

    /**
     * The id of a first point.
     */
    private static final String FIRST = "0190a1b2-c3d4-7e5f-8a9b-0000000000a1";

    /**
     * The id of a second point.
     */
    private static final String SECOND = "0190a1b2-c3d4-7e5f-8a9b-0000000000a2";

    /**
     * The module under test.
     */
    private static final ModuleTester STORY = ModuleTester.of(StoryModule.class);

    /**
     * Makes a stored point with a note.
     *
     * @param id    the document id
     * @param name  the document's name
     * @param title the title
     * @param rank  the rank
     * @return the document
     */
    @NotNull
    private static ProjectDocument<PointContent> point(@NotNull final String id, @NotNull final String name,
                                                       @NotNull final String title, @NotNull final String rank) {
        return new ProjectDocument<>(StoryApi.POINT, id, name, new PointContent(title, "More", "", rank, List.of(),
                List.of(), List.of(), Agreement.DRAFTED, List.of(new Note("n1", "Keep me", KeptFields.NONE)),
                List.of(), KeptFields.NONE));
    }

    /**
     * Runs an action.
     *
     * @param action    the action
     * @param input     the input
     * @param documents the documents the person sees
     * @param <I>       the input type
     * @param <O>       the output type
     * @return the run's result
     */
    @NotNull
    @SafeVarargs
    private static <I extends Record, O extends Record> ActionRunResult<O> run(
            @NotNull final ActionRef<I, O> action, @NotNull final I input,
            @NotNull final ProjectDocument<PointContent>... documents) {
        return STORY.action(action).documents(documents).run(input);
    }

    /**
     * Makes the input for one new point.
     *
     * @param id    the id the browser chose
     * @param title the sentence
     * @param rank  the rank
     * @return the input
     */
    @NotNull
    private static PointActions.Create create(@NotNull final String id, @NotNull final String title,
                                              @NotNull final String rank) {
        return new PointActions.Create(List.of(new PointActions.Sentence(id, title, rank, Optional.empty())),
                Optional.empty());
    }

    @Test
    @DisplayName("one sentence makes a point under the id of the browser, named after it and otherwise empty")
    void creates() {
        final ActionRunResult<PointActions.Stored> result = run(PointActions.CREATE,
                create(FIRST, "  Juno finds the lighthouse empty. ", "Vk3"));

        result.applied().assertStored();
        final PointContent content = result.applied().document(StoryApi.POINT, FIRST);
        assertThat(content.title()).isEqualTo("Juno finds the lighthouse empty.");
        assertThat(content.rank()).isEqualTo("Vk3");
        assertThat(content.state()).isEqualTo(Agreement.IDEA);
        assertThat(content.summary()).isEmpty();
        assertThat(result.requireOutput().count()).isEqualTo(1);
    }

    @Test
    @DisplayName("points without a rank go after every point there is, in the order asked, also in an empty story")
    void createsAtTheEnd() {
        final String third = "0190a1b2-c3d4-7e5f-8a9b-0000000000a3";
        final ActionRunResult<PointActions.Stored> after = run(PointActions.CREATE, new PointActions.Create(List.of(
                new PointActions.Sentence(SECOND, "The storm breaks", "", Optional.empty()),
                new PointActions.Sentence(third, "The ship sinks", "", Optional.empty())), Optional.empty()),
                point(FIRST, "Landing", "Juno lands at night", "Vk3"));
        final ActionRunResult<PointActions.Stored> empty = run(PointActions.CREATE,
                PointActions.wanted(new NewDocument("The storm breaks", Optional.empty())));

        after.applied().assertStored();
        assertThat(after.applied().document(StoryApi.POINT, SECOND).rank()).isEqualTo("W");
        assertThat(after.applied().document(StoryApi.POINT, third).rank()).isEqualTo("X");
        empty.applied().assertStored();
        assertThat(empty.edits()).hasSize(1);
        assertThat(PointActions.rankAfter("z")).isEqualTo("z1");
        assertThat(PointActions.rankAfter("zzV")).isEqualTo("zzW");
    }

    @Test
    @DisplayName("asking again after a lost answer changes nothing, even after the point was moved and rewritten")
    void createsOnce() {
        final ActionRunResult<PointActions.Stored> again = run(PointActions.CREATE,
                create(FIRST, "Juno arrives", "Vk3"), point(FIRST, "Landing", "Juno lands at night", "a"));

        again.applied().assertStored();
        assertThat(again.requireOutput()).as("the answer is the one of the first time").isEqualTo(
                new PointActions.Stored(1));
        assertThat(again.applied().document(StoryApi.POINT, FIRST))
                .isEqualTo(point(FIRST, "Landing", "Juno lands at night", "a").content());
    }

    @Test
    @DisplayName("the same sentence at the same rank under another id is another point")
    void neverSwallowsASentence() {
        final ActionRunResult<PointActions.Stored> result = run(PointActions.CREATE,
                create(SECOND, "Juno arrives", "Vk3"), point(FIRST, "Juno arrives", "Juno arrives", "Vk3"));

        result.applied().assertStored();
        assertThat(result.applied().document(StoryApi.POINT, SECOND).title()).isEqualTo("Juno arrives");
        assertThat(result.applied().document(StoryApi.POINT, FIRST).summary()).isEqualTo("More");
    }

    @Test
    @DisplayName("a blank sentence, a broken rank or an id that is none makes nothing")
    void refuses() {
        for (final PointActions.Create input : List.of(create(FIRST, " \n ", "V"), create(FIRST, "Juno", "V0"),
                create(FIRST, "Juno", "V/"), create(FIRST, "x".repeat(100_001), "V"), create("p1", "Juno", "V"),
                new PointActions.Create(List.of(), Optional.empty()))) {
            final ActionRunResult<PointActions.Stored> result = run(PointActions.CREATE, input);
            assertThat(result.failed()).isTrue();
            assertThat(result.edits()).isEmpty();
        }
    }

    @Test
    @DisplayName("a paste is made whole or not at all, up to its limit")
    void createsTogether() {
        final List<PointActions.Sentence> lines = new ArrayList<>();
        for (int line = 0; line <= PointActions.MAX_CREATED; line++) {
            lines.add(new PointActions.Sentence("0190a1b2-c3d4-7e5f-8a9b-%012x".formatted(line), "Line " + line,
                    "V" + (line + 1001), Optional.empty()));
        }
        final List<PointActions.Sentence> most = lines.subList(0, PointActions.MAX_CREATED).stream()
                .map(line -> line.rank().endsWith("0") ? new PointActions.Sentence(line.id(), line.title(),
                        line.rank() + "1", line.slotId()) : line).toList();
        final ActionRunResult<PointActions.Stored> all = run(PointActions.CREATE,
                new PointActions.Create(most, Optional.empty()));
        all.applied().assertStored();
        assertThat(all.edits()).hasSize(PointActions.MAX_CREATED);

        final PointActions.Sentence good = most.getFirst();
        for (final List<PointActions.Sentence> refused : List.of(lines, List.of(good, good), List.of(good,
                new PointActions.Sentence(SECOND, " ", "V", Optional.empty())))) {
            final ActionRunResult<PointActions.Stored> result = run(PointActions.CREATE,
                    new PointActions.Create(refused, Optional.empty()));
            assertThat(result.failed()).isTrue();
            assertThat(result.edits()).isEmpty();
        }
    }

    @Test
    @DisplayName("a sentence may bring what happens, kept as written, and a blank one leaves it empty")
    void createsWithSummary() {
        final ActionRunResult<PointActions.Stored> result = run(PointActions.CREATE, new PointActions.Create(List.of(
                new PointActions.Sentence(FIRST, "The signal", "V", Optional.empty(),
                        Optional.of("  A dead cable starts to hum.\nTove hears it.")),
                new PointActions.Sentence(SECOND, "The trench", "W", Optional.empty(), Optional.of(" "))),
                Optional.empty()));

        result.applied().assertStored();
        assertThat(result.applied().document(StoryApi.POINT, FIRST).summary())
                .isEqualTo("  A dead cable starts to hum.\nTove hears it.");
        assertThat(result.applied().document(StoryApi.POINT, SECOND).summary()).isEmpty();
    }

    @Test
    @DisplayName("a move changes the rank and leaves everything else of a point")
    void orders() {
        final ActionRunResult<PointActions.Changed> result = run(PointActions.ORDER,
                new PointActions.Order(List.of(new PointActions.Place(FIRST, "k"),
                        new PointActions.Place(SECOND, "V"),
                        new PointActions.Place("0190a1b2-c3d4-7e5f-8a9b-0000000000ff", "W"))),
                point(FIRST, "A", "A", "G"), point(SECOND, "B", "B", "V"));

        result.applied().assertStored();
        assertThat(result.requireOutput().count()).as("one is there already, one is gone").isEqualTo(1);
        final PointContent moved = result.applied().document(StoryApi.POINT, FIRST);
        assertThat(moved).isEqualTo(point(FIRST, "A", "A", "k").content());
    }

    @Test
    @DisplayName("a move with a broken rank or one point twice moves nothing")
    void refusesOrder() {
        for (final List<PointActions.Place> places : List.of(List.of(new PointActions.Place(SECOND, "z"),
                        new PointActions.Place(FIRST, "no rank")),
                List.of(new PointActions.Place(FIRST, "k"), new PointActions.Place(FIRST, "m")))) {
            final ActionRunResult<PointActions.Changed> result = run(PointActions.ORDER,
                    new PointActions.Order(places), point(FIRST, "A", "A", "G"), point(SECOND, "B", "B", "V"));
            assertThat(result.failed()).isTrue();
            assertThat(result.edits()).isEmpty();
        }
    }

    @Test
    @DisplayName("a document's name follows the title, but a name a person chose stays")
    void names() {
        final ActionRunResult<PointActions.Changed> follows = run(PointActions.NAME,
                new PointActions.Name(FIRST, 1, "Juno arrives"), point(FIRST, "Juno arrives", "Juno lands", "V"));
        assertThat(follows.requireOutput().count()).isEqualTo(1);
        follows.applied().assertStored();

        assertThat(run(PointActions.NAME, new PointActions.Name(FIRST, 1, "Juno arrives"),
                point(FIRST, "Opening", "Juno lands", "V")).edits()).isEmpty();
        assertThat(run(PointActions.NAME, new PointActions.Name(FIRST, 1, "Juno arrives"),
                point(FIRST, "Juno arrives", "  ", "V")).edits()).isEmpty();
    }

    @Test
    @DisplayName("a long title is cut at a word and never through a character")
    void cutsNames() {
        assertThat(PointActions.documentName("Juno\n  finds\tit")).isEqualTo("Juno finds it");
        assertThat(PointActions.documentName("word ".repeat(40))).hasSizeLessThanOrEqualTo(81).endsWith("word…");
        final String cut = PointActions.documentName("x".repeat(79) + "😀".repeat(5));
        assertThat(cut).isEqualTo("x".repeat(79) + "…");
    }

    @Test
    @DisplayName("a point goes to the trash; one that is gone already changes nothing")
    void trashes() {
        final ActionRunResult<PointActions.Changed> result = run(PointActions.TRASH, new PointActions.Trash(FIRST, 1),
                point(FIRST, "A", "A", "G"), point(SECOND, "B", "B", "V"));
        assertThat(result.requireOutput().count()).isEqualTo(1);
        assertThat(result.edits()).hasSize(1);

        assertThat(run(PointActions.TRASH, new PointActions.Trash(FIRST, 1), point(SECOND, "B", "B", "V")).edits())
                .isEmpty();
    }
}
