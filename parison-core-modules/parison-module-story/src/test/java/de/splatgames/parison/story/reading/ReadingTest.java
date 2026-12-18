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
import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.npc.api.reference.CharacterRef;
import de.splatgames.parison.story.StoryProject;
import de.splatgames.parison.story.api.StoryApi;
import de.splatgames.parison.story.api.reading.FindingKind;
import de.splatgames.parison.story.api.reading.PointReading;
import de.splatgames.parison.story.api.reading.Presence;
import de.splatgames.parison.story.api.reading.Reading;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestReporter;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.FieldSource;

/**
 * The reading of whole stories against the files the browser's tests share.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ReadingTest {

    /**
     * The names of the cases.
     */
    @NotNull
    static final List<String> CASES = GraphCase.NAMES;

    @ParameterizedTest(name = "{0}")
    @FieldSource("CASES")
    @DisplayName("a story reads as its file expects")
    void readsAsExpected(@NotNull final String name) {
        final GraphCase graphCase = GraphCase.load(name);

        assertThat(GraphCase.describe(read(graphCase.project())).toPrettyString())
                .isEqualTo(graphCase.expected().toPrettyString());
    }

    @ParameterizedTest(name = "{0}")
    @FieldSource("CASES")
    @DisplayName("the order in which documents arrive changes nothing")
    void ignoresArrivalOrder(@NotNull final String name) {
        final StoryProject project = GraphCase.load(name).project();
        final Reading expected = read(project);

        for (int seed = 0; seed < 10; seed++) {
            final List<ProjectDocument<?>> shuffled = new ArrayList<>(project.documents());
            Collections.shuffle(shuffled, new Random(seed));
            assertThat(read(new StoryProject(shuffled, project.characters(), project.world(), List.of())))
                    .as("seed %d", seed).isEqualTo(expected);
        }
    }

    @Test
    @DisplayName("the files show every kind of finding")
    void coversEveryFinding() {
        final Set<FindingKind> seen = EnumSet.noneOf(FindingKind.class);
        CASES.forEach(name -> read(GraphCase.load(name).project()).findings()
                .forEach(finding -> seen.add(finding.kind())));

        assertThat(seen).containsExactlyInAnyOrder(FindingKind.values());
    }

    @Test
    @DisplayName("200 points are read in far less than a person notices")
    void readsTwoHundredPointsQuickly(@NotNull final TestReporter reporter) {
        final StoryProject project = GraphCase.load("two-hundred-points").project();
        final ProjectSurroundings names = ProjectSurroundings.of(project.services(),
                project.listedCharacters());
        ProjectStory.read(project.held(), names);

        final int runs = 50;
        long fastest = Long.MAX_VALUE;
        for (int run = 0; run < runs; run++) {
            final long start = System.nanoTime();
            assertThat(ProjectStory.read(project.held(), names).points()).hasSize(200);
            fastest = Math.min(fastest, System.nanoTime() - start);
        }
        final Duration each = Duration.ofNanos(fastest);

        reporter.publishEntry("reading of 200 points", each.toString());
        assertThat(each).isLessThan(Patience.of(Duration.ofMillis(250)));
    }

    @Test
    @DisplayName("without surroundings everything outside the story is unavailable and nothing is said about it")
    void readsWithoutSurroundings() {
        final StoryProject project = GraphCase.load("deleted-references").project();

        final Reading reading = Reading.of(project.held().documents(StoryApi.STORY).getFirst(),
                project.held().documents(StoryApi.POINT), project.held().documents(StoryApi.ARC));

        assertThat(reading.people()).extracting(person -> person.person().presence())
                .containsOnly(Presence.UNAVAILABLE);
        assertThat(reading.flags()).extracting(flag -> flag.flag().presence()).containsOnly(Presence.UNAVAILABLE);
        assertThat(reading.findings()).extracting(finding -> finding.kind().code())
                .containsOnly("slot-gone", "thread-gone");
        assertThat(reading.slots().getFirst().label()).isEmpty();
    }

    @Test
    @DisplayName("points and people are found by what they refer to")
    void findsPointsAndPeople() {
        final Reading reading = read(GraphCase.load("people").project());

        assertThat(reading.point(DocumentRef.of("p1")).map(PointReading::title)).isEqualTo(Optional.of("Village"));
        assertThat(reading.point(DocumentRef.of("p9"))).isEmpty();
        assertThat(reading.person(CharacterRef.of("mira")).orElseThrow().arc()).contains(DocumentRef.of("a1"));
        assertThat(reading.person(CharacterRef.of("nobody"))).isEmpty();
        assertThat(reading.servedBy(DocumentRef.of("p1"))).isEmpty();
    }

    /**
     * Reads a project the way checks and tools do.
     *
     * @param project the project
     * @return the reading
     */
    @NotNull
    private static Reading read(@NotNull final StoryProject project) {
        return ProjectStory.read(project.held(), ProjectSurroundings.of(project.services(),
                project.listedCharacters()));
    }
}
