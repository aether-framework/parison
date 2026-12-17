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

package de.splatgames.parison.story.api.reading;

import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.npc.api.reference.CharacterRef;
import de.splatgames.parison.story.api.arc.ArcContent;
import de.splatgames.parison.story.api.point.PointContent;
import de.splatgames.parison.story.api.story.StoryContent;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The whole story as its documents tell it: everything in order, with names resolved and counted.
 *
 * <p>A reading only reads: it never fills in a text, orders anything the author has not ordered, or judges the story.
 * The same documents always give the same reading, in whatever order they are passed.
 *
 * <h2>Story order</h2>
 * Points are ordered by the place of their slot in the story, then by their rank, then by their document id. Points
 * without a slot, and points whose slot is gone, come last. Slots and threads keep the order of the story; people
 * and flags come in the order the points first name them, and people who only have an arc come after them in the order
 * of the arcs' document ids.
 *
 * <h2>What is missing</h2>
 * A reading is made from the documents one person may see, or from all of them. What is hidden is not in it and
 * leaves no trace except that a reference may lead nowhere; a deleted target reads the same. So for somebody who
 * cannot see every point, a flag a hidden point sets reads as never set.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param story    the story's document; empty if there is none yet or it cannot be read
 * @param head     its content; {@link StoryContent#EMPTY} without a document
 * @param slots    the slots, in the order of the story
 * @param threads  the threads, in the order of the story
 * @param points   the points, in story order
 * @param people   everybody who is in a point or has an arc
 * @param arcs     the arcs, by document id
 * @param flags    the flags the points set or need
 * @param counts   how much of everything there is
 * @param findings what the author may want to look at: point by point in story order, then by thread, by person and
 *                 by arc
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.story.api.StoryService
 */
public record Reading(@NotNull Optional<DocumentRef> story,
                      @NotNull StoryContent head,
                      @NotNull @Unmodifiable List<SlotReading> slots,
                      @NotNull @Unmodifiable List<ThreadReading> threads,
                      @NotNull @Unmodifiable List<PointReading> points,
                      @NotNull @Unmodifiable List<PersonReading> people,
                      @NotNull @Unmodifiable List<ArcReading> arcs,
                      @NotNull @Unmodifiable List<FlagReading> flags,
                      @NotNull Counts counts,
                      @NotNull @Unmodifiable List<Finding> findings) {

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException if a component or an element is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Reading {
        Objects.requireNonNull(story, "story");
        Objects.requireNonNull(head, "head");
        slots = List.copyOf(slots);
        threads = List.copyOf(threads);
        points = List.copyOf(points);
        people = List.copyOf(people);
        arcs = List.copyOf(arcs);
        flags = List.copyOf(flags);
        Objects.requireNonNull(counts, "counts");
        findings = List.copyOf(findings);
    }

    /**
     * Reads a story without names from other modules, as {@link Surroundings#none()} answers.
     *
     * @param story  the story's document, or {@code null} if there is none
     * @param points the points, in any order
     * @param arcs   the arcs, in any order
     * @return the reading
     * @throws NullPointerException if a list or an element is {@code null}
     */
    @NotNull
    public static Reading of(@Nullable final ProjectDocument<StoryContent> story,
                             @NotNull final List<ProjectDocument<PointContent>> points,
                             @NotNull final List<ProjectDocument<ArcContent>> arcs) {
        return of(story, points, arcs, Surroundings.none());
    }

    /**
     * Reads a story.
     *
     * @param story        the story's document, or {@code null} if there is none
     * @param points       the points, in any order
     * @param arcs         the arcs, in any order
     * @param surroundings names the characters, flags and slots the story refers to
     * @return the reading
     * @throws NullPointerException if a list, an element or {@code surroundings} is {@code null}
     */
    @NotNull
    public static Reading of(@Nullable final ProjectDocument<StoryContent> story,
                             @NotNull final List<ProjectDocument<PointContent>> points,
                             @NotNull final List<ProjectDocument<ArcContent>> arcs,
                             @NotNull final Surroundings surroundings) {
        Objects.requireNonNull(surroundings, "surroundings");
        return new ReadingBuilder(story, List.copyOf(points), List.copyOf(arcs), surroundings).build();
    }

    /**
     * Finds a point.
     *
     * @param point the point's document
     * @return the point, or empty if the reading has none with this id
     * @throws NullPointerException if {@code point} is {@code null}
     */
    @NotNull
    public Optional<PointReading> point(@NotNull final DocumentRef point) {
        Objects.requireNonNull(point, "point");
        return this.points.stream().filter(candidate -> candidate.point().equals(point)).findFirst();
    }

    /**
     * Finds somebody of the story.
     *
     * @param character the character
     * @return the person, or empty if the character is in no point and has no arc
     * @throws NullPointerException if {@code character} is {@code null}
     */
    @NotNull
    public Optional<PersonReading> person(@NotNull final CharacterRef character) {
        Objects.requireNonNull(character, "character");
        return this.people.stream().filter(candidate -> candidate.person().character().equals(character)).findFirst();
    }

    /**
     * Finds the points a document of the game brings into the game.
     *
     * @param target the document, such as a conversation or a cutscene
     * @return the points that name it, in story order; empty if none does
     * @throws NullPointerException if {@code target} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<PointReading> servedBy(@NotNull final DocumentRef target) {
        Objects.requireNonNull(target, "target");
        return this.points.stream().filter(point -> point.content().serves().stream()
                .anyMatch(served -> served.target().equals(target))).toList();
    }
}
