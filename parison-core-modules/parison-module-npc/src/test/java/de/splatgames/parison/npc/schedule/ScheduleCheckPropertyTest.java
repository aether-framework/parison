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

import de.splatgames.parison.map.api.LocationRef;
import de.splatgames.parison.map.api.VariantValues;
import de.splatgames.parison.map.api.geometry.CellPoint;
import de.splatgames.parison.module.api.check.Place;
import de.splatgames.parison.module.api.check.Problem;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.testing.Seeds;
import de.splatgames.parison.npc.api.character.Home;
import de.splatgames.parison.npc.api.reference.CharacterRef;
import de.splatgames.parison.npc.api.reference.PlanRef;
import de.splatgames.parison.npc.api.schedule.NoPlanOutcome;
import de.splatgames.parison.npc.api.schedule.Plan;
import de.splatgames.parison.npc.api.schedule.PlanBody;
import de.splatgames.parison.npc.api.schedule.PlanSet;
import de.splatgames.parison.npc.api.schedule.Schedule;
import de.splatgames.parison.npc.api.schedule.Stop;
import de.splatgames.parison.npc.api.schedule.StopTime;
import de.splatgames.parison.npc.api.schedule.day.Miss;
import de.splatgames.parison.npc.api.schedule.day.MissReason;
import de.splatgames.parison.npc.api.schedule.day.PlanChoice;
import de.splatgames.parison.npc.api.schedule.day.ScheduleDay;
import de.splatgames.parison.npc.api.schedule.day.Span;
import de.splatgames.parison.npc.check.CheckDay;
import de.splatgames.parison.npc.check.CheckDays;
import de.splatgames.parison.npc.check.ScheduleCheck;
import de.splatgames.parison.npc.check.ScheduleFinding;
import de.splatgames.parison.npc.check.ScheduleFindings;
import de.splatgames.parison.npc.schedule.explain.ExplainStep;
import de.splatgames.parison.npc.schedule.explain.ScheduleExplainer;
import de.splatgames.parison.world.api.World;
import de.splatgames.parison.world.api.calendar.Calendar;
import de.splatgames.parison.world.api.calendar.DayWindow;
import de.splatgames.parison.world.api.calendar.Period;
import de.splatgames.parison.world.api.calendar.PeriodKind;
import de.splatgames.parison.world.api.calendar.Weekday;
import de.splatgames.parison.world.api.condition.Condition;
import de.splatgames.parison.world.api.condition.Terms;
import de.splatgames.parison.world.api.condition.Truth;
import de.splatgames.parison.world.api.declaration.FlagDeclaration;
import de.splatgames.parison.world.api.declaration.FlagRef;
import de.splatgames.parison.world.api.settings.VariantBinding;
import de.splatgames.parison.world.api.settings.VariantSource;
import de.splatgames.parison.world.api.settings.WorldSettings;
import de.splatgames.parison.world.service.WorldService;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Checks the schedule checks and the explanation against the simulated days of random projects: what the checks
 * report is exactly what the simulation shows, per variant value, each once and at its place.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScheduleCheckPropertyTest {

    /**
     * The seasons of the random worlds.
     */
    private static final List<String> SEASONS = List.of("spring", "summer", "autumn", GridMaps.WINTER);

    /**
     * The flag of the random worlds.
     */
    private static final String FLAG = id(0xF1);

    /**
     * The world document the flag is declared in.
     */
    private static final DocumentRef WORLD = DocumentRef.of(id(0xF0));

    /**
     * The variant dimension bound to the flag, when the world binds one.
     */
    private static final String MOOD = "mood";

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
     * Every finding is what the simulated days show, and nothing the days show is missing: the same characters,
     * problems, subjects, variant values and days, gathered on its own from each day; each finding becomes exactly
     * one problem with its code and the place of its stop, plan set or plan.
     *
     * @param seed the seed
     */
    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    @DisplayName("the schedule checks report exactly what the simulated days show, once each, at their place")
    void findingsMatchTheSimulation(final long seed) {
        final Random random = new Random(seed);
        final Project project = randomProject(random);
        final ScheduleService schedules = ScheduleService.of(project.documents(), project.world(), project.maps());
        final List<CheckDay> days = CheckDays.of(project.world());
        assertThat(days).as("days checked").isNotEmpty();
        if (project.bound()) {
            assertThat(days.stream().map(CheckDay::assumptions).distinct().count())
                    .as("both values of a flag-bound dimension are checked").isEqualTo(2);
        }
        final Map<String, Expected> expected = new LinkedHashMap<>();
        for (final CheckDay checked : days) {
            for (final String character : project.characters()) {
                final ScheduleDay day = schedules.day(CharacterRef.of(character), checked.day(),
                        checked.assumptions()).orElseThrow();
                expect(day, checked, project.scheduled().contains(character), expected);
            }
        }
        final List<ScheduleFinding> findings = ScheduleFindings.of(schedules, days,
                ScheduleFindings.scheduled(project.documents()));
        final Map<String, Expected> found = new LinkedHashMap<>();
        for (final ScheduleFinding finding : findings) {
            final String key = key(finding.character(), finding.kind().code(), finding.subject().orElse(null));
            assertThat(found).as("a finding is reported once: " + key).doesNotContainKey(key);
            found.put(key, new Expected(new LinkedHashSet<>(finding.values()), new ArrayList<>(finding.days()),
                    finding.late()));
        }
        assertThat(found).as("findings against the simulated days, seed " + seed).isEqualTo(expected);
        final List<Problem> problems = ScheduleCheck.problems(project.documents(), project.world(), project.maps());
        assertThat(problems).as("one problem per finding").hasSize(findings.size());
        for (int index = 0; index < findings.size(); index++) {
            final ScheduleFinding finding = findings.get(index);
            final Problem problem = problems.get(index);
            assertThat(problem.code()).isEqualTo(finding.kind().code());
            assertThat(problem.place()).as("the place of " + finding).isEqualTo(project.place(finding));
            assertThat(problem.text()).as("the message names the character").contains(
                    "'" + project.names().get(finding.character()) + "'");
            final String blind = problem.text(ref -> ref.equals(problem.place().document())).orElseThrow();
            for (final Map.Entry<String, String> named : project.names().entrySet()) {
                assertThat(problem.message()).as("the stored message names no character itself")
                        .doesNotContain("'" + named.getValue() + "'");
                if (!named.getKey().equals(problem.place().document().id())) {
                    assertThat(blind).as("a reader of the problem's document alone never reads another's name")
                            .doesNotContain("'" + named.getValue() + "'");
                }
            }
            assertThat(blind).as("nor the name of a map").doesNotContain("'map ");
        }
        explanationsAgree(random, project, schedules, days);
    }

    /**
     * Checks that an explanation speaks of a character as a person and uses no word of the data model.
     *
     * @param step the explanation
     */
    private static void wordsForPeople(@NotNull final ExplainStep step) {
        for (final String text : List.of(step.text().en(), step.text().de(), step.text().ja())) {
            assertThat(text).as("no jargon and no 'it' for a person").doesNotContain("base variant", "Grundvariante",
                    "基本バリアント", "so it stays", "so it is away");
        }
        step.parts().forEach(ScheduleCheckPropertyTest::wordsForPeople);
    }

    /**
     * A character whose only stop lies on a map no way leads to stays at home the whole day: the explanation says it
     * lasts all day instead of "from 05:00 until 05:00", and the character carries a problem that names the day at
     * home, next to the one about the stop.
     */
    @Test
    @DisplayName("no stop reachable: the day at home reads as all day and is a problem of the character")
    void strandedDayIsAProblem() {
        final GridMaps.Grid house = new GridMaps.Grid(id(0x100), 3, 3, Set.of(), Set.of(),
                Map.of("bed", new CellPoint(1, 1)));
        final GridMaps.Grid village = new GridMaps.Grid(id(0x101), 3, 3, Set.of(), Set.of(),
                Map.of("stall", new CellPoint(1, 1)));
        final GridMaps maps = new GridMaps(List.of(house, village), List.of());
        final World world = ScheduleFixtures.world(300, ScheduleFixtures.ordered(Map.entry("spring", 2)),
                ScheduleFixtures.ordered());
        final String mira = id(0x10000);
        final String plan = id(0x10002);
        final Schedule schedule = new Schedule(List.of(new PlanSet(id(0x10001), "Usual", Condition.ALWAYS,
                List.of(new Plan(plan, "Market day", Condition.ALWAYS, new PlanBody.Stops(List.of(new Stop(
                        id(0x10003), village.at("stall"), new StopTime.ArriveBy(540), Optional.empty(),
                        Optional.empty()))))), NoPlanOutcome.STAY_HOME)));
        final ProjectDocuments documents = ProjectDocuments.of(List.of(ScheduleFixtures.character(mira,
                ScheduleFixtures.content("mira", Optional.empty(), Optional.of(List.of(new Home(id(0x10004),
                        Condition.ALWAYS, house.at("bed")))), Optional.of(schedule), Optional.empty()))));

        final List<Problem> problems = ScheduleCheck.problems(documents, world, maps);
        assertThat(problems).extracting(Problem::code)
                .containsExactlyInAnyOrder("schedule-stop-unreachable", "schedule-stops-all-missed");
        final Problem stranded = problems.stream().filter(problem -> problem.code()
                .equals("schedule-stops-all-missed")).findFirst().orElseThrow();
        assertThat(stranded.place()).isEqualTo(Place.of(DocumentRef.of(mira), DocumentPath.ROOT.property("values")
                .property("schedule").property("planSets").element(id(0x10001)).property("plans").element(plan)));
        assertThat(stranded.text()).contains("'mira'", "all day", "'Market day'");

        final CheckDay first = CheckDays.of(world).getFirst();
        final ExplainStep day = ScheduleExplainer.of(documents, world, maps).explain(mira, first.day(),
                first.assumptions()).orElseThrow();
        final ExplainStep visit = day.parts().stream().filter(part -> part.kind() == ExplainStep.Kind.VISIT)
                .findFirst().orElseThrow();
        assertThat(visit.text().en()).contains("all day").doesNotContain("05:00 until 05:00.");
        assertThat(visit.text().de()).containsIgnoringCase("den ganzen Tag").doesNotContain("05:00 bis 05:00.");
        assertThat(visit.text().ja()).contains("一日中");
    }

    /**
     * A stop and a home whose places were deleted are problems that open where they are written, so a schedule never
     * loses a stop unnoticed.
     */
    @Test
    @DisplayName("a stop and a home whose places are gone are problems of their own")
    void lostPlacesAreProblems() {
        final GridMaps.Grid village = new GridMaps.Grid(id(0x100), 3, 3, Set.of(), Set.of(),
                Map.of("stall", new CellPoint(1, 1), "well", new CellPoint(2, 2), "gone", new CellPoint(0, 0)));
        final GridMaps maps = new GridMaps(List.of(new GridMaps.Grid(id(0x100), 3, 3, Set.of(), Set.of(),
                Map.of("stall", new CellPoint(1, 1), "well", new CellPoint(2, 2)))), List.of());
        final World world = ScheduleFixtures.world(300, ScheduleFixtures.ordered(Map.entry("spring", 2)),
                ScheduleFixtures.ordered());
        final String mira = id(0x10000);
        final Schedule schedule = new Schedule(List.of(new PlanSet(id(0x10001), "Usual", Condition.ALWAYS,
                List.of(new Plan(id(0x10002), "Market day", Condition.ALWAYS, new PlanBody.Stops(List.of(
                        new Stop(id(0x10003), village.at("stall"), new StopTime.ArriveBy(540), Optional.empty(),
                                Optional.empty()),
                        new Stop(id(0x10005), village.at("gone"), new StopTime.ArriveBy(720), Optional.empty(),
                                Optional.empty()))))), NoPlanOutcome.STAY_HOME)));
        final ProjectDocuments documents = ProjectDocuments.of(List.of(ScheduleFixtures.character(mira,
                ScheduleFixtures.content("mira", Optional.empty(), Optional.of(List.of(new Home(id(0x10004),
                        Condition.ALWAYS, village.at("gone")))), Optional.of(schedule), Optional.empty()))));

        final List<Problem> problems = ScheduleCheck.problems(documents, world, maps);

        assertThat(problems).extracting(Problem::code)
                .containsExactlyInAnyOrder("schedule-place-missing", "schedule-place-missing");
        assertThat(problems).extracting(Problem::place).containsExactlyInAnyOrder(
                Place.of(DocumentRef.of(mira), DocumentPath.ROOT.property("values").property("homes")),
                Place.of(DocumentRef.of(mira), DocumentPath.ROOT.property("values").property("schedule")
                        .property("planSets").element(id(0x10001)).property("plans").element(id(0x10002))
                        .property("body").property("stops").element(id(0x10005))));
        assertThat(problems).extracting(Problem::text).allSatisfy(text -> assertThat(text).contains("'mira'",
                "no longer exists"));
    }

    /**
     * A stop and a home whose objects still exist but are no longer places, such as an object whose name was cleared,
     * are told apart from places that are gone, in words that say how to put it right.
     */
    @Test
    @DisplayName("a stop and a home at objects that are no longer places say so and never that they are gone")
    void objectsThatAreNoPlacesAreProblemsOfTheirOwn() {
        final GridMaps.Grid village = new GridMaps.Grid(id(0x100), 3, 3, Set.of(), Set.of(),
                Map.of("stall", new CellPoint(1, 1), "plain_bench", new CellPoint(2, 2)));
        final GridMaps maps = new GridMaps(List.of(village), List.of());
        final World world = ScheduleFixtures.world(300, ScheduleFixtures.ordered(Map.entry("spring", 2)),
                ScheduleFixtures.ordered());
        final String mira = id(0x10000);
        final Schedule schedule = new Schedule(List.of(new PlanSet(id(0x10001), "Usual", Condition.ALWAYS,
                List.of(new Plan(id(0x10002), "Market day", Condition.ALWAYS, new PlanBody.Stops(List.of(
                        new Stop(id(0x10003), village.at("stall"), new StopTime.ArriveBy(540), Optional.empty(),
                                Optional.empty()),
                        new Stop(id(0x10005), village.at("plain_bench"), new StopTime.ArriveBy(720),
                                Optional.empty(), Optional.empty()))))), NoPlanOutcome.STAY_HOME)));
        final ProjectDocuments documents = ProjectDocuments.of(List.of(ScheduleFixtures.character(mira,
                ScheduleFixtures.content("mira", Optional.empty(), Optional.of(List.of(new Home(id(0x10004),
                        Condition.ALWAYS, village.at("plain_bench")))), Optional.of(schedule), Optional.empty()))));

        final List<Problem> problems = ScheduleCheck.problems(documents, world, maps);

        assertThat(problems).extracting(Problem::code)
                .containsExactly("schedule-place-unusable", "schedule-place-unusable");
        assertThat(problems).extracting(Problem::place).containsExactlyInAnyOrder(
                Place.of(DocumentRef.of(mira), DocumentPath.ROOT.property("values").property("homes")),
                Place.of(DocumentRef.of(mira), DocumentPath.ROOT.property("values").property("schedule")
                        .property("planSets").element(id(0x10001)).property("plans").element(id(0x10002))
                        .property("body").property("stops").element(id(0x10005))));
        assertThat(problems).extracting(Problem::text).allSatisfy(text -> assertThat(text).contains("'mira'",
                "no longer a place", "a name on the map").doesNotContain("no longer exists"));
        assertThat(problems).extracting(Problem::text).anySatisfy(text -> assertThat(text).contains("cell 2,2"));
    }

    /**
     * Checks that a stay over the whole day reads as the whole day in every language, and that no stay or walk
     * reads as ending at the time it starts.
     *
     * @param step the explanation of the day
     * @param day  the simulated day
     */
    private static void wholeDaysRead(@NotNull final ExplainStep step, @NotNull final ScheduleDay day) {
        final List<ExplainStep> visits = step.parts().stream().filter(part -> part.kind() == ExplainStep.Kind.VISIT)
                .toList();
        final List<Span.Visit> spans = day.spans().stream().filter(Span.Visit.class::isInstance)
                .map(Span.Visit.class::cast).toList();
        assertThat(visits).hasSameSizeAs(spans);
        for (int index = 0; index < spans.size(); index++) {
            final Span.Visit span = spans.get(index);
            final ExplainStep visit = visits.get(index);
            if (span.until() - span.from() >= DayWindow.MINUTES_PER_DAY) {
                assertThat(visit.text().en()).as("a whole day reads as one").contains("all day");
                assertThat(visit.text().de()).containsIgnoringCase("den ganzen Tag");
                assertThat(visit.text().ja()).contains("一日中");
            }
        }
        for (final ExplainStep part : step.parts()) {
            assertThat(part.text().en()).as("nothing ends at the time it starts: " + part.text().en())
                    .doesNotContainPattern("from (\\d\\d:\\d\\d) until \\1\\.");
        }
    }

    /**
     * Checks that the explanation of random days names the plan set and plan the simulation chose, and that every
     * plan set weighed before it did not hold.
     *
     * @param random    the random source
     * @param project   the project
     * @param schedules the simulation
     * @param days      the checked days
     */
    private static void explanationsAgree(@NotNull final Random random, @NotNull final Project project,
                                          @NotNull final ScheduleService schedules,
                                          @NotNull final List<CheckDay> days) {
        final ScheduleExplainer explainer = ScheduleExplainer.of(project.documents(), project.world(),
                project.maps());
        for (int round = 0; round < 4; round++) {
            final CheckDay checked = days.get(random.nextInt(days.size()));
            final String character = project.characters().get(random.nextInt(project.characters().size()));
            final ScheduleDay day = schedules.day(CharacterRef.of(character), checked.day(), checked.assumptions())
                    .orElseThrow();
            final ExplainStep step = explainer.explain(character, checked.day(), checked.assumptions())
                    .orElseThrow();
            assertThat(step.kind()).isEqualTo(ExplainStep.Kind.DAY);
            assertThat(step.text().en()).as("days count from one, as the world clock shows them")
                    .contains(" on day " + (checked.day() + 1) + " (");
            assertThat(step.text().de()).contains(" an Tag " + (checked.day() + 1) + " (");
            wordsForPeople(step);
            wholeDaysRead(step, day);
            final List<ExplainStep> sets = step.parts().stream()
                    .filter(part -> part.kind() == ExplainStep.Kind.PLAN_SET).toList();
            final boolean planned = day.choice() instanceof PlanChoice.Planned;
            final boolean chosenSet = day.choice() instanceof final PlanChoice.NoPlan none
                    ? none.planSet().isPresent() : planned;
            for (int index = 0; index < sets.size(); index++) {
                final boolean last = index == sets.size() - 1;
                final Truth truth = sets.get(index).truth().orElseThrow();
                if (last && chosenSet) {
                    assertThat(truth).as("the chosen plan set holds").isEqualTo(Truth.TRUE);
                } else {
                    assertThat(truth).as("a plan set weighed before the chosen one does not hold")
                            .isNotEqualTo(Truth.TRUE);
                }
            }
            assertThat(step.parts().stream().filter(part -> part.kind() == ExplainStep.Kind.OUTCOME).count())
                    .isEqualTo(1);
            assertThat(step.parts().stream().filter(part -> part.kind() == ExplainStep.Kind.MISS).count())
                    .as("one step per miss").isEqualTo(day.misses().size());
            assertThat(step.parts().stream().filter(part -> part.kind() == ExplainStep.Kind.VISIT
                    || part.kind() == ExplainStep.Kind.WALK).count()).as("one step per span")
                    .isEqualTo(day.spans().size());
        }
    }

    /**
     * Gathers what one simulated day shows, written on its own from the day's misses, walks and choice.
     *
     * @param day       the day
     * @param checked   the checked day
     * @param scheduled whether the character has plan sets
     * @param expected  the gathering
     */
    private static void expect(@NotNull final ScheduleDay day, @NotNull final CheckDay checked,
                               final boolean scheduled, @NotNull final Map<String, Expected> expected) {
        final String character = day.character().character().id();
        if (day.choice() instanceof final PlanChoice.NoPlan none) {
            switch (none.reason()) {
                case REUSE_CYCLE, REUSE_MISSING -> add(expected, key(character, "schedule-reuse-broken",
                        none.plan().orElseThrow()), day, checked, 0);
                case NO_PLAN_SET, NO_PLAN -> {
                    if (scheduled) {
                        add(expected, key(character, "schedule-no-plan", none.planSet().orElse(null)), day, checked,
                                0);
                    }
                }
            }
        }
        for (final Miss miss : day.misses()) {
            final String code = switch (miss.reason()) {
                case UNREACHABLE -> "schedule-stop-unreachable";
                case TOO_FAR -> "schedule-stop-too-far";
                case NO_HOME -> "schedule-no-home";
                case PLACE_MISSING, NOT_A_PLACE -> miss.stop().isEmpty() && day.misses().stream()
                        .anyMatch(other -> other.reason() == MissReason.NO_HOME) ? null
                        : miss.reason() == MissReason.NOT_A_PLACE ? "schedule-place-unusable"
                        : "schedule-place-missing";
            };
            if (code != null) {
                add(expected, key(character, code, code.equals("schedule-no-home") ? null
                        : miss.stop().orElse(null)), day, checked, 0);
            }
        }
        for (final Span span : day.spans()) {
            if (span instanceof final Span.Walk walk && walk.late() > 0) {
                add(expected, key(character, "schedule-walk-overlap", walk.stop()), day, checked, walk.late());
            }
        }
        final boolean wayMissed = day.misses().stream().anyMatch(miss -> miss.reason() == MissReason.UNREACHABLE
                || miss.reason() == MissReason.TOO_FAR);
        if (day.choice() instanceof final PlanChoice.Planned planned && wayMissed && day.spans().size() == 1
                && day.spans().getFirst() instanceof final Span.Visit visit
                && visit.until() - visit.from() >= DayWindow.MINUTES_PER_DAY) {
            add(expected, key(character, "schedule-stops-all-missed", planned.plan()), day, checked, 0);
        }
    }

    /**
     * Adds a day to a gathered finding.
     *
     * @param expected the gathering
     * @param key      the finding's key
     * @param day      the simulated day
     * @param checked  the checked day
     * @param late     by how many minutes late, or 0
     */
    private static void add(@NotNull final Map<String, Expected> expected, @NotNull final String key,
                            @NotNull final ScheduleDay day, @NotNull final CheckDay checked, final int late) {
        final Expected entry = expected.computeIfAbsent(key, ignored -> new Expected(new LinkedHashSet<>(),
                new ArrayList<>(), 0));
        entry.values().add(day.values());
        if (!entry.days().contains(checked)) {
            entry.days().add(checked);
        }
        expected.put(key, new Expected(entry.values(), entry.days(), Math.max(entry.late(), late)));
    }

    /**
     * Returns the key of a finding.
     *
     * @param character the character
     * @param code      the problem code
     * @param subject   the subject, or {@code null}
     * @return the key
     */
    @NotNull
    private static String key(@NotNull final String character, @NotNull final String code,
                              @Nullable final String subject) {
        return character + "|" + code + "|" + subject;
    }

    /**
     * Returns a random project: a world with seasons, a flag that some worlds bind to a variant dimension, random
     * maps and up to three characters whose plans now and then reuse each other's plans or plans that are gone.
     *
     * @param random the random source
     * @return the project
     */
    @NotNull
    private static Project randomProject(@NotNull final Random random) {
        final int start = List.of(0, 300, 360, 720).get(random.nextInt(4));
        final List<Period> periods = new ArrayList<>();
        for (final String season : SEASONS) {
            periods.add(new Period(season, season, 1 + random.nextInt(3)));
        }
        final boolean bound = random.nextBoolean();
        final List<VariantBinding> bindings = new ArrayList<>();
        bindings.add(new VariantBinding(GridMaps.SEASON, VariantSource.PERIOD, Optional.empty()));
        if (bound) {
            bindings.add(new VariantBinding(MOOD, VariantSource.FLAG, Optional.of(FLAG)));
        }
        final World world = WorldService.of(new WorldSettings(new Calendar(new DayWindow(start,
                start + DayWindow.MINUTES_PER_DAY), ScheduleFixtures.WEEKDAYS.stream().map(key -> new Weekday(key,
                key)).toList(), PeriodKind.SEASONS, periods), List.of(new FlagDeclaration(FLAG, "festival", "",
                random.nextBoolean())), List.of(), bindings), Extensions.none());
        final GridMaps maps = randomMaps(random);
        final int count = 1 + random.nextInt(3);
        final List<String> characters = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            characters.add(id(0x10000L + index));
        }
        final List<ProjectDocument<?>> documents = new ArrayList<>();
        final List<PlanRef> plans = new ArrayList<>();
        final Map<String, Place> places = new HashMap<>();
        final Set<String> scheduled = new HashSet<>();
        final Map<String, String> names = new HashMap<>();
        for (int index = 0; index < count; index++) {
            final String character = characters.get(index);
            final long base = 0x1000L * (index + 1);
            long next = base;
            final List<Home> homes = new ArrayList<>();
            for (int home = random.nextInt(3); home > 0; home--) {
                homes.add(new Home(id(next++), randomCondition(random, 2), randomPlace(random, maps)));
            }
            final List<PlanSet> sets = new ArrayList<>();
            final DocumentPath schedule = DocumentPath.ROOT.property("values").property("schedule");
            for (int set = random.nextInt(3); set > 0; set--) {
                final String setId = id(next++);
                final DocumentPath setPath = schedule.property("planSets").element(setId);
                places.put(setId, Place.of(DocumentRef.of(character), setPath));
                final List<Plan> planList = new ArrayList<>();
                for (int plan = random.nextInt(4); plan > 0; plan--) {
                    final String planId = id(next++);
                    final DocumentPath planPath = setPath.property("plans").element(planId);
                    places.put(planId, Place.of(DocumentRef.of(character), planPath));
                    final PlanBody body;
                    if (random.nextInt(5) == 0) {
                        body = new PlanBody.Reuse(plans.isEmpty() || random.nextInt(3) == 0
                                ? new PlanRef(DocumentRef.of(random.nextBoolean() ? character : id(0x9999)),
                                random.nextBoolean() ? planId : id(0x9998))
                                : plans.get(random.nextInt(plans.size())));
                    } else {
                        final List<Stop> stops = new ArrayList<>();
                        for (int stop = random.nextInt(5); stop > 0; stop--) {
                            final String stopId = id(next++);
                            places.put(stopId, Place.of(DocumentRef.of(character), planPath.property("body")
                                    .property("stops").element(stopId)));
                            final int minute = Math.clamp(start - 60L + random.nextInt(1560), 0, 2879);
                            stops.add(new Stop(stopId, randomPlace(random, maps), random.nextBoolean()
                                    ? new StopTime.LeaveAt(minute) : new StopTime.ArriveBy(minute),
                                    Optional.empty(), Optional.empty()));
                        }
                        body = new PlanBody.Stops(stops);
                    }
                    planList.add(new Plan(planId, "Plan " + planId.substring(planId.length() - 4),
                            randomCondition(random, 2), body));
                    plans.add(new PlanRef(DocumentRef.of(character), planId));
                }
                sets.add(new PlanSet(setId, "Set " + setId.substring(setId.length() - 4), randomCondition(random, 2),
                        planList, random.nextBoolean() ? NoPlanOutcome.STAY_HOME : NoPlanOutcome.ABSENT));
            }
            if (!sets.isEmpty()) {
                scheduled.add(character);
            }
            final String key = "npc_" + index;
            names.put(character, key);
            documents.add(ScheduleFixtures.character(character, ScheduleFixtures.content(key, Optional.empty(),
                    homes.isEmpty() && random.nextBoolean() ? Optional.empty() : Optional.of(homes),
                    Optional.of(new Schedule(sets)), List.of(Optional.<Double>empty(), Optional.of(0.5),
                            Optional.of(2.0), Optional.of(9.0)).get(random.nextInt(4)))));
        }
        return new Project(world, maps, ProjectDocuments.of(documents), characters, scheduled, places, names, bound);
    }

    /**
     * Returns random maps: two or three grids with walls, gates closed in winter, four named spots and a few doors.
     *
     * @param random the random source
     * @return the maps
     */
    @NotNull
    private static GridMaps randomMaps(@NotNull final Random random) {
        final List<GridMaps.Grid> grids = new ArrayList<>();
        for (int index = 0; index < 2 + random.nextInt(2); index++) {
            final int width = 3 + random.nextInt(5);
            final int height = 3 + random.nextInt(5);
            final Set<CellPoint> walls = new HashSet<>();
            final Set<CellPoint> gates = new HashSet<>();
            for (int x = 0; x < width; x++) {
                for (int y = 0; y < height; y++) {
                    final int roll = random.nextInt(100);
                    if (roll < 20) {
                        walls.add(new CellPoint(x, y));
                    } else if (roll < 32) {
                        gates.add(new CellPoint(x, y));
                    }
                }
            }
            final Map<String, CellPoint> objects = new LinkedHashMap<>();
            for (int object = 0; object < 4; object++) {
                objects.put("spot_" + object, new CellPoint(random.nextInt(width), random.nextInt(height)));
            }
            objects.put("plain_0", new CellPoint(0, 0));
            grids.add(new GridMaps.Grid(id(0x100 + index), width, height, walls, gates, objects));
        }
        final List<GridMaps.Door> doors = new ArrayList<>();
        for (int index = random.nextInt(4); index > 0; index--) {
            final GridMaps.Grid from = grids.get(random.nextInt(grids.size()));
            final GridMaps.Grid to = grids.get(random.nextInt(grids.size()));
            doors.add(new GridMaps.Door(from.at("spot_" + random.nextInt(4)), to.at("spot_" + random.nextInt(4)),
                    random.nextBoolean(), random.nextInt(3) == 0
                    ? Optional.of(SEASONS.get(random.nextInt(SEASONS.size()))) : Optional.empty()));
        }
        return new GridMaps(grids, doors);
    }

    /**
     * Returns a random place: a spot of a map, now and then one that does not exist or is no place.
     *
     * @param random the random source
     * @param maps   the maps
     * @return the place
     */
    @NotNull
    private static LocationRef randomPlace(@NotNull final Random random, @NotNull final GridMaps maps) {
        final List<GridMaps.Grid> grids = new ArrayList<>(maps.grids().values());
        final GridMaps.Grid grid = grids.get(random.nextInt(grids.size()));
        return switch (random.nextInt(14)) {
            case 0 -> grid.at("nowhere");
            case 1 -> grid.at("plain_0");
            default -> grid.at("spot_" + random.nextInt(4));
        };
    }

    /**
     * Returns a random condition over seasons, weekdays and the flag.
     *
     * @param random the random source
     * @param depth  how deep it may nest
     * @return the condition
     */
    @NotNull
    private static Condition randomCondition(@NotNull final Random random, final int depth) {
        return switch (random.nextInt(depth > 0 ? 6 : 4)) {
            case 0 -> Condition.ALWAYS;
            case 1 -> Terms.periods(SEASONS.get(random.nextInt(SEASONS.size())));
            case 2 -> Terms.weekdays(ScheduleFixtures.WEEKDAYS.get(random.nextInt(3)));
            case 3 -> Terms.flag(new FlagRef(WORLD, FLAG));
            case 4 -> new Condition.Not(randomCondition(random, depth - 1));
            default -> new Condition.Any(List.of(randomCondition(random, depth - 1),
                    randomCondition(random, depth - 1)));
        };
    }

    /**
     * What the days show about one finding.
     *
     * @param values the distinct variant values
     * @param days   the days, in the order checked
     * @param late   the most minutes late
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Expected(@NotNull Set<VariantValues> values, @NotNull List<CheckDay> days, int late) {
    }

    /**
     * A random project.
     *
     * @param world      the world
     * @param maps       the maps
     * @param documents  the characters
     * @param characters the character ids
     * @param scheduled  the characters with plan sets
     * @param places     where each plan set, plan and stop is written
     * @param names      the characters' names by id
     * @param bound      whether the world binds a variant dimension to the flag
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Project(@NotNull World world, @NotNull GridMaps maps, @NotNull ProjectDocuments documents,
                           @NotNull List<String> characters, @NotNull Set<String> scheduled,
                           @NotNull Map<String, Place> places, @NotNull Map<String, String> names, boolean bound) {

        /**
         * Returns where a finding must open, written on its own: at its stop, plan set or plan, else at the
         * character's homes for a missing home or a home whose place is gone or no longer a place, and at its
         * schedule otherwise.
         *
         * <p>A place that is gone or no longer a place names its stop whenever a stop lost it; without a stop it is
         * always a home that lost its place, so the person has to fix the home and the problem opens at the homes.
         *
         * @param finding the finding
         * @return the place
         */
        @NotNull
        Place place(@NotNull final ScheduleFinding finding) {
            final DocumentPath values = DocumentPath.ROOT.property("values");
            final boolean home = switch (finding.kind().code()) {
                case "schedule-no-home", "schedule-place-missing", "schedule-place-unusable" -> true;
                default -> false;
            };
            return finding.subject().map(this.places::get).orElseGet(() -> Place.of(
                    DocumentRef.of(finding.character()), values.property(home ? "homes" : "schedule")));
        }
    }
}
