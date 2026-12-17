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
import de.splatgames.parison.story.api.point.Agreement;
import de.splatgames.parison.story.api.point.FlagMeaning;
import de.splatgames.parison.story.api.point.FlagUse;
import de.splatgames.parison.story.api.point.PointContent;
import de.splatgames.parison.story.api.point.PointPerson;
import de.splatgames.parison.story.api.point.PointThread;
import de.splatgames.parison.story.api.story.StoryContent;
import de.splatgames.parison.story.api.story.StorySlot;
import de.splatgames.parison.story.api.story.StoryThread;
import de.splatgames.parison.world.api.declaration.FlagRef;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Makes one {@link Reading}.
 *
 * <p>An instance is used once, by one thread. It asks the {@link Surroundings} once for every character, flag and
 * slot.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ReadingBuilder {

    /**
     * The story's document, or {@code null} if there is none.
     */
    @Nullable
    private final ProjectDocument<StoryContent> story;

    /**
     * The story's content.
     */
    @NotNull
    private final StoryContent head;

    /**
     * The points, in any order.
     */
    @NotNull
    private final List<ProjectDocument<PointContent>> points;

    /**
     * The arcs by document id.
     */
    @NotNull
    private final List<ProjectDocument<ArcContent>> arcs;

    /**
     * Names what lies outside the story.
     */
    @NotNull
    private final Surroundings surroundings;

    /**
     * The names of the characters asked for so far.
     */
    @NotNull
    private final Map<CharacterRef, PersonName> people = new HashMap<>();

    /**
     * The names of the flags asked for so far.
     */
    @NotNull
    private final Map<FlagRef, FlagName> flags = new HashMap<>();

    /**
     * Creates a builder.
     *
     * @param story        the story's document, or {@code null} if there is none
     * @param points       the points
     * @param arcs         the arcs
     * @param surroundings names what lies outside the story
     */
    ReadingBuilder(@Nullable final ProjectDocument<StoryContent> story,
                   @NotNull final List<ProjectDocument<PointContent>> points,
                   @NotNull final List<ProjectDocument<ArcContent>> arcs,
                   @NotNull final Surroundings surroundings) {
        this.story = story;
        this.head = story == null ? StoryContent.EMPTY : story.content();
        this.points = points;
        this.arcs = arcs.stream().sorted(Comparator.comparing(ProjectDocument::id)).toList();
        this.surroundings = surroundings;
    }

    /**
     * Makes the reading.
     *
     * @return the reading
     */
    @NotNull
    Reading build() {
        final List<PointReading> ordered = this.orderedPoints();
        final List<SlotReading> slots = this.slots(ordered);
        final List<ThreadReading> threads = this.threads(ordered);
        final List<ArcReading> readArcs = this.arcs.stream().map(arc -> new ArcReading(DocumentRef.of(arc.id()),
                arc.name(), arc.content(), arc.content().character().map(this::person))).toList();
        final List<PersonReading> readPeople = people(ordered, readArcs);
        final List<FlagReading> readFlags = flags(ordered);
        final Optional<DocumentRef> document = Optional.ofNullable(this.story)
                .map(found -> DocumentRef.of(found.id()));
        return new Reading(document, this.head, slots, threads, ordered, readPeople, readArcs, readFlags,
                counts(ordered, slots, threads, readPeople, readArcs),
                new Findings(document, ordered, threads, readPeople, readArcs, readFlags).list());
    }

    /**
     * Reads the points and puts them in story order.
     *
     * @return the points
     */
    @NotNull
    private List<PointReading> orderedPoints() {
        final Map<String, Integer> places = new HashMap<>();
        for (final StorySlot slot : this.head.slots()) {
            places.put(slot.id(), places.size());
        }
        final Map<String, StoryThread> threads = new HashMap<>();
        this.head.threads().forEach(thread -> threads.put(thread.id(), thread));
        return this.points.stream()
                .sorted(Comparator.comparingInt((final ProjectDocument<PointContent> point) ->
                                places.getOrDefault(point.content().slotId(), Integer.MAX_VALUE))
                        .thenComparing(point -> point.content().rank())
                        .thenComparing(ProjectDocument::id))
                .map(document -> {
                    final PointContent content = document.content();
                    return new PointReading(DocumentRef.of(document.id()),
                            content.title().isBlank() ? document.name() : content.title(), content,
                            Optional.of(content.slotId()).filter(places::containsKey),
                            content.threads().stream().map(PointThread::id).filter(threads::containsKey).toList(),
                            content.people().stream().map(PointPerson::character).distinct().map(this::person)
                                    .toList(),
                            this.flags(content, FlagMeaning.SETS), this.flags(content, FlagMeaning.NEEDS));
                }).toList();
    }

    /**
     * Names a character.
     *
     * @param character the character
     * @return the character with its name
     */
    @NotNull
    private PersonName person(@NotNull final CharacterRef character) {
        return this.people.computeIfAbsent(character, this.surroundings::person);
    }

    /**
     * Names the flags a point sets or needs.
     *
     * @param point   the point
     * @param meaning whether to return the flags it sets or those it needs
     * @return the flags, every one once
     */
    @NotNull
    private List<FlagName> flags(@NotNull final PointContent point, @NotNull final FlagMeaning meaning) {
        return point.flags().stream().filter(use -> use.meaning().equals(meaning)).map(FlagUse::flag).distinct()
                .map(flag -> this.flags.computeIfAbsent(flag, this.surroundings::flag)).toList();
    }

    /**
     * Reads the slots.
     *
     * @param ordered the points in story order
     * @return the slots in the order of the story
     */
    @NotNull
    private List<SlotReading> slots(@NotNull final List<PointReading> ordered) {
        final Map<String, List<DocumentRef>> standing = new HashMap<>();
        ordered.forEach(point -> point.slot().ifPresent(slot -> add(standing, slot, point)));
        return this.head.slots().stream().map(slot -> new SlotReading(slot, SlotProgress.of(slot),
                this.surroundings.slotLabel(slot.shapeSlot()), this.surroundings.slotQuestion(slot.shapeSlot()),
                standing.getOrDefault(slot.id(), List.of()))).toList();
    }

    /**
     * Reads the threads.
     *
     * @param ordered the points in story order
     * @return the threads in the order of the story
     */
    @NotNull
    private List<ThreadReading> threads(@NotNull final List<PointReading> ordered) {
        final Map<String, List<DocumentRef>> carried = new HashMap<>();
        ordered.forEach(point -> point.threads().forEach(thread -> add(carried, thread, point)));
        final List<ThreadReading> threads = new ArrayList<>();
        for (final StoryThread thread : this.head.threads()) {
            threads.add(new ThreadReading(thread, threads.size() + 1,
                    carried.getOrDefault(thread.id(), List.of())));
        }
        return threads;
    }

    /**
     * Collects everybody of the story.
     *
     * @param ordered the points in story order
     * @param arcs    the arcs by document id
     * @return the people, those in a point first
     */
    @NotNull
    private static List<PersonReading> people(@NotNull final List<PointReading> ordered,
                                              @NotNull final List<ArcReading> arcs) {
        final Map<PersonName, List<DocumentRef>> found = new LinkedHashMap<>();
        ordered.forEach(point -> point.people().forEach(person -> add(found, person, point)));
        final Map<PersonName, DocumentRef> own = new HashMap<>();
        arcs.forEach(arc -> arc.person().ifPresent(person -> {
            own.putIfAbsent(person, arc.arc());
            found.putIfAbsent(person, List.of());
        }));
        return found.entrySet().stream().map(entry -> new PersonReading(entry.getKey(), entry.getValue(),
                Optional.ofNullable(own.get(entry.getKey())))).toList();
    }

    /**
     * Collects the flags of the points.
     *
     * @param ordered the points in story order
     * @return the flags in the order the points first name them
     */
    @NotNull
    private static List<FlagReading> flags(@NotNull final List<PointReading> ordered) {
        final Map<FlagName, List<DocumentRef>> setBy = new LinkedHashMap<>();
        final Map<FlagName, List<DocumentRef>> neededBy = new HashMap<>();
        for (final PointReading point : ordered) {
            point.sets().forEach(flag -> add(setBy, flag, point));
            point.needs().forEach(flag -> {
                add(neededBy, flag, point);
                setBy.computeIfAbsent(flag, _ -> new ArrayList<>());
            });
        }
        return setBy.entrySet().stream().map(entry -> new FlagReading(entry.getKey(), entry.getValue(),
                neededBy.getOrDefault(entry.getKey(), List.of()))).toList();
    }

    /**
     * Adds a point to the list of a key.
     *
     * @param <K>   the type of the key
     * @param lists the lists by key
     * @param key   the key
     * @param point the point
     */
    private static <K> void add(@NotNull final Map<K, List<DocumentRef>> lists,
                                @NotNull final K key,
                                @NotNull final PointReading point) {
        lists.computeIfAbsent(key, _ -> new ArrayList<>()).add(point.point());
    }

    /**
     * Counts everything.
     *
     * @param points  the points
     * @param slots   the slots
     * @param threads the threads
     * @param people  the people
     * @param arcs    the arcs
     * @return the counts
     */
    @NotNull
    private static Counts counts(@NotNull final List<PointReading> points,
                                 @NotNull final List<SlotReading> slots,
                                 @NotNull final List<ThreadReading> threads,
                                 @NotNull final List<PersonReading> people,
                                 @NotNull final List<ArcReading> arcs) {
        return new Counts(points.size(), inState(points, Agreement.IDEA), inState(points, Agreement.DRAFTED),
                inState(points, Agreement.AGREED), (int) points.stream().filter(PointReading::planned).count(),
                slots.size(), inProgress(slots, SlotProgress.FILLED), inProgress(slots, SlotProgress.LATER),
                inProgress(slots, SlotProgress.OPEN), threads.size(), people.size(), arcs.size());
    }

    /**
     * Counts the points in a state.
     *
     * @param points the points
     * @param state  the state
     * @return how many are in it
     */
    private static int inState(@NotNull final List<PointReading> points, @NotNull final Agreement state) {
        return (int) points.stream().filter(point -> point.content().state().equals(state)).count();
    }

    /**
     * Counts the slots with a progress.
     *
     * @param slots    the slots
     * @param progress the progress
     * @return how many have it
     */
    private static int inProgress(@NotNull final List<SlotReading> slots, @NotNull final SlotProgress progress) {
        return (int) slots.stream().filter(slot -> slot.progress() == progress).count();
    }
}
