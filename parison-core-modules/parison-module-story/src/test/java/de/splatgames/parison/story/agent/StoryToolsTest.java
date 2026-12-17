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
package de.splatgames.parison.story.agent;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.testing.ToolRunResult;
import de.splatgames.parison.module.api.tool.ToolDefinition;
import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.npc.NpcModule;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.character.CharacterValues;
import de.splatgames.parison.npc.api.reference.CharacterRef;
import de.splatgames.parison.story.StoryModule;
import de.splatgames.parison.story.StoryProject;
import de.splatgames.parison.story.api.KeptFields;
import de.splatgames.parison.story.api.StoryApi;
import de.splatgames.parison.story.api.agent.FoundPoints;
import de.splatgames.parison.story.api.agent.FoundStory;
import de.splatgames.parison.story.api.agent.ReadPoints;
import de.splatgames.parison.story.api.agent.ReadStory;
import de.splatgames.parison.story.api.agent.ReadStory.Section;
import de.splatgames.parison.story.api.agent.StoryAgents;
import de.splatgames.parison.story.api.arc.ArcContent;
import de.splatgames.parison.story.api.arc.StoryRole;
import de.splatgames.parison.story.api.point.Agreement;
import de.splatgames.parison.story.api.point.FlagMeaning;
import de.splatgames.parison.story.api.point.FlagUse;
import de.splatgames.parison.story.api.point.Note;
import de.splatgames.parison.story.api.point.PointContent;
import de.splatgames.parison.story.api.point.PointPerson;
import de.splatgames.parison.story.api.point.PointThread;
import de.splatgames.parison.story.api.story.SlotState;
import de.splatgames.parison.story.api.story.StoryContent;
import de.splatgames.parison.story.api.story.StorySlot;
import de.splatgames.parison.story.api.story.StoryThread;
import de.splatgames.parison.world.WorldModule;
import de.splatgames.parison.world.api.WorldApi;
import de.splatgames.parison.world.api.calendar.Calendar;
import de.splatgames.parison.world.api.declaration.FlagDeclaration;
import de.splatgames.parison.world.api.declaration.FlagRef;
import de.splatgames.parison.world.api.settings.WorldSettings;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.IntStream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * The story's tools: what they read, page by page, and what somebody learns who may not see everything.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class StoryToolsTest {

    /**
     * The id of the only flag.
     */
    @NotNull
    private static final String MET = "019b0000-0000-7000-8000-000000000001";

    /**
     * The most characters of an answer an administrator has not changed.
     */
    private static final int ANSWER = 100_000;

    /**
     * Writes an answer as agents get it.
     */
    @NotNull
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * The module under test.
     */
    @NotNull
    private static final ModuleTester STORY = ModuleTester.of(StoryModule.class).reading(NpcModule.class)
            .reading(WorldModule.class);

    /**
     * A story with a part, a thread, two points, a character with an arc, and a flag.
     */
    @NotNull
    private static final StoryProject PROJECT = new StoryProject(List.of(
            new ProjectDocument<>(StoryApi.STORY, "story", "Story", new StoryContent("A trader finds a map.",
                    "A harbor town", "open", "",
                    List.of(new StoryThread("main", "Main", "", "Who drew the map?", KeptFields.NONE)),
                    List.of(new StorySlot("s1", "acme-own", "She wants to leave.", SlotState.OPEN,
                            KeptFields.NONE)), Map.of(), KeptFields.NONE)),
            point("p1", "Village", "s1", "1"), point("p2", "Gate", "", "2"),
            new ProjectDocument<>(StoryApi.ARC, "a1", "Arc", new ArcContent(Optional.of(CharacterRef.of("mira")),
                    StoryRole.LEAD, "to leave", "", "", "", "", "", KeptFields.NONE)),
            new ProjectDocument<>(NpcApi.CHARACTER, "mira", "Mira",
                    StoryProject.character("mira", CharacterValues.INHERIT_ALL)),
            new ProjectDocument<>(WorldApi.WORLD, "world", "World", new WorldSettings(Calendar.PLAIN,
                    List.of(new FlagDeclaration(MET, "met_mira", "", false)), List.of(), List.of()))),
            true, true, List.of());

    /**
     * Returns a point in the main thread, with Mira and the flag it needs.
     *
     * @param id   the id
     * @param name the title
     * @param slot the slot's id; empty for none
     * @param rank the rank
     * @return the document
     */
    @NotNull
    private static ProjectDocument<PointContent> point(@NotNull final String id, @NotNull final String name,
                                                       @NotNull final String slot, @NotNull final String rank) {
        return new ProjectDocument<>(StoryApi.POINT, id, name, new PointContent(name, "At the " + name, slot, rank,
                List.of(new PointThread("main", KeptFields.NONE)),
                List.of(new PointPerson("c1", CharacterRef.of("mira"), KeptFields.NONE)),
                List.of(new FlagUse("f1", FlagRef.of("world", MET), FlagMeaning.NEEDS, KeptFields.NONE)),
                Agreement.DRAFTED, List.of(new Note("n1", "Rain", KeptFields.NONE)), List.of(), KeptFields.NONE));
    }

    /**
     * Returns a point whose every text and list is longer than one answer has room for.
     *
     * @param id the id
     * @return the document
     */
    @NotNull
    private static ProjectDocument<PointContent> lengthy(@NotNull final String id) {
        final String text = "\"Rain\" = \n[cold], \\ ".repeat(5_000);
        return new ProjectDocument<>(StoryApi.POINT, id, "Point", new PointContent(text, text, "", "1",
                IntStream.range(0, 300).mapToObj(index -> new PointThread("t" + index, KeptFields.NONE)).toList(),
                IntStream.range(0, 300).mapToObj(index -> new PointPerson("c" + index,
                        CharacterRef.of("someone-" + index), KeptFields.NONE)).toList(), List.of(),
                Agreement.DRAFTED, IntStream.range(0, 50).mapToObj(index -> new Note("n" + index, text,
                        KeptFields.NONE)).toList(), List.of(), KeptFields.NONE));
    }

    /**
     * Reads the story.
     *
     * @param project  what the caller sees
     * @param language the language; empty for none
     * @return the story
     */
    @NotNull
    private static FoundStory story(@NotNull final StoryProject project, @NotNull final String language) {
        return read(project, asking(language, null, 0, 0, Map.of())).requireOutput();
    }

    /**
     * Calls the tool that reads the story.
     *
     * @param project what the caller sees
     * @param input   what to read
     * @return the run's result
     */
    @NotNull
    private static ToolRunResult<FoundStory> read(@NotNull final StoryProject project,
                                                  @NotNull final ReadStory input) {
        return STORY.tool(StoryAgents.STORY_READ).documents(project.documents().toArray(new ProjectDocument<?>[0]))
                .services(project.services()).call(input);
    }

    /**
     * Returns an input for the story.
     *
     * @param language the language; empty for none
     * @param only     the list to read, or {@code null} for all
     * @param skip     how many entries to leave out; zero for none
     * @param limit    the most entries; zero for as many as fit
     * @param filters  the values of {@code thread}, {@code part}, {@code person} and {@code flag} by field
     * @return the input
     */
    @NotNull
    private static ReadStory asking(@NotNull final String language, @Nullable final Section only, final int skip,
                                    final int limit, @NotNull final Map<String, String> filters) {
        return new ReadStory(Optional.of(language).filter(tag -> !tag.isEmpty()), Optional.ofNullable(only),
                Optional.of(skip).filter(count -> count > 0), Optional.of(limit).filter(count -> count > 0),
                Optional.ofNullable(filters.get("thread")), Optional.ofNullable(filters.get("part")),
                Optional.ofNullable(filters.get("person")), Optional.ofNullable(filters.get("flag")));
    }

    /**
     * Returns the ids of the points a filter leaves.
     *
     * @param field the input's field
     * @param value its value
     * @return the ids
     */
    @NotNull
    private static List<String> narrowed(@NotNull final String field, @NotNull final String value) {
        return read(PROJECT, asking("", Section.POINTS, 0, 0, Map.of(field, value))).requireOutput().points();
    }

    /**
     * Returns why a filter is refused.
     *
     * @param project what the caller sees
     * @param field   the input's field
     * @param value   its value
     * @return the reason
     */
    @NotNull
    private static String refusal(@NotNull final StoryProject project, @NotNull final String field,
                                  @NotNull final String value) {
        return Objects.requireNonNull(read(project, asking("", null, 0, 0, Map.of(field, value))).failure());
    }

    /**
     * Reads points.
     *
     * @param project what the caller sees
     * @param input   the points to read
     * @return the run's result
     */
    @NotNull
    private static ToolRunResult<FoundPoints> points(@NotNull final StoryProject project,
                                                     @NotNull final ReadPoints input) {
        return STORY.tool(StoryAgents.POINTS_READ).documents(project.documents().toArray(new ProjectDocument<?>[0]))
                .services(project.services()).call(input);
    }

    /**
     * Returns an input that reads points.
     *
     * @param ids the ids
     * @return the input
     */
    @NotNull
    private static ReadPoints every(@NotNull final String... ids) {
        return new ReadPoints(List.of(ids));
    }

    /**
     * Returns a project of nothing but points.
     *
     * @param count how many
     * @return the project; the points are called {@code p1000} and onward
     */
    @NotNull
    private static StoryProject many(final int count) {
        return new StoryProject(IntStream.range(0, count).<ProjectDocument<?>>mapToObj(index -> point(
                "p" + (1_000 + index), "Point", "", (1_000 + index) + "V")).toList(), true, true, List.of());
    }

    @Test
    @DisplayName("the two reading tools only read, and each writing tool claims no more than it writes")
    void intents() {
        final List<ToolDefinition<?, ?>> tools = STORY.definition().tools();

        assertThat(tools).extracting(tool -> tool.ref().name())
                .containsExactlyInAnyOrder("story_read", "points_read", "points_add", "points_move", "arc_change");
        final Map<String, ToolIntent> intents = new HashMap<>();
        tools.forEach(tool -> intents.put(tool.ref().name(), tool.intent()));
        assertThat(intents).containsExactlyInAnyOrderEntriesOf(Map.of(
                "story_read", ToolIntent.READ,
                "points_read", ToolIntent.READ,
                "points_add", ToolIntent.CHANGE,
                "points_move", ToolIntent.CHANGE,
                "arc_change", ToolIntent.CHANGE));
    }

    @Test
    @DisplayName("the story comes with the author's words, names and counts")
    void readsStory() {
        final FoundStory found = story(PROJECT, "");
        final ArcContent arc = PROJECT.documents().stream().filter(document -> document.id().equals("a1"))
                .map(document -> (ArcContent) document.content()).findFirst().orElseThrow();
        final List<ProjectDocument<PointContent>> points = new ArrayList<>();
        for (final ProjectDocument<?> document : PROJECT.documents()) {
            if (document.type().equals(StoryApi.POINT)) {
                @SuppressWarnings("unchecked")
                final ProjectDocument<PointContent> point = (ProjectDocument<PointContent>) document;
                points.add(point);
            }
        }

        assertThat(found.story()).contains("story");
        assertThat(found.order()).isEqualTo(ReadVersions.order(points));
        assertThat(found.about()).contains(new FoundStory.About("A trader finds a map.", "A harbor town", "open"));
        assertThat(found.parts()).containsExactly(new FoundStory.Part("s1", "acme-own", Optional.empty(), "filled",
                "She wants to leave.", 1));
        assertThat(found.threads()).containsExactly(new FoundStory.Strand("main", "Main", "Who drew the map?",
                2));
        assertThat(found.people()).containsExactly(new FoundStory.Person("mira", "Mira", "found",
                2, Optional.of(new FoundStory.Arc("a1", ReadVersions.arc(arc), "lead", "to leave", "", "", "",
                        "", ""))));
        assertThat(found.flags()).containsExactly(new FoundStory.Flag("met_mira", "found", false, 0, 2));
        assertThat(found.points()).containsExactly("p1", "p2");
        assertThat(found.more()).isEqualTo(new FoundStory.More(0, 0, 0, 0, 0, 0));
        assertThat(found.counts().filledSlots()).isEqualTo(1);
        assertThat(found.hints()).extracting(FoundStory.Hint::code).containsExactly("flag-not-set", "flag-not-set");
    }

    @Test
    @DisplayName("hints come in the language asked for, and in English for one Parison does not speak")
    void speaksLanguages() {
        assertThat(story(PROJECT, "de").hints().getFirst().text()).startsWith("„Village“ braucht das Flag met_mira");
        assertThat(story(PROJECT, "fr").hints().getFirst().text()).startsWith("\"Village\" needs the flag met_mira");
    }

    @Test
    @DisplayName("a point comes in full, with names instead of ids")
    void readsPoint() {
        assertThat(points(PROJECT, every("p1")).requireOutput()).isEqualTo(new FoundPoints(List.of(
                new FoundPoints.Point("p1", "Village", "At the Village", "drafted", Optional.of("s1"),
                        List.of("main"), List.of("Mira"), List.of(), List.of("met_mira"), List.of("Rain"),
                        List.of(), false)), List.of()));
    }

    @Test
    @DisplayName("the points are narrowed by thread, part, character and flag, and what is not there is said")
    void narrowsPoints() {
        assertThat(narrowed("part", "s1")).containsExactly("p1");
        assertThat(narrowed("thread", "main")).containsExactly("p1", "p2");
        assertThat(narrowed("person", "mira")).containsExactly("p1", "p2");
        assertThat(narrowed("flag", "met_mira")).containsExactly("p1", "p2");
        assertThat(refusal(PROJECT, "thread", "t9")).contains("no thread t9").contains("only THREADS");
        assertThat(refusal(PROJECT, "part", "s9")).contains("no part s9").contains("only PARTS");
        assertThat(refusal(PROJECT, "person", "x")).contains("no person x").contains("only PEOPLE");
        assertThat(refusal(PROJECT, "flag", "x")).contains("no flag x").contains("only FLAGS");
        assertThat(points(PROJECT, every("p9")).failure()).contains("no story point p9").contains("only POINTS");
        assertThat(points(PROJECT, every()).failure()).contains("at least one point");
    }

    @Test
    @DisplayName("one list is read on without a gap, and past its end there is nothing")
    void readsListsOn() {
        final StoryProject project = many(900);
        final List<String> read = new ArrayList<>();
        final List<Integer> more = new ArrayList<>();
        for (int skip = 0; skip <= 1_200; skip += 400) {
            final FoundStory page = read(project, asking("", Section.POINTS, skip, 400, Map.of())).requireOutput();
            assertThat(page.about()).isEmpty();
            assertThat(page.hints()).isEmpty();
            read.addAll(page.points());
            more.add(page.more().points());
        }

        assertThat(read).containsExactlyElementsOf(project.documents().stream().map(ProjectDocument::id).toList());
        assertThat(more).containsExactly(500, 100, 0, 0);
        assertThat(read(project, asking("", null, 5, 0, Map.of())).failure()).contains("name that list in only");
    }

    @Test
    @DisplayName("a limit holds for every list, and the counts still tell everything")
    void limitsLists() {
        final FoundStory found = read(many(30), asking("", null, 0, 2, Map.of())).requireOutput();

        assertThat(found.points()).hasSize(2);
        assertThat(found.more().points()).isEqualTo(28);
        assertThat(found.hints()).hasSize(2);
        assertThat(found.counts().points()).isEqualTo(30);
    }

    @Test
    @DisplayName("points that do not fit are named, and reading on with those names reaches every one")
    void namesWhatIsLeft() {
        final StoryProject project = new StoryProject(IntStream.range(0, 12).<ProjectDocument<?>>mapToObj(index ->
                lengthy("p" + index)).toList(), true, true, List.of());
        final List<String> read = new ArrayList<>();
        List<String> left = IntStream.range(0, 12).mapToObj(index -> "p" + index).toList();
        while (!left.isEmpty()) {
            final FoundPoints found = points(project, new ReadPoints(left)).requireOutput();
            assertThat(found.points()).isNotEmpty().allSatisfy(point -> assertThat(point.cut()).isTrue());
            assertThat(JSON.writeValueAsString(found).length()).isLessThan(ANSWER);
            found.points().forEach(point -> read.add(point.id()));
            left = found.left();
        }

        assertThat(read).containsExactlyElementsOf(IntStream.range(0, 12).mapToObj(index -> "p" + index).toList());
    }

    @Test
    @DisplayName("a story of nothing but long texts full of signs that JSON escapes still fits into one answer")
    void fitsLongTexts() {
        final String text = "\"Who?\"\n\u0001, [he] = \\ ".repeat(2_000);
        final StoryProject project = new StoryProject(List.of(
                new ProjectDocument<>(StoryApi.STORY, "story", "Story", new StoryContent(text, text, "open", "",
                        IntStream.range(0, 40).mapToObj(index -> new StoryThread("t" + index, text, "", text,
                                KeptFields.NONE)).toList(),
                        IntStream.range(0, 40).mapToObj(index -> new StorySlot("s" + index, "own", text,
                                SlotState.OPEN, KeptFields.NONE)).toList(), Map.of(), KeptFields.NONE)),
                lengthy("p1"), lengthy("p2"), new ProjectDocument<>(StoryApi.ARC, "a1", "Arc", new ArcContent(
                        Optional.of(CharacterRef.of("mira")), StoryRole.LEAD, text, text, text, text, text, text,
                        KeptFields.NONE))), true, true, List.of());

        assertThat(JSON.writeValueAsString(story(project, "")).length()).isLessThan(ANSWER);
        for (final Section section : Section.values()) {
            final FoundStory found = read(project, asking("", section, 0, 0, Map.of())).requireOutput();
            assertThat(JSON.writeValueAsString(found).length()).as(section.name()).isLessThan(ANSWER);
        }
    }

    @Test
    @DisplayName("a hidden point, character or story leaves no word of itself")
    void hidesDocuments() {
        final FoundStory hidden = story(PROJECT.hiding("p1", "mira", "a1"), "");

        assertThat(hidden.toString()).doesNotContain("p1", "Village", "Mira", "a1");
        assertThat(hidden.people()).containsExactly(new FoundStory.Person("mira", "", "gone", 1,
                Optional.empty()));
        assertThat(points(PROJECT.hiding("p1"), every("p1")).failure()).isEqualTo(
                points(PROJECT, every("p9")).failure().replace("p9", "p1"));
        final StoryProject alone = PROJECT.hiding("p1", "p2", "a1");
        assertThat(refusal(alone, "person", "mira")).isEqualTo(refusal(alone, "person", "x").replace(" x;", " mira;"));
        final FoundStory headless = story(PROJECT.hiding("story"), "");
        assertThat(headless.story()).isEmpty();
        assertThat(headless.toString()).doesNotContain("trader", "harbor", "Who drew");
    }

    @Test
    @DisplayName("an empty project and one without Characters and World are read all the same")
    void readsWithoutModules() {
        assertThat(story(new StoryProject(List.of(), true, true, List.of()), "").counts().points()).isZero();
        final FoundStory found = story(new StoryProject(PROJECT.documents(), false, false, List.of()), "");

        assertThat(found.people()).extracting(FoundStory.Person::presence).containsExactly("unavailable");
        assertThat(found.flags()).extracting(FoundStory.Flag::presence).containsExactly("unavailable");
        assertThat(found.hints()).isEmpty();
        assertThat(points(new StoryProject(PROJECT.documents(), false, false, List.of()), every("p1")).requireOutput()
                .points().getFirst().people()).containsExactly("mira");
    }
}
