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

package de.splatgames.parison.npc.schedule;

import static de.splatgames.parison.npc.schedule.ScheduleFixtures.id;
import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.map.api.geometry.CellPoint;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.document.write.EditSource;
import de.splatgames.parison.module.api.document.write.GuardedEdit;
import de.splatgames.parison.module.api.document.write.ProjectGuard;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.npc.NpcModule;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.module.api.testing.Seeds;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.reference.CharacterRef;
import de.splatgames.parison.npc.api.reference.PlanRef;
import de.splatgames.parison.npc.api.schedule.NoPlanOutcome;
import de.splatgames.parison.npc.api.schedule.Plan;
import de.splatgames.parison.npc.api.schedule.PlanBody;
import de.splatgames.parison.npc.api.schedule.PlanSet;
import de.splatgames.parison.npc.api.schedule.Schedule;
import de.splatgames.parison.npc.api.schedule.Schedules;
import de.splatgames.parison.npc.api.schedule.Stop;
import de.splatgames.parison.npc.api.schedule.StopTime;
import de.splatgames.parison.npc.api.schedule.day.Assumptions;
import de.splatgames.parison.npc.api.schedule.day.NoPlanReason;
import de.splatgames.parison.npc.api.schedule.day.PlanChoice;
import de.splatgames.parison.world.api.World;
import de.splatgames.parison.world.api.condition.Condition;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Lets plans reuse each other at random, across characters and archetypes, characters inheriting whole schedules, and
 * reuses naming plans that do not exist. A change that makes a plan reuse its way into a loop is refused; loops that
 * get in anyway (as saves at the same time make them) end every simulated day as a visible reason, never as a loop,
 * and a day's plan and the plans it reuses are what a walk of the model gives.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CycleChaosTest {

    /**
     * The module's declaration, whose save guards the test runs.
     */
    @NotNull
    private static final ModuleDefinition DEFINITION = ModuleTester.of(NpcModule.class).definition();

    /**
     * The number of characters.
     */
    private static final int CHARACTERS = 3;

    /**
     * The number of archetypes.
     */
    private static final int ARCHETYPES = 2;

    /**
     * The number of plans in every schedule.
     */
    private static final int PLANS = 3;

    /**
     * Lists the seeds.
     *
     * @return the seeds of this run
     */
    @NotNull
    static LongStream seeds() {
        return Seeds.of(20, LongStream.range(1, 301).toArray());
    }

    /**
     * Runs one seed.
     *
     * @param seed the seed
     */
    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    @DisplayName("reuse loops are refused where seen, reported where saved, and never run in circles")
    void reuseNeverLoops(final long seed) {
        final Random random = new Random(seed);
        final GridMaps.Grid grid = new GridMaps.Grid(id(0x100), 3, 3, Set.of(), Set.of(),
                Map.of("spot", new CellPoint(1, 1)));
        final GridMaps maps = new GridMaps(List.of(grid), List.of());
        final World world = ScheduleFixtures.world(0, ScheduleFixtures.ordered(Map.entry("summer", 1)),
                ScheduleFixtures.ordered());
        final List<String> characters = new ArrayList<>();
        final List<String> archetypes = new ArrayList<>();
        for (int index = 0; index < CHARACTERS; index++) {
            characters.add(id(0x2000 + index));
        }
        for (int index = 0; index < ARCHETYPES; index++) {
            archetypes.add(id(0x3000 + index));
        }
        final List<String> documents = new ArrayList<>(characters);
        documents.addAll(archetypes);
        final Map<String, Optional<Schedule>> own = new LinkedHashMap<>();
        final Map<String, Optional<String>> inherits = new LinkedHashMap<>();
        for (final String document : documents) {
            own.put(document, Optional.of(schedule(document, i -> stops(grid, document, i))));
            inherits.put(document, Optional.empty());
        }
        for (final String character : characters) {
            if (random.nextInt(3) == 0) {
                own.put(character, Optional.empty());
                inherits.put(character, Optional.of(archetypes.get(random.nextInt(ARCHETYPES))));
            }
        }
        for (int step = 0; step < 50; step++) {
            final String when = "seed " + seed + ", step " + step;
            final String document = documents.get(random.nextInt(documents.size()));
            final Schedule before = resolved(document, own, inherits).orElseThrow();
            final int changed = random.nextInt(PLANS);
            final PlanBody body;
            if (random.nextInt(4) == 0) {
                body = stops(grid, document, changed);
            } else {
                final String target = documents.get(random.nextInt(documents.size()));
                final String plan = random.nextInt(8) == 0 ? id(0xEEEE) : planId(target, random.nextInt(PLANS),
                        own, inherits);
                body = new PlanBody.Reuse(PlanRef.of(target, plan));
            }
            final Schedule after = withBody(before, changed, body);
            final Map<String, Optional<Schedule>> next = new LinkedHashMap<>(own);
            next.put(document, Optional.of(after));
            final Function<String, Optional<Schedule>> afterView = id -> resolved(id, next, inherits);
            final boolean loops = !before.planSets().getFirst().plans().get(changed).body().equals(body)
                    && body instanceof PlanBody.Reuse
                    && walk(document, after.planSets().getFirst().plans().get(changed), afterView).reason()
                    == NoPlanReason.REUSE_CYCLE;
            final Optional<String> refusal = PlanReuse.refusal(document, before, after, afterView);
            assertThat(refusal.isPresent()).as("%s: refusal of %s", when, body).isEqualTo(loops);
            final boolean isCharacter = characters.contains(document);
            final ProjectGuard<CharacterContent> guard = DEFINITION.document(isCharacter ? NpcApi.CHARACTER
                    : NpcApi.ARCHETYPE).orElseThrow().guard().orElseThrow();
            final String prefix = isCharacter ? "c" : "a";
            final String saved = guard.refusal(new GuardedEdit<>(DocumentRef.of(document),
                    content(prefix, document, own, inherits), content(prefix, document, next, inherits),
                    EditSource.direct(), project(own, inherits, characters, archetypes)));
            assertThat(saved).as("%s: the save guard on %s", when, body).isEqualTo(refusal
                    .map(reason -> reason + " Nothing was changed.").orElse(null));
            if (refusal.isEmpty() || random.nextInt(3) == 0) {
                own.put(document, Optional.of(after));
            }
            final Schedules schedules = ScheduleService.of(project(own, inherits, characters, archetypes), world,
                    maps);
            final Function<String, Optional<Schedule>> view = id -> resolved(id, own, inherits);
            for (final String character : characters) {
                final Schedule schedule = view.apply(character).orElseThrow();
                final PlanSet set = schedule.planSets().getFirst();
                final Walk walk = walk(character, set.plans().getFirst(), view);
                final PlanChoice expected = walk.reason() == null
                        ? new PlanChoice.Planned(set.id(), set.plans().getFirst().id(), walk.reused())
                        : new PlanChoice.NoPlan(Optional.of(set.id()), Optional.of(set.plans().getFirst().id()),
                        walk.reason(), set.onNoPlan());
                assertThat(schedules.day(CharacterRef.of(character), 0, Assumptions.NONE).orElseThrow().choice())
                        .as("%s: choice of %s", when, character).isEqualTo(expected);
            }
        }
    }

    /**
     * Returns a schedule of one plan set that always applies, its plans built by a function.
     *
     * @param document the document the plans belong to
     * @param bodies   the body of each plan by index
     * @return the schedule
     */
    @NotNull
    private static Schedule schedule(@NotNull final String document,
                                     @NotNull final Function<Integer, PlanBody> bodies) {
        final List<Plan> plans = new ArrayList<>();
        for (int index = 0; index < PLANS; index++) {
            plans.add(new Plan(ownPlanId(document, index), "plan " + index, Condition.ALWAYS, bodies.apply(index)));
        }
        return new Schedule(List.of(new PlanSet(id(0x300000L + number(document)), "always",
                Condition.ALWAYS, plans, NoPlanOutcome.ABSENT)));
    }

    /**
     * Returns the id of a document's own plan.
     *
     * @param document the document id
     * @param index    the plan's index
     * @return the plan id
     */
    @NotNull
    private static String ownPlanId(@NotNull final String document, final int index) {
        return id(0x100000L + number(document) * 16 + index);
    }

    /**
     * Returns the number a document id was made from.
     *
     * @param document the document id
     * @return the number
     */
    private static long number(@NotNull final String document) {
        return Long.parseLong(document.substring(document.lastIndexOf('-') + 1), 16);
    }

    /**
     * Returns the id of a plan a document has, its own or inherited.
     *
     * @param document the document id
     * @param index    the plan's index
     * @param own      the documents' own schedules
     * @param inherits the archetypes the documents inherit from
     * @return the plan id
     */
    @NotNull
    private static String planId(@NotNull final String document, final int index,
                                 @NotNull final Map<String, Optional<Schedule>> own,
                                 @NotNull final Map<String, Optional<String>> inherits) {
        return resolved(document, own, inherits).orElseThrow().planSets().getFirst().plans().get(index).id();
    }

    /**
     * Returns a body of one stop.
     *
     * @param grid     the grid the stop lies on
     * @param document the document
     * @param index    the plan's index
     * @return the body
     */
    @NotNull
    private static PlanBody stops(@NotNull final GridMaps.Grid grid, @NotNull final String document,
                                  final int index) {
        return new PlanBody.Stops(List.of(new Stop(id(0x200000L + number(document) * 16 + index),
                grid.at("spot"), new StopTime.LeaveAt(600), Optional.empty(), Optional.empty())));
    }

    /**
     * Returns a schedule with one plan's body replaced.
     *
     * @param schedule the schedule
     * @param index    the plan's index
     * @param body     the new body
     * @return the changed schedule
     */
    @NotNull
    private static Schedule withBody(@NotNull final Schedule schedule, final int index,
                                     @NotNull final PlanBody body) {
        final PlanSet set = schedule.planSets().getFirst();
        final List<Plan> plans = new ArrayList<>(set.plans());
        final Plan plan = plans.get(index);
        plans.set(index, new Plan(plan.id(), plan.name(), plan.when(), body));
        return new Schedule(List.of(new PlanSet(set.id(), set.name(), set.when(), plans, set.onNoPlan())));
    }

    /**
     * Returns a document's schedule, its own or its archetype's.
     *
     * @param document the document id
     * @param own      the documents' own schedules
     * @param inherits the archetypes the documents inherit from
     * @return the schedule, or empty for an unknown document
     */
    @NotNull
    private static Optional<Schedule> resolved(@NotNull final String document,
                                               @NotNull final Map<String, Optional<Schedule>> own,
                                               @NotNull final Map<String, Optional<String>> inherits) {
        if (!own.containsKey(document)) {
            return Optional.empty();
        }
        if (own.get(document).isPresent()) {
            return own.get(document);
        }
        return inherits.get(document).flatMap(archetype -> own.getOrDefault(archetype, Optional.empty()));
    }

    /**
     * Returns the project's documents.
     *
     * @param own        the documents' own schedules
     * @param inherits   the archetypes the documents inherit from
     * @param characters the character ids
     * @param archetypes the archetype ids
     * @return the documents
     */
    @NotNull
    private static ProjectDocuments project(@NotNull final Map<String, Optional<Schedule>> own,
                                            @NotNull final Map<String, Optional<String>> inherits,
                                            @NotNull final List<String> characters,
                                            @NotNull final List<String> archetypes) {
        final List<ProjectDocument<?>> documents = new ArrayList<>();
        for (final String character : characters) {
            documents.add(ScheduleFixtures.character(character, content("c", character, own, inherits)));
        }
        for (final String archetype : archetypes) {
            documents.add(ScheduleFixtures.archetype(archetype, content("a", archetype, own, inherits)));
        }
        return ProjectDocuments.of(documents);
    }

    /**
     * Returns a document's content.
     *
     * @param prefix   the key's prefix
     * @param document the document id
     * @param own      the documents' own schedules
     * @param inherits the archetypes the documents inherit from
     * @return the content
     */
    @NotNull
    private static CharacterContent content(@NotNull final String prefix, @NotNull final String document,
                                            @NotNull final Map<String, Optional<Schedule>> own,
                                            @NotNull final Map<String, Optional<String>> inherits) {
        return ScheduleFixtures.content(prefix + document.substring(document.length() - 4), inherits.get(document),
                Optional.empty(), own.get(document), Optional.empty());
    }

    /**
     * Follows reuse from a plan as the model does.
     *
     * @param document  the document the plan belongs to
     * @param plan      the plan
     * @param schedules each document's schedule
     * @return where the walk ends
     */
    @NotNull
    private static Walk walk(@NotNull final String document, @NotNull final Plan plan,
                             @NotNull final Function<String, Optional<Schedule>> schedules) {
        final Set<String> seen = new HashSet<>();
        seen.add(document + "#" + plan.id());
        final List<PlanRef> reused = new ArrayList<>();
        PlanBody body = plan.body();
        while (body instanceof PlanBody.Reuse(final PlanRef ref)) {
            if (!seen.add(ref.target())) {
                return new Walk(reused, NoPlanReason.REUSE_CYCLE);
            }
            final Optional<Plan> next = schedules.apply(ref.character().id()).stream()
                    .flatMap(s -> s.planSets().stream())
                    .flatMap(s -> s.plans().stream())
                    .filter(p -> p.id().equals(ref.plan()))
                    .findFirst();
            if (next.isEmpty()) {
                return new Walk(reused, NoPlanReason.REUSE_MISSING);
            }
            reused.add(ref);
            body = next.get().body();
        }
        return new Walk(reused, null);
    }

    /**
     * Where a model walk ends.
     *
     * @param reused the plans reused, in order
     * @param reason why it ends without stops, or {@code null} if it reaches stops
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Walk(@NotNull List<PlanRef> reused, @org.jetbrains.annotations.Nullable NoPlanReason reason) {
    }
}
