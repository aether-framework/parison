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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.map.api.LocationRef;
import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.geometry.CellPoint;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.service.ServiceCall;
import de.splatgames.parison.module.api.service.ServiceCaller;
import de.splatgames.parison.module.api.service.ServiceDefinition;
import de.splatgames.parison.module.api.service.ServiceFailure;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.module.api.testing.Seeds;
import de.splatgames.parison.npc.NpcModule;
import de.splatgames.parison.npc.api.Attendance;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.Whereabout;
import de.splatgames.parison.npc.api.Whereabouts;
import de.splatgames.parison.npc.api.character.Home;
import de.splatgames.parison.npc.api.reference.CharacterRef;
import de.splatgames.parison.npc.api.schedule.NoPlanOutcome;
import de.splatgames.parison.npc.api.schedule.Plan;
import de.splatgames.parison.npc.api.schedule.PlanBody;
import de.splatgames.parison.npc.api.schedule.PlanSet;
import de.splatgames.parison.npc.api.schedule.Schedule;
import de.splatgames.parison.npc.api.schedule.Stop;
import de.splatgames.parison.npc.api.schedule.StopTime;
import de.splatgames.parison.npc.api.schedule.day.Assumptions;
import de.splatgames.parison.npc.api.schedule.day.Miss;
import de.splatgames.parison.npc.api.schedule.day.MissReason;
import de.splatgames.parison.npc.api.schedule.day.Position;
import de.splatgames.parison.npc.api.schedule.day.Presence;
import de.splatgames.parison.world.api.World;
import de.splatgames.parison.world.api.WorldApi;
import de.splatgames.parison.world.api.calendar.GameTime;
import de.splatgames.parison.world.api.condition.Condition;
import de.splatgames.parison.world.api.condition.Terms;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Tests what other modules are told about where characters are: each reason for no position in the case it names, and,
 * over seeded random projects, that a map's attendance and a character's whereabout never disagree and follow the
 * schedule.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WhereaboutsServiceTest {

    /**
     * The minute the test game days start.
     */
    private static final int START = 300;

    /**
     * A moment in the middle of a day.
     */
    private static final GameTime NOON = new GameTime(1, 720);

    /**
     * A street with two places; its object {@code plain_0} is no location.
     */
    private static final GridMaps.Grid STREET = new GridMaps.Grid(id(0x100), 6, 1, Set.of(), Set.of(),
            Map.of("home", new CellPoint(0, 0), "pub", new CellPoint(5, 0), "plain_0", new CellPoint(1, 0)));

    /**
     * An island no way leads to.
     */
    private static final GridMaps.Grid ISLAND = new GridMaps.Grid(id(0x101), 2, 1, Set.of(), Set.of(),
            Map.of("hut", new CellPoint(0, 0)));

    /**
     * The maps.
     */
    private static final GridMaps MAPS = new GridMaps(List.of(STREET, ISLAND), List.of());

    /**
     * A place on a map that does not exist.
     */
    private static final LocationRef NO_MAP = new LocationRef(DocumentRef.of(id(0x1FF)), "home");

    /**
     * The character most tests ask for.
     */
    private static final String MIRA = id(0x200);

    /**
     * The archetype the character may inherit from.
     */
    private static final String VILLAGER = id(0x300);

    /**
     * Lists the seeds.
     *
     * @return the seeds of this run
     */
    @NotNull
    static LongStream seeds() {
        return Seeds.of(20, LongStream.range(1, 301).toArray());
    }

    @Test
    @DisplayName("a character with a known position is there, at its place and on its way")
    void here() {
        final Whereabouts whereabouts = service(mira(home(STREET.at("home")), planned(STREET.at("pub"))));

        assertThat(position(whereabouts, new GameTime(1, 400)).place()).contains(STREET.at("home"));
        assertThat(position(whereabouts, new GameTime(1, 602)).walking()).isTrue();
        assertThat(position(whereabouts, NOON).place()).contains(STREET.at("pub"));
        assertThat(position(whereabouts, new GameTime(2, START - 1)).place())
                .as("before the day starts it is still the day before").contains(STREET.at("pub"));
    }

    @Test
    @DisplayName("a character that cannot reach a stop, or whose stop is gone, stays where it is")
    void staysWhereItIs() {
        for (final LocationRef stop : List.of(ISLAND.at("hut"), STREET.at("gone"), NO_MAP)) {
            assertThat(position(service(mira(home(STREET.at("home")), planned(stop))), NOON).place())
                    .contains(STREET.at("home"));
        }
    }

    @Test
    @DisplayName("CHARACTER_MISSING: the project has no such character, and an archetype is none")
    void characterMissing() {
        final Whereabouts whereabouts = service(archetype(home(STREET.at("home")), Optional.of(Schedule.EMPTY)));

        assertNowhere(whereabouts, Whereabout.Reason.CHARACTER_MISSING);
        assertThat(whereabouts.at(CharacterRef.of(VILLAGER), NOON, Assumptions.NONE))
                .isEqualTo(new Whereabout.Nowhere(Whereabout.Reason.CHARACTER_MISSING, List.of()));
        assertThat(whereabouts.on(STREET.at("home").map(), NOON, Assumptions.NONE))
                .isEqualTo(Attendance.builder().build());
    }

    @Test
    @DisplayName("NOT_READABLE: homes, schedule or walk speed would come from an archetype that is missing")
    void notReadable() {
        final Optional<Schedule> plan = planned(STREET.at("pub"));
        assertNowhere(service(inheriting(Optional.empty(), plan, Optional.of(1.0))), Whereabout.Reason.NOT_READABLE);
        assertNowhere(service(inheriting(home(STREET.at("home")), Optional.empty(), Optional.of(1.0))),
                Whereabout.Reason.NOT_READABLE);
        assertNowhere(service(inheriting(home(STREET.at("home")), plan, Optional.empty())),
                Whereabout.Reason.NOT_READABLE);
    }

    @Test
    @DisplayName("a missing archetype does not matter while the character has the values itself")
    void missingArchetypeWithoutInfluence() {
        assertThat(position(service(inheriting(home(STREET.at("home")), planned(STREET.at("pub")),
                Optional.of(1.0))), NOON).place()).contains(STREET.at("pub"));
        assertThat(position(service(inheriting(home(STREET.at("home")), Optional.of(Schedule.EMPTY),
                Optional.empty())), NOON).place()).as("nobody walks without a plan").contains(STREET.at("home"));
    }

    @Test
    @DisplayName("an archetype that is there gives its home and schedule")
    void inherits() {
        assertThat(position(service(inheriting(Optional.empty(), Optional.empty(), Optional.empty()),
                archetype(home(STREET.at("home")), planned(STREET.at("pub")))), NOON).place())
                .contains(STREET.at("pub"));
    }

    @Test
    @DisplayName("NO_PLAN: no plan of the set applies and the set keeps the character out of the world")
    void noPlan() {
        assertNowhere(service(mira(home(STREET.at("home")), unplanned(NoPlanOutcome.ABSENT))),
                Whereabout.Reason.NO_PLAN);
    }

    @Test
    @DisplayName("PLACE_MISSING: the home or every stop is gone, is no place any more, or lies on a missing map")
    void placeMissing() {
        for (final LocationRef gone : List.of(STREET.at("gone"), STREET.at("plain_0"), NO_MAP)) {
            final Miss noHome = new Miss(Optional.empty(), MissReason.NO_HOME);
            assertNowhere(service(mira(home(gone), Optional.of(Schedule.EMPTY))), Whereabout.Reason.PLACE_MISSING,
                    noHome);
            assertNowhere(service(mira(home(gone), unplanned(NoPlanOutcome.STAY_HOME))),
                    Whereabout.Reason.PLACE_MISSING, noHome);
            assertNowhere(service(mira(Optional.empty(), planned(gone))), Whereabout.Reason.PLACE_MISSING,
                    new Miss(Optional.of(id(0x201)), gone.object().startsWith("plain_") ? MissReason.NOT_A_PLACE
                            : MissReason.PLACE_MISSING), noHome);
        }
    }

    @Test
    @DisplayName("NO_PLAN_SET: no plan set applies and there is no home to stay at")
    void noPlanSet() {
        assertNowhere(service(mira(Optional.empty(), Optional.empty())), Whereabout.Reason.NO_PLAN_SET,
                new Miss(Optional.empty(), MissReason.NO_HOME));
    }

    @Test
    @DisplayName("NO_HOME: the character should be at home and has none")
    void noHome() {
        assertNowhere(service(mira(Optional.empty(), unplanned(NoPlanOutcome.STAY_HOME))),
                Whereabout.Reason.NO_HOME, new Miss(Optional.empty(), MissReason.NO_HOME));
    }

    @Test
    @DisplayName("a map that is missing is not an empty map")
    void mapMissing() {
        final Whereabouts whereabouts = service(mira(home(STREET.at("home")), Optional.empty()));

        final Attendance missing = whereabouts.on(NO_MAP.map(), NOON, Assumptions.NONE);
        assertThat(missing.mapFound()).isFalse();
        assertThat(missing.present()).isEmpty();
        final Attendance empty = whereabouts.on(ISLAND.at("hut").map(), NOON, Assumptions.NONE);
        assertThat(empty).isEqualTo(Attendance.builder().build()).isNotEqualTo(missing);
    }

    @Test
    @DisplayName("null is refused, also where no character could be asked")
    void refusesNull() {
        final Whereabouts whereabouts = service();
        final DocumentRef map = STREET.at("home").map();

        assertThatThrownBy(() -> whereabouts.at(null, NOON, Assumptions.NONE))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> whereabouts.at(CharacterRef.of(MIRA), null, Assumptions.NONE))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> whereabouts.at(CharacterRef.of(MIRA), NOON, null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> whereabouts.on(null, NOON, Assumptions.NONE))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> whereabouts.on(map, null, Assumptions.NONE))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> whereabouts.on(map, NOON, null)).isInstanceOf(NullPointerException.class);
    }

    /**
     * Runs one seed: characters of every combination of home, schedule and archetype, asked around the clock.
     *
     * @param seed the seed
     */
    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    @DisplayName("who is on a map all day long is who is there at each moment, and follows the schedule")
    void attendanceAgreesWithWhereabouts(final long seed) {
        final Random random = new Random(seed);
        final GridMaps maps = new GridMaps(List.of(STREET, ISLAND), random.nextBoolean() ? List.of()
                : List.of(new GridMaps.Door(STREET.at("pub"), ISLAND.at("hut"), random.nextBoolean(),
                        Optional.of(GridMaps.WINTER))));
        final List<LocationRef> places = List.of(STREET.at("home"), STREET.at("pub"), ISLAND.at("hut"),
                STREET.at("gone"), STREET.at("plain_0"), NO_MAP);
        final List<ProjectDocument<?>> documents = new ArrayList<>();
        final Map<String, Optional<Whereabout.Reason>> expected = new LinkedHashMap<>();
        for (int index = 0; index < 8; index++) {
            final String character = id(0x1000 + index);
            final Optional<LocationRef> home = random.nextInt(3) == 0 ? Optional.empty()
                    : Optional.of(places.get(random.nextInt(places.size())));
            final List<LocationRef> stops = new ArrayList<>();
            for (int stop = random.nextInt(4); stop > 0; stop--) {
                stops.add(places.get(random.nextInt(places.size())));
            }
            final Days days = Days.values()[random.nextInt(Days.values().length)];
            final boolean orphan = random.nextInt(4) == 0;
            final boolean inheritsHome = orphan && random.nextBoolean();
            documents.add(ScheduleFixtures.character(character, ScheduleFixtures.content("c" + index,
                    orphan ? Optional.of(VILLAGER) : Optional.empty(),
                    inheritsHome ? Optional.empty() : Optional.of(home.stream()
                            .map(at -> new Home(id(0x2000), Condition.ALWAYS, at)).toList()),
                    Optional.of(days.schedule(stops)), Optional.of(0.1 + random.nextInt(3)))));
            expected.put(character, inheritsHome ? Optional.of(Whereabout.Reason.NOT_READABLE)
                    : days.reason(maps, home, stops));
        }
        final World world = world();
        final ScheduleService schedules = ScheduleService.of(ProjectDocuments.of(documents), world, maps);
        final Whereabouts whereabouts = new WhereaboutsService(schedules, maps);
        final long day = random.nextInt(6);
        for (final int minute : minutes(random)) {
            final GameTime time = new GameTime(day, minute);
            final Map<CharacterRef, Whereabout.Nowhere> unknown = new LinkedHashMap<>();
            final Map<DocumentRef, List<Presence>> present = new LinkedHashMap<>();
            for (final Map.Entry<String, Optional<Whereabout.Reason>> entry : expected.entrySet()) {
                final CharacterRef character = CharacterRef.of(entry.getKey());
                final String when = "seed " + seed + ", " + time + ", " + entry.getKey();
                switch (whereabouts.at(character, time, Assumptions.NONE)) {
                    case Whereabout.Here here -> {
                        assertThat(entry.getValue()).as(when).isEmpty();
                        assertThat(schedules.placeAt(character, time, Assumptions.NONE)).as(when)
                                .contains(here.position());
                        present.computeIfAbsent(here.position().map(), _ -> new ArrayList<>())
                                .add(new Presence(character, here.position()));
                    }
                    case Whereabout.Nowhere nowhere -> {
                        assertThat(entry.getValue()).as(when).contains(nowhere.reason());
                        unknown.put(character, nowhere);
                    }
                }
            }
            for (final DocumentRef map : List.of(STREET.at("home").map(), ISLAND.at("hut").map(), NO_MAP.map())) {
                final Attendance attendance = whereabouts.on(map, time, Assumptions.NONE);
                final String when = "seed " + seed + ", " + time + ", map " + map;
                assertThat(attendance.mapFound()).as(when).isEqualTo(!map.equals(NO_MAP.map()));
                assertThat(attendance.present()).as(when).isEqualTo(present.getOrDefault(map, List.of()));
                assertThat(attendance.unknown()).as(when).containsExactlyEntriesOf(unknown);
            }
        }
    }

    @Test
    @DisplayName("the tests name every reason there is")
    void everyReasonIsTested() {
        assertThat(EnumSet.allOf(Whereabout.Reason.class)).containsExactly(Whereabout.Reason.CHARACTER_MISSING,
                Whereabout.Reason.NOT_READABLE, Whereabout.Reason.NO_PLAN, Whereabout.Reason.PLACE_MISSING,
                Whereabout.Reason.NO_PLAN_SET, Whereabout.Reason.NO_HOME);
    }

    @Test
    @DisplayName("another module finds the service the module declares, and none without the world")
    void published() {
        final ServiceCall call = ServiceCall.of("project", new ServiceCaller("person", NpcApi.ID),
                ProjectDocuments.of(List.of(mira(home(STREET.at("home")), Optional.empty()))));
        final List<ServiceDefinition<?>> services = new ArrayList<>(
                ModuleDefinition.of(new NpcModule()).services());
        services.add(ServiceDefinition.of(MapApi.MAPS, "1.4", _ -> MAPS));
        final List<ServiceFailure> failures = new ArrayList<>();
        assertThat(Services.of(call, services, failures::add).find(NpcApi.WHEREABOUTS)).isEmpty();
        assertThat(failures).singleElement().extracting(ServiceFailure::provider).isEqualTo(NpcApi.ID);

        services.add(ServiceDefinition.of(WorldApi.WORLD_SERVICE, "1.0", _ -> world()));
        final Whereabouts whereabouts = Services.of(call, services).find(NpcApi.WHEREABOUTS).orElseThrow();
        assertThat(position(whereabouts, NOON).place()).contains(STREET.at("home"));
        assertThat(whereabouts.on(STREET.at("home").map(), NOON, Assumptions.NONE).present()).hasSize(1);
    }

    /**
     * Returns the minutes a seed asks for: some around the clock, and every one in which somebody may set out, walk
     * or arrive, and around the start of the day.
     *
     * @param random the seed's source
     * @return the minutes in order
     */
    @NotNull
    private static Set<Integer> minutes(@NotNull final Random random) {
        final Set<Integer> minutes = new TreeSet<>(Set.of(0, START - 1, START, START + 1, 1439));
        for (int minute = random.nextInt(30); minute < 1440; minute += 1 + random.nextInt(60)) {
            minutes.add(minute);
        }
        for (int departure = 600; departure <= 720; departure += 60) {
            IntStream.range(departure - 2, departure + 15).forEach(minutes::add);
        }
        return minutes;
    }

    /**
     * Asserts that the character is nowhere, for one reason, and unknown on every map.
     *
     * @param whereabouts the service
     * @param reason      the reason
     * @param misses      the places it missed
     */
    private static void assertNowhere(@NotNull final Whereabouts whereabouts,
                                      @NotNull final Whereabout.Reason reason, @NotNull final Miss... misses) {
        final Whereabout.Nowhere nowhere = new Whereabout.Nowhere(reason, List.of(misses));
        assertThat(whereabouts.at(CharacterRef.of(MIRA), NOON, Assumptions.NONE)).isEqualTo(nowhere);
        if (reason != Whereabout.Reason.CHARACTER_MISSING) {
            assertThat(whereabouts.on(STREET.at("home").map(), NOON, Assumptions.NONE)).isEqualTo(
                    Attendance.builder().unknown(CharacterRef.of(MIRA), nowhere).build());
        }
    }

    /**
     * Returns the character's position, which must be known.
     *
     * @param whereabouts the service
     * @param time        the moment
     * @return the position
     */
    @NotNull
    private static Position position(@NotNull final Whereabouts whereabouts, @NotNull final GameTime time) {
        final Whereabout answer = whereabouts.at(CharacterRef.of(MIRA), time, Assumptions.NONE);
        assertThat(answer).isInstanceOf(Whereabout.Here.class);
        return ((Whereabout.Here) answer).position();
    }

    /**
     * Returns the service over documents, the test maps and the test world.
     *
     * @param documents the documents
     * @return the service
     */
    @NotNull
    private static Whereabouts service(@NotNull final ProjectDocument<?>... documents) {
        return new WhereaboutsService(ScheduleService.of(ProjectDocuments.of(List.of(documents)), world(), MAPS),
                MAPS);
    }

    /**
     * Returns a world of one summer day and one winter day in turn.
     *
     * @return the world
     */
    @NotNull
    private static World world() {
        return ScheduleFixtures.world(START,
                ScheduleFixtures.ordered(Map.entry("summer", 1), Map.entry(GridMaps.WINTER, 1)),
                ScheduleFixtures.ordered());
    }

    /**
     * Returns the character without an archetype.
     *
     * @param homes    its homes
     * @param schedule its schedule
     * @return the document
     */
    @NotNull
    private static ProjectDocument<?> mira(@NotNull final Optional<List<Home>> homes,
                                           @NotNull final Optional<Schedule> schedule) {
        return ScheduleFixtures.character(MIRA,
                ScheduleFixtures.content("mira", Optional.empty(), homes, schedule, Optional.of(1.0)));
    }

    /**
     * Returns the character inheriting from the archetype.
     *
     * @param homes    its own homes
     * @param schedule its own schedule
     * @param speed    its own walk speed
     * @return the document
     */
    @NotNull
    private static ProjectDocument<?> inheriting(@NotNull final Optional<List<Home>> homes,
                                                 @NotNull final Optional<Schedule> schedule,
                                                 @NotNull final Optional<Double> speed) {
        return ScheduleFixtures.character(MIRA,
                ScheduleFixtures.content("mira", Optional.of(VILLAGER), homes, schedule, speed));
    }

    /**
     * Returns the archetype.
     *
     * @param homes    its homes
     * @param schedule its schedule
     * @return the document
     */
    @NotNull
    private static ProjectDocument<?> archetype(@NotNull final Optional<List<Home>> homes,
                                                @NotNull final Optional<Schedule> schedule) {
        return ScheduleFixtures.archetype(VILLAGER,
                ScheduleFixtures.content("villager", Optional.empty(), homes, schedule, Optional.empty()));
    }

    /**
     * Returns one home that always applies.
     *
     * @param at its place
     * @return the homes
     */
    @NotNull
    private static Optional<List<Home>> home(@NotNull final LocationRef at) {
        return Optional.of(List.of(new Home(id(0x202), Condition.ALWAYS, at)));
    }

    /**
     * Returns a schedule whose only plan always applies and leaves for one stop at 10:00.
     *
     * @param stop the stop's place
     * @return the schedule
     */
    @NotNull
    private static Optional<Schedule> planned(@NotNull final LocationRef stop) {
        return Optional.of(Days.PLANNED.schedule(List.of(stop)));
    }

    /**
     * Returns a schedule whose plan set applies and whose only plan never does.
     *
     * @param outcome where the character is then
     * @return the schedule
     */
    @NotNull
    private static Optional<Schedule> unplanned(@NotNull final NoPlanOutcome outcome) {
        return Optional.of((outcome == NoPlanOutcome.ABSENT ? Days.ABSENT : Days.AT_HOME)
                .schedule(List.of(STREET.at("pub"))));
    }

    /**
     * What a character's schedule decides for every day of a test, with the model of what follows from it.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Days {

        /**
         * No plan set applies.
         */
        FREE,

        /**
         * A set applies, no plan does, and the character stays at home.
         */
        AT_HOME,

        /**
         * A set applies, no plan does, and the character is absent.
         */
        ABSENT,

        /**
         * A plan applies.
         */
        PLANNED;

        /**
         * Returns the schedule.
         *
         * @param stops the plan's places, left for an hour apart from 10:00 on
         * @return the schedule
         */
        @NotNull
        Schedule schedule(@NotNull final List<LocationRef> stops) {
            final Condition never = Terms.periods("no_such_season");
            final List<Stop> all = new ArrayList<>();
            for (final LocationRef at : stops) {
                all.add(new Stop(id(0x201 + 0x10000L * all.size()), at, new StopTime.LeaveAt(600 + 60 * all.size()),
                        Optional.empty(), Optional.empty()));
            }
            return new Schedule(List.of(new PlanSet(id(0x203), "Days", this == FREE ? never : Condition.ALWAYS,
                    List.of(new Plan(id(0x204), "Day", this == PLANNED ? Condition.ALWAYS : never,
                            new PlanBody.Stops(all))),
                    this == ABSENT ? NoPlanOutcome.ABSENT : NoPlanOutcome.STAY_HOME)));
        }

        /**
         * Says why a character with such days is nowhere.
         *
         * @param maps  the maps
         * @param home  its home's place, or empty for none
         * @param stops the plan's places
         * @return the reason, or empty if it has a position all day
         */
        @NotNull
        Optional<Whereabout.Reason> reason(@NotNull final GridMaps maps, @NotNull final Optional<LocationRef> home,
                                           @NotNull final List<LocationRef> stops) {
            if (this == ABSENT) {
                return Optional.of(Whereabout.Reason.NO_PLAN);
            }
            final List<LocationRef> named = new ArrayList<>(home.stream().toList());
            if (this == PLANNED) {
                named.addAll(stops);
            }
            if (named.stream().anyMatch(at -> maps.location(at).isPresent())) {
                return Optional.empty();
            }
            if (!named.isEmpty()) {
                return Optional.of(Whereabout.Reason.PLACE_MISSING);
            }
            return Optional.of(this == FREE ? Whereabout.Reason.NO_PLAN_SET : Whereabout.Reason.NO_HOME);
        }
    }
}
