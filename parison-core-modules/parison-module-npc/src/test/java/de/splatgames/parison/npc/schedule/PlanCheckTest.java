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
import de.splatgames.parison.module.api.check.Place;
import de.splatgames.parison.module.api.check.Problem;
import de.splatgames.parison.module.api.check.Severity;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.testing.Seeds;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.appearance.Appearance;
import de.splatgames.parison.npc.api.appearance.Look;
import de.splatgames.parison.npc.api.cast.Activity;
import de.splatgames.parison.npc.api.cast.CastContent;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.character.CharacterValues;
import de.splatgames.parison.npc.api.reference.ActivityRef;
import de.splatgames.parison.npc.api.reference.CharacterRef;
import de.splatgames.parison.npc.api.reference.PlanRef;
import de.splatgames.parison.npc.api.reference.RigRef;
import de.splatgames.parison.npc.api.rig.Animation;
import de.splatgames.parison.npc.api.rig.Direction;
import de.splatgames.parison.npc.api.rig.Foot;
import de.splatgames.parison.npc.api.rig.RigContent;
import de.splatgames.parison.npc.api.schedule.NoPlanOutcome;
import de.splatgames.parison.npc.api.schedule.Plan;
import de.splatgames.parison.npc.api.schedule.PlanBody;
import de.splatgames.parison.npc.api.schedule.PlanSet;
import de.splatgames.parison.npc.api.schedule.Schedule;
import de.splatgames.parison.npc.api.schedule.Stop;
import de.splatgames.parison.npc.api.schedule.StopTime;
import de.splatgames.parison.npc.api.schedule.day.PlanChoice;
import de.splatgames.parison.npc.check.CheckDay;
import de.splatgames.parison.npc.check.CheckDays;
import de.splatgames.parison.npc.check.PlanCheck;
import de.splatgames.parison.world.api.World;
import de.splatgames.parison.world.api.condition.Condition;
import de.splatgames.parison.world.api.condition.Terms;
import de.splatgames.parison.world.api.declaration.FlagRef;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Checks the checks of schedules as written: each finding is reported exactly once, at the place it is about.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PlanCheckTest {

    /**
     * A street with a home, a bench and a stage.
     */
    private static final GridMaps.Grid STREET = new GridMaps.Grid(id(0x100), 8, 1, Set.of(), Set.of(),
            Map.of("home", new CellPoint(0, 0), "bench", new CellPoint(4, 0), "stage", new CellPoint(7, 0)));

    /**
     * The maps.
     */
    private static final GridMaps MAPS = new GridMaps(List.of(STREET), List.of());

    /**
     * A world of two seasons of two days each over three weekdays: a calendar turn of twelve days.
     */
    private static final World WORLD = ScheduleFixtures.world(0,
            ScheduleFixtures.ordered(Map.entry("summer", 2), Map.entry("winter", 2)),
            ScheduleFixtures.ordered(Map.entry(id(0xF1), false)));

    /**
     * Returns the seeds.
     *
     * @return the seeds of this run
     */
    @NotNull
    static LongStream seeds() {
        return Seeds.of(20, LongStream.range(1, 301).toArray());
    }

    /**
     * Every stop earlier than the stop before it is reported once, at the stop, and no other stop is.
     *
     * @param seed the seed
     */
    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    @DisplayName("every stop out of time order is reported once at its place")
    void timeOrder(final long seed) {
        final Random random = new Random(seed);
        final String character = id(0x200);
        final List<Place> expected = new ArrayList<>();
        final List<Plan> plans = new ArrayList<>();
        final String set = id(0x201);
        final DocumentPath setPath = DocumentPath.ROOT.property("values").property("schedule")
                .property("planSets").element(set);
        long next = 0x300;
        for (int plan = 1 + random.nextInt(3); plan > 0; plan--) {
            final String planId = id(next++);
            final List<Stop> stops = new ArrayList<>();
            int previous = -1;
            for (int stop = random.nextInt(6); stop > 0; stop--) {
                final String stopId = id(next++);
                final int minute = random.nextInt(4) * 300;
                if (previous >= 0 && minute < previous) {
                    expected.add(Place.of(DocumentRef.of(character), setPath.property("plans").element(planId)
                            .property("body").property("stops").element(stopId)));
                }
                previous = minute;
                stops.add(new Stop(stopId, STREET.at("bench"), random.nextBoolean() ? new StopTime.LeaveAt(minute)
                        : new StopTime.ArriveBy(minute), Optional.empty(), Optional.empty()));
            }
            plans.add(new Plan(planId, "Plan", Condition.ALWAYS, new PlanBody.Stops(stops)));
        }
        final ProjectDocuments documents = ProjectDocuments.of(List.of(ScheduleFixtures.character(character,
                ScheduleFixtures.content("walker", Optional.empty(), Optional.empty(), Optional.of(new Schedule(
                        List.of(new PlanSet(set, "Always", Condition.ALWAYS, plans, NoPlanOutcome.STAY_HOME)))),
                        Optional.empty()))));
        assertThat(places(PlanCheck.problems(documents, WORLD, MAPS), PlanCheck.TIME_ORDER))
                .containsExactlyElementsOf(expected);
    }

    /**
     * A plan set behind one that always applies and a plan behind one that always applies never apply and are
     * reported once each; a plan set that asks about a flag, and everything after it, is left undecided; and the
     * simulation agrees that the dead ones are never chosen.
     */
    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    @DisplayName("plan sets and plans that never apply are reported once, where it can be decided")
    void deadPlans() {
        final String character = id(0x200);
        final Plan always = new Plan(id(0x210), "Everyday", Condition.ALWAYS, new PlanBody.Stops(List.of()));
        final Plan monday = new Plan(id(0x211), "Monday", Terms.weekdays("mon"), new PlanBody.Stops(List.of()));
        final Plan summerOnly = new Plan(id(0x212), "Summer", Terms.periods("summer"), new PlanBody.Stops(List.of()));
        final PlanSet summer = new PlanSet(id(0x201), "Summer", Terms.periods("summer"), List.of(summerOnly),
                NoPlanOutcome.STAY_HOME);
        final PlanSet base = new PlanSet(id(0x202), "Base", Condition.ALWAYS, List.of(always, monday),
                NoPlanOutcome.STAY_HOME);
        final PlanSet winter = new PlanSet(id(0x203), "Winter", Terms.periods("winter"), List.of(),
                NoPlanOutcome.STAY_HOME);
        final PlanSet festival = new PlanSet(id(0x204), "Festival", Terms.flag(new FlagRef(DocumentRef.of(id(0xF0)),
                id(0xF1))), List.of(), NoPlanOutcome.STAY_HOME);
        final PlanSet after = new PlanSet(id(0x205), "After", Terms.periods("winter"), List.of(),
                NoPlanOutcome.STAY_HOME);
        final ProjectDocuments documents = ProjectDocuments.of(List.of(ScheduleFixtures.character(character,
                ScheduleFixtures.content("mira", Optional.empty(), Optional.empty(), Optional.of(new Schedule(
                        List.of(summer, base, winter, festival, after))), Optional.empty()))));
        final List<Problem> problems = PlanCheck.problems(documents, WORLD, MAPS);
        final DocumentPath sets = DocumentPath.ROOT.property("values").property("schedule").property("planSets");
        assertThat(places(problems, PlanCheck.SET_DEAD)).containsExactly(
                Place.of(DocumentRef.of(character), sets.element(winter.id())));
        assertThat(places(problems, PlanCheck.PLAN_DEAD)).containsExactly(
                Place.of(DocumentRef.of(character), sets.element(base.id()).property("plans").element(monday.id())));
        assertThat(problems).allSatisfy(problem -> assertThat(problem.text()).contains("'mira'"));
        final ScheduleService schedules = ScheduleService.of(documents, WORLD, MAPS);
        for (final CheckDay day : CheckDays.of(WORLD)) {
            final PlanChoice choice = schedules.day(CharacterRef.of(character), day.day(), day.assumptions())
                    .orElseThrow().choice();
            assertThat(choice).isInstanceOf(PlanChoice.Planned.class);
            assertThat(((PlanChoice.Planned) choice).planSet()).isNotEqualTo(winter.id());
            assertThat(((PlanChoice.Planned) choice).plan()).isNotEqualTo(monday.id());
        }
    }

    /**
     * A stop whose activity has no animation in the rig of the character's look is reported once, at the stop; a
     * stop whose animation is there, and the same stop again in another plan, are not.
     */
    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    @DisplayName("an activity without an animation in the rig is reported once at its stop")
    void animationMissing() {
        final String rig = id(0x400);
        final String cast = id(0x401);
        final RigContent rigContent = new RigContent(16, 16, 4, new Foot(0, 12, 16, 4),
                List.of(new Direction("down", "Down")), List.of(new Animation("sit", "Sit", 0, 1, List.of(100),
                List.of("down"), true)), List.of(), List.of(), List.of(), List.of(), List.of());
        final CastContent castContent = new CastContent(List.of(), List.of(new Activity(id(0x410), "sit", "Sit"),
                new Activity(id(0x411), "dance", "Dance")), List.of());
        final Stop sitting = new Stop(id(0x420), STREET.at("bench"), new StopTime.LeaveAt(480), Optional.empty(),
                Optional.of(new ActivityRef(DocumentRef.of(cast), id(0x410))));
        final Stop dancing = new Stop(id(0x421), STREET.at("stage"), new StopTime.LeaveAt(600), Optional.empty(),
                Optional.of(new ActivityRef(DocumentRef.of(cast), id(0x411))));
        final String character = id(0x200);
        final PlanSet set = new PlanSet(id(0x430), "Always", Condition.ALWAYS, List.of(
                new Plan(id(0x431), "Out", Condition.ALWAYS, new PlanBody.Stops(List.of(sitting, dancing))),
                new Plan(id(0x432), "Again", Condition.ALWAYS, new PlanBody.Reuse(
                        new PlanRef(DocumentRef.of(character), id(0x431))))),
                NoPlanOutcome.STAY_HOME);
        final CharacterValues values = new CharacterValues(Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.of(new Appearance(new Look.Sheet(RigRef.of(rig), AssetRef.of(
                UUID.fromString("a0000000-0000-4000-8000-000000000001"))), List.of())), Optional.empty(),
                Optional.of(new Schedule(List.of(set))), Optional.empty(), Optional.empty(), Optional.empty());
        final ProjectDocuments documents = ProjectDocuments.of(List.of(
                new ProjectDocument<>(NpcApi.RIG, rig, "Townsfolk", rigContent),
                new ProjectDocument<>(NpcApi.CAST, cast, "Cast", castContent),
                ScheduleFixtures.character(character, new CharacterContent("dancer", List.of(), Optional.empty(),
                        values, List.of(), Map.of(), OptionalInt.empty()))));
        final List<Problem> problems = PlanCheck.problems(documents, WORLD, MAPS);
        assertThat(places(problems, PlanCheck.ANIMATION_MISSING)).containsExactly(Place.of(
                DocumentRef.of(character), DocumentPath.ROOT.property("values").property("schedule")
                        .property("planSets").element(set.id()).property("plans").element(id(0x431))
                        .property("body").property("stops").element(dancing.id())));
        assertThat(problems).filteredOn(problem -> problem.code().equals(PlanCheck.ANIMATION_MISSING))
                .singleElement().satisfies(problem -> {
                    assertThat(problem.text()).contains("'Townsfolk'").contains("'dance'");
                    assertThat(problem.text(ref -> ref.id().equals(character))).hasValueSatisfying(blind ->
                            assertThat(blind).as("the rig and the map are named only to who may read them")
                                    .doesNotContain("'Townsfolk'").doesNotContain("'map ")
                                    .contains("a rig you cannot see"));
                });
    }

    /**
     * An archetype more characters are made from than its limit allows is reported once, as an error at its
     * limit; one within its limit is not.
     */
    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    @DisplayName("an archetype over its instance limit is reported once at the limit")
    void limitExceeded() {
        final String guard = id(0x500);
        final String baker = id(0x501);
        final List<ProjectDocument<?>> list = new ArrayList<>();
        list.add(ScheduleFixtures.archetype(guard, limited("guard", 1)));
        list.add(ScheduleFixtures.archetype(baker, limited("baker", 2)));
        for (int index = 0; index < 2; index++) {
            list.add(ScheduleFixtures.character(id(0x510 + index), ScheduleFixtures.content("guard_" + index,
                    Optional.of(guard), Optional.empty(), Optional.empty(), Optional.empty())));
            list.add(ScheduleFixtures.character(id(0x520 + index), ScheduleFixtures.content("baker_" + index,
                    Optional.of(baker), Optional.empty(), Optional.empty(), Optional.empty())));
        }
        final List<Problem> problems = PlanCheck.problems(ProjectDocuments.of(list), WORLD, MAPS);
        assertThat(places(problems, PlanCheck.LIMIT_EXCEEDED)).containsExactly(
                Place.of(DocumentRef.of(guard), DocumentPath.ROOT.property("instanceLimit")));
        assertThat(problems).filteredOn(problem -> problem.code().equals(PlanCheck.LIMIT_EXCEEDED))
                .singleElement().satisfies(problem -> {
                    assertThat(problem.severity()).isEqualTo(Severity.ERROR);
                    assertThat(problem.message()).startsWith("2 characters").contains("at most 1");
                });
    }

    /**
     * Returns an archetype with an instance limit.
     *
     * @param key   its key
     * @param limit how many characters may be made from it
     * @return the content
     */
    @NotNull
    private static CharacterContent limited(@NotNull final String key, final int limit) {
        final CharacterContent content = ScheduleFixtures.content(key, Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty());
        return new CharacterContent(content.key(), content.formerKeys(), content.inherits(), content.values(),
                content.aspects(), content.fields(), OptionalInt.of(limit));
    }

    /**
     * Returns the places of the problems with a code, in the order reported.
     *
     * @param problems the problems
     * @param code     the code
     * @return the places
     */
    @NotNull
    private static List<Place> places(@NotNull final List<Problem> problems, @NotNull final String code) {
        return problems.stream().filter(problem -> problem.code().equals(code)).map(Problem::place).toList();
    }
}
