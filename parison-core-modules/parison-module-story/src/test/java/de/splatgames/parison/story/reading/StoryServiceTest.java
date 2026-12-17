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
package de.splatgames.parison.story.reading;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.character.CharacterValues;
import de.splatgames.parison.npc.api.reference.CharacterRef;
import de.splatgames.parison.story.StoryProject;
import de.splatgames.parison.story.api.KeptFields;
import de.splatgames.parison.story.api.StoryApi;
import de.splatgames.parison.story.api.StoryService;
import de.splatgames.parison.story.api.point.Agreement;
import de.splatgames.parison.story.api.point.PointContent;
import de.splatgames.parison.story.api.point.PointPerson;
import de.splatgames.parison.story.api.point.PointTarget;
import de.splatgames.parison.story.api.reading.PointReading;
import de.splatgames.parison.story.api.reading.Presence;
import de.splatgames.parison.story.api.story.SlotState;
import de.splatgames.parison.story.api.story.StoryContent;
import de.splatgames.parison.story.api.story.StorySlot;
import de.splatgames.parison.translation.api.StringInfo;
import de.splatgames.parison.translation.api.StringRef;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The story's service as another module opens it, next to the real services of Characters and World.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class StoryServiceTest {

    /**
     * The id of the only text of Translation.
     */
    @NotNull
    private static final String ROW = "019b0000-0000-7000-8000-000000000001";

    /**
     * A point with Mira, which a conversation brings into the game.
     */
    @NotNull
    private static final ProjectDocument<PointContent> VILLAGE = new ProjectDocument<>(StoryApi.POINT, "p1",
            "Village", new PointContent("Village", "They meet.", "s1", "1", List.of(),
                    List.of(new PointPerson("c1", CharacterRef.of("mira"), KeptFields.NONE)), List.of(),
                    Agreement.IDEA, List.of(),
                    List.of(new PointTarget("t1", DocumentRef.of("talk"), KeptFields.NONE)), KeptFields.NONE));

    /**
     * The story, with a slot of a shipped shape.
     */
    @NotNull
    private static final ProjectDocument<StoryContent> STORY = new ProjectDocument<>(StoryApi.STORY, "story",
            "Story", new StoryContent("", "", "", "", List.of(),
                    List.of(new StorySlot("s1", "seasons-trust", "", SlotState.OPEN, KeptFields.NONE),
                            new StorySlot("s2", "acme-own", "", SlotState.OPEN, KeptFields.NONE)), Map.of(),
                    KeptFields.NONE));

    /**
     * Mira, named by a row of Translation.
     */
    @NotNull
    private static final ProjectDocument<?> MIRA = new ProjectDocument<>(NpcApi.CHARACTER, "mira", "Mira (draft 3)",
            StoryProject.character("mira", new CharacterValues(
                    Optional.of(new StringRef(DocumentRef.of("names"), ROW)), Optional.empty(), Optional.empty(),
                    Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                    Optional.empty(), Optional.empty())));

    /**
     * The row with Mira's name.
     */
    @NotNull
    private static final StringInfo NAME = new StringInfo("names", "Names", ROW, "npc.mira", "en",
            Optional.of("Mira the trader"), Map.of());

    /**
     * The project with everything in it.
     */
    @NotNull
    private static final StoryProject PROJECT = new StoryProject(List.of(STORY, VILLAGE, MIRA), true, true,
            List.of(NAME));

    @Test
    @DisplayName("a character is called by its name in the game, and the reading is made once")
    void namesPeople() {
        final StoryService service = PROJECT.story();

        assertThat(service.reading().people()).singleElement().satisfies(person -> {
            assertThat(person.person().presence()).isEqualTo(Presence.FOUND);
            assertThat(person.person().name()).isEqualTo("Mira the trader");
        });
        assertThat(service.findings()).isEqualTo(service.reading().findings());
        assertThat(service.reading()).isEqualTo(service.reading());
    }

    @Test
    @DisplayName("a name that cannot be read leaves the character there without one, never with its document's name")
    void keepsUnreadableNames() {
        final StoryProject project = new StoryProject(PROJECT.documents(), true, true, List.of());

        assertThat(project.story().reading().people()).singleElement().satisfies(person -> {
            assertThat(person.person().presence()).isEqualTo(Presence.FOUND);
            assertThat(person.person().name()).isEmpty();
            assertThat(person.person().label()).isEqualTo("mira");
        });
        assertThat(project.story().reading().toString()).doesNotContain("draft 3");
    }

    @Test
    @DisplayName("a deleted character is gone, and one of a module that is off is unavailable")
    void tellsGoneFromUnavailable() {
        assertThat(PROJECT.hiding("mira").story().reading().people())
                .extracting(person -> person.person().presence()).containsExactly(Presence.GONE);
        assertThat(new StoryProject(PROJECT.documents(), false, false, List.of()).story().reading().people())
                .extracting(person -> person.person().presence()).containsExactly(Presence.UNAVAILABLE);
    }

    @Test
    @DisplayName("points are found by their document and by what brings them into the game")
    void findsPoints() {
        final StoryService service = PROJECT.story();

        assertThat(service.points()).extracting(PointReading::title).containsExactly("Village");
        assertThat(service.point(DocumentRef.of("p1"))).isPresent();
        assertThat(service.point(DocumentRef.of("p2"))).isEmpty();
        assertThat(service.servedBy(DocumentRef.of("talk"))).extracting(PointReading::title)
                .containsExactly("Village");
        assertThat(service.servedBy(DocumentRef.of("other"))).isEmpty();
    }

    @Test
    @DisplayName("a hidden point is in no list, no count and no finding")
    void leavesOutHiddenPoints() {
        final StoryService service = PROJECT.hiding("p1").story();

        assertThat(service.points()).isEmpty();
        assertThat(service.reading().counts().points()).isZero();
        assertThat(service.reading().people()).isEmpty();
        assertThat(service.reading().toString()).doesNotContain("Village", "They meet", "p1");
    }

    @Test
    @DisplayName("a shipped slot has its name and question, a slot of another version has none")
    void namesSlots() {
        assertThat(PROJECT.story().reading().slots().getFirst().label()).isPresent();
        assertThat(PROJECT.story().reading().slots().getFirst().question().orElseThrow().translations())
                .containsOnlyKeys("de", "ja");
        assertThat(PROJECT.story().reading().slots().getLast().label()).isEmpty();
        assertThat(PROJECT.story().reading().slots().getLast().question()).isEmpty();
    }
}
