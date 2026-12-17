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

import de.splatgames.parison.map.api.Location;
import de.splatgames.parison.map.api.LocationRef;
import de.splatgames.parison.map.api.VariantValues;
import de.splatgames.parison.map.api.geometry.CellPoint;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.testing.Seeds;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.character.Home;
import de.splatgames.parison.npc.api.reference.CharacterRef;
import de.splatgames.parison.npc.api.schedule.NoPlanOutcome;
import de.splatgames.parison.npc.api.schedule.Plan;
import de.splatgames.parison.npc.api.schedule.PlanBody;
import de.splatgames.parison.npc.api.schedule.PlanSet;
import de.splatgames.parison.npc.api.schedule.Schedule;
import de.splatgames.parison.npc.api.schedule.Schedules;
import de.splatgames.parison.npc.api.schedule.Stop;
import de.splatgames.parison.npc.api.schedule.StopTime;
import de.splatgames.parison.npc.api.schedule.day.Assumptions;
import de.splatgames.parison.npc.api.schedule.day.Miss;
import de.splatgames.parison.npc.api.schedule.day.MissReason;
import de.splatgames.parison.npc.api.schedule.day.NoPlanReason;
import de.splatgames.parison.npc.api.schedule.day.PlanChoice;
import de.splatgames.parison.npc.api.schedule.day.Position;
import de.splatgames.parison.npc.api.schedule.day.Presence;
import de.splatgames.parison.npc.api.schedule.day.ScheduleDay;
import de.splatgames.parison.npc.api.schedule.day.Span;
import de.splatgames.parison.npc.api.schedule.day.Stretch;
import de.splatgames.parison.npc.api.schedule.simulate.SimulatedDay;
import de.splatgames.parison.world.api.World;
import de.splatgames.parison.world.api.calendar.Calendar;
import de.splatgames.parison.world.api.calendar.DayWindow;
import de.splatgames.parison.world.api.calendar.GameTime;
import de.splatgames.parison.world.api.condition.Condition;
import de.splatgames.parison.world.api.condition.Terms;
import de.splatgames.parison.world.api.declaration.FlagRef;
import de.splatgames.parison.world.api.situation.Situation;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Random;
import java.util.SequencedMap;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Simulates random days of random characters on random maps and compares every answer with a model: the plan set,
 * plan and home chosen, each walk's length against a search over all maps joined by their doors, departures, arrivals
 * and lateness, the places a character misses and why. Gates close in winter and doors exist in one season only, so a
 * way that is wrong for the day's variant values shows. Answers must not depend on the order of the documents or on
 * how often they are asked for.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SimulationPropertyTest {

    /**
     * The seasons in calendar order.
     */
    private static final List<String> SEASONS = List.of("spring", "summer", "autumn", GridMaps.WINTER);

    /**
     * The flags' ids.
     */
    private static final List<String> FLAGS = List.of(id(0xF1), id(0xF2));

    /**
     * The world document the flags belong to.
     */
    private static final DocumentRef WORLD = DocumentRef.of(id(0xF0));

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
    @DisplayName("every simulated day matches the model, under the day's variant values, in any document order")
    void daysMatchTheModel(final long seed) {
        final Random random = new Random(seed);
        final int start = List.of(0, 300, 360, 720).get(random.nextInt(4));
        final SequencedMap<String, Integer> seasons = new LinkedHashMap<>();
        for (final String season : SEASONS) {
            seasons.put(season, 1 + random.nextInt(3));
        }
        final SequencedMap<String, Boolean> flags = new LinkedHashMap<>();
        for (final String flag : FLAGS) {
            flags.put(flag, random.nextBoolean());
        }
        final Optional<Double> rate = List.<Optional<Double>>of(Optional.empty(), Optional.of(0.5), Optional.of(1.0),
                Optional.of(2.5)).get(random.nextInt(4));
        final World world = ScheduleFixtures.world(start, seasons, flags, rate);
        final GridMaps maps = randomMaps(random);
        final List<Spec> specs = new ArrayList<>();
        final int count = 1 + random.nextInt(3);
        for (int index = 0; index < count; index++) {
            specs.add(randomSpec(random, index, maps, start));
        }
        final List<ProjectDocument<?>> documents = new ArrayList<>();
        for (final Spec spec : specs) {
            documents.add(ScheduleFixtures.character(spec.id(), spec.content()));
        }
        final Schedules schedules = ScheduleService.of(ProjectDocuments.of(documents), world, maps);
        final List<ProjectDocument<?>> shuffled = new ArrayList<>(documents);
        Collections.shuffle(shuffled, random);
        final Schedules again = ScheduleService.of(ProjectDocuments.of(shuffled), world, maps);
        for (int round = 0; round < 4; round++) {
            final long day = random.nextInt(24);
            final Map<String, Boolean> assumed = new LinkedHashMap<>();
            for (final String flag : FLAGS) {
                if (random.nextInt(3) == 0) {
                    assumed.put(flag, random.nextBoolean());
                }
            }
            final Assumptions assumptions = new Assumptions(assumed, Map.of(), Map.of());
            final Situation situation = assumptions.over(world.situation(new GameTime(day, start)));
            final VariantValues values = VariantValues.of(Map.of(GridMaps.SEASON, situation.period().orElseThrow()));
            final String when = "seed " + seed + ", day " + day + ", " + situation.period().orElseThrow();
            final Map<String, ScheduleDay> days = new LinkedHashMap<>();
            for (final Spec spec : specs) {
                final CharacterRef character = CharacterRef.of(spec.id());
                final ScheduleDay actual = schedules.day(character, day, assumptions).orElseThrow();
                assertThat(again.day(character, day, assumptions)).as("%s: order and repetition", when)
                        .contains(actual);
                assertThat(schedules.day(character, day, assumptions)).as("%s: repetition", when).contains(actual);
                final Expected expected = new Model(maps, values, situation, start,
                        rate.orElse(Calendar.DEFAULT_SECONDS_PER_MINUTE)).day(spec);
                assertThat(actual.values()).as("%s: variant values", when).isEqualTo(values);
                assertThat(actual.from()).isEqualTo(start);
                assertThat(actual.until()).isEqualTo(start + DayWindow.MINUTES_PER_DAY);
                assertThat(actual.choice()).as("%s: choice of %s", when, spec.id()).isEqualTo(expected.choice());
                assertThat(actual.misses()).as("%s: misses of %s", when, spec.id()).isEqualTo(expected.misses());
                assertThat(actual.spans().stream().map(Shape::of).toList()).as("%s: spans of %s", when, spec.id())
                        .isEqualTo(expected.spans());
                checkWays(when, maps, values, actual);
                checkPositions(when, actual);
                assertThat(SimulatedDay.of(actual).spans()).hasSize(actual.spans().size());
                days.put(spec.id(), actual);
            }
            checkPlaces(when, random, schedules, assumptions, start, day, days, maps);
        }
    }

    /**
     * A character after midnight: a stop at 01:00 lies on the game day's axis past 24:00, and a clock time of 01:00
     * the next calendar day belongs to the game day before it.
     */
    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    @DisplayName("a stop after midnight belongs to the day before it")
    void dayPastMidnight() {
        final int start = 300;
        final World world = ScheduleFixtures.world(start, ScheduleFixtures.ordered(Map.entry("summer", 4)),
                ScheduleFixtures.ordered());
        final GridMaps.Grid street = new GridMaps.Grid(id(0x100), 6, 1, Set.of(), Set.of(),
                Map.of("home", new CellPoint(0, 0), "pub", new CellPoint(5, 0)));
        final GridMaps maps = new GridMaps(List.of(street), List.of());
        final String character = id(0x200);
        final Stop pub = new Stop(id(0x201), street.at("pub"), new StopTime.LeaveAt(1500), Optional.empty(),
                Optional.empty());
        final Schedule schedule = new Schedule(List.of(new PlanSet(id(0x202), "Always", Condition.ALWAYS,
                List.of(new Plan(id(0x203), "Night out", Condition.ALWAYS, new PlanBody.Stops(List.of(pub)))),
                NoPlanOutcome.STAY_HOME)));
        final Schedules schedules = ScheduleService.of(ProjectDocuments.of(List.of(ScheduleFixtures.character(
                character, ScheduleFixtures.content("night_owl", Optional.empty(),
                        Optional.of(List.of(new Home(id(0x204), Condition.ALWAYS, street.at("home")))),
                        Optional.of(schedule), Optional.of(1.0))))), world, maps);
        final CharacterRef ref = CharacterRef.of(character);
        final ScheduleDay day = schedules.day(ref, 2, Assumptions.NONE).orElseThrow();
        assertThat(day.spans().stream().map(Shape::of).toList()).containsExactly(
                Shape.visit(start, 1500, Optional.empty(), street.at("home")),
                Shape.walk(1500, 1508, id(0x201), 0, 5.0),
                Shape.visit(1508, 1740, Optional.of(id(0x201)), street.at("pub")));
        final DayWindow window = world.settings().calendar().day();
        final Position walking = schedules.placeAt(ref, GameTime.of(window, 3, 62), Assumptions.NONE).orElseThrow();
        assertThat(walking.walking()).isTrue();
        assertThat(walking.stop()).contains(id(0x201));
        final Position there = schedules.placeAt(ref, GameTime.of(window, 3, 70), Assumptions.NONE).orElseThrow();
        assertThat(there.place()).contains(street.at("pub"));
        final Position nextMorning = schedules.placeAt(ref, GameTime.of(window, 3, 360), Assumptions.NONE)
                .orElseThrow();
        assertThat(nextMorning.place()).contains(street.at("home"));
        assertThat(schedules.placeAt(ref, new GameTime(3, 60), Assumptions.NONE))
                .as("a time before the day's start belongs to the day before")
                .isEqualTo(schedules.placeAt(ref, new GameTime(2, 1500), Assumptions.NONE));
        assertThat(schedules.presentOn(street.at("pub").map(), GameTime.of(window, 3, 70), Assumptions.NONE))
                .containsExactly(new Presence(ref, there));
    }

    /**
     * A gate on the only short way closes in winter: in summer the character walks through it, in winter it takes
     * the long way through a cellar on another map, and without the cellar it misses the stop and stays home.
     */
    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    @DisplayName("a gate closed in winter sends the character around, or keeps it home")
    void gateClosedInWinter() {
        final GridMaps.Grid yard = new GridMaps.Grid(id(0x110), 5, 3,
                Set.of(new CellPoint(2, 0), new CellPoint(2, 2)), Set.of(new CellPoint(2, 1)),
                Map.of("home", new CellPoint(0, 1), "market", new CellPoint(4, 1), "stairs_down",
                        new CellPoint(0, 0), "stairs_up", new CellPoint(4, 0)));
        final GridMaps.Grid cellar = new GridMaps.Grid(id(0x111), 3, 1, Set.of(), Set.of(),
                Map.of("west", new CellPoint(0, 0), "east", new CellPoint(2, 0)));
        final List<GridMaps.Door> doors = List.of(
                new GridMaps.Door(yard.at("stairs_down"), cellar.at("west"), true, Optional.empty()),
                new GridMaps.Door(cellar.at("east"), yard.at("stairs_up"), true, Optional.empty()));
        final World world = ScheduleFixtures.world(0,
                ScheduleFixtures.ordered(Map.entry("summer", 1), Map.entry(GridMaps.WINTER, 1)),
                ScheduleFixtures.ordered());
        final String character = id(0x210);
        final Stop market = new Stop(id(0x211), yard.at("market"), new StopTime.ArriveBy(600), Optional.empty(),
                Optional.empty());
        final Schedule schedule = new Schedule(List.of(new PlanSet(id(0x212), "Always", Condition.ALWAYS,
                List.of(new Plan(id(0x213), "Market", Condition.ALWAYS, new PlanBody.Stops(List.of(market)))),
                NoPlanOutcome.STAY_HOME)));
        final List<ProjectDocument<?>> documents = List.of(ScheduleFixtures.character(character,
                ScheduleFixtures.content("trader", Optional.empty(),
                        Optional.of(List.of(new Home(id(0x214), Condition.ALWAYS, yard.at("home")))),
                        Optional.of(schedule), Optional.of(1.0 / 0.7))));
        final CharacterRef ref = CharacterRef.of(character);
        final Schedules withCellar = ScheduleService.of(ProjectDocuments.of(documents), world,
                new GridMaps(List.of(yard, cellar), doors));
        final ScheduleDay summer = withCellar.day(ref, 0, Assumptions.NONE).orElseThrow();
        assertThat(summer.spans().stream().map(Shape::of).toList()).containsExactly(
                Shape.visit(0, 596, Optional.empty(), yard.at("home")), Shape.walk(596, 600, id(0x211), 0, 4.0),
                Shape.visit(600, 1440, Optional.of(id(0x211)), yard.at("market")));
        final ScheduleDay winter = withCellar.day(ref, 1, Assumptions.NONE).orElseThrow();
        assertThat(winter.spans().stream().map(Shape::of).toList()).containsExactly(
                Shape.visit(0, 594, Optional.empty(), yard.at("home")), Shape.walk(594, 600, id(0x211), 0, 6.0),
                Shape.visit(600, 1440, Optional.of(id(0x211)), yard.at("market")));
        final Span.Walk around = (Span.Walk) winter.spans().get(1);
        assertThat(around.stretches()).extracting(Stretch::map)
                .containsExactly(yard.at("home").map(), cellar.at("west").map(), yard.at("home").map());
        final Schedules withoutCellar = ScheduleService.of(ProjectDocuments.of(documents), world,
                new GridMaps(List.of(yard), List.of()));
        final ScheduleDay stuck = withoutCellar.day(ref, 1, Assumptions.NONE).orElseThrow();
        assertThat(stuck.misses()).containsExactly(new Miss(Optional.of(id(0x211)), MissReason.UNREACHABLE));
        assertThat(stuck.spans().stream().map(Shape::of).toList())
                .containsExactly(Shape.visit(0, 1440, Optional.empty(), yard.at("home")));
    }

    /**
     * Returns random maps: two or three grids with walls, winter gates, objects and doors.
     *
     * @param random the random source
     * @return the maps
     */
    @NotNull
    private static GridMaps randomMaps(@NotNull final Random random) {
        final List<GridMaps.Grid> grids = new ArrayList<>();
        final int count = 2 + random.nextInt(2);
        for (int index = 0; index < count; index++) {
            final int width = 3 + random.nextInt(5);
            final int height = 3 + random.nextInt(5);
            final Set<CellPoint> walls = new HashSet<>();
            final Set<CellPoint> gates = new HashSet<>();
            for (int x = 0; x < width; x++) {
                for (int y = 0; y < height; y++) {
                    final int roll = random.nextInt(100);
                    if (roll < 18) {
                        walls.add(new CellPoint(x, y));
                    } else if (roll < 28) {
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
        final int doorCount = random.nextInt(5);
        for (int index = 0; index < doorCount; index++) {
            final GridMaps.Grid from = grids.get(random.nextInt(grids.size()));
            final GridMaps.Grid to = grids.get(random.nextInt(grids.size()));
            final Optional<String> season = random.nextInt(3) == 0
                    ? Optional.of(SEASONS.get(random.nextInt(SEASONS.size()))) : Optional.empty();
            doors.add(new GridMaps.Door(from.at("spot_" + random.nextInt(4)), to.at("spot_" + random.nextInt(4)),
                    random.nextBoolean(), season));
        }
        return new GridMaps(grids, doors);
    }

    /**
     * Returns a random character.
     *
     * @param random the random source
     * @param index  the character's index
     * @param maps   the maps its places lie on
     * @param start  the minute the game day starts
     * @return the character
     */
    @NotNull
    private static Spec randomSpec(@NotNull final Random random, final int index, @NotNull final GridMaps maps,
                                   final int start) {
        final long base = 0x1000L * (index + 1);
        long next = base;
        final List<HomeSpec> homes = new ArrayList<>();
        final int homeCount = random.nextInt(3);
        for (int home = 0; home < homeCount; home++) {
            homes.add(new HomeSpec(id(next++), randomCond(random, 2), randomPlace(random, maps)));
        }
        final List<SetSpec> sets = new ArrayList<>();
        final int setCount = random.nextInt(3);
        for (int set = 0; set < setCount; set++) {
            final List<PlanSpec> plans = new ArrayList<>();
            final int planCount = random.nextInt(4);
            for (int plan = 0; plan < planCount; plan++) {
                final List<Stop> stops = new ArrayList<>();
                final int stopCount = random.nextInt(5);
                for (int stop = 0; stop < stopCount; stop++) {
                    final int minute = Math.clamp(start - 60L + random.nextInt(1560), 0, 2879);
                    final StopTime time = random.nextBoolean() ? new StopTime.LeaveAt(minute)
                            : new StopTime.ArriveBy(minute);
                    stops.add(new Stop(id(next++), randomPlace(random, maps), time, Optional.empty(),
                            Optional.empty()));
                }
                plans.add(new PlanSpec(id(next++), randomCond(random, 2), stops));
            }
            sets.add(new SetSpec(id(next++), randomCond(random, 2), plans,
                    random.nextBoolean() ? NoPlanOutcome.STAY_HOME : NoPlanOutcome.ABSENT));
        }
        final Optional<Double> speed = List.of(Optional.<Double>empty(), Optional.of(0.5), Optional.of(2.0),
                Optional.of(9.0)).get(random.nextInt(4));
        return new Spec(id(0x10000L + index), homes, sets, speed);
    }

    /**
     * Returns a random place: an object of a map, now and then one that does not exist or is no place.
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
     * Returns a random condition.
     *
     * @param random the random source
     * @param depth  how deep it may nest
     * @return the condition
     */
    @NotNull
    private static Cond randomCond(@NotNull final Random random, final int depth) {
        final int roll = random.nextInt(depth > 0 ? 7 : 4);
        return switch (roll) {
            case 0 -> new Cond.Always();
            case 1 -> new Cond.Season(SEASONS.get(random.nextInt(SEASONS.size())));
            case 2 -> new Cond.Day(ScheduleFixtures.WEEKDAYS.get(random.nextInt(3)));
            case 3 -> new Cond.Flag(FLAGS.get(random.nextInt(FLAGS.size())));
            case 4 -> new Cond.Not(randomCond(random, depth - 1));
            case 5 -> new Cond.Either(randomCond(random, depth - 1), randomCond(random, depth - 1));
            default -> new Cond.Always();
        };
    }

    /**
     * Checks that every walk's way is walkable under the day's values and as long as its cost says.
     *
     * @param when   what the assertions describe
     * @param maps   the maps
     * @param values the day's variant values
     * @param day    the simulated day
     */
    private static void checkWays(@NotNull final String when, @NotNull final GridMaps maps,
                                  @NotNull final VariantValues values, @NotNull final ScheduleDay day) {
        for (final Span span : day.spans()) {
            if (!(span instanceof Span.Walk walk)) {
                continue;
            }
            int steps = 0;
            for (int index = 0; index < walk.stretches().size(); index++) {
                final Stretch stretch = walk.stretches().get(index);
                final String map = stretch.map().id();
                for (int cell = 0; cell < stretch.cells().size(); cell++) {
                    assertThat(maps.open(map, stretch.cells().get(cell), values))
                            .as("%s: way of %s on an open cell", when, walk.stop()).isTrue();
                    if (cell > 0) {
                        assertThat(GridMaps.neighbors(stretch.cells().get(cell - 1)))
                                .as("%s: steps are adjacent", when).contains(stretch.cells().get(cell));
                        steps++;
                    }
                }
                if (index > 0) {
                    final Stretch before = walk.stretches().get(index - 1);
                    assertThat(doorBetween(maps, values, before.map().id(), before.cells().getLast(), map,
                            stretch.cells().getFirst())).as("%s: maps joined by a door that exists", when).isTrue();
                    steps++;
                }
            }
            assertThat(walk.cost()).as("%s: cost of %s", when, walk.stop()).isEqualTo((double) steps);
        }
    }

    /**
     * Tells whether a door that exists under the values leads from one cell to another.
     *
     * @param maps   the maps
     * @param values the variant values
     * @param map    the map left
     * @param cell   the cell left
     * @param toMap  the map entered
     * @param toCell the cell entered
     * @return whether such a door exists
     */
    private static boolean doorBetween(@NotNull final GridMaps maps, @NotNull final VariantValues values,
                                       @NotNull final String map, @NotNull final CellPoint cell,
                                       @NotNull final String toMap, @NotNull final CellPoint toCell) {
        for (final Edge edge : Model.doorEdges(maps, values)) {
            if (edge.from().equals(new Node(map, cell)) && edge.to().equals(new Node(toMap, toCell))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Checks that the position at every minute of the day lies inside the span that covers it.
     *
     * @param when what the assertions describe
     * @param day  the simulated day
     */
    private static void checkPositions(@NotNull final String when, @NotNull final ScheduleDay day) {
        for (int minute = day.from() - 1; minute <= day.until(); minute += 7) {
            final Optional<Position> position = day.positionAt(minute);
            final int at = minute;
            final Optional<Span> span = day.spans().stream().filter(s -> s.from() <= at && at < s.until()).findFirst();
            assertThat(position.isPresent()).as("%s: a position at %d iff a span covers it", when, minute)
                    .isEqualTo(span.isPresent());
            if (span.isPresent() && span.get() instanceof Span.Visit visit) {
                assertThat(position.get().cell()).isEqualTo(visit.cell());
                assertThat(position.get().walking()).isFalse();
            } else if (span.isPresent() && span.get() instanceof Span.Walk walk) {
                assertThat(position.get().walking()).isTrue();
                assertThat(walk.stretches().stream().filter(s -> s.map().equals(position.get().map()))
                        .anyMatch(s -> s.cells().contains(position.get().cell())))
                        .as("%s: a walker is on its way", when).isTrue();
            }
        }
    }

    /**
     * Checks that placeAt and presentOn agree with the simulated days, for absolute and clock times.
     *
     * @param when        what the assertions describe
     * @param random      the random source
     * @param schedules   the schedules
     * @param assumptions the assumptions
     * @param start       the minute the game day starts
     * @param day         the game day
     * @param days        the simulated days by character id
     * @param maps        the maps
     */
    private static void checkPlaces(@NotNull final String when, @NotNull final Random random,
                                    @NotNull final Schedules schedules, @NotNull final Assumptions assumptions,
                                    final int start, final long day, @NotNull final Map<String, ScheduleDay> days,
                                    @NotNull final GridMaps maps) {
        for (int probe = 0; probe < 6; probe++) {
            final int minute = start + random.nextInt(DayWindow.MINUTES_PER_DAY);
            final long absolute = day * DayWindow.MINUTES_PER_DAY + minute;
            final GameTime time = new GameTime(Math.floorDiv(absolute, DayWindow.MINUTES_PER_DAY),
                    Math.floorMod(absolute, DayWindow.MINUTES_PER_DAY));
            final Map<String, List<Presence>> present = new HashMap<>();
            for (final Map.Entry<String, ScheduleDay> entry : days.entrySet()) {
                final CharacterRef character = CharacterRef.of(entry.getKey());
                final Optional<Position> expected = entry.getValue().positionAt(minute);
                assertThat(schedules.placeAt(character, time, assumptions)).as("%s: place at %s", when, time)
                        .isEqualTo(expected);
                expected.ifPresent(position -> present.computeIfAbsent(position.map().id(), _ -> new ArrayList<>())
                        .add(new Presence(character, position)));
            }
            for (final String map : maps.grids().keySet()) {
                assertThat(schedules.presentOn(DocumentRef.of(map), time, assumptions))
                        .as("%s: present on %s at %s", when, map, time)
                        .isEqualTo(present.getOrDefault(map, List.of()));
            }
        }
    }

    /**
     * A condition the model evaluates on its own.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private sealed interface Cond {

        /**
         * Returns the world condition.
         *
         * @return the condition
         */
        @NotNull
        Condition condition();

        /**
         * Tells whether the condition holds.
         *
         * @param situation the situation
         * @return whether it holds
         */
        boolean holds(@NotNull final Situation situation);

        /**
         * Always holds.
         *
         * @author Erik Pförtner
         * @since 0.1.0
         */
        record Always() implements Cond {

            /**
             * Answers condition for the test fake.
             *
             * @return the answer
             */
            @NotNull
            @Override
            public Condition condition() {
                return Condition.ALWAYS;
            }

            /**
             * Answers holds for the test fake.
             *
             * @param situation the situation
             * @return the answer
             */
            @Override
            public boolean holds(@NotNull final Situation situation) {
                return true;
            }
        }

        /**
         * Holds in one season.
         *
         * @param season the season
         * @author Erik Pförtner
         * @since 0.1.0
         */
        record Season(@NotNull String season) implements Cond {

            /**
             * Answers condition for the test fake.
             *
             * @return the answer
             */
            @NotNull
            @Override
            public Condition condition() {
                return Terms.periods(this.season);
            }

            /**
             * Answers holds for the test fake.
             *
             * @param situation the situation
             * @return the answer
             */
            @Override
            public boolean holds(@NotNull final Situation situation) {
                return situation.period().equals(Optional.of(this.season));
            }
        }

        /**
         * Holds on one weekday.
         *
         * @param weekday the weekday
         * @author Erik Pförtner
         * @since 0.1.0
         */
        record Day(@NotNull String weekday) implements Cond {

            /**
             * Answers condition for the test fake.
             *
             * @return the answer
             */
            @NotNull
            @Override
            public Condition condition() {
                return Terms.weekdays(this.weekday);
            }

            /**
             * Answers holds for the test fake.
             *
             * @param situation the situation
             * @return the answer
             */
            @Override
            public boolean holds(@NotNull final Situation situation) {
                return situation.weekday().equals(this.weekday);
            }
        }

        /**
         * Holds while a flag is set.
         *
         * @param flag the flag's id
         * @author Erik Pförtner
         * @since 0.1.0
         */
        record Flag(@NotNull String flag) implements Cond {

            /**
             * Answers condition for the test fake.
             *
             * @return the answer
             */
            @NotNull
            @Override
            public Condition condition() {
                return Terms.flag(new FlagRef(WORLD, this.flag));
            }

            /**
             * Answers holds for the test fake.
             *
             * @param situation the situation
             * @return the answer
             */
            @Override
            public boolean holds(@NotNull final Situation situation) {
                return Boolean.TRUE.equals(situation.flags().get(this.flag));
            }
        }

        /**
         * Holds when another does not.
         *
         * @param inner the other condition
         * @author Erik Pförtner
         * @since 0.1.0
         */
        record Not(@NotNull Cond inner) implements Cond {

            /**
             * Answers condition for the test fake.
             *
             * @return the answer
             */
            @NotNull
            @Override
            public Condition condition() {
                return new Condition.Not(this.inner.condition());
            }

            /**
             * Answers holds for the test fake.
             *
             * @param situation the situation
             * @return the answer
             */
            @Override
            public boolean holds(@NotNull final Situation situation) {
                return !this.inner.holds(situation);
            }
        }

        /**
         * Holds when one of two does.
         *
         * @param left  the first condition
         * @param right the second condition
         * @author Erik Pförtner
         * @since 0.1.0
         */
        record Either(@NotNull Cond left, @NotNull Cond right) implements Cond {

            /**
             * Answers condition for the test fake.
             *
             * @return the answer
             */
            @NotNull
            @Override
            public Condition condition() {
                return new Condition.Any(List.of(this.left.condition(), this.right.condition()));
            }

            /**
             * Answers holds for the test fake.
             *
             * @param situation the situation
             * @return the answer
             */
            @Override
            public boolean holds(@NotNull final Situation situation) {
                return this.left.holds(situation) || this.right.holds(situation);
            }
        }
    }

    /**
     * A home in the model.
     *
     * @param id    the home's id
     * @param when  when it applies
     * @param place where it is
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record HomeSpec(@NotNull String id, @NotNull Cond when, @NotNull LocationRef place) {
    }

    /**
     * A plan in the model.
     *
     * @param id    the plan's id
     * @param when  when it applies
     * @param stops its stops
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record PlanSpec(@NotNull String id, @NotNull Cond when, @NotNull List<Stop> stops) {
    }

    /**
     * A plan set in the model.
     *
     * @param id       the set's id
     * @param when     when it applies
     * @param plans    its plans
     * @param onNoPlan what happens without a plan
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record SetSpec(@NotNull String id, @NotNull Cond when, @NotNull List<PlanSpec> plans,
                           @NotNull NoPlanOutcome onNoPlan) {
    }

    /**
     * A character in the model.
     *
     * @param id    the document id
     * @param homes its homes
     * @param sets  its plan sets
     * @param speed its walk speed
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Spec(@NotNull String id, @NotNull List<HomeSpec> homes, @NotNull List<SetSpec> sets,
                        @NotNull Optional<Double> speed) {

        /**
         * Returns the character's document content.
         *
         * @return the content
         */
        @NotNull
        CharacterContent content() {
            final List<Home> homes = this.homes.stream()
                    .map(home -> new Home(home.id(), home.when().condition(), home.place()))
                    .toList();
            final List<PlanSet> sets = this.sets.stream()
                    .map(set -> new PlanSet(set.id(), "set", set.when().condition(), set.plans().stream()
                            .map(plan -> new Plan(plan.id(), "plan", plan.when().condition(),
                                    new PlanBody.Stops(plan.stops())))
                            .toList(), set.onNoPlan()))
                    .toList();
            return ScheduleFixtures.content("npc_" + this.id.substring(this.id.length() - 4), Optional.empty(),
                    Optional.of(homes), Optional.of(new Schedule(sets)), this.speed);
        }
    }

    /**
     * A span as the model predicts it: its kind, times, stop, place and walk figures.
     *
     * @param walking whether it is a walk
     * @param from    when it begins
     * @param until   when it ends
     * @param stop    the stop's id
     * @param place   a visit's place
     * @param late    a walk's lateness
     * @param cost    a walk's cost
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Shape(boolean walking, int from, int until, @NotNull Optional<String> stop,
                         @NotNull Optional<LocationRef> place, int late, double cost) {

        /**
         * Returns the shape of a span.
         *
         * @param span the span
         * @return its shape
         */
        @NotNull
        static Shape of(@NotNull final Span span) {
            return switch (span) {
                case Span.Visit visit -> visit(visit.from(), visit.until(), visit.stop(), visit.place());
                case Span.Walk walk -> walk(walk.departure(), walk.arrival(), walk.stop(), walk.late(), walk.cost());
            };
        }

        /**
         * Returns a visit's shape.
         *
         * @param from  when it begins
         * @param until when it ends
         * @param stop  the stop's id
         * @param place the place
         * @return the shape
         */
        @NotNull
        static Shape visit(final int from, final int until, @NotNull final Optional<String> stop,
                           @NotNull final LocationRef place) {
            return new Shape(false, from, until, stop, Optional.of(place), 0, 0.0);
        }

        /**
         * Returns a walk's shape.
         *
         * @param from  the departure
         * @param until the arrival
         * @param stop  the stop's id
         * @param late  the lateness
         * @param cost  the cost
         * @return the shape
         */
        @NotNull
        static Shape walk(final int from, final int until, @NotNull final String stop, final int late,
                          final double cost) {
            return new Shape(true, from, until, Optional.of(stop), Optional.empty(), late, cost);
        }
    }

    /**
     * What the model expects of a day.
     *
     * @param choice the plan choice
     * @param spans  the spans' shapes
     * @param misses the misses
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Expected(@NotNull PlanChoice choice, @NotNull List<Shape> spans, @NotNull List<Miss> misses) {
    }

    /**
     * A cell of one map in the model's search.
     *
     * @param map  the map id
     * @param cell the cell
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Node(@NotNull String map, @NotNull CellPoint cell) {
    }

    /**
     * A door's way in the model's search.
     *
     * @param from where it is entered
     * @param to   where it leads
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Edge(@NotNull Node from, @NotNull Node to) {
    }

    /**
     * The model: decides a day on its own, with a breadth-first search over all maps at once.
     *
     * @param maps      the maps
     * @param values    the day's variant values
     * @param situation the situation at the day's start, assumptions applied
     * @param start     the minute the game day starts
     * @param secondsPerMinute the real seconds of a game minute in the world's calendar
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Model(@NotNull GridMaps maps, @NotNull VariantValues values, @NotNull Situation situation,
                         int start, double secondsPerMinute) {

        /**
         * Returns the doors' ways that exist under variant values, both ends on open cells.
         *
         * @param maps   the maps
         * @param values the values
         * @return the ways
         */
        @NotNull
        static List<Edge> doorEdges(@NotNull final GridMaps maps, @NotNull final VariantValues values) {
            final List<Edge> edges = new ArrayList<>();
            for (final GridMaps.Door door : maps.doors()) {
                if (!GridMaps.exists(door, values)) {
                    continue;
                }
                final Node from = new Node(door.from().map().id(), maps.location(door.from()).orElseThrow().cell());
                final Node to = new Node(door.to().map().id(), maps.location(door.to()).orElseThrow().cell());
                edges.add(new Edge(from, to));
                if (door.twoWay()) {
                    edges.add(new Edge(to, from));
                }
            }
            return edges;
        }

        /**
         * Returns the length of the shortest way between two cells, doors included.
         *
         * @param from the start
         * @param to   the goal
         * @return the length, or empty if there is none
         */
        @NotNull
        OptionalInt distance(@NotNull final Node from, @NotNull final Node to) {
            if (!this.maps.open(from.map(), from.cell(), this.values)) {
                return OptionalInt.empty();
            }
            final List<Edge> doors = doorEdges(this.maps, this.values);
            final Map<Node, Integer> seen = new HashMap<>();
            final Deque<Node> queue = new ArrayDeque<>();
            seen.put(from, 0);
            queue.add(from);
            while (!queue.isEmpty()) {
                final Node node = queue.poll();
                final int distance = seen.get(node);
                if (node.equals(to)) {
                    return OptionalInt.of(distance);
                }
                final List<Node> next = new ArrayList<>();
                for (final CellPoint cell : GridMaps.neighbors(node.cell())) {
                    next.add(new Node(node.map(), cell));
                }
                for (final Edge door : doors) {
                    if (door.from().equals(node)) {
                        next.add(door.to());
                    }
                }
                for (final Node candidate : next) {
                    if (!seen.containsKey(candidate)
                            && this.maps.open(candidate.map(), candidate.cell(), this.values)) {
                        seen.put(candidate, distance + 1);
                        queue.add(candidate);
                    }
                }
            }
            return OptionalInt.empty();
        }

        /**
         * Returns a place's cell, if the place exists.
         *
         * @param place the place
         * @return the cell
         */
        @NotNull
        Optional<Node> node(@NotNull final LocationRef place) {
            return this.maps.location(place).map(Location::cell).map(cell -> new Node(place.map().id(), cell));
        }

        /**
         * Returns why a reference leads to no place, by the key of its object.
         *
         * @param place a reference that names no place
         * @return the reason
         */
        @NotNull
        private static MissReason lost(@NotNull final LocationRef place) {
            return place.object().startsWith("plain_") ? MissReason.NOT_A_PLACE : MissReason.PLACE_MISSING;
        }

        /**
         * Decides a character's day.
         *
         * @param spec the character
         * @return what the day should be
         */
        @NotNull
        Expected day(@NotNull final Spec spec) {
            final int end = this.start + DayWindow.MINUTES_PER_DAY;
            final Optional<HomeSpec> home = spec.homes().stream().filter(h -> h.when().holds(this.situation))
                    .findFirst();
            final Optional<SetSpec> set = spec.sets().stream().filter(s -> s.when().holds(this.situation))
                    .findFirst();
            final List<Shape> spans = new ArrayList<>();
            final List<Miss> misses = new ArrayList<>();
            final PlanChoice choice;
            final Optional<PlanSpec> plan = set.flatMap(s -> s.plans().stream()
                    .filter(p -> p.when().holds(this.situation)).findFirst());
            if (set.isEmpty()) {
                choice = new PlanChoice.NoPlan(Optional.empty(), Optional.empty(), NoPlanReason.NO_PLAN_SET,
                        NoPlanOutcome.STAY_HOME);
            } else if (plan.isEmpty()) {
                choice = new PlanChoice.NoPlan(Optional.of(set.get().id()), Optional.empty(), NoPlanReason.NO_PLAN,
                        set.get().onNoPlan());
            } else {
                choice = new PlanChoice.Planned(set.get().id(), plan.get().id(), List.of());
            }
            if (choice instanceof PlanChoice.NoPlan none) {
                if (none.outcome() == NoPlanOutcome.STAY_HOME) {
                    if (home.isPresent() && this.node(home.get().place()).isPresent()) {
                        spans.add(Shape.visit(this.start, end, Optional.empty(), home.get().place()));
                    } else {
                        misses.add(new Miss(Optional.empty(), MissReason.NO_HOME));
                    }
                }
                return new Expected(choice, spans, misses);
            }
            final List<Stop> stops = plan.orElseThrow().stops();
            LocationRef place = null;
            Optional<String> stopId = Optional.empty();
            int first = 0;
            if (home.isPresent()) {
                if (this.node(home.get().place()).isPresent()) {
                    place = home.get().place();
                } else {
                    misses.add(new Miss(Optional.empty(), lost(home.get().place())));
                }
            }
            if (place == null) {
                while (first < stops.size() && this.node(stops.get(first).at()).isEmpty()) {
                    misses.add(new Miss(Optional.of(stops.get(first).id()), lost(stops.get(first).at())));
                    first++;
                }
                if (first == stops.size()) {
                    misses.add(new Miss(Optional.empty(), MissReason.NO_HOME));
                    return new Expected(choice, spans, misses);
                }
                place = stops.get(first).at();
                stopId = Optional.of(stops.get(first).id());
                first++;
            }
            final double speed = spec.speed().orElse(Schedules.DEFAULT_WALK_SPEED);
            int since = this.start;
            for (int index = first; index < stops.size(); index++) {
                final Stop stop = stops.get(index);
                final Optional<Node> goal = this.node(stop.at());
                if (goal.isEmpty()) {
                    misses.add(new Miss(Optional.of(stop.id()), lost(stop.at())));
                    continue;
                }
                final OptionalInt cost = this.distance(this.node(place).orElseThrow(), goal.get());
                if (cost.isEmpty()) {
                    misses.add(new Miss(Optional.of(stop.id()), MissReason.UNREACHABLE));
                    continue;
                }
                final int minutes = (int) Math.ceil(cost.getAsInt() / (speed * this.secondsPerMinute)
                        - 1e-9);
                final int intended = stop.time() instanceof StopTime.LeaveAt leave ? leave.minute()
                        : stop.time().minute() - minutes;
                final int departure = Math.max(intended, since);
                if (departure + minutes > end) {
                    misses.add(new Miss(Optional.of(stop.id()), MissReason.TOO_FAR));
                    continue;
                }
                spans.add(Shape.visit(since, departure, stopId, place));
                spans.add(Shape.walk(departure, departure + minutes, stop.id(), departure - intended,
                        cost.getAsInt()));
                since = departure + minutes;
                place = stop.at();
                stopId = Optional.of(stop.id());
            }
            spans.add(Shape.visit(since, end, stopId, place));
            return new Expected(choice, spans, misses);
        }
    }
}
