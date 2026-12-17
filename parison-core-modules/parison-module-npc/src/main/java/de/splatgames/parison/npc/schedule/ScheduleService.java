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

import de.splatgames.parison.map.api.Location;
import de.splatgames.parison.map.api.LocationRef;
import de.splatgames.parison.map.api.Maps;
import de.splatgames.parison.map.api.VariantValues;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.character.CharacterValues;
import de.splatgames.parison.npc.api.character.Home;
import de.splatgames.parison.npc.api.reference.CharacterRef;
import de.splatgames.parison.npc.api.schedule.NoPlanOutcome;
import de.splatgames.parison.npc.api.schedule.Plan;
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
import de.splatgames.parison.npc.inherit.Archetypes;
import de.splatgames.parison.npc.inherit.Break;
import de.splatgames.parison.npc.inherit.Inheritance;
import de.splatgames.parison.npc.inherit.Resolution;
import de.splatgames.parison.world.api.World;
import de.splatgames.parison.world.api.calendar.DayWindow;
import de.splatgames.parison.world.api.calendar.GameTime;
import de.splatgames.parison.world.api.condition.Condition;
import de.splatgames.parison.world.api.condition.ConditionScope;
import de.splatgames.parison.world.api.condition.Truth;
import de.splatgames.parison.world.api.situation.Situation;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Simulates the schedules of one project's characters against its world and maps, as {@link Schedules} describes.
 *
 * <p>The service reads a snapshot: the documents it was made from. It resolves each character's values through its
 * archetypes once and remembers them; a simulated day asks the world and the maps afresh. It is safe to use from
 * several threads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ScheduleService implements Schedules {

    /**
     * The tolerance that keeps a walk of a whole number of minutes from rounding up a minute.
     */
    private static final double MINUTE_TOLERANCE = 1e-9;

    /**
     * The characters by document id, in the project's order.
     */
    @NotNull
    private final Map<String, CharacterContent> characters;

    /**
     * The project's archetypes.
     */
    @NotNull
    private final Archetypes archetypes;

    /**
     * The world the days are decided in.
     */
    @NotNull
    private final World world;

    /**
     * The maps the characters walk.
     */
    @NotNull
    private final Maps maps;

    /**
     * What characters and archetypes asked for so far inherit, by document id.
     */
    @NotNull
    private final Map<String, Optional<Resolution>> resolved = new ConcurrentHashMap<>();

    /**
     * Creates the service.
     *
     * @param characters the characters by document id, in the project's order
     * @param archetypes the archetypes
     * @param world      the world
     * @param maps       the maps
     */
    private ScheduleService(@NotNull final Map<String, CharacterContent> characters,
                            @NotNull final Archetypes archetypes, @NotNull final World world,
                            @NotNull final Maps maps) {
        this.characters = characters;
        this.archetypes = archetypes;
        this.world = world;
        this.maps = maps;
    }

    /**
     * Returns the schedules of a project's characters.
     *
     * @param documents the project's documents, characters and archetypes among them
     * @param world     the project's world
     * @param maps      the project's maps
     * @return the service
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static ScheduleService of(@NotNull final ProjectDocuments documents, @NotNull final World world,
                                     @NotNull final Maps maps) {
        final Map<String, CharacterContent> characters = new LinkedHashMap<>();
        for (final ProjectDocument<CharacterContent> document : documents.documents(NpcApi.CHARACTER)) {
            characters.putIfAbsent(document.id(), document.content());
        }
        return new ScheduleService(characters, Archetypes.of(documents), Objects.requireNonNull(world, "world"),
                Objects.requireNonNull(maps, "maps"));
    }

    /**
     * Returns the ids of the project's characters, in the project's order.
     *
     * @return the ids
     */
    @NotNull
    public List<String> characters() {
        return List.copyOf(this.characters.keySet());
    }

    /**
     * Simulates one character's day.
     *
     * @param character   the character
     * @param day         the game day
     * @param assumptions what differs from the world's start values
     * @return the day, or empty if the character does not exist
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Override
    public Optional<ScheduleDay> day(@NotNull final CharacterRef character, final long day,
                                     @NotNull final Assumptions assumptions) {
        Objects.requireNonNull(character, "character");
        return this.days(List.of(character.character().id()), day, assumptions).stream().findFirst();
    }

    /**
     * Simulates several characters' days with one view of the day.
     *
     * @param ids         the character document ids; ids of no character are skipped
     * @param day         the game day
     * @param assumptions what differs from the world's start values
     * @return the days, in the order of the ids
     * @throws NullPointerException if an argument or an id is {@code null}
     */
    @NotNull
    public List<ScheduleDay> days(@NotNull final List<String> ids, final long day,
                                  @NotNull final Assumptions assumptions) {
        return this.simulate(ids, day, assumptions).stream().map(Simulated::day).toList();
    }

    /**
     * Simulates several characters' days as {@link #days(List, long, Assumptions)} does, and keeps what
     * {@link WhereaboutsService} needs to say why a character is nowhere.
     *
     * @param ids         the character document ids; ids of no character are skipped
     * @param day         the game day
     * @param assumptions what differs from the world's start values
     * @return the days, in the order of the ids
     * @throws NullPointerException if an argument or an id is {@code null}
     */
    @NotNull
    List<Simulated> simulate(@NotNull final List<String> ids, final long day,
                             @NotNull final Assumptions assumptions) {
        Objects.requireNonNull(ids, "ids");
        Objects.requireNonNull(assumptions, "assumptions");
        final int start = this.world.settings().calendar().day().start();
        final Situation situation = assumptions.over(this.world.situation(new GameTime(day, start)));
        final VariantValues values = this.world.variantValues(situation);
        final Router router = new Router(this.maps, values);
        final List<Simulated> days = new ArrayList<>();
        for (final String id : ids) {
            if (this.characters.containsKey(Objects.requireNonNull(id, "id"))) {
                days.add(new Day(id, day, start, situation, values, router).simulate());
            }
        }
        return days;
    }

    /**
     * Returns where a character is at a moment: the moment is placed on the game day whose window holds it.
     *
     * @param character   the character
     * @param time        the moment, any day and minute
     * @param assumptions what differs from the world's start values
     * @return the position, or empty if the character does not exist or is not in the world then
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Override
    public Optional<Position> placeAt(@NotNull final CharacterRef character, @NotNull final GameTime time,
                                      @NotNull final Assumptions assumptions) {
        final Moment moment = this.moment(time);
        return this.day(character, moment.day(), assumptions).flatMap(day -> day.positionAt(moment.minute()));
    }

    /**
     * Returns who is on a map at a moment, in the project's order of characters.
     *
     * @param map         the map
     * @param time        the moment, any day and minute
     * @param assumptions what differs from the world's start values
     * @return the characters there and their positions
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Override
    public List<Presence> presentOn(@NotNull final DocumentRef map, @NotNull final GameTime time,
                                    @NotNull final Assumptions assumptions) {
        Objects.requireNonNull(map, "map");
        final Moment moment = this.moment(time);
        final List<Presence> present = new ArrayList<>();
        for (final ScheduleDay day : this.days(this.characters(), moment.day(), assumptions)) {
            day.positionAt(moment.minute())
                    .filter(position -> position.map().equals(map))
                    .ifPresent(position -> present.add(new Presence(day.character(), position)));
        }
        return present;
    }

    /**
     * Places a time on its game day: the day whose window holds it, and the minute on that day's axis.
     *
     * @param time the time
     * @return the game day and minute
     */
    @NotNull
    Moment moment(@NotNull final GameTime time) {
        final int start = this.world.settings().calendar().day().start();
        final long absolute = Objects.requireNonNull(time, "time").absoluteMinute();
        final long day = Math.floorDiv(absolute - start, DayWindow.MINUTES_PER_DAY);
        return new Moment(day, (int) (absolute - day * DayWindow.MINUTES_PER_DAY));
    }

    /**
     * Returns a character's or archetype's values after inheritance.
     *
     * @param id the document id
     * @return the values, or empty if no such character or archetype exists
     */
    @NotNull
    private Optional<CharacterValues> values(@NotNull final String id) {
        return this.resolution(id).map(Resolution::values);
    }

    /**
     * Returns what a character or archetype inherits.
     *
     * @param id the document id
     * @return the resolution, or empty if no such character or archetype exists
     */
    @NotNull
    private Optional<Resolution> resolution(@NotNull final String id) {
        return this.resolved.computeIfAbsent(id, key -> Optional.ofNullable(this.characters.get(key))
                .or(() -> this.archetypes.find(key))
                .map(content -> Inheritance.resolve(key, content, this.archetypes)));
    }

    /**
     * Returns a character's or archetype's schedule after inheritance.
     *
     * @param id the document id
     * @return the schedule, or empty if no such character or archetype exists
     */
    @NotNull
    private Optional<Schedule> schedule(@NotNull final String id) {
        return this.values(id).map(values -> values.schedule().orElse(Schedule.EMPTY));
    }

    /**
     * Returns how many minutes a walk takes.
     *
     * @param cost             the walk's length in cells
     * @param speed            the walk speed in cells per second
     * @param secondsPerMinute the real seconds of a game minute, from the world's calendar
     * @return the minutes, rounded up
     */
    static long minutes(final double cost, final double speed, final double secondsPerMinute) {
        return (long) Math.ceil(cost / (speed * secondsPerMinute) - MINUTE_TOLERANCE);
    }

    /**
     * A time placed on its game day.
     *
     * @param day    the game day
     * @param minute the minute on the day's axis
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Moment(long day, int minute) {
    }

    /**
     * A simulated day and what it does not say itself.
     *
     * @param day      the day
     * @param homeLost whether the character is nowhere and the home that applies names no place any more
     * @param guessed  whether the day rests on values that are only empty because an archetype is missing
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Simulated(@NotNull ScheduleDay day, boolean homeLost, boolean guessed) {
    }

    /**
     * One character's day being simulated.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class Day {

        /**
         * The character's document id.
         */
        @NotNull
        private final String id;

        /**
         * The game day.
         */
        private final long day;

        /**
         * The minute the day starts.
         */
        private final int start;

        /**
         * The minute the next day starts.
         */
        private final int end;

        /**
         * The situation at the day's start.
         */
        @NotNull
        private final Situation situation;

        /**
         * The day's variant values.
         */
        @NotNull
        private final VariantValues values;

        /**
         * The router of the day.
         */
        @NotNull
        private final Router router;

        /**
         * The spans so far.
         */
        @NotNull
        private final List<Span> spans = new ArrayList<>();

        /**
         * The misses so far.
         */
        @NotNull
        private final List<Miss> misses = new ArrayList<>();

        /**
         * Creates the simulation of one day.
         *
         * @param id        the character's document id
         * @param day       the game day
         * @param start     the minute the day starts
         * @param situation the situation at the day's start
         * @param values    the day's variant values
         * @param router    the router of the day
         */
        Day(@NotNull final String id, final long day, final int start, @NotNull final Situation situation,
            @NotNull final VariantValues values, @NotNull final Router router) {
            this.id = id;
            this.day = day;
            this.start = start;
            this.end = start + DayWindow.MINUTES_PER_DAY;
            this.situation = situation;
            this.values = values;
            this.router = router;
        }

        /**
         * Simulates the day.
         *
         * @return the day
         */
        @NotNull
        Simulated simulate() {
            final Resolution resolution = ScheduleService.this.resolution(this.id).orElseThrow();
            final CharacterValues character = resolution.values();
            final Optional<Home> home = character.homes().orElse(List.of()).stream()
                    .filter(candidate -> this.holds(candidate.when()))
                    .findFirst();
            final PlanChoice choice;
            final List<Stop> stops;
            final Optional<PlanSet> set = ScheduleService.this.schedule(this.id).orElse(Schedule.EMPTY).planSets()
                    .stream()
                    .filter(candidate -> this.holds(candidate.when()))
                    .findFirst();
            final Optional<Plan> plan = set.flatMap(s -> s.plans().stream()
                    .filter(candidate -> this.holds(candidate.when()))
                    .findFirst());
            if (set.isEmpty()) {
                choice = new PlanChoice.NoPlan(Optional.empty(), Optional.empty(), NoPlanReason.NO_PLAN_SET,
                        NoPlanOutcome.STAY_HOME);
                stops = List.of();
            } else if (plan.isEmpty()) {
                choice = new PlanChoice.NoPlan(Optional.of(set.get().id()), Optional.empty(), NoPlanReason.NO_PLAN,
                        set.get().onNoPlan());
                stops = List.of();
            } else {
                final PlanReuse.Expansion expansion = PlanReuse.expand(this.id, plan.get(),
                        ScheduleService.this::schedule);
                choice = expansion.reached()
                        ? new PlanChoice.Planned(set.get().id(), plan.get().id(), expansion.reused())
                        : new PlanChoice.NoPlan(Optional.of(set.get().id()), Optional.of(plan.get().id()),
                        expansion.failure().orElseThrow(), set.get().onNoPlan());
                stops = expansion.stops();
            }
            final double speed = character.walkSpeed()
                    .filter(value -> Double.isFinite(value) && value > 0.0)
                    .orElse(DEFAULT_WALK_SPEED);
            switch (choice) {
                case PlanChoice.NoPlan none when none.outcome() == NoPlanOutcome.STAY_HOME -> this.stayHome(home);
                case PlanChoice.NoPlan ignored -> {
                    // Absent: the character is not in the world today.
                }
                case PlanChoice.Planned ignored -> this.follow(home, stops, speed);
            }
            final boolean homeLost = this.spans.isEmpty() && home.isPresent()
                    && ScheduleService.this.maps.location(home.get().at()).isEmpty();
            // Only a planned day has ways, and only ways need the walk speed.
            final boolean guessed = resolution.broken().filter(b -> b.kind() == Break.Kind.MISSING).isPresent()
                    && (character.homes().isEmpty() || character.schedule().isEmpty()
                    || (character.walkSpeed().isEmpty() && choice instanceof PlanChoice.Planned));
            return new Simulated(new ScheduleDay(CharacterRef.of(this.id), this.day, this.start, this.end, this.values,
                    choice, this.spans, this.misses), homeLost, guessed);
        }

        /**
         * Keeps the character at home the whole day.
         *
         * @param home the home that applies, or empty
         */
        private void stayHome(@NotNull final Optional<Home> home) {
            final Optional<Location> place = home.flatMap(h -> ScheduleService.this.maps.location(h.at()));
            if (place.isEmpty()) {
                this.misses.add(new Miss(Optional.empty(), MissReason.NO_HOME));
                return;
            }
            this.spans.add(visit(place.get(), this.start, this.end, null));
        }

        /**
         * Tells why a reference leads to no place.
         *
         * @param at a reference that names no location
         * @return {@link MissReason#NOT_A_PLACE} if its object still exists, else {@link MissReason#PLACE_MISSING}
         */
        @NotNull
        private MissReason lost(@NotNull final LocationRef at) {
            return ScheduleService.this.maps.object(at).isPresent() ? MissReason.NOT_A_PLACE
                    : MissReason.PLACE_MISSING;
        }

        /**
         * Walks the plan's stops.
         *
         * @param home  the home that applies, or empty
         * @param stops the stops
         * @param speed the walk speed in cells per second
         */
        private void follow(@NotNull final Optional<Home> home, @NotNull final List<Stop> stops,
                            final double speed) {
            Location place = null;
            Stop at = null;
            int first = 0;
            if (home.isPresent()) {
                place = ScheduleService.this.maps.location(home.get().at()).orElse(null);
                if (place == null) {
                    this.misses.add(new Miss(Optional.empty(), this.lost(home.get().at())));
                }
            }
            if (place == null) {
                while (first < stops.size() && place == null) {
                    final Stop stop = stops.get(first++);
                    place = ScheduleService.this.maps.location(stop.at()).orElse(null);
                    if (place == null) {
                        this.misses.add(new Miss(Optional.of(stop.id()), this.lost(stop.at())));
                    } else {
                        at = stop;
                    }
                }
                if (place == null) {
                    this.misses.add(new Miss(Optional.empty(), MissReason.NO_HOME));
                    return;
                }
            }
            int since = this.start;
            for (int index = first; index < stops.size(); index++) {
                final Stop stop = stops.get(index);
                final Optional<Location> goal = ScheduleService.this.maps.location(stop.at());
                if (goal.isEmpty()) {
                    this.misses.add(new Miss(Optional.of(stop.id()), this.lost(stop.at())));
                    continue;
                }
                final Optional<Router.Way> way = this.router.way(mapOf(place.ref()), place.cell(),
                        mapOf(goal.get().ref()), goal.get().cell());
                if (way.isEmpty()) {
                    this.misses.add(new Miss(Optional.of(stop.id()), MissReason.UNREACHABLE));
                    continue;
                }
                final long minutes = minutes(way.get().cost(), speed,
                        ScheduleService.this.world.settings().calendar().secondsPerGameMinute());
                final long intended = stop.time() instanceof StopTime.LeaveAt(final int minute) ? minute
                        : stop.time().minute() - minutes;
                final long departure = Math.max(intended, since);
                if (departure + minutes > this.end) {
                    this.misses.add(new Miss(Optional.of(stop.id()), MissReason.TOO_FAR));
                    continue;
                }
                this.spans.add(visit(place, since, (int) departure, at));
                this.spans.add(new Span.Walk(stop.id(), (int) departure, (int) (departure + minutes),
                        (int) (departure - intended), way.get().cost(), way.get().stretches()));
                since = (int) (departure + minutes);
                place = goal.get();
                at = stop;
            }
            this.spans.add(visit(place, since, this.end, at));
        }

        /**
         * Tells whether a condition holds at the day's start for the character.
         *
         * @param condition the condition
         * @return whether it is true; an unknown condition does not hold
         */
        private boolean holds(@NotNull final Condition condition) {
            return ScheduleService.this.world.test(condition, this.situation,
                    ConditionScope.of(DocumentRef.of(this.id))) == Truth.TRUE;
        }

        /**
         * Returns a visit.
         *
         * @param place the place
         * @param from  when it begins
         * @param until when it ends
         * @param stop  the stop the place belongs to, or {@code null} for home
         * @return the visit
         */
        @NotNull
        private static Span.Visit visit(@NotNull final Location place, final int from, final int until,
                                        @Nullable final Stop stop) {
            return new Span.Visit(place.ref(), place.cell(), from, until,
                    Optional.ofNullable(stop).map(Stop::id),
                    Optional.ofNullable(stop).flatMap(Stop::facing),
                    Optional.ofNullable(stop).flatMap(Stop::activity));
        }

        /**
         * Returns the id of a location's map.
         *
         * @param ref the location
         * @return the map document's id
         */
        @NotNull
        private static String mapOf(@NotNull final LocationRef ref) {
            return ref.map().id();
        }
    }
}
