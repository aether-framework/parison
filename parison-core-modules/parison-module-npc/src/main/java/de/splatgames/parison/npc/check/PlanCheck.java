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

import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.Maps;
import de.splatgames.parison.module.api.check.CheckContext;
import de.splatgames.parison.module.api.check.Place;
import de.splatgames.parison.module.api.check.Problem;
import de.splatgames.parison.module.api.check.ProjectCheck;
import de.splatgames.parison.module.api.check.Severity;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.appearance.Appearance;
import de.splatgames.parison.npc.api.appearance.Variant;
import de.splatgames.parison.npc.api.cast.Activity;
import de.splatgames.parison.npc.api.cast.CastContent;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.character.CharacterValues;
import de.splatgames.parison.npc.api.reference.ActivityRef;
import de.splatgames.parison.npc.api.reference.ArchetypeRef;
import de.splatgames.parison.npc.api.rig.RigContent;
import de.splatgames.parison.npc.api.schedule.Plan;
import de.splatgames.parison.npc.api.schedule.PlanBody;
import de.splatgames.parison.npc.api.schedule.PlanSet;
import de.splatgames.parison.npc.api.schedule.Schedule;
import de.splatgames.parison.npc.api.schedule.Stop;
import de.splatgames.parison.npc.inherit.Archetypes;
import de.splatgames.parison.npc.inherit.Inheritance;
import de.splatgames.parison.npc.schedule.PlanReuse;
import de.splatgames.parison.npc.schedule.explain.ScheduleWords;
import de.splatgames.parison.npc.schedule.explain.Words;
import de.splatgames.parison.world.api.World;
import de.splatgames.parison.world.api.WorldApi;
import de.splatgames.parison.world.api.calendar.GameTime;
import de.splatgames.parison.world.api.condition.Condition;
import de.splatgames.parison.world.api.condition.ConditionScope;
import de.splatgames.parison.world.api.condition.Terms;
import de.splatgames.parison.world.api.condition.Truth;
import de.splatgames.parison.world.api.situation.Situation;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Checks what can be told from the schedules as written, without simulating a day: stops out of time order, plan
 * sets and plans that never apply, activities whose animation the character's rig lacks, and archetypes more
 * characters are made from than they allow.
 *
 * <p>Whether a plan set or plan never applies is decided only where it can be: when its condition and the conditions
 * before it ask about the weekday, the period and the day of the period alone, every day of one full turn of the
 * calendar is tested. A condition that asks about a flag, a variable or a place depends on how the game is played and
 * is left undecided.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class PlanCheck implements ProjectCheck {

    /**
     * The longest calendar turn, in days, tested for plans that never apply.
     */
    static final long MAX_TURN = 4000;

    /**
     * The problem code of a stop earlier than the stop before it.
     */
    @NotNull
    public static final String TIME_ORDER = "schedule-time-order";

    /**
     * The problem code of a plan set that never applies.
     */
    @NotNull
    public static final String SET_DEAD = "schedule-set-dead";

    /**
     * The problem code of a plan that never applies.
     */
    @NotNull
    public static final String PLAN_DEAD = "schedule-plan-dead";

    /**
     * The problem code of an activity whose animation the rig lacks.
     */
    @NotNull
    public static final String ANIMATION_MISSING = "activity-animation-missing";

    /**
     * The problem code of an archetype more characters are made from than it allows.
     */
    @NotNull
    public static final String LIMIT_EXCEEDED = "archetype-limit-exceeded";

    /**
     * What a reader reads for a rig they may not read.
     */
    @NotNull
    private static final String HIDDEN_RIG = "a rig you cannot see";

    /**
     * The condition terms that ask about the calendar alone.
     */
    @NotNull
    private static final Set<String> CALENDAR_TERMS = Set.of(Terms.WEEKDAY, Terms.PERIOD, Terms.PERIOD_DAY);

    /**
     * Creates the check.
     */
    public PlanCheck() {
        // No state: every run reads the documents and services it is given.
    }

    /**
     * Checks the project's schedules as written.
     *
     * @param context the project's documents and services, and where to report
     * @throws NullPointerException if {@code context} is {@code null}
     */
    @Override
    public void check(@NotNull final CheckContext context) {
        Objects.requireNonNull(context, "context");
        final Optional<World> world = context.services().find(WorldApi.WORLD_SERVICE);
        final Optional<Maps> maps = context.services().find(MapApi.MAPS);
        if (world.isEmpty() || maps.isEmpty()) {
            return;
        }
        problems(context.documents(), world.get(), maps.get()).forEach(context::report);
    }

    /**
     * Returns the problems of a project's schedules as written.
     *
     * @param documents the project's documents
     * @param world     the world
     * @param maps      the maps
     * @return the problems: time order, plan sets and plans that never apply, missing animations, exceeded limits
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    public static List<Problem> problems(@NotNull final ProjectDocuments documents, @NotNull final World world,
                                         @NotNull final Maps maps) {
        final ScheduleWords words = ScheduleWords.mentioning(documents, world, maps);
        final List<Problem> problems = new ArrayList<>();
        final List<Situation> turn = turn(world);
        for (final ProjectDocument<CharacterContent> document : SchedulePlaces.characters(documents)) {
            final Optional<Schedule> schedule = document.content().values().schedule();
            if (schedule.isPresent()) {
                timeOrder(document, schedule.get(), words, problems);
                if (!turn.isEmpty()) {
                    dead(document, schedule.get(), world, turn, words, problems);
                }
            }
        }
        animations(documents, words, problems);
        limits(documents, words, problems);
        return List.copyOf(problems);
    }

    /**
     * Returns the situations at the start of every day of one calendar turn.
     *
     * @param world the world
     * @return the situations, or none if the turn is longer than {@value #MAX_TURN} days
     */
    @NotNull
    private static List<Situation> turn(@NotNull final World world) {
        final long days = CheckDays.turn(world.settings().calendar());
        if (days > MAX_TURN) {
            return List.of();
        }
        final int start = world.settings().calendar().day().start();
        final List<Situation> turn = new ArrayList<>();
        for (long day = 0; day < days; day++) {
            turn.add(world.situation(new GameTime(day, start)));
        }
        return turn;
    }

    /**
     * Reports every stop that is earlier than the stop before it.
     *
     * @param document the character or archetype
     * @param schedule its own schedule
     * @param words    the project's words
     * @param problems where to report
     */
    private static void timeOrder(@NotNull final ProjectDocument<CharacterContent> document,
                                  @NotNull final Schedule schedule, @NotNull final ScheduleWords words,
                                  @NotNull final List<Problem> problems) {
        for (final PlanSet set : schedule.planSets()) {
            for (final Plan plan : set.plans()) {
                if (!(plan.body() instanceof final PlanBody.Stops body)) {
                    continue;
                }
                for (int index = 1; index < body.stops().size(); index++) {
                    final Stop previous = body.stops().get(index - 1);
                    final Stop stop = body.stops().get(index);
                    if (stop.time().minute() < previous.time().minute()) {
                        final Words message = timeOrderMessage(words.character(document.id()), plan, stop, previous,
                                words);
                        problems.add(words.problem(TIME_ORDER, Severity.WARNING, message,
                                Place.of(document, SchedulePlaces.stopPath(set, plan, stop))));
                    }
                }
            }
        }
    }

    /**
     * Returns the message of a stop earlier than the stop before it.
     *
     * @param who      the character or archetype
     * @param plan     the plan
     * @param stop     the stop
     * @param previous the stop before it
     * @param words    the project's words
     * @return the message
     */
    @NotNull
    static Words timeOrderMessage(@NotNull final Words who, @NotNull final Plan plan, @NotNull final Stop stop,
                                  @NotNull final Stop previous, @NotNull final ScheduleWords words) {
        final Words at = words.place(stop.at());
        final Words time = ScheduleWords.clock(stop.time().minute());
        final Words before = ScheduleWords.clock(previous.time().minute());
        return new Words(
                "In the plan '" + plan.name() + "' of " + who.en() + ", the stop at " + at.en() + " is at "
                        + time.en() + ", before the stop ahead of it at " + before.en()
                        + ". Stops follow each other in time: change the time or the order.",
                "Im Plan „" + plan.name() + "“ von " + who.de() + " liegt der Halt bei " + at.de() + " um "
                        + time.de() + ", vor dem Halt davor um " + before.de()
                        + ". Halte folgen zeitlich aufeinander: ändere die Zeit oder die Reihenfolge.",
                who.ja() + "の予定「" + plan.name() + "」で、" + at.ja() + "の立ち寄りが" + time.ja() + "になっており、"
                        + "前の立ち寄り（" + before.ja() + "）より早くなっています。時刻か順序を直してください。");
    }

    /**
     * Reports the plan sets and plans that apply on no day of the calendar turn, where that can be decided.
     *
     * @param document the character or archetype
     * @param schedule its own schedule
     * @param world    the world
     * @param turn     the situations of one calendar turn
     * @param words    the project's words
     * @param problems where to report
     */
    private static void dead(@NotNull final ProjectDocument<CharacterContent> document,
                             @NotNull final Schedule schedule, @NotNull final World world,
                             @NotNull final List<Situation> turn, @NotNull final ScheduleWords words,
                             @NotNull final List<Problem> problems) {
        final ConditionScope scope = ConditionScope.of(DocumentRef.of(document.id()));
        final List<PlanSet> sets = schedule.planSets();
        int decidable = 0;
        while (decidable < sets.size() && calendarOnly(sets.get(decidable).when())) {
            decidable++;
        }
        final Map<String, Integer> chosenSets = new HashMap<>();
        final Map<String, Integer> chosenPlans = new HashMap<>();
        for (final Situation situation : turn) {
            for (int index = 0; index < decidable; index++) {
                final PlanSet set = sets.get(index);
                if (world.test(set.when(), situation, scope) == Truth.TRUE) {
                    chosenSets.merge(set.id(), 1, Integer::sum);
                    choosePlan(set, world, situation, scope, chosenPlans);
                    break;
                }
            }
        }
        final Words who = words.character(document.id());
        for (int index = 0; index < decidable; index++) {
            final PlanSet set = sets.get(index);
            if (!chosenSets.containsKey(set.id())) {
                problems.add(words.problem(SET_DEAD, Severity.WARNING,
                        setDeadMessage(who, set, turn.size()),
                        Place.of(document, SchedulePlaces.setPath(set))));
                continue;
            }
            for (final Plan plan : set.plans()) {
                if (!calendarOnly(plan.when())) {
                    break;
                }
                if (!chosenPlans.containsKey(plan.id())) {
                    problems.add(words.problem(PLAN_DEAD, Severity.WARNING,
                            planDeadMessage(who, set, plan, turn.size()),
                            Place.of(document, SchedulePlaces.planPath(set, plan))));
                }
            }
        }
    }

    /**
     * Counts the plan a chosen plan set picks on a day, if one of its leading calendar-only plans holds.
     *
     * @param set       the chosen plan set
     * @param world     the world
     * @param situation the day's situation
     * @param scope     the character
     * @param chosen    the counts by plan id
     */
    private static void choosePlan(@NotNull final PlanSet set, @NotNull final World world,
                                   @NotNull final Situation situation, @NotNull final ConditionScope scope,
                                   @NotNull final Map<String, Integer> chosen) {
        for (final Plan plan : set.plans()) {
            if (!calendarOnly(plan.when())) {
                return;
            }
            if (world.test(plan.when(), situation, scope) == Truth.TRUE) {
                chosen.merge(plan.id(), 1, Integer::sum);
                return;
            }
        }
    }

    /**
     * Returns the message of a plan set that never applies.
     *
     * @param who  the character or archetype
     * @param set  the plan set
     * @param days the days of the calendar turn
     * @return the message
     */
    @NotNull
    static Words setDeadMessage(@NotNull final Words who, @NotNull final PlanSet set, final int days) {
        return new Words(
                "The plan set '" + set.name() + "' of " + who.en() + " never applies: on none of the " + days
                        + " days of a calendar turn does its condition hold while no plan set before it does.",
                "Die Planreihe „" + set.name() + "“ von " + who.de() + " greift nie: An keinem der " + days
                        + " Tage eines Kalenderdurchlaufs gilt ihre Bedingung, ohne dass eine Planreihe davor greift.",
                who.ja() + "のプランセット「" + set.name() + "」は一度も使われません。暦が一巡する" + days
                        + "日のどの日も、前のプランセットが使われずにこの条件が成り立つ日がありません。");
    }

    /**
     * Returns the message of a plan that never applies.
     *
     * @param who  the character or archetype
     * @param set  the plan set holding the plan
     * @param plan the plan
     * @param days the days of the calendar turn
     * @return the message
     */
    @NotNull
    static Words planDeadMessage(@NotNull final Words who, @NotNull final PlanSet set, @NotNull final Plan plan,
                                 final int days) {
        return new Words(
                "The plan '" + plan.name() + "' in the plan set '" + set.name() + "' of " + who.en()
                        + " never applies: on none of the " + days + " days of a calendar turn on which the plan set"
                        + " applies does its condition hold while no plan before it does.",
                "Der Plan „" + plan.name() + "“ in der Planreihe „" + set.name() + "“ von " + who.de()
                        + " greift nie: An keinem der " + days + " Tage eines Kalenderdurchlaufs, an denen die"
                        + " Planreihe greift, gilt seine Bedingung, ohne dass ein Plan davor greift.",
                who.ja() + "のプランセット「" + set.name() + "」の予定「" + plan.name() + "」は一度も使われません。暦が一巡する"
                        + days + "日のうち、前の予定が使われずにこの条件が成り立つ日がありません。");
    }

    /**
     * Tells whether a condition asks about the calendar alone.
     *
     * @param condition the condition
     * @return whether every term in it is a weekday, period or day-of-period term
     */
    @Contract(pure = true)
    static boolean calendarOnly(@NotNull final Condition condition) {
        return switch (condition) {
            case Condition.All all -> all.conditions().stream().allMatch(PlanCheck::calendarOnly);
            case Condition.Any any -> any.conditions().stream().allMatch(PlanCheck::calendarOnly);
            case Condition.Not not -> calendarOnly(not.condition());
            case Condition.Term term -> CALENDAR_TERMS.contains(term.term());
        };
    }

    /**
     * Reports every stop whose activity's animation a rig of the character's looks lacks, once per character and
     * stop.
     *
     * @param documents the project's documents
     * @param words     the project's words
     * @param problems  where to report
     */
    private static void animations(@NotNull final ProjectDocuments documents, @NotNull final ScheduleWords words,
                                   @NotNull final List<Problem> problems) {
        final Map<String, RigContent> rigs = byId(documents.documents(NpcApi.RIG));
        final Map<String, CastContent> casts = byId(documents.documents(NpcApi.CAST));
        final Archetypes archetypes = Archetypes.of(documents);
        final Map<String, Optional<Schedule>> resolved = new HashMap<>();
        final Map<String, CharacterContent> contents = new HashMap<>();
        for (final ProjectDocument<CharacterContent> document : SchedulePlaces.characters(documents)) {
            contents.putIfAbsent(document.id(), document.content());
        }
        final SchedulePlaces places = SchedulePlaces.of(documents);
        for (final ProjectDocument<CharacterContent> document : documents.documents(NpcApi.CHARACTER)) {
            final CharacterValues values = Inheritance.resolve(document.id(), document.content(), archetypes)
                    .values();
            final Map<String, RigContent> used = usedRigs(values.appearance(), rigs);
            if (used.isEmpty()) {
                continue;
            }
            final Set<String> reported = new LinkedHashSet<>();
            for (final PlanSet set : values.schedule().orElse(Schedule.EMPTY).planSets()) {
                for (final Plan plan : set.plans()) {
                    final List<Stop> stops = PlanReuse.expand(document.id(), plan, id -> resolved.computeIfAbsent(id,
                            key -> Optional.ofNullable(contents.get(key)).map(content -> Inheritance.resolve(key,
                                    content, archetypes).values().schedule().orElse(Schedule.EMPTY)))).stops();
                    for (final Stop stop : stops) {
                        final Optional<Activity> activity = stop.activity().flatMap(ref -> activity(ref, casts));
                        if (activity.isEmpty() || reported.contains(stop.id())) {
                            continue;
                        }
                        final List<String> lacking = new ArrayList<>();
                        used.forEach((id, rig) -> {
                            if (rig.animation(activity.get().key()).isEmpty()) {
                                lacking.add(id);
                            }
                        });
                        if (!lacking.isEmpty()) {
                            reported.add(stop.id());
                            final Place place = places.find(stop.id()).orElse(Place.of(document,
                                    SchedulePlaces.SCHEDULE));
                            problems.add(words.problem(ANIMATION_MISSING, Severity.WARNING,
                                    animationMessage(words.character(document.id()), activity.get(),
                                            words.place(stop.at()), names(lacking, documents, words)),
                                    place));
                        }
                    }
                }
            }
        }
    }

    /**
     * Returns the rigs a character's looks use, by document id, leaving out rigs that are gone.
     *
     * @param appearance the character's appearance
     * @param rigs       the project's rigs by id
     * @return the rigs in use, base look first
     */
    @NotNull
    private static Map<String, RigContent> usedRigs(@NotNull final Optional<Appearance> appearance,
                                                    @NotNull final Map<String, RigContent> rigs) {
        final Map<String, RigContent> used = new LinkedHashMap<>();
        appearance.ifPresent(found -> {
            final List<String> ids = new ArrayList<>();
            ids.add(found.look().rig().rig().id());
            for (final Variant variant : found.variants()) {
                ids.add(variant.look().rig().rig().id());
            }
            for (final String id : ids) {
                final RigContent rig = rigs.get(id);
                if (rig != null) {
                    used.putIfAbsent(id, rig);
                }
            }
        });
        return used;
    }

    /**
     * Finds the activity an activity reference names.
     *
     * @param ref   the reference
     * @param casts the project's casts by id
     * @return the activity, or empty if its cast or the activity is gone
     */
    @NotNull
    private static Optional<Activity> activity(@NotNull final ActivityRef ref,
                                               @NotNull final Map<String, CastContent> casts) {
        return Optional.ofNullable(casts.get(ref.cast().id())).flatMap(cast -> cast.activities().stream()
                .filter(activity -> activity.id().equals(ref.activity())).findFirst());
    }

    /**
     * Returns the names of documents, quoted and joined.
     *
     * @param ids       the document ids
     * @param documents the project's documents
     * @param words     the project's words, which name the rigs through mentions in a check
     * @return the names
     */
    @NotNull
    private static String names(@NotNull final List<String> ids, @NotNull final ProjectDocuments documents,
                                @NotNull final ScheduleWords words) {
        final Map<String, String> names = new HashMap<>();
        for (final ProjectDocument<RigContent> rig : documents.documents(NpcApi.RIG)) {
            names.put(rig.id(), rig.name());
        }
        return String.join(", ", ids.stream().map(id -> words.mention(DocumentRef.of(id), "'"
                + names.getOrDefault(id, id) + "'", HIDDEN_RIG).en()).toList());
    }

    /**
     * Returns the message of an activity whose animation rigs lack.
     *
     * @param who      the character
     * @param activity the activity
     * @param at       the stop's place
     * @param rigs     the names of the rigs lacking the animation
     * @return the message
     */
    @NotNull
    static Words animationMessage(@NotNull final Words who, @NotNull final Activity activity, @NotNull final Words at,
                                  @NotNull final String rigs) {
        return new Words(
                who.en() + " does '" + activity.name() + "' at " + at.en() + ", but the rig " + rigs
                        + " has no animation '" + activity.key() + "'. Add the animation to the rig.",
                who.de() + " macht bei " + at.de() + " „" + activity.name() + "“, aber das Rig " + rigs
                        + " hat keine Animation „" + activity.key() + "“. Füge die Animation dem Rig hinzu.",
                who.ja() + "は" + at.ja() + "で「" + activity.name() + "」をしますが、リグ" + rigs + "にアニメーション「"
                        + activity.key() + "」がありません。リグにアニメーションを追加してください。");
    }

    /**
     * Reports every archetype more characters are made from than its instance limit allows.
     *
     * @param documents the project's documents
     * @param words     the project's words
     * @param problems  where to report
     */
    private static void limits(@NotNull final ProjectDocuments documents, @NotNull final ScheduleWords words,
                               @NotNull final List<Problem> problems) {
        final Map<String, Integer> made = new HashMap<>();
        for (final ProjectDocument<CharacterContent> character : documents.documents(NpcApi.CHARACTER)) {
            character.content().inherits().map(ArchetypeRef::archetype).map(DocumentRef::id)
                    .ifPresent(id -> made.merge(id, 1, Integer::sum));
        }
        for (final ProjectDocument<CharacterContent> archetype : documents.documents(NpcApi.ARCHETYPE)) {
            if (archetype.content().instanceLimit().isEmpty()) {
                continue;
            }
            final int limit = archetype.content().instanceLimit().getAsInt();
            final int count = made.getOrDefault(archetype.id(), 0);
            if (count > limit) {
                problems.add(words.problem(LIMIT_EXCEEDED, Severity.ERROR,
                        limitMessage(words.character(archetype.id()), count, limit),
                        Place.of(archetype, DocumentPath.ROOT.property("instanceLimit"))));
            }
        }
    }

    /**
     * Returns the message of an archetype more characters are made from than it allows.
     *
     * @param archetype the archetype
     * @param count     how many characters are made from it
     * @param limit     how many it allows
     * @return the message
     */
    @NotNull
    static Words limitMessage(@NotNull final Words archetype, final int count, final int limit) {
        return new Words(
                count + " characters are made from the archetype " + archetype.en() + ", but it allows at most "
                        + limit + ". Raise the limit or make some of them from another archetype.",
                count + " Figuren basieren auf dem Archetyp " + archetype.de() + ", er erlaubt aber höchstens "
                        + limit + ". Erhöhe die Grenze oder lass einige auf einem anderen Archetyp basieren.",
                "アーキタイプ" + archetype.ja() + "から" + count + "体のキャラクターが作られていますが、上限は" + limit
                        + "体です。上限を上げるか、一部を別のアーキタイプから作ってください。");
    }

    /**
     * Returns the contents of documents by id.
     *
     * @param documents the documents
     * @param <T>       the content type
     * @return the contents by id
     */
    @NotNull
    private static <T> Map<String, T> byId(@NotNull final List<ProjectDocument<T>> documents) {
        final Map<String, T> contents = new HashMap<>();
        for (final ProjectDocument<T> document : documents) {
            contents.put(document.id(), document.content());
        }
        return contents;
    }
}
