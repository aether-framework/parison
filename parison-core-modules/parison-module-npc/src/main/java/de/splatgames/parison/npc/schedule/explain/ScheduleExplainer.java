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

package de.splatgames.parison.npc.schedule.explain;

import de.splatgames.parison.map.api.Maps;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.reference.CharacterRef;
import de.splatgames.parison.npc.api.reference.PlanRef;
import de.splatgames.parison.npc.api.schedule.NoPlanOutcome;
import de.splatgames.parison.npc.api.schedule.Plan;
import de.splatgames.parison.npc.api.schedule.PlanSet;
import de.splatgames.parison.npc.api.schedule.Schedule;
import de.splatgames.parison.npc.api.schedule.Stop;
import de.splatgames.parison.npc.api.schedule.day.Assumptions;
import de.splatgames.parison.npc.api.schedule.day.Miss;
import de.splatgames.parison.npc.api.schedule.day.NoPlanReason;
import de.splatgames.parison.npc.api.schedule.day.PlanChoice;
import de.splatgames.parison.npc.api.schedule.day.ScheduleDay;
import de.splatgames.parison.npc.api.schedule.day.Span;
import de.splatgames.parison.npc.inherit.Archetypes;
import de.splatgames.parison.npc.inherit.Inheritance;
import de.splatgames.parison.npc.schedule.PlanReuse;
import de.splatgames.parison.npc.schedule.ScheduleService;
import de.splatgames.parison.world.api.World;
import de.splatgames.parison.world.api.calendar.DayWindow;
import de.splatgames.parison.world.api.calendar.GameTime;
import de.splatgames.parison.world.api.condition.ConditionScope;
import de.splatgames.parison.world.api.condition.Explanation;
import de.splatgames.parison.world.api.condition.Truth;
import de.splatgames.parison.world.api.situation.Situation;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Answers "why this plan today" for a character: which plan sets and plans were weighed in order and the conditions
 * that decided them, the plan followed or why there is none, and then the day as it runs - the places, the walks and
 * the stops skipped.
 *
 * <p>The outcome is the simulated day of {@link ScheduleService}, never a second simulation: the explanation names the
 * plan set and plan the simulation chose and adds why, by evaluating the same conditions on the same situation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ScheduleExplainer {

    /**
     * How a plan is named.
     */
    @NotNull
    private static final Noun PLAN = new Noun("plan", "Der Plan", "seine", "ein früherer", "予定");

    /**
     * How a plan set is named; the editor calls it a "Planreihe" in German.
     */
    @NotNull
    private static final Noun PLAN_SET = new Noun("plan set", "Die Planreihe", "ihre", "eine frühere", "プランセット");

    /**
     * The world, for the calendar and the conditions.
     */
    @NotNull
    private final World world;

    /**
     * The simulation.
     */
    @NotNull
    private final ScheduleService schedules;

    /**
     * The project's words.
     */
    @NotNull
    private final ScheduleWords words;

    /**
     * The archetypes, for inheritance.
     */
    @NotNull
    private final Archetypes archetypes;

    /**
     * The characters' and archetypes' contents by document id.
     */
    @NotNull
    private final Map<String, CharacterContent> contents;

    /**
     * Creates the explainer.
     *
     * @param world      the world
     * @param schedules  the simulation
     * @param words      the project's words
     * @param archetypes the archetypes
     * @param contents   the characters' and archetypes' contents
     */
    private ScheduleExplainer(@NotNull final World world, @NotNull final ScheduleService schedules,
                              @NotNull final ScheduleWords words, @NotNull final Archetypes archetypes,
                              @NotNull final Map<String, CharacterContent> contents) {
        this.world = world;
        this.schedules = schedules;
        this.words = words;
        this.archetypes = archetypes;
        this.contents = contents;
    }

    /**
     * Creates the explainer for a project as it is now.
     *
     * @param documents the project's documents
     * @param world     the world
     * @param maps      the maps
     * @return the explainer
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static ScheduleExplainer of(@NotNull final ProjectDocuments documents, @NotNull final World world,
                                       @NotNull final Maps maps) {
        final Map<String, CharacterContent> contents = new HashMap<>();
        for (final ProjectDocument<CharacterContent> document : documents.documents(NpcApi.CHARACTER)) {
            contents.putIfAbsent(document.id(), document.content());
        }
        for (final ProjectDocument<CharacterContent> document : documents.documents(NpcApi.ARCHETYPE)) {
            contents.putIfAbsent(document.id(), document.content());
        }
        return new ScheduleExplainer(world, ScheduleService.of(documents, world, maps),
                ScheduleWords.of(documents, world, maps), Archetypes.of(documents), contents);
    }

    /**
     * Explains a character's day.
     *
     * @param character   the character's document id
     * @param day         the game day
     * @param assumptions what is assumed about flags, variables and inputs
     * @return the explanation, a {@link ExplainStep.Kind#DAY} step; empty if there is no such character
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public Optional<ExplainStep> explain(@NotNull final String character, final long day,
                                         @NotNull final Assumptions assumptions) {
        Objects.requireNonNull(assumptions, "assumptions");
        final Optional<ScheduleDay> simulated = this.schedules.day(CharacterRef.of(character), day, assumptions);
        if (simulated.isEmpty()) {
            return Optional.empty();
        }
        final ScheduleDay today = simulated.get();
        final Situation situation = assumptions.over(this.world.situation(
                new GameTime(day, this.world.settings().calendar().day().start())));
        final ConditionScope scope = ConditionScope.of(DocumentRef.of(character));
        final Schedule schedule = this.schedule(character).orElse(Schedule.EMPTY);
        final Optional<String> chosenSet = switch (today.choice()) {
            case PlanChoice.Planned planned -> Optional.of(planned.planSet());
            case PlanChoice.NoPlan none -> none.planSet();
        };
        final Optional<String> chosenPlan = switch (today.choice()) {
            case PlanChoice.Planned planned -> Optional.of(planned.plan());
            case PlanChoice.NoPlan none -> none.plan();
        };
        final List<ExplainStep> steps = new ArrayList<>();
        Optional<Plan> followed = Optional.empty();
        for (final PlanSet set : schedule.planSets()) {
            final boolean chosen = chosenSet.filter(set.id()::equals).isPresent();
            final Explanation why = this.world.evaluate(set.when(), situation, scope);
            final List<ExplainStep> parts = new ArrayList<>();
            parts.add(condition(why));
            if (chosen) {
                for (final Plan plan : set.plans()) {
                    final boolean picked = chosenPlan.filter(plan.id()::equals).isPresent();
                    final Explanation planWhy = this.world.evaluate(plan.when(), situation, scope);
                    parts.add(new ExplainStep(ExplainStep.Kind.PLAN, Optional.of(planWhy.truth()),
                            weighed(PLAN, plan.name(), planWhy.truth(), picked),
                            List.of(condition(planWhy))));
                    if (picked) {
                        followed = Optional.of(plan);
                        break;
                    }
                }
            }
            steps.add(new ExplainStep(ExplainStep.Kind.PLAN_SET, Optional.of(why.truth()),
                    weighed(PLAN_SET, set.name(), why.truth(), chosen), parts));
            if (chosen) {
                break;
            }
        }
        steps.add(this.outcome(today, followed));
        final Map<String, Stop> stops = new HashMap<>();
        followed.ifPresent(plan -> PlanReuse.expand(character, plan, this::schedule).stops()
                .forEach(stop -> stops.putIfAbsent(stop.id(), stop)));
        steps.addAll(this.spans(today.spans(), stops));
        for (final Miss miss : today.misses()) {
            steps.add(ExplainStep.of(ExplainStep.Kind.MISS, this.miss(miss, stops)));
        }
        final Words who = this.words.character(character);
        final Words when = this.words.day(day);
        final Optional<Words> besides = this.words.valuesBesidesDate(today.values());
        if (besides.isEmpty()) {
            return Optional.of(new ExplainStep(ExplainStep.Kind.DAY, Optional.empty(), new Words(
                    who.en() + " on " + when.en(), who.de() + " an " + when.de(), when.ja() + "の" + who.ja()), steps));
        }
        final Words under = besides.get();
        return Optional.of(new ExplainStep(ExplainStep.Kind.DAY, Optional.empty(), new Words(
                who.en() + " on " + when.en() + ", with " + under.en(),
                who.de() + " an " + when.de() + ", mit " + under.de(),
                when.ja() + "の" + who.ja() + "（" + under.ja() + "）"), steps));
    }

    /**
     * Returns a character's or archetype's schedule after inheritance.
     *
     * @param id the document id
     * @return the schedule, or empty if there is no such character or archetype
     */
    @NotNull
    private Optional<Schedule> schedule(@NotNull final String id) {
        return Optional.ofNullable(this.contents.get(id)).map(content -> Inheritance.resolve(id, content,
                this.archetypes).values().schedule().orElse(Schedule.EMPTY));
    }

    /**
     * Returns the condition step of an evaluated condition, with the steps of its parts.
     *
     * @param explanation the evaluation
     * @return the step
     */
    @NotNull
    static ExplainStep condition(@NotNull final Explanation explanation) {
        final LocalizedText reason = explanation.reason();
        return new ExplainStep(ExplainStep.Kind.CONDITION, Optional.of(explanation.truth()),
                new Words(reason.in("en"), reason.in("de"), reason.in("ja")),
                explanation.parts().stream().map(ScheduleExplainer::condition).toList());
    }

    /**
     * Returns the words of a plan set or plan weighed in order.
     *
     * @param noun   what it is
     * @param name   its name
     * @param truth  whether its condition held
     * @param chosen whether the simulation chose it
     * @return the words
     */
    @NotNull
    private static Words weighed(@NotNull final Noun noun, @NotNull final String name, @NotNull final Truth truth,
                                 final boolean chosen) {
        final String en = "The " + noun.en() + " '" + name + "'";
        final String de = noun.de() + " „" + name + "“";
        final String ja = noun.ja() + "「" + name + "」";
        if (chosen) {
            return new Words(en + " applies: its condition is the first that holds.",
                    de + " greift: " + noun.its() + " Bedingung gilt als erste.",
                    ja + "が使われます。条件が最初に成り立つためです。");
        }
        return switch (truth) {
            case TRUE -> new Words(en + " holds, but an earlier one applies.",
                    de + " gilt, aber " + noun.earlier() + " greift.",
                    ja + "は成り立ちますが、先のものが使われます。");
            case FALSE -> new Words(en + " does not apply: its condition does not hold.",
                    de + " greift nicht: " + noun.its() + " Bedingung gilt nicht.",
                    ja + "は使われません。条件が成り立ちません。");
            case UNKNOWN -> new Words(en + " does not apply: its condition cannot be told on this day.",
                    de + " greift nicht: " + noun.its() + " Bedingung lässt sich an diesem Tag nicht entscheiden.",
                    ja + "は使われません。この日は条件を判断できません。");
        };
    }

    /**
     * How the explanation names a plan set or a plan, with what German grammar needs of the noun.
     *
     * @param en      the noun in English, such as {@code plan set}
     * @param de      the noun in German with its article, such as {@code Die Planreihe}
     * @param its     the German possessive that refers back to it, such as {@code ihre}
     * @param earlier the German words for an earlier one of its kind, such as {@code eine frühere}
     * @param ja      the noun in Japanese
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Noun(@NotNull String en, @NotNull String de, @NotNull String its, @NotNull String earlier,
                        @NotNull String ja) {
    }

    /**
     * Returns what the character does: the plan it follows, or why there is none and where it is instead.
     *
     * @param today    the simulated day
     * @param followed the plan of the chosen plan set the simulation picked, if any
     * @return the step
     */
    @NotNull
    private ExplainStep outcome(@NotNull final ScheduleDay today, @NotNull final Optional<Plan> followed) {
        final Words who = this.words.character(today.character().character().id());
        final String name = followed.map(Plan::name).orElse("?");
        return switch (today.choice()) {
            case PlanChoice.Planned planned -> new ExplainStep(ExplainStep.Kind.OUTCOME, Optional.empty(),
                    new Words(who.en() + " follows the plan '" + name + "'.",
                            who.de() + " folgt dem Plan „" + name + "“.",
                            who.ja() + "は予定「" + name + "」に従います。"),
                    planned.reused().stream().map(this::reuse).toList());
            case PlanChoice.NoPlan none -> ExplainStep.of(ExplainStep.Kind.OUTCOME,
                    noPlan(who, none.reason(), none.outcome(), name));
        };
    }

    /**
     * Returns the step of a plan the followed plan reuses.
     *
     * @param ref the reused plan
     * @return the step
     */
    @NotNull
    private ExplainStep reuse(@NotNull final PlanRef ref) {
        final String name = this.schedule(ref.character().id()).stream()
                .flatMap(schedule -> schedule.planSets().stream())
                .flatMap(set -> set.plans().stream())
                .filter(plan -> plan.id().equals(ref.plan()))
                .map(Plan::name)
                .findFirst()
                .orElse("?");
        final Words owner = this.words.character(ref.character().id());
        return ExplainStep.of(ExplainStep.Kind.REUSE, new Words(
                "It takes its stops from the plan '" + name + "' of " + owner.en() + ".",
                "Er übernimmt die Halte aus dem Plan „" + name + "“ von " + owner.de() + ".",
                owner.ja() + "の予定「" + name + "」の立ち寄り先を使います。"));
    }

    /**
     * Returns the words of a day without a plan.
     *
     * @param who     the character
     * @param reason  why there is no plan
     * @param outcome where the character is instead
     * @param plan    the name of the plan whose reuse failed, if that is the reason
     * @return the words
     */
    @NotNull
    private static Words noPlan(@NotNull final Words who, @NotNull final NoPlanReason reason,
                                @NotNull final NoPlanOutcome outcome, @NotNull final String plan) {
        final Words why = switch (reason) {
            case NO_PLAN_SET -> new Words("no plan set applies", "keine Planreihe greift",
                    "どのプランセットも使われません");
            case NO_PLAN -> new Words("no plan of the plan set applies", "kein Plan der Planreihe greift",
                    "プランセットのどの予定も使われません");
            case REUSE_CYCLE -> new Words("the plan '" + plan + "' reuses plans that lead back to it",
                    "der Plan „" + plan + "“ übernimmt Pläne, die auf ihn zurückführen",
                    "予定「" + plan + "」が自分自身に戻る予定を再利用しています");
            case REUSE_MISSING -> new Words("the plan '" + plan + "' reuses a plan that is gone",
                    "der Plan „" + plan + "“ übernimmt einen Plan, den es nicht mehr gibt",
                    "予定「" + plan + "」が存在しない予定を再利用しています");
        };
        return switch (outcome) {
            case STAY_HOME -> new Words(who.en() + " has no plan and stays at home: " + why.en() + ".",
                    who.de() + " hat keinen Plan und bleibt deshalb zu Hause: " + why.de() + ".",
                    who.ja() + "は予定がないため家にいます。" + why.ja() + "。");
            case ABSENT -> new Words(who.en() + " has no plan and is away for the day: " + why.en() + ".",
                    who.de() + " hat keinen Plan und ist deshalb den Tag über fort: " + why.de() + ".",
                    who.ja() + "は予定がないため一日不在です。" + why.ja() + "。");
        };
    }

    /**
     * Says where a stay is and how long it lasts. A stay over the whole day reads as all day, since its end shows the
     * same clock time as its start; a stay without minutes reads as passing by.
     *
     * @param visit the stay
     * @return the words
     */
    @NotNull
    private Words stay(@NotNull final Span.Visit visit) {
        final Words at = this.words.place(visit.place());
        final Words from = ScheduleWords.clock(visit.from());
        if (visit.until() - visit.from() >= DayWindow.MINUTES_PER_DAY) {
            return new Words(
                    "At " + at.en() + " all day, from " + from.en() + " until " + from.en() + " the next day.",
                    "Den ganzen Tag bei " + at.de() + ", von " + from.de() + " bis " + from.de() + " am nächsten Tag.",
                    "一日中（" + from.ja() + "から翌日の" + from.ja() + "まで）" + at.ja() + "にいます。");
        }
        if (visit.until() <= visit.from()) {
            return new Words("Passes " + at.en() + " at " + from.en() + ".",
                    "Kommt um " + from.de() + " bei " + at.de() + " vorbei.",
                    from.ja() + "に" + at.ja() + "を通ります。");
        }
        final Words until = ScheduleWords.clock(visit.until());
        return new Words(
                "At " + at.en() + " from " + from.en() + " until " + until.en() + ".",
                "Bei " + at.de() + " von " + from.de() + " bis " + until.de() + ".",
                from.ja() + "から" + until.ja() + "まで" + at.ja() + "にいます。");
    }

    /**
     * Returns the steps of the day as it runs: the places stayed at and the walks between them.
     *
     * @param spans the day's spans
     * @param stops the followed plan's stops by id
     * @return the steps, in time order
     */
    @NotNull
    private List<ExplainStep> spans(@NotNull final List<Span> spans, @NotNull final Map<String, Stop> stops) {
        final List<ExplainStep> steps = new ArrayList<>();
        for (int index = 0; index < spans.size(); index++) {
            switch (spans.get(index)) {
                case Span.Visit visit -> steps.add(ExplainStep.of(ExplainStep.Kind.VISIT, this.stay(visit)));
                case Span.Walk walk -> {
                    // The German words bring their preposition: a place takes another one than the next stop.
                    final Words to = Optional.ofNullable(stops.get(walk.stop()))
                            .map(stop -> this.words.place(stop.at()))
                            .map(place -> new Words(place.en(), "nach " + place.de(), place.ja()))
                            .orElse(new Words("the next stop", "zum nächsten Halt", "次の立ち寄り先"));
                    final Words from = ScheduleWords.clock(walk.departure());
                    final Words until = ScheduleWords.clock(walk.arrival());
                    final Words late = walk.late() == 0 ? Words.same("")
                            : late(walk, index >= 2 && spans.get(index - 2) instanceof Span.Walk);
                    steps.add(ExplainStep.of(ExplainStep.Kind.WALK, new Words(
                            "Walks to " + to.en() + " from " + from.en() + " to " + until.en() + late.en() + ".",
                            "Geht von " + from.de() + " bis " + until.de() + " " + to.de() + late.de() + ".",
                            from.ja() + "から" + until.ja() + "まで" + to.ja() + "へ歩きます" + late.ja() + "。")));
                }
            }
        }
        return steps;
    }

    /**
     * Says why a walk sets out later than its stop asks. A walk sets out late only when it cannot set out earlier:
     * after an earlier walk it can leave the previous stop no sooner than it got there, and the first walk of the day
     * no sooner than the day starts; that moment is the walk's departure.
     *
     * @param walk  the late walk
     * @param after whether a walk came before it this day
     * @return the words, starting with a comma
     */
    @NotNull
    static Words late(@NotNull final Span.Walk walk, final boolean after) {
        final int minutes = walk.late();
        final Words then = ScheduleWords.clock(walk.departure());
        if (after) {
            return new Words(", setting out " + minutes + " minutes later than planned: the previous stop is reached"
                    + " only at " + then.en(),
                    ", " + minutes + " Minuten später als geplant: Der vorige Halt ist erst um " + then.de()
                            + " erreicht",
                    "（前の立ち寄り先に着くのが" + then.ja() + "のため、予定より" + minutes + "分遅れて出発）");
        }
        return new Words(", setting out " + minutes + " minutes later than planned: arriving on time would mean"
                + " leaving before the day starts at " + then.en(),
                ", " + minutes + " Minuten später als geplant: Pünktlich wäre nur ein Aufbruch vor dem Tagesbeginn um "
                        + then.de(),
                "（間に合うには一日の始まり（" + then.ja() + "）より前に出発する必要があるため、予定より" + minutes
                        + "分遅れて出発）");
    }

    /**
     * Returns the words of a skipped stop.
     *
     * @param miss  the miss
     * @param stops the followed plan's stops by id
     * @return the words
     */
    @NotNull
    private Words miss(@NotNull final Miss miss, @NotNull final Map<String, Stop> stops) {
        final Words at = miss.stop().map(stops::get).map(stop -> this.words.place(stop.at()))
                .orElse(new Words("its home", "seinem Zuhause", "家"));
        return switch (miss.reason()) {
            case PLACE_MISSING -> new Words("Skips the stop at " + at.en() + ": the place is gone.",
                    "Lässt den Halt bei " + at.de() + " aus: der Ort fehlt.",
                    at.ja() + "への立ち寄りを飛ばします。場所が存在しません。");
            case NOT_A_PLACE -> new Words("Skips the stop at " + at.en() + ": that object is no longer a place.",
                    "Lässt den Halt bei " + at.de() + " aus: dieses Objekt ist kein Ort mehr.",
                    at.ja() + "への立ち寄りを飛ばします。そのオブジェクトは場所ではなくなりました。");
            case UNREACHABLE -> new Words("Skips the stop at " + at.en() + ": no way leads there today.",
                    "Lässt den Halt bei " + at.de() + " aus: heute führt kein Weg dorthin.",
                    at.ja() + "への立ち寄りを飛ばします。今日はそこへ行く道がありません。");
            case TOO_FAR -> new Words("Skips the stop at " + at.en() + ": it would arrive only after the day ends.",
                    "Lässt den Halt bei " + at.de() + " aus: die Figur käme erst nach Tagesende an.",
                    at.ja() + "への立ち寄りを飛ばします。一日の終わりまでに着けません。");
            case NO_HOME -> new Words("Is nowhere: no home applies today, or its place is gone or no longer a place.",
                    "Ist nirgends: heute passt kein Zuhause, oder sein Ort fehlt oder ist kein Ort mehr.",
                    "どこにもいません。今日当てはまる家がないか、その場所が消えたか場所ではなくなりました。");
        };
    }
}
