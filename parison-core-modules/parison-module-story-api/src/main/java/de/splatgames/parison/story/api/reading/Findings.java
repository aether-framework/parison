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

import de.splatgames.parison.module.api.check.Mention;
import de.splatgames.parison.module.api.check.Place;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.story.api.point.FlagMeaning;
import de.splatgames.parison.story.api.point.FlagUse;
import de.splatgames.parison.story.api.point.PointPerson;
import de.splatgames.parison.story.api.point.PointThread;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.NotNull;

/**
 * Lists what the author may want to look at in one reading.
 *
 * <p>An instance is used once, by one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Findings {

    /**
     * The most characters of a name in a sentence.
     */
    private static final int MAX_NAME_LENGTH = 60;

    /**
     * The story's document, or empty.
     */
    @NotNull
    private final Optional<DocumentRef> story;

    /**
     * The points in story order.
     */
    @NotNull
    private final List<PointReading> points;

    /**
     * The threads.
     */
    @NotNull
    private final List<ThreadReading> threads;

    /**
     * The people.
     */
    @NotNull
    private final List<PersonReading> people;

    /**
     * The arcs.
     */
    @NotNull
    private final List<ArcReading> arcs;

    /**
     * The flags.
     */
    @NotNull
    private final List<FlagReading> flags;

    /**
     * The points by their document.
     */
    @NotNull
    private final Map<DocumentRef, PointReading> byDocument = new HashMap<>();

    /**
     * What was found so far.
     */
    @NotNull
    private final List<Finding> found = new ArrayList<>();

    /**
     * Creates the list.
     *
     * @param story   the story's document, or empty
     * @param points  the points in story order
     * @param threads the threads
     * @param people  the people
     * @param arcs    the arcs
     * @param flags   the flags
     */
    Findings(@NotNull final Optional<DocumentRef> story,
             @NotNull final List<PointReading> points,
             @NotNull final List<ThreadReading> threads,
             @NotNull final List<PersonReading> people,
             @NotNull final List<ArcReading> arcs,
             @NotNull final List<FlagReading> flags) {
        this.story = story;
        this.points = points;
        this.threads = threads;
        this.people = people;
        this.arcs = arcs;
        this.flags = flags;
        points.forEach(point -> this.byDocument.put(point.point(), point));
    }

    /**
     * Looks through the whole reading.
     *
     * @return the findings: point by point, then by thread, by person and by arc
     */
    @NotNull
    List<Finding> list() {
        final Set<FlagName> notSet = new HashSet<>();
        final Set<FlagName> notNeeded = new HashSet<>();
        for (final FlagReading flag : this.flags) {
            if (flag.neverSet()) {
                notSet.add(flag.flag());
            }
            if (flag.neverNeeded()) {
                notNeeded.add(flag.flag());
            }
        }
        for (final PointReading point : this.points) {
            this.flagsOf(point, notSet, notNeeded);
            this.placeOf(point);
            this.peopleOf(point);
        }
        this.threads.forEach(this::thread);
        this.people.forEach(this::person);
        this.arcs.forEach(this::arc);
        return this.found;
    }

    /**
     * Looks at the flags of a point.
     *
     * @param point     the point
     * @param notSet    the flags that are needed and never set
     * @param notNeeded the flags that are set and never needed
     */
    private void flagsOf(@NotNull final PointReading point,
                         @NotNull final Set<FlagName> notSet,
                         @NotNull final Set<FlagName> notNeeded) {
        final Set<FlagName> gone = new HashSet<>();
        for (final FlagName flag : point.needs()) {
            if (notSet.contains(flag)) {
                this.add(FindingKind.FLAG_NOT_SET, point.point(), flagPath(point, flag, FlagMeaning.NEEDS),
                        point(point), flag(flag));
            } else if (flag.presence() == Presence.GONE && gone.add(flag)) {
                this.add(FindingKind.FLAG_GONE, point.point(), flagPath(point, flag, FlagMeaning.NEEDS),
                        point(point));
            }
        }
        for (final FlagName flag : point.sets()) {
            if (notNeeded.contains(flag)) {
                this.add(FindingKind.FLAG_NOT_NEEDED, point.point(), flagPath(point, flag, FlagMeaning.SETS),
                        point(point), flag(flag));
            } else if (flag.presence() == Presence.GONE && gone.add(flag)) {
                this.add(FindingKind.FLAG_GONE, point.point(), flagPath(point, flag, FlagMeaning.SETS),
                        point(point));
            }
        }
    }

    /**
     * Looks at the slot and the threads of a point. Without a story document nothing can be said about a slot or a
     * thread the point names.
     *
     * @param point the point
     */
    private void placeOf(@NotNull final PointReading point) {
        final List<String> goneThreads = point.content().threads().stream().map(PointThread::id)
                .filter(thread -> !point.threads().contains(thread)).toList();
        final boolean goneSlot = point.slot().isEmpty() && !point.content().slotId().isEmpty();
        if (goneThreads.isEmpty() && !goneSlot) {
            if (point.slot().isEmpty() && point.threads().isEmpty()) {
                this.add(FindingKind.POINT_LOOSE, point.point(), DocumentPath.ROOT, point(point));
            }
        } else if (this.story.isPresent()) {
            if (goneSlot) {
                this.add(FindingKind.SLOT_GONE, point.point(), DocumentPath.ROOT.property("slotId"), point(point));
            }
            goneThreads.forEach(thread -> this.add(FindingKind.THREAD_GONE, point.point(),
                    DocumentPath.ROOT.property("threads").element(thread), point(point)));
        }
    }

    /**
     * Looks at the characters of a point.
     *
     * @param point the point
     */
    private void peopleOf(@NotNull final PointReading point) {
        for (final PersonName person : point.people()) {
            if (person.presence() == Presence.GONE) {
                this.add(FindingKind.PERSON_GONE, point.point(), personPath(point, person), point(point));
            }
        }
    }

    /**
     * Looks at a thread.
     *
     * @param thread the thread
     */
    private void thread(@NotNull final ThreadReading thread) {
        if (thread.points().size() == 1 && this.story.isPresent()) {
            final DocumentRef document = this.story.get();
            this.add(FindingKind.THREAD_ONE_POINT, document,
                    DocumentPath.ROOT.property("threads").element(thread.thread().id()),
                    Mention.of("thread", document, shortened(thread.label())),
                    point(this.byDocument.get(thread.points().getFirst())));
        }
    }

    /**
     * Looks at a person of the story who has no arc.
     *
     * @param person the person
     */
    private void person(@NotNull final PersonReading person) {
        if (person.person().presence() == Presence.FOUND && person.arc().isEmpty()) {
            final PointReading first = this.byDocument.get(person.points().getFirst());
            this.add(FindingKind.PERSON_WITHOUT_ARC, first.point(), personPath(first, person.person()),
                    person(person.person()), point(first));
        }
    }

    /**
     * Looks at the character of an arc.
     *
     * @param arc the arc
     */
    private void arc(@NotNull final ArcReading arc) {
        if (arc.person().isEmpty()) {
            return;
        }
        final PersonName person = arc.person().get();
        final DocumentPath path = DocumentPath.ROOT.property("character");
        if (person.presence() == Presence.GONE) {
            this.add(FindingKind.ARC_PERSON_GONE, arc.arc(), path,
                    Mention.of("arc", arc.arc(), shortened(arc.name())));
        } else if (person.presence() == Presence.FOUND
                && this.points.stream().noneMatch(point -> point.people().contains(person))) {
            this.add(FindingKind.PERSON_IN_NO_POINT, arc.arc(), path, person(person));
        }
    }

    /**
     * Adds a finding.
     *
     * @param kind     the kind
     * @param document the document to look at
     * @param path     the place in it
     * @param names    the names of the sentence
     */
    private void add(@NotNull final FindingKind kind,
                     @NotNull final DocumentRef document,
                     @NotNull final DocumentPath path,
                     @NotNull final Mention... names) {
        this.found.add(new Finding(kind, Place.of(document, path), List.of(names)));
    }

    /**
     * Returns where a point names a flag.
     *
     * @param point   the point
     * @param flag    the flag
     * @param meaning whether the point sets or needs it
     * @return the path of the first entry
     */
    @NotNull
    private static DocumentPath flagPath(@NotNull final PointReading point,
                                         @NotNull final FlagName flag,
                                         @NotNull final FlagMeaning meaning) {
        return DocumentPath.ROOT.property("flags").element(point.content().flags().stream()
                .filter(use -> use.meaning().equals(meaning) && use.flag().equals(flag.flag()))
                .map(FlagUse::id).findFirst().orElseThrow());
    }

    /**
     * Returns where a point names a character.
     *
     * @param point  the point
     * @param person the character
     * @return the path of the first entry
     */
    @NotNull
    private static DocumentPath personPath(@NotNull final PointReading point, @NotNull final PersonName person) {
        return DocumentPath.ROOT.property("people").element(point.content().people().stream()
                .filter(entry -> entry.character().equals(person.character()))
                .map(PointPerson::id).findFirst().orElseThrow());
    }

    /**
     * Names a point in a sentence.
     *
     * @param point the point
     * @return the name
     */
    @NotNull
    private static Mention point(@NotNull final PointReading point) {
        return Mention.of("point", point.point(), shortened(point.title()));
    }

    /**
     * Names a character in a sentence.
     *
     * @param person the character
     * @return the name
     */
    @NotNull
    private static Mention person(@NotNull final PersonName person) {
        return Mention.of("person", person.character().character(), shortened(person.label()));
    }

    /**
     * Names a flag in a sentence.
     *
     * @param flag the flag
     * @return the name
     */
    @NotNull
    private static Mention flag(@NotNull final FlagName flag) {
        return Mention.of("flag", flag.flag().world(), shortened(flag.label()));
    }

    /**
     * Puts a name on one line and shortens it.
     *
     * @param name the name
     * @return the name without line breaks and control characters, at most {@value #MAX_NAME_LENGTH} characters and
     *         an ellipsis; a question mark if nothing is left of it
     */
    @NotNull
    private static String shortened(@NotNull final String name) {
        final String line = name.substring(0, Math.min(name.length(), 10 * MAX_NAME_LENGTH))
                .replaceAll("[\\p{Cntrl}\\p{Z}\\s]+", " ").strip();
        if (line.isEmpty()) {
            return "?";
        }
        if (line.length() <= MAX_NAME_LENGTH) {
            return line;
        }
        final int end = Character.isHighSurrogate(line.charAt(MAX_NAME_LENGTH - 1)) ? MAX_NAME_LENGTH - 1
                : MAX_NAME_LENGTH;
        return line.substring(0, end).stripTrailing() + "…";
    }
}
