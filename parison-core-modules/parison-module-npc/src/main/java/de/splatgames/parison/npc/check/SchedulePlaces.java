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

import de.splatgames.parison.module.api.check.Place;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.schedule.Plan;
import de.splatgames.parison.npc.api.schedule.PlanBody;
import de.splatgames.parison.npc.api.schedule.PlanSet;
import de.splatgames.parison.npc.api.schedule.Stop;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Finds where in the documents a plan set, a plan or a stop is written, so a problem about it opens right there.
 *
 * <p>A stop, plan or plan set is found in the character or archetype that writes it in its own schedule: one a
 * character inherits points at its archetype, one a plan reuses at the document that holds the reused plan.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SchedulePlaces {

    /**
     * The path of a document's own schedule.
     */
    @NotNull
    public static final DocumentPath SCHEDULE = DocumentPath.ROOT.property("values").property("schedule");

    /**
     * The places by plan set, plan or stop id.
     */
    @NotNull
    private final Map<String, Place> places;

    /**
     * The names of plan sets and plans by id.
     */
    @NotNull
    private final Map<String, String> names;

    /**
     * The stops by id.
     */
    @NotNull
    private final Map<String, Stop> stops;

    /**
     * Creates the index.
     *
     * @param places the places by id
     * @param names  the names of plan sets and plans by id
     * @param stops  the stops by id
     */
    private SchedulePlaces(@NotNull final Map<String, Place> places, @NotNull final Map<String, String> names,
                           @NotNull final Map<String, Stop> stops) {
        this.places = places;
        this.names = names;
        this.stops = stops;
    }

    /**
     * Indexes the schedules of a project's characters and archetypes.
     *
     * @param documents the documents
     * @return the index
     * @throws NullPointerException if {@code documents} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static SchedulePlaces of(@NotNull final ProjectDocuments documents) {
        final Map<String, Place> places = new HashMap<>();
        final Map<String, String> names = new HashMap<>();
        final Map<String, Stop> stops = new HashMap<>();
        for (final ProjectDocument<CharacterContent> document : characters(documents)) {
            document.content().values().schedule().ifPresent(schedule -> {
                for (final PlanSet set : schedule.planSets()) {
                    final DocumentPath setPath = setPath(set);
                    places.putIfAbsent(set.id(), Place.of(document, setPath));
                    names.putIfAbsent(set.id(), set.name());
                    for (final Plan plan : set.plans()) {
                        places.putIfAbsent(plan.id(), Place.of(document, planPath(set, plan)));
                        names.putIfAbsent(plan.id(), plan.name());
                        if (plan.body() instanceof final PlanBody.Stops body) {
                            for (final Stop stop : body.stops()) {
                                places.putIfAbsent(stop.id(), Place.of(document, stopPath(set, plan, stop)));
                                stops.putIfAbsent(stop.id(), stop);
                            }
                        }
                    }
                }
            });
        }
        return new SchedulePlaces(places, names, stops);
    }

    /**
     * Returns the characters and then the archetypes of a project.
     *
     * @param documents the documents
     * @return both kinds, characters first
     */
    @NotNull
    static List<ProjectDocument<CharacterContent>> characters(@NotNull final ProjectDocuments documents) {
        final List<ProjectDocument<CharacterContent>> both = new ArrayList<>(
                documents.documents(NpcApi.CHARACTER));
        both.addAll(documents.documents(NpcApi.ARCHETYPE));
        return both;
    }

    /**
     * Returns where a plan set, plan or stop is written.
     *
     * @param id its id
     * @return the place, or empty if no document writes it
     */
    @NotNull
    public Optional<Place> find(@NotNull final String id) {
        return Optional.ofNullable(this.places.get(id));
    }

    /**
     * Returns the name of a plan set or plan.
     *
     * @param id its id
     * @return the name, or empty if no document writes it
     */
    @NotNull
    public Optional<String> name(@NotNull final String id) {
        return Optional.ofNullable(this.names.get(id));
    }

    /**
     * Returns a stop.
     *
     * @param id its id
     * @return the stop, or empty if no document writes it
     */
    @NotNull
    public Optional<Stop> stop(@NotNull final String id) {
        return Optional.ofNullable(this.stops.get(id));
    }

    /**
     * Returns where a finding opens: at its stop, plan set or plan, or else at the character's schedule.
     *
     * @param finding the finding
     * @return the place
     * @throws NullPointerException if {@code finding} is {@code null}
     */
    @NotNull
    public Place of(@NotNull final ScheduleFinding finding) {
        return finding.subject().flatMap(this::find)
                .orElseGet(() -> Place.of(DocumentRef.of(finding.character()), finding.kind() == FindingKind.NO_HOME
                        || finding.kind() == FindingKind.PLACE_MISSING
                        || finding.kind() == FindingKind.NOT_A_PLACE
                        ? DocumentPath.ROOT.property("values").property("homes") : SCHEDULE));
    }

    /**
     * Returns the path of a plan set in its document.
     *
     * @param set the plan set
     * @return the path
     */
    @NotNull
    public static DocumentPath setPath(@NotNull final PlanSet set) {
        return SCHEDULE.property("planSets").element(set.id());
    }

    /**
     * Returns the path of a plan in its document.
     *
     * @param set  the plan set holding it
     * @param plan the plan
     * @return the path
     */
    @NotNull
    public static DocumentPath planPath(@NotNull final PlanSet set, @NotNull final Plan plan) {
        return setPath(set).property("plans").element(plan.id());
    }

    /**
     * Returns the path of a stop in its document.
     *
     * @param set  the plan set holding its plan
     * @param plan the plan holding it
     * @param stop the stop
     * @return the path
     */
    @NotNull
    public static DocumentPath stopPath(@NotNull final PlanSet set, @NotNull final Plan plan,
                                        @NotNull final Stop stop) {
        return planPath(set, plan).property("body").property("stops").element(stop.id());
    }
}
