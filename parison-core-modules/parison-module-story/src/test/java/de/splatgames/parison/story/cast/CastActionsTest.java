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

package de.splatgames.parison.story.cast;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.action.HeldElsewhere;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.testing.ActionRun;
import de.splatgames.parison.module.api.testing.ActionRunResult;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.npc.NpcModule;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.character.CharacterValues;
import de.splatgames.parison.npc.api.reference.CharacterRef;
import de.splatgames.parison.story.StoryModule;
import de.splatgames.parison.story.api.KeptFields;
import de.splatgames.parison.story.api.StoryApi;
import de.splatgames.parison.story.api.arc.ArcContent;
import de.splatgames.parison.story.api.arc.StoryRole;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests {@link CastActions}: a character gets one arc, an arc with answers is never made anew, and nothing that is
 * refused leaves a trace.
 *
 * @author Erik Pförtner
 */
final class CastActionsTest {

    /**
     * The id of a first arc.
     */
    private static final String FIRST = "0190a1b2-c3d4-7e5f-8a9b-0000000000a1";

    /**
     * The id of a second arc.
     */
    private static final String SECOND = "0190a1b2-c3d4-7e5f-8a9b-0000000000a2";

    /**
     * The id of a character.
     */
    private static final String JUNO = "0190a1b2-c3d4-7e5f-8a9b-0000000000c1";

    /**
     * The id of another character.
     */
    private static final String KEEPER = "0190a1b2-c3d4-7e5f-8a9b-0000000000c2";

    /**
     * The module under test.
     */
    private static final ModuleTester STORY = ModuleTester.of(StoryModule.class).reading(NpcModule.class);

    /**
     * Makes a stored arc with an answer.
     *
     * @return the arc of Juno
     */
    @NotNull
    private static ProjectDocument<ArcContent> written() {
        return new ProjectDocument<>(StoryApi.ARC, FIRST, "Juno", new ArcContent(Optional.of(CharacterRef.of(JUNO)),
                StoryRole.LEAD, "To go home", "", "", "", "", "", KeptFields.NONE));
    }

    /**
     * Makes a character the person sees.
     *
     * @param id   the character's id
     * @param name the character's name
     * @return the character
     */
    @NotNull
    private static ProjectDocument<?> character(@NotNull final String id, @NotNull final String name) {
        return new ProjectDocument<>(NpcApi.CHARACTER, id, name,
                new CharacterContent("key", List.of(), Optional.empty(), CharacterValues.INHERIT_ALL, List.of(),
                        Map.of(), OptionalInt.empty()));
    }

    /**
     * Begins an arc, for a person who sees Juno and the keeper.
     *
     * @param input     the input
     * @param documents the arcs the person sees
     * @return the run's result
     */
    @NotNull
    @SafeVarargs
    private static ActionRunResult<CastActions.Arc> begin(@NotNull final CastActions.Begin input,
                                                          @NotNull final ProjectDocument<ArcContent>... documents) {
        final List<ProjectDocument<?>> all = new ArrayList<>(List.of(character(JUNO, "Juno"),
                character(KEEPER, "The keeper")));
        all.addAll(List.of(documents));
        return STORY.action(CastActions.BEGIN).documents(all.toArray(new ProjectDocument<?>[0])).run(input);
    }

    /**
     * Returns a run of the beginning, for a person who sees Juno and the keeper and no arc.
     *
     * @return the run
     */
    @NotNull
    private static ActionRun<CastActions.Begin, CastActions.Arc> beginning() {
        return STORY.action(CastActions.BEGIN).documents(character(JUNO, "Juno"), character(KEEPER, "The keeper"));
    }

    @Test
    @DisplayName("an arc is made for the character, named after it, with its role and without answers")
    void begins() {
        final ActionRunResult<CastActions.Arc> result = begin(
                new CastActions.Begin(FIRST, JUNO, " Juno ", Optional.of("lead")));

        result.applied().assertStored();
        final ArcContent arc = result.applied().document(StoryApi.ARC, FIRST);
        assertThat(arc).isEqualTo(new ArcContent(Optional.of(CharacterRef.of(JUNO)), StoryRole.LEAD, "", "", "", "",
                "", "", KeptFields.NONE));
        assertThat(result.requireOutput().id()).isEqualTo(FIRST);
    }

    @Test
    @DisplayName("without a role the character has a part of another kind")
    void beginsWithoutARole() {
        final ActionRunResult<CastActions.Arc> result = begin(
                new CastActions.Begin(FIRST, JUNO, "Juno", Optional.empty()));

        assertThat(result.applied().document(StoryApi.ARC, FIRST).role()).isEqualTo(StoryRole.OTHER);
    }

    @Test
    @DisplayName("the second of two people gets the arc of the first, with every answer as it was")
    void findsTheOneThereIs() {
        for (final String id : List.of(FIRST, SECOND)) {
            final ActionRunResult<CastActions.Arc> result = begin(
                    new CastActions.Begin(id, JUNO, "Juno", Optional.of("opposition")), written());

            assertThat(result.requireOutput().id()).isEqualTo(FIRST);
            assertThat(result.edits()).isEmpty();
            assertThat(result.applied().document(StoryApi.ARC, FIRST)).isEqualTo(written().content());
        }
    }

    @Test
    @DisplayName("the arc of one character does not stand in for another's")
    void tellsCharactersApart() {
        final ActionRunResult<CastActions.Arc> result = begin(
                new CastActions.Begin(SECOND, KEEPER, "The keeper", Optional.empty()), written());

        result.applied().assertStored();
        assertThat(result.requireOutput().id()).isEqualTo(SECOND);
        assertThat(result.applied().document(StoryApi.ARC, FIRST)).isEqualTo(written().content());
    }

    @Test
    @DisplayName("an arc is named after the character's own document, whatever the request calls it")
    void takesTheNameFromTheCharacter() {
        final ActionRunResult<CastActions.Arc> result = begin(
                new CastActions.Begin(FIRST, JUNO, "Somebody else", Optional.empty()));

        assertThat(result.edits()).hasSize(1);
        assertThat(result.edits().toString()).contains("Juno").doesNotContain("Somebody else");
    }

    @Test
    @DisplayName("a character the person does not see, or that does not exist, gets no arc")
    void refusesAnUnseenCharacter() {
        final String stranger = "0190a1b2-c3d4-7e5f-8a9b-0000000000c9";
        final ActionRunResult<CastActions.Arc> result = begin(
                new CastActions.Begin(FIRST, stranger, "Juno", Optional.empty()));

        assertThat(result.failed()).isTrue();
        assertThat(result.edits()).isEmpty();
    }

    @Test
    @DisplayName("an id a visible arc of another character already has makes nothing")
    void refusesAnIdOfAnotherArc() {
        final ActionRunResult<CastActions.Arc> result = begin(
                new CastActions.Begin(FIRST, KEEPER, "The keeper", Optional.empty()), written());

        assertThat(result.failed()).isTrue();
        assertThat(result.edits()).isEmpty();
    }

    @Test
    @DisplayName("a repeated begin whose arc went to the trash meanwhile fails instead of answering the trashed arc")
    void refusesAnArcInTheTrash() {
        final ActionRunResult<CastActions.Arc> first = begin(new CastActions.Begin(FIRST, JUNO, "Juno",
                Optional.empty()));
        first.applied().assertStored();

        final ActionRunResult<CastActions.Arc> again = beginning().elsewhere(HeldElsewhere.TRASHED)
                .run(new CastActions.Begin(FIRST, JUNO, "Juno", Optional.empty()));

        assertThat(again.failed()).isTrue();
        assertThat(again.edits()).isEmpty();
        assertThat(String.valueOf(again.failure())).contains("trash");
    }

    @Test
    @DisplayName("an arc of the character the person cannot see makes nothing and names nothing")
    void refusesAHiddenArc() {
        final ActionRunResult<CastActions.Arc> result = beginning().elsewhere(HeldElsewhere.HIDDEN)
                .run(new CastActions.Begin(SECOND, JUNO, "Juno", Optional.empty()));

        assertThat(result.failed()).isTrue();
        assertThat(result.edits()).isEmpty();
        assertThat(String.valueOf(result.failure())).doesNotContain(FIRST);
    }

    @Test
    @DisplayName("an arc of the character stored after the action read the arcs asks to try again")
    void refusesAnArcStoredMeanwhile() {
        final ActionRunResult<CastActions.Arc> result = beginning().elsewhere(HeldElsewhere.SEEN)
                .run(new CastActions.Begin(SECOND, JUNO, "Juno", Optional.empty()));

        assertThat(result.failed()).isTrue();
        assertThat(result.edits()).isEmpty();
    }

    @Test
    @DisplayName("an id that is none, no character or no role makes nothing")
    void refuses() {
        for (final CastActions.Begin input : List.of(new CastActions.Begin("a1", JUNO, "Juno", Optional.empty()),
                new CastActions.Begin(FIRST, "", "Juno", Optional.empty()),
                new CastActions.Begin(FIRST, JUNO, "Juno", Optional.of(" ")))) {
            final ActionRunResult<CastActions.Arc> result = begin(input);
            assertThat(result.failed()).isTrue();
            assertThat(result.edits()).isEmpty();
        }
    }
}
