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

package de.splatgames.parison.npc.check;

import de.splatgames.parison.map.api.VariantValues;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.schedule.Schedule;
import de.splatgames.parison.npc.api.schedule.day.Miss;
import de.splatgames.parison.npc.api.schedule.day.MissReason;
import de.splatgames.parison.npc.api.schedule.day.NoPlanReason;
import de.splatgames.parison.npc.api.schedule.day.PlanChoice;
import de.splatgames.parison.npc.api.schedule.day.ScheduleDay;
import de.splatgames.parison.npc.api.schedule.day.Span;
import de.splatgames.parison.npc.inherit.Archetypes;
import de.splatgames.parison.npc.inherit.Inheritance;
import de.splatgames.parison.npc.schedule.ScheduleService;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Reads what is wrong with the characters' schedules from their simulated days.
 *
 * <p>Every finding comes from a day the schedule simulation produced and nothing else: a stop it missed because no
 * way leads there, the way is too long or its place is gone, a walk it set out on late, a day without a home, a day
 * without a plan, a plan whose reuse is broken. So the checks and the simulation can never disagree.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ScheduleFindings {

    /**
     * Not instantiable.
     */
    private ScheduleFindings() {
    }

    /**
     * Returns the findings over the given days.
     *
     * @param schedules the simulation
     * @param days      the days to simulate
     * @param scheduled the characters that have plan sets; a day without a plan is a finding only for them
     * @return the findings, in the order first met
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    public static List<ScheduleFinding> of(@NotNull final ScheduleService schedules,
                                           @NotNull final List<CheckDay> days,
                                           @NotNull final Set<String> scheduled) {
        Objects.requireNonNull(schedules, "schedules");
        Objects.requireNonNull(scheduled, "scheduled");
        final Map<Key, Gathered> gathered = new LinkedHashMap<>();
        final List<String> characters = schedules.characters();
        for (final CheckDay checked : Objects.requireNonNull(days, "days")) {
            for (final ScheduleDay day : schedules.days(characters, checked.day(), checked.assumptions())) {
                final String character = day.character().character().id();
                final Sink sink = (kind, subject, late) -> gathered
                        .computeIfAbsent(new Key(character, kind, Optional.ofNullable(subject)), key -> new Gathered())
                        .add(day.values(), checked, late);
                read(day, scheduled.contains(character), sink);
            }
        }
        final List<ScheduleFinding> findings = new ArrayList<>();
        gathered.forEach((key, found) -> findings.add(new ScheduleFinding(key.character(), key.kind(),
                key.subject(), List.copyOf(found.values), found.days, found.late)));
        return List.copyOf(findings);
    }

    /**
     * Returns the characters whose schedule, after inheritance, has at least one plan set.
     *
     * @param documents the project's documents
     * @return the character document ids
     * @throws NullPointerException if {@code documents} is {@code null}
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public static Set<String> scheduled(@NotNull final ProjectDocuments documents) {
        final Archetypes archetypes = Archetypes.of(documents);
        final Set<String> scheduled = new LinkedHashSet<>();
        for (final ProjectDocument<CharacterContent> document : documents.documents(NpcApi.CHARACTER)) {
            final boolean planned = !Inheritance.resolve(document.id(), document.content(), archetypes).values()
                    .schedule().orElse(Schedule.EMPTY).planSets().isEmpty();
            if (planned) {
                scheduled.add(document.id());
            }
        }
        return Set.copyOf(scheduled);
    }

    /**
     * Reads the findings of one simulated day.
     *
     * @param day       the day
     * @param scheduled whether the character has plan sets
     * @param sink      where the findings go
     */
    private static void read(@NotNull final ScheduleDay day, final boolean scheduled, @NotNull final Sink sink) {
        switch (day.choice()) {
            case PlanChoice.NoPlan none when none.reason() == NoPlanReason.REUSE_CYCLE
                    || none.reason() == NoPlanReason.REUSE_MISSING ->
                    sink.found(FindingKind.REUSE_BROKEN, none.plan().orElse(null), 0);
            case PlanChoice.NoPlan none -> {
                if (scheduled) {
                    sink.found(FindingKind.NO_PLAN, none.planSet().orElse(null), 0);
                }
            }
            case PlanChoice.Planned ignored -> {
                // A plan applies: its stops and walks tell the rest.
            }
        }
        for (final Miss miss : day.misses()) {
            switch (miss.reason()) {
                case UNREACHABLE -> sink.found(FindingKind.UNREACHABLE, miss.stop().orElse(null), 0);
                case TOO_FAR -> sink.found(FindingKind.TOO_FAR, miss.stop().orElse(null), 0);
                case NO_HOME -> sink.found(FindingKind.NO_HOME, null, 0);
                case PLACE_MISSING, NOT_A_PLACE -> {
                    // A home whose place is lost leaves the character nowhere on a day without a place to go to; that
                    // day's missing home says so already.
                    if (miss.stop().isPresent() || day.misses().stream()
                            .noneMatch(other -> other.reason() == MissReason.NO_HOME)) {
                        sink.found(miss.reason() == MissReason.PLACE_MISSING ? FindingKind.PLACE_MISSING
                                : FindingKind.NOT_A_PLACE, miss.stop().orElse(null), 0);
                    }
                }
            }
        }
        boolean walks = false;
        for (final Span span : day.spans()) {
            if (span instanceof final Span.Walk walk) {
                walks = true;
                if (walk.late() > 0) {
                    sink.found(FindingKind.OVERLAP, walk.stop(), walk.late());
                }
            }
        }
        // A plan whose every stop was out of reach leaves the character at its start for the whole day: one stay,
        // no walk. Stops whose places are gone are named one by one, for opening a way would not help them.
        if (!walks && day.choice() instanceof final PlanChoice.Planned planned && day.misses().stream()
                .anyMatch(miss -> miss.reason() == MissReason.UNREACHABLE || miss.reason() == MissReason.TOO_FAR)) {
            sink.found(FindingKind.STOPS_ALL_MISSED, planned.plan(), 0);
        }
    }

    /**
     * Receives the findings of a day.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    private interface Sink {

        /**
         * Takes one finding.
         *
         * @param kind    what is wrong
         * @param subject the stop, plan set or plan it is about, or {@code null}
         * @param late    for an overlap, by how many minutes; 0 otherwise
         */
        void found(@NotNull final FindingKind kind, @Nullable final String subject, final int late);
    }

    /**
     * What makes findings of several days one.
     *
     * @param character the character's document id
     * @param kind      what is wrong
     * @param subject   what it is about
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Key(@NotNull String character, @NotNull FindingKind kind, @NotNull Optional<String> subject) {
    }

    /**
     * The days and values gathered for one finding.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Gathered {

        /**
         * The distinct variant values, in the order first met.
         */
        @NotNull
        private final Set<VariantValues> values = new LinkedHashSet<>();

        /**
         * The days, in the order checked.
         */
        @NotNull
        private final List<CheckDay> days = new ArrayList<>();

        /**
         * The most minutes late so far.
         */
        private int late;

        /**
         * Creates an empty gathering.
         */
        Gathered() {
            // Filled by add.
        }

        /**
         * Adds a day the finding happened on; a day counts once however often it happened that day.
         *
         * @param values the day's variant values
         * @param day    the day
         * @param late   by how many minutes late, or 0
         */
        void add(@NotNull final VariantValues values, @NotNull final CheckDay day, final int late) {
            this.values.add(values);
            if (this.days.isEmpty() || !this.days.getLast().equals(day)) {
                this.days.add(day);
            }
            this.late = Math.max(this.late, late);
        }
    }
}
