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

package de.splatgames.parison.story.format;

import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.character.CharacterValues;
import de.splatgames.parison.npc.api.reference.CharacterRef;
import de.splatgames.parison.story.StoryProject;
import de.splatgames.parison.story.api.KeptFields;
import de.splatgames.parison.story.api.StoryApi;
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
import de.splatgames.parison.story.reading.ProjectStory;
import de.splatgames.parison.story.reading.ProjectSurroundings;
import de.splatgames.parison.world.api.WorldApi;
import de.splatgames.parison.world.api.calendar.Calendar;
import de.splatgames.parison.world.api.declaration.FlagDeclaration;
import de.splatgames.parison.world.api.declaration.FlagRef;
import de.splatgames.parison.world.api.settings.WorldSettings;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * Stories to write files about, and the pieces to make more of them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class StoryCases {

    /**
     * The id of the flag the village hears about the lamp by.
     */
    static final String LAMP = "019b0000-0000-7000-8000-000000000001";

    /**
     * The id of a flag nobody finds.
     */
    static final String LOST = "019b0000-0000-7000-8000-000000000002";

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private StoryCases() {
    }

    /**
     * Finds a story by its name.
     *
     * @param name {@code written}, {@code begun} or {@code hostile}
     * @return what a file is written from
     */
    @NotNull
    static StorySource source(@NotNull final String name) {
        return switch (name) {
            case "written" -> StorySource.of(ProjectStory.read(written().held(), surroundings(written())));
            case "begun" -> StorySource.of(ProjectStory.read(begun().held(), surroundings(begun())));
            case "hostile" -> new StorySource(ProjectStory.read(hostile().held(), surroundings(hostile())), 0, 2, 1,
                    Map.of("a", LocalDate.of(2026, 1, 31), "nowhere", LocalDate.of(2026, 2, 1)));
            default -> throw new IllegalArgumentException(name);
        };
    }

    /**
     * Opens the names around a story.
     *
     * @param project the project
     * @return the names
     */
    @NotNull
    static ProjectSurroundings surroundings(@NotNull final StoryProject project) {
        return ProjectSurroundings.of(project.services(), project.listedCharacters());
    }

    /**
     * Makes a story with everything in it: a shape with a part for later, threads, people, flags and notes.
     *
     * @return the project
     */
    @NotNull
    static StoryProject written() {
        return project(true, List.of(
                story(new StoryContent("A lamplighter learns why the dark was chosen.",
                        "An island that has had no night for a hundred years.", "open", "three-acts",
                        List.of(thread("main", "The lamp", "Who lit it first?"), thread("home", "Home", "")),
                        List.of(slot("s1", "three-acts-situation", "Mira lights the lamps every evening.", "filled"),
                                slot("s2", "three-acts-no-return", "She lets one lamp go out.", "filled"),
                                slot("s3", "three-acts-turn", "", "ask-later"),
                                slot("s4", "three-acts-lowest", "", "open"),
                                slot("s5", "three-acts-ending", "", "open")),
                        Map.of("change", "She stops lighting lamps for others."), KeptFields.NONE)),
                point("p2", "The lamp goes out", "She counts to ten.\nThen nothing happens.\n\nNobody comes.", "s2",
                        "b", "drafted", List.of("main", "home"), List.of("mira", "tessa"),
                        List.of(flag("f1", LAMP, "sets")), List.of("Is there a sound?", "Keep it quiet.")),
                point("p1", "Evening round", "Mira walks the harbor.", "s1", "a", "agreed", List.of("main"),
                        List.of("mira"), List.of(), List.of()),
                point("p3", "The keeper speaks", "", "", "c", "idea", List.of(), List.of(),
                        List.of(flag("f2", LAMP, "needs")), List.of()),
                arc("a1", "mira", StoryRole.LEAD, "To finish the round.", "Someone who asks her.", "Pride.",
                        "Her father began it.", "Short sentences.", "She asks for help."),
                arc("a2", "keeper", StoryRole.OPPOSITION, "That nobody asks.", "", "", "", "", ""),
                character("mira", "Mira"), character("keeper", "The Keeper"), character("tessa", "Tessa"),
                world("lamp_out")));
    }

    /**
     * Makes a story somebody has only begun.
     *
     * @return the project
     */
    @NotNull
    static StoryProject begun() {
        return project(true, List.of(
                story(new StoryContent("", "A town below the sea.", "", "", List.of(), List.of(), Map.of(),
                        KeptFields.NONE)),
                point("p1", "", "", "", "a", "idea", List.of(), List.of(), List.of(), List.of())));
    }

    /**
     * Makes a story whose texts try to be Markdown, of which a person sees only a part: somebody and a flag are gone,
     * and some of it was stored by a newer version.
     *
     * @return the project
     */
    @NotNull
    static StoryProject hostile() {
        return project(true, List.of(
                story(new StoryContent("# Not a heading\n- not a list\n1. not numbered\n> not a quote\n---",
                        "<script>alert(1)</script> &lt; [link](https://example.org) ![image](x.png) https://a.example",
                        "eventually", "spiral",
                        List.of(thread("main", "**Bold** | `code` ~~gone~~", "A | B?\r\n| --- |")),
                        List.of(slot("s1", "spine-before", "An earlier shape asked this: \\*", "filled"),
                                slot("s2", "spine-push", "", "ask-later")),
                        Map.of("lead", "***", "weapon", "From a newer version.\u2028Second line."), KeptFields.NONE)),
                point("a", "A|B\n# C", "\t  Indented\n\n\n```\nfence\n```\n\u202Ebackwards", "nowhere", "a",
                        "agreed", List.of("main", "away"), List.of("mira", "hidden"),
                        List.of(flag("f1", LOST, "sets")), List.of("\u0000\u0007 bell")),
                point("b", "x".repeat(250), "", "s1", "b", "contested", List.of(), List.of("hidden"), List.of(),
                        List.of()),
                arc("a1", "mira", new StoryRole("mentor"), "&amp; <b>", "", "", "", "", ""),
                character("mira", "_Mira_ <Lead>"), world("lamp_out")));
    }

    /**
     * Makes a project.
     *
     * @param modules   whether the characters and the world are there
     * @param documents its documents
     * @return the project
     */
    @NotNull
    static StoryProject project(final boolean modules, @NotNull final List<ProjectDocument<?>> documents) {
        return new StoryProject(new ArrayList<>(documents), modules, modules, List.of());
    }

    /**
     * Makes the head of a story.
     *
     * @param content its content
     * @return the document
     */
    @NotNull
    static ProjectDocument<StoryContent> story(@NotNull final StoryContent content) {
        return new ProjectDocument<>(StoryApi.STORY, "story", "Story", content);
    }

    /**
     * Makes a thread.
     *
     * @param id       its id
     * @param name     its name
     * @param question its question
     * @return the thread
     */
    @NotNull
    static StoryThread thread(@NotNull final String id, @NotNull final String name, @NotNull final String question) {
        return new StoryThread(id, name, "", question, KeptFields.NONE);
    }

    /**
     * Makes a part of the shape.
     *
     * @param id     its id
     * @param part   the part of the shape
     * @param answer what is written
     * @param state  how far it is
     * @return the part
     */
    @NotNull
    static StorySlot slot(@NotNull final String id,
                          @NotNull final String part,
                          @NotNull final String answer,
                          @NotNull final String state) {
        return new StorySlot(id, part, answer, new SlotState(state), KeptFields.NONE);
    }

    /**
     * Makes a moment.
     *
     * @param id      its id
     * @param title   its title
     * @param summary what happens
     * @param slot    the id of the part it belongs to
     * @param rank    its place
     * @param state   how settled it is
     * @param threads the ids of its threads
     * @param people  the ids of the characters in it
     * @param flags   its flags
     * @param notes   its notes
     * @return the document
     */
    @NotNull
    static ProjectDocument<PointContent> point(@NotNull final String id,
                                               @NotNull final String title,
                                               @NotNull final String summary,
                                               @NotNull final String slot,
                                               @NotNull final String rank,
                                               @NotNull final String state,
                                               @NotNull final List<String> threads,
                                               @NotNull final List<String> people,
                                               @NotNull final List<FlagUse> flags,
                                               @NotNull final List<String> notes) {
        final List<Note> texts = new ArrayList<>();
        for (final String note : notes) {
            texts.add(new Note("n" + texts.size(), note, KeptFields.NONE));
        }
        return new ProjectDocument<>(StoryApi.POINT, id, title, new PointContent(title, summary, slot, rank,
                threads.stream().map(thread -> new PointThread(thread, KeptFields.NONE)).toList(),
                people.stream().map(person -> new PointPerson("c-" + person, CharacterRef.of(person),
                        KeptFields.NONE)).toList(),
                flags, new Agreement(state), texts, List.of(), KeptFields.NONE));
    }

    /**
     * Makes the use of a flag.
     *
     * @param id      the id of the use
     * @param flag    the id of the flag
     * @param meaning {@code sets} or {@code needs}
     * @return the use
     */
    @NotNull
    static FlagUse flag(@NotNull final String id, @NotNull final String flag, @NotNull final String meaning) {
        return new FlagUse(id, FlagRef.of("world", flag), new FlagMeaning(meaning), KeptFields.NONE);
    }

    /**
     * Makes an arc.
     *
     * @param id      its id
     * @param person  the id of its character
     * @param role    the role in the story
     * @param answers the six answers in the order of the form
     * @return the document
     */
    @NotNull
    static ProjectDocument<ArcContent> arc(@NotNull final String id,
                                           @NotNull final String person,
                                           @NotNull final StoryRole role,
                                           @NotNull final String... answers) {
        return new ProjectDocument<>(StoryApi.ARC, id, id, new ArcContent(Optional.of(CharacterRef.of(person)), role,
                answers[0], answers[1], answers[2], answers[3], answers[4], answers[5], KeptFields.NONE));
    }

    /**
     * Makes a character.
     *
     * @param id   its id
     * @param name its name
     * @return the document
     */
    @NotNull
    static ProjectDocument<?> character(@NotNull final String id, @NotNull final String name) {
        return new ProjectDocument<>(NpcApi.CHARACTER, id, name,
                StoryProject.character(id, CharacterValues.INHERIT_ALL));
    }

    /**
     * Makes the world, with one flag.
     *
     * @param key the key of the flag {@link #LAMP}
     * @return the document
     */
    @NotNull
    static ProjectDocument<?> world(@NotNull final String key) {
        return new ProjectDocument<>(WorldApi.WORLD, "world", "World", new WorldSettings(Calendar.PLAIN,
                List.of(new FlagDeclaration(LAMP, key, "", false)), List.of(), List.of()));
    }
}
