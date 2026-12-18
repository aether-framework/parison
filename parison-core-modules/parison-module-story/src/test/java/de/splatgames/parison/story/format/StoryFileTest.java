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
import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.story.StoryProject;
import de.splatgames.parison.story.api.KeptFields;
import de.splatgames.parison.story.api.reading.Reading;
import de.splatgames.parison.story.api.reading.Surroundings;
import de.splatgames.parison.story.api.story.StoryContent;
import de.splatgames.parison.story.reading.ProjectStory;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Tests {@link StoryFile}: whole files, in three languages, and what they say about what is missing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class StoryFileTest {

    /**
     * Created by the test engine.
     */
    StoryFileTest() {
    }

    /**
     * Compares a whole file with the one that was read and approved by a person.
     *
     * @param name     the story
     * @param file     the file
     * @param language the language
     * @throws IOException if the approved file cannot be read
     */
    @ParameterizedTest(name = "{0}, {1}, {2}")
    @DisplayName("a file is written as it was approved")
    @MethodSource("files")
    void writesTheApprovedFile(@NotNull final String name,
                               @NotNull final StoryFile file,
                               @NotNull final String language) throws IOException {
        final String approved = "/story/files/" + name + "/" + language + "/" + file.path();

        final StoryPage.Written written = file.write(StoryCases.source(name), FileLanguage.of(language));

        try (InputStream content = Objects.requireNonNull(StoryFileTest.class.getResourceAsStream(approved),
                approved)) {
            assertThat(written.text()).isEqualTo(new String(content.readAllBytes(), StandardCharsets.UTF_8));
        }
        assertThat(written.complete()).isEqualTo(!name.equals("hostile"));
    }

    /**
     * Names every file that was approved.
     *
     * @return the story, the file and the language of each
     */
    @NotNull
    static List<Arguments> files() {
        final List<Arguments> files = new ArrayList<>();
        for (final String name : List.of("written", "begun", "hostile")) {
            for (final StoryFile file : StoryFile.values()) {
                for (final String language : List.of("en", "de", "ja")) {
                    files.add(Arguments.of(name, file, language));
                }
            }
        }
        return files;
    }

    /**
     * Checks that what could not be read is said where it would stand, and never written as empty.
     */
    @Test
    @DisplayName("what could not be read is said, and never written as if there were nothing")
    void neverWritesUnreadAsEmpty() {
        final Reading nothing = Reading.of(null, List.of(), List.of(), Surroundings.none());
        final StorySource unread = new StorySource(nothing, 1, 3, 2, Map.of());

        for (final StoryFile file : StoryFile.values()) {
            final StoryPage.Written written = file.write(unread, FileLanguage.ENGLISH);

            assertThat(written.complete()).as("%s", file).isFalse();
            assertThat(written.text()).as("%s", file).contains("This file is not complete")
                    .doesNotContain("Not yet written").doesNotContain(nothings());
        }
        assertThat(StoryFile.BIBLE.write(unread, FileLanguage.ENGLISH).text()).contains(": 3\n").contains(": 2\n");
    }

    /**
     * Checks that a story whose moments and arcs could not be read is not written as one without any.
     */
    @Test
    @DisplayName("a story whose moments and arcs could not be read is not written as one without any")
    void neverWritesUnreadMomentsAsNone() {
        final StoryProject project = StoryCases.project(true, List.of(StoryCases.story(StoryContent.EMPTY)));
        final StorySource unread = new StorySource(ProjectStory.read(project.held(),
                StoryCases.surroundings(project)), 0, 3, 2, Map.of());

        for (final StoryFile file : StoryFile.values()) {
            final StoryPage.Written written = file.write(unread, FileLanguage.ENGLISH);

            assertThat(written.complete()).as("%s", file).isFalse();
            // A pitch has no moments in it, so it lacks none.
            assertThat(written.text().contains("- Moments that could not be read: 3")).as("%s", file)
                    .isEqualTo(file != StoryFile.PITCH);
            assertThat(written.text()).as("%s", file).contains("- Character arcs that could not be read: 2")
                    .doesNotContain("There are no moments yet.", "No character has an arc yet.",
                            "Nothing stands out.", "Every moment is settled.", "No moment is settled yet.",
                            "Every character who is there has an arc.");
        }
        assertThat(StoryFile.BIBLE.write(unread, FileLanguage.ENGLISH).text())
                .contains("## What happens\n\n_This part could not be read._");
    }

    /**
     * Checks that answers to questions this version does not know stand in a fixed order.
     */
    @Test
    @DisplayName("answers to unknown questions are written in the same order in every run")
    void writesUnknownAnswersInOrder() {
        final Map<String, String> answers = new LinkedHashMap<>();
        for (final String key : List.of("z9", "z1", "z7", "z3", "z8", "z2", "z6", "z4", "z5")) {
            answers.put(key, "answer " + key);
        }
        final StoryProject project = StoryCases.project(true, List.of(StoryCases.story(new StoryContent("Line",
                "", "", "", List.of(), List.of(), answers, KeptFields.NONE))));

        final String written = StoryFile.BIBLE.write(StorySource.of(ProjectStory.read(project.held(),
                StoryCases.surroundings(project))), FileLanguage.ENGLISH).text();

        assertThat(written.lines().filter(line -> line.startsWith("answer "))).containsExactly("answer z1",
                "answer z2", "answer z3", "answer z4", "answer z5", "answer z6", "answer z7", "answer z8",
                "answer z9");
    }

    /**
     * Returns everything a file says in English when there is nothing of a kind.
     *
     * @return the sentences
     */
    @NotNull
    private static String[] nothings() {
        return new String[] {"No shape has been chosen yet.", "There are no threads yet.",
                "No character has an arc yet.", "There are no moments yet.", "Nothing stands out.",
                "Every moment is settled.", "No moment is settled yet.", "Every character who is there has an arc."};
    }

    /**
     * Checks that a file says so when there is no story to write about.
     */
    @Test
    @DisplayName("without a story document a file says so instead of asking its questions")
    void saysThatThereIsNoStory() {
        final StorySource none = StorySource.of(Reading.of(null, List.of(), List.of(), Surroundings.none()));

        for (final StoryFile file : StoryFile.values()) {
            final StoryPage.Written written = file.write(none, FileLanguage.ENGLISH);

            assertThat(written.complete()).as("%s", file).isFalse();
            assertThat(written.text()).as("%s", file).doesNotContain("Not yet written");
        }
    }

    /**
     * Checks that a file has an end, after a whole entry, and says what it lacks.
     */
    @Test
    @DisplayName("a file that would become too long ends after a whole entry and counts what it lacks")
    void endsAtItsLimit() {
        final StorySource source = many(40, "word ".repeat(20).strip());
        final String whole = StoryFile.BIBLE.write(source, FileLanguage.ENGLISH).text();

        for (int most = 0; most < whole.length() + 100; most += 97) {
            final StoryPage.Written written = StoryFile.BIBLE.write(source, FileLanguage.ENGLISH, most);
            final long moments = written.text().lines().filter(line -> line.matches("### [0-9]+\\. .*")).count();
            final long texts = written.text().lines().filter(line -> line.startsWith("word word")).count();

            assertThat(texts).as("limit %d", most).isEqualTo(moments);
            if (written.complete()) {
                assertThat(written.text()).isEqualTo(whole);
            } else {
                assertThat(written.text().length()).isLessThan(most + 400);
                assertThat(written.text()).containsPattern("would be too long[^\n]*: [0-9]+\n");
                assertThat(moments).isLessThan(40);
            }
        }
    }

    /**
     * Checks that a story of the greatest size is written in time and within its limit.
     */
    @Test
    @DisplayName("ten thousand long moments are written in time, as far as a file reaches")
    void writesVeryLargeStories() {
        final StorySource source = many(10_000, "*_|".repeat(700));

        Assertions.assertTimeout(Patience.of(Duration.ofSeconds(20)), () -> {
            for (final StoryFile file : StoryFile.values()) {
                final StoryPage.Written written = file.write(source, FileLanguage.GERMAN);

                assertThat(written.text().length()).isLessThan(StoryFile.MOST + 2_000);
                assertThat(written.complete()).as("%s", file).isEqualTo(file != StoryFile.BIBLE);
            }
        });
    }

    /**
     * Makes a story of many moments.
     *
     * @param count   how many
     * @param summary what happens in each
     * @return what a file is written from
     */
    @NotNull
    private static StorySource many(final int count, @NotNull final String summary) {
        final List<ProjectDocument<?>> documents = new ArrayList<>();
        documents.add(StoryCases.story(new StoryContent("Line", "Place", "", "", List.of(), List.of(), Map.of(),
                KeptFields.NONE)));
        for (int index = 0; index < count; index++) {
            documents.add(StoryCases.point("p" + index, "Moment " + index, summary, "", "a%05db".formatted(index),
                    "idea", List.of(), List.of(), List.of(), List.of()));
        }
        final StoryProject project = StoryCases.project(true, documents);
        return StorySource.of(ProjectStory.read(project.held(), StoryCases.surroundings(project)));
    }
}
