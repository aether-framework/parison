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

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.testing.Seeds;
import de.splatgames.parison.story.StoryProject;
import de.splatgames.parison.story.api.KeptFields;
import de.splatgames.parison.story.api.arc.StoryRole;
import de.splatgames.parison.story.api.point.FlagUse;
import de.splatgames.parison.story.api.story.StoryContent;
import de.splatgames.parison.story.api.story.StorySlot;
import de.splatgames.parison.story.api.story.StoryThread;
import de.splatgames.parison.story.catalog.ShapeSlot;
import de.splatgames.parison.story.catalog.StoryCatalog;
import de.splatgames.parison.story.reading.ProjectStory;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.TimeZone;
import java.util.stream.IntStream;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Writes random stories full of hostile text and compares every line that is shown with a second account of the same
 * story, which knows nothing of how stories are read or written.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class StoryFileModelTest {

    /**
     * The parts of the shape the stories use.
     */
    private static final List<ShapeSlot> PARTS = StoryCatalog.shipped().shape("four-part").orElseThrow().slots();

    /**
     * Created by the test engine.
     */
    StoryFileModelTest() {
    }

    /**
     * Checks that the bible shows every typed text once, at its place, and nothing that was not typed.
     *
     * @param seed the seed
     */
    @ParameterizedTest(name = "seed {0}")
    @DisplayName("the bible shows exactly what is written in the story, in its order")
    @MethodSource("seeds")
    void showsExactlyTheStory(final long seed) {
        final Model model = new Model(new Random(seed));

        assertThat(ShownFile.read(write(model.documents, StoryFile.BIBLE, "en").text())).isEqualTo(model.bible());
    }

    /**
     * Checks that the overview counts and lists the moments and the parts as they are.
     *
     * @param seed the seed
     */
    @ParameterizedTest(name = "seed {0}")
    @DisplayName("the overview counts and lists what is there")
    @MethodSource("seeds")
    void listsWhatIsThere(final long seed) {
        final Model model = new Model(new Random(seed));

        final List<String> shown = ShownFile.read(write(model.documents, StoryFile.STATUS, "en").text());

        assertThat(shown.stream().filter(line -> line.startsWith("|")).toList()).isEqualTo(model.tables());
    }

    /**
     * Checks that the pitch shows who the story is about and the written parts.
     *
     * @param seed the seed
     */
    @ParameterizedTest(name = "seed {0}")
    @DisplayName("the pitch shows the idea, its people and the parts that are written")
    @MethodSource("seeds")
    void showsThePitch(final long seed) {
        final Model model = new Model(new Random(seed));

        assertThat(ShownFile.read(write(model.documents, StoryFile.PITCH, "en").text())).isEqualTo(model.pitch());
    }

    /**
     * Checks that neither the order in which documents arrive nor the machine changes a byte, and that a language
     * changes only the fixed words.
     *
     * @param seed the seed
     */
    @ParameterizedTest(name = "seed {0}")
    @DisplayName("the same story gives the same bytes, whatever the order and the machine's locale and time zone")
    @MethodSource("seeds")
    @ResourceLock(Resources.LOCALE)
    @ResourceLock(Resources.TIME_ZONE)
    void givesTheSameBytes(final long seed) {
        final Random random = new Random(seed);
        final Model model = new Model(random);
        final Locale locale = Locale.getDefault();
        final TimeZone zone = TimeZone.getDefault();
        for (final StoryFile file : StoryFile.values()) {
            for (final String language : List.of("en", "de", "ja")) {
                final StoryPage.Written expected = write(model.documents, file, language);
                final List<ProjectDocument<?>> shuffled = new ArrayList<>(model.documents);
                Collections.shuffle(shuffled, random);
                try {
                    Locale.setDefault(Locale.forLanguageTag("ar-EG-u-nu-arab"));
                    TimeZone.setDefault(TimeZone.getTimeZone("Pacific/Kiritimati"));
                    assertThat(write(shuffled, file, language)).isEqualTo(expected);
                } finally {
                    Locale.setDefault(locale);
                    TimeZone.setDefault(zone);
                }
                assertThat(ShownFile.read(expected.text())).as("%s in %s", file, language)
                        .hasSameSizeAs(ShownFile.read(write(model.documents, file, "en").text()));
            }
        }
    }

    /**
     * Returns the seeds.
     *
     * @return the seeds of this run
     */
    @NotNull
    static LongStream seeds() {
        return Seeds.of(25, LongStream.range(1, 501).toArray());
    }

    /**
     * Writes a file about the documents of a project.
     *
     * @param documents the documents
     * @param file      the file
     * @param language  the language
     * @return the file
     */
    @NotNull
    private static StoryPage.Written write(@NotNull final List<ProjectDocument<?>> documents,
                                           @NotNull final StoryFile file,
                                           @NotNull final String language) {
        final StoryProject project = StoryCases.project(true, documents);
        return file.write(StorySource.of(ProjectStory.read(project.held(), StoryCases.surroundings(project))),
                FileLanguage.of(language));
    }

    /**
     * A moment as the second account remembers it.
     *
     * @param id      its id
     * @param title   its title
     * @param summary what happens
     * @param slot    the place of its part, {@code -1} for none
     * @param rank    its rank
     * @param state   how settled it is, from 0
     * @param threads the places of its threads
     * @param people  the places of its people
     * @param notes   its notes
     * @param sets    whether it sets the flag
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Moment(@NotNull String id,
                          @NotNull String title,
                          @NotNull String summary,
                          int slot,
                          @NotNull String rank,
                          int state,
                          @NotNull List<Integer> threads,
                          @NotNull List<Integer> people,
                          @NotNull List<String> notes,
                          boolean sets) {
    }

    /**
     * A random story and what its files should show.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Model {

        /**
         * The labels of an arc's answers, in the order of the form.
         */
        private static final List<String> ANSWERS = List.of("What they want", "What they lack",
                "What gets in their own way", "Who matters to them", "How they speak", "What changes in them");

        /**
         * How settled a moment is: what is stored and what is shown.
         */
        private static final List<List<String>> STATES = List.of(List.of("idea", "Just an idea"),
                List.of("drafted", "Worked out"), List.of("agreed", "Settled"));

        /**
         * Where the story gets its random choices from.
         */
        private final Random random;

        /**
         * Everything that is stored.
         */
        private final List<ProjectDocument<?>> documents = new ArrayList<>();

        /**
         * What the story is in one sentence, where it takes place, and what is different at the end.
         */
        private final List<String> idea = new ArrayList<>();

        /**
         * Who the story is about and what stands in the way, as typed.
         */
        private final List<String> roles = new ArrayList<>();

        /**
         * What is written in each part.
         */
        private final List<String> parts = new ArrayList<>();

        /**
         * Whether each part is set aside.
         */
        private final List<Boolean> later = new ArrayList<>();

        /**
         * The name and the question of each thread.
         */
        private final List<List<String>> threads = new ArrayList<>();

        /**
         * The names of the characters.
         */
        private final List<String> people = new ArrayList<>();

        /**
         * The role and the six answers of the characters with an arc: the first ones.
         */
        private final List<List<String>> arcs = new ArrayList<>();

        /**
         * The moments.
         */
        private final List<Moment> moments = new ArrayList<>();

        /**
         * Makes a story.
         *
         * @param random where the choices come from
         */
        Model(@NotNull final Random random) {
            this.random = random;
            this.head();
            for (int index = random.nextInt(5); index > 0; index--) {
                final String name = this.name();
                this.documents.add(StoryCases.character("c" + this.people.size(), name));
                this.people.add(name);
            }
            for (int index = 0; index < this.people.size() && random.nextInt(4) > 0; index++) {
                final List<String> arc = new ArrayList<>();
                arc.add(List.of("lead", "opposition", "ally", "other").get(random.nextInt(4)));
                for (int answer = 0; answer < ANSWERS.size(); answer++) {
                    arc.add(this.text());
                }
                this.arcs.add(arc);
                this.documents.add(StoryCases.arc("a" + index, "c" + index, new StoryRole(arc.getFirst()),
                        arc.subList(1, 7).toArray(String[]::new)));
            }
            this.documents.add(StoryCases.world("lamp"));
            for (int index = random.nextInt(8); index > 0; index--) {
                this.moment();
            }
        }

        /**
         * Makes the head of the story.
         */
        private void head() {
            final Map<String, String> answers = new HashMap<>();
            for (int index = 0; index < 3; index++) {
                this.idea.add(this.text());
            }
            answers.put("change", this.idea.get(2));
            for (final String question : List.of("lead", "opposition")) {
                this.roles.add(this.text());
                answers.put(question, this.roles.getLast());
            }
            final List<StorySlot> slots = new ArrayList<>();
            for (final ShapeSlot part : PARTS) {
                this.parts.add(this.text());
                this.later.add(this.random.nextBoolean());
                slots.add(StoryCases.slot("s" + slots.size(), part.id(), this.parts.getLast(),
                        this.later.getLast() ? "ask-later" : "open"));
            }
            final List<StoryThread> stored = new ArrayList<>();
            for (int index = this.random.nextInt(4); index > 0; index--) {
                this.threads.add(List.of(this.name(), this.text()));
                stored.add(StoryCases.thread("t" + stored.size(), this.threads.getLast().getFirst(),
                        this.threads.getLast().getLast()));
            }
            this.documents.add(StoryCases.story(new StoryContent(this.idea.get(0), this.idea.get(1), "well",
                    "four-part", stored, slots, answers, KeptFields.NONE)));
        }

        /**
         * Makes a moment.
         */
        private void moment() {
            final List<String> notes = new ArrayList<>();
            for (int note = this.random.nextInt(3); note > 0; note--) {
                notes.add(this.name());
            }
            final Moment moment = new Moment("p" + this.random.nextInt(100) + "-" + this.moments.size(),
                    this.random.nextInt(6) == 0 ? "" : this.name(), this.text(), this.random.nextInt(5) - 1,
                    String.valueOf((char) ('a' + this.random.nextInt(4))), this.random.nextInt(3),
                    this.some(this.threads.size()), this.some(this.people.size()), notes, this.random.nextBoolean());
            this.moments.add(moment);
            final List<FlagUse> flags = moment.sets() ? List.of(StoryCases.flag("f", StoryCases.LAMP, "sets"))
                    : List.of();
            this.documents.add(StoryCases.point(moment.id(), moment.title(), moment.summary(),
                    moment.slot() < 0 ? "" : "s" + moment.slot(), moment.rank(),
                    STATES.get(moment.state()).getFirst(), moment.threads().stream().map(index -> "t" + index).toList(),
                    moment.people().stream().map(index -> "c" + index).toList(), flags, notes));
        }

        /**
         * Picks some of a number of things.
         *
         * @param count how many there are
         * @return the places of those picked, in any order
         */
        @NotNull
        private List<Integer> some(final int count) {
            final List<Integer> all = new ArrayList<>();
            for (int index = 0; index < count; index++) {
                all.add(index);
            }
            Collections.shuffle(all, this.random);
            return all.subList(0, count == 0 ? 0 : this.random.nextInt(count + 1));
        }

        /**
         * Types a text that may be empty and may be hostile.
         *
         * @return the text
         */
        @NotNull
        private String text() {
            return switch (this.random.nextInt(5)) {
                case 0 -> "";
                case 1 -> " \n\t";
                default -> this.name();
            };
        }

        /**
         * Types a text that is not blank and may be hostile, of fewer than 200 characters.
         *
         * @return the text
         */
        @NotNull
        private String name() {
            final StringBuilder typed = new StringBuilder();
            final int letters = this.random.nextInt(6);
            for (int index = 0; index < 6; index++) {
                typed.append(index == letters ? "word" : "")
                        .append(MarkdownTextTest.PIECES[this.random.nextInt(MarkdownTextTest.PIECES.length)]);
            }
            return typed.toString();
        }

        /**
         * Returns the moments in the order of the story.
         *
         * @return the moments
         */
        @NotNull
        private List<Moment> ordered() {
            return this.moments.stream().sorted(Comparator.comparingInt((final Moment moment) ->
                            moment.slot() < 0 ? PARTS.size() : moment.slot())
                    .thenComparing(Moment::rank).thenComparing(Moment::id)).toList();
        }

        /**
         * Returns what the bible should show.
         *
         * @return the lines
         */
        @NotNull
        private List<String> bible() {
            final List<String> shown = new ArrayList<>(List.of("# Story bible",
                    "_This file holds what the person who exported it may see._", "## The idea",
                    "### In one sentence"));
            this.answer(shown, this.idea.get(0), "logline");
            shown.add("### Where it takes place");
            this.answer(shown, this.idea.get(1), "setting");
            for (int role = 0; role < 2; role++) {
                final String stored = List.of("lead", "opposition").get(role);
                shown.add(List.of("### Who it is about", "### What stands in the way").get(role));
                this.answer(shown, this.roles.get(role).isBlank() ? this.named(stored) : this.roles.get(role),
                        stored);
            }
            shown.add("### What is different at the end");
            this.answer(shown, this.idea.get(2), "change");
            shown.add("### How it ends");
            shown.add(StoryCatalog.shipped().endings().getFirst().label().text());
            this.shape(shown);
            shown.add("## Threads");
            for (final List<String> thread : this.threads) {
                shown.add("### " + line(thread.getFirst()));
                field(shown, "Its question", thread.getLast());
            }
            if (this.threads.isEmpty()) {
                shown.add("_There are no threads yet._");
            }
            shown.add("## Cast");
            for (int arc = 0; arc < this.arcs.size(); arc++) {
                shown.add("### " + line(this.people.get(arc)));
                shown.add("**Role in the story:**");
                shown.add(Map.of("lead", "Main character", "opposition", "Opposition", "ally", "Ally", "other",
                        "Another role").get(this.arcs.get(arc).getFirst()));
                for (int answer = 0; answer < ANSWERS.size(); answer++) {
                    field(shown, ANSWERS.get(answer), this.arcs.get(arc).get(answer + 1));
                }
            }
            if (this.arcs.isEmpty()) {
                shown.add("_No character has an arc yet._");
            }
            this.story(shown);
            return shown;
        }

        /**
         * Adds the parts of the story.
         *
         * @param shown the lines
         */
        private void shape(@NotNull final List<String> shown) {
            shown.add("## The story in parts");
            shown.add("**Shape of the story:**");
            shown.add(StoryCatalog.shipped().shape("four-part").orElseThrow().name().text());
            for (int part = 0; part < PARTS.size(); part++) {
                final String question = PARTS.get(part).question().text();
                shown.add("### " + PARTS.get(part).label().text());
                if (!this.parts.get(part).isBlank()) {
                    shown.add("_" + question + "_");
                    shown.addAll(lines(this.parts.get(part)));
                } else {
                    shown.add((this.later.get(part) ? "_Set aside for later: " : "_Not yet written: ") + question
                            + "_");
                }
            }
        }

        /**
         * Adds the moments.
         *
         * @param shown the lines
         */
        private void story(@NotNull final List<String> shown) {
            shown.add("## What happens");
            int number = 0;
            for (final Moment moment : this.ordered()) {
                number++;
                shown.add("### " + number + ". " + title(moment));
                shown.add("**How settled it is:**");
                shown.add(STATES.get(moment.state()).getLast());
                if (moment.slot() >= 0) {
                    shown.add("**Part of the story:**");
                    shown.add(PARTS.get(moment.slot()).label().text());
                }
                names(shown, "Threads", moment.threads().stream().map(index -> this.threads.get(index).getFirst())
                        .toList());
                names(shown, "Who is there", moment.people().stream().map(this.people::get).toList());
                names(shown, "Flags it sets", moment.sets() ? List.of("lamp") : List.of());
                if (moment.summary().isBlank()) {
                    shown.add("_Not yet written_");
                } else {
                    shown.addAll(lines(moment.summary()));
                }
                moment.notes().forEach(note -> field(shown, "Note", note));
            }
            if (this.moments.isEmpty()) {
                shown.add("_There are no moments yet._");
            }
        }

        /**
         * Returns what the pitch should show.
         *
         * @return the lines
         */
        @NotNull
        private List<String> pitch() {
            final List<String> shown = new ArrayList<>(List.of("# Pitch",
                    "_This file holds what the person who exported it may see._", "## In one sentence"));
            this.answer(shown, this.idea.get(0), "logline");
            shown.add("## Where it takes place");
            this.answer(shown, this.idea.get(1), "setting");
            for (int role = 0; role < 2; role++) {
                final String stored = List.of("lead", "opposition").get(role);
                shown.add(List.of("## Who it is about", "## What stands in the way").get(role));
                if (!this.roles.get(role).isBlank()) {
                    shown.addAll(lines(this.roles.get(role)));
                } else if (this.named(stored).isEmpty()) {
                    this.answer(shown, "", stored);
                }
                for (int arc = 0; arc < this.arcs.size(); arc++) {
                    if (this.arcs.get(arc).getFirst().equals(stored)) {
                        shown.add("### " + line(this.people.get(arc)));
                        field(shown, "What they want", this.arcs.get(arc).get(1));
                        field(shown, "What gets in their own way", this.arcs.get(arc).get(3));
                    }
                }
            }
            shown.add("## The story in parts");
            for (int part = 0; part < PARTS.size(); part++) {
                if (!this.parts.get(part).isBlank()) {
                    shown.add("- **" + PARTS.get(part).label().text() + ":** " + line(this.parts.get(part)));
                }
            }
            if (this.parts.stream().allMatch(String::isBlank)) {
                shown.add("_Not yet written_");
            }
            shown.add("## How it ends");
            shown.add(StoryCatalog.shipped().endings().getFirst().label().text());
            return shown;
        }

        /**
         * Returns the rows the overview should show.
         *
         * @return the rows of all tables
         */
        @NotNull
        private List<String> tables() {
            final List<String> rows = new ArrayList<>(List.of("| What | Count |", "| --- | --- |",
                    "| Moments | " + this.moments.size() + " |"));
            for (int state = 0; state < STATES.size(); state++) {
                final int wanted = state;
                rows.add("| " + STATES.get(state).getLast() + " | "
                        + this.moments.stream().filter(moment -> moment.state() == wanted).count() + " |");
            }
            final long there = this.moments.stream().flatMap(moment -> moment.people().stream()).distinct().count();
            final long absent = IntStream.range(0, this.arcs.size())
                    .filter(arc -> this.moments.stream().noneMatch(moment -> moment.people().contains(arc))).count();
            rows.add("| Moments with a place in the game | 0 |");
            rows.add("| Parts of the story | 4 |");
            rows.add("| Threads | " + this.threads.size() + " |");
            rows.add("| Characters | " + (there + absent) + " |");
            rows.add("| Character arcs | " + this.arcs.size() + " |");
            rows.add("| Part of the story | Where it stands |");
            rows.add("| --- | --- |");
            for (int part = 0; part < PARTS.size(); part++) {
                rows.add("| " + PARTS.get(part).label().text() + " | " + (!this.parts.get(part).isBlank() ? "Written"
                        : this.later.get(part) ? "Set aside for later" : "Not yet written") + " |");
            }
            final List<Moment> open = this.ordered().stream().filter(moment -> moment.state() < 2).toList();
            if (!open.isEmpty()) {
                rows.add("| Moment | How settled it is |");
                rows.add("| --- | --- |");
                open.forEach(moment -> rows.add("| " + title(moment) + " | "
                        + STATES.get(moment.state()).getLast() + " |"));
            }
            final List<Moment> settled = this.ordered().stream().filter(moment -> moment.state() == 2).toList();
            if (!settled.isEmpty()) {
                rows.add("| Moment |");
                rows.add("| --- |");
                settled.forEach(moment -> rows.add("| " + title(moment) + " |"));
            }
            return rows;
        }

        /**
         * Returns the names of the characters with a role.
         *
         * @param role the role
         * @return the names in a row, empty if there are none
         */
        @NotNull
        private String named(@NotNull final String role) {
            final List<String> names = new ArrayList<>();
            for (int arc = 0; arc < this.arcs.size(); arc++) {
                if (this.arcs.get(arc).getFirst().equals(role)) {
                    names.add(this.people.get(arc));
                }
            }
            return together(names);
        }

        /**
         * Returns names as they should be shown in one line.
         *
         * @param names the names
         * @return the line
         */
        @NotNull
        private static String together(@NotNull final List<String> names) {
            return String.join(", ", names.stream().map(Model::line).toList());
        }

        /**
         * Adds an answer, or the question nobody answered.
         *
         * @param shown    the lines
         * @param typed    the answer
         * @param question the id of the question
         */
        private void answer(@NotNull final List<String> shown,
                            @NotNull final String typed,
                            @NotNull final String question) {
            if (typed.isBlank()) {
                shown.add("_Not yet written: " + StoryCatalog.shipped().question(question).orElseThrow().question()
                        .text() + "_");
            } else {
                shown.addAll(lines(typed));
            }
        }

        /**
         * Adds a label and what it names.
         *
         * @param shown the lines
         * @param label the label
         * @param typed what is typed
         */
        private static void field(@NotNull final List<String> shown,
                                  @NotNull final String label,
                                  @NotNull final String typed) {
            shown.add("**" + label + ":**");
            shown.addAll(typed.isBlank() ? List.of("_Not yet written_") : lines(typed));
        }

        /**
         * Adds a label and the names after it, or nothing if there are none.
         *
         * @param shown the lines
         * @param label the label
         * @param names the names
         */
        private static void names(@NotNull final List<String> shown,
                                  @NotNull final String label,
                                  @NotNull final List<String> names) {
            if (!names.isEmpty()) {
                shown.add("**" + label + ":**");
                shown.add(together(names));
            }
        }

        /**
         * Returns the title a moment is shown with.
         *
         * @param moment the moment
         * @return the title
         */
        @NotNull
        private static String title(@NotNull final Moment moment) {
            return moment.title().isEmpty() ? "Moment without a title" : line(moment.title());
        }

        /**
         * Returns the lines a typed text should be shown as.
         *
         * @param typed the text
         * @return the lines
         */
        @NotNull
        private static List<String> lines(@NotNull final String typed) {
            return ShownMarkdown.expected(typed).stream().flatMap(List::stream).map(ShownFile::undirected).toList();
        }

        /**
         * Returns the one line a typed text should be shown as.
         *
         * @param typed the text
         * @return the line
         */
        @NotNull
        private static String line(@NotNull final String typed) {
            return ShownFile.undirected(ShownMarkdown.printable(String.join(" ",
                    typed.split(ShownMarkdown.LINE_ENDS, -1)).replaceAll("^[ \t]+|[ \t]+$", "")));
        }
    }
}
