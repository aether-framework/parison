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
package de.splatgames.parison.dialog.play;

import de.splatgames.parison.dialog.api.Outcome;
import de.splatgames.parison.dialog.document.NodeBody;
import de.splatgames.parison.dialog.document.TextNames;
import de.splatgames.parison.dialog.document.Within;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.npc.api.speech.Answer;
import de.splatgames.parison.npc.api.speech.Choice;
import de.splatgames.parison.world.api.condition.Condition;
import de.splatgames.parison.world.api.condition.Explanation;
import de.splatgames.parison.world.api.condition.Truth;
import de.splatgames.parison.world.api.effect.Effect;
import de.splatgames.parison.world.api.effect.WorldMoment;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Follows a conversation from its start until it is over or somebody has to pick a way.
 *
 * <p>It goes on by itself only where the way is certain. Where a condition cannot be decided, or a node of another
 * module has several ways, it stands still and lets the person say how it goes on, and notes that they did.
 *
 * <p>It always ends: a conversation that comes back to the same node with the same world between two picks is
 * stopped as a loop, and one that goes on and on is stopped after {@value #MAX_LINES} lines or
 * {@value #MAX_PASSED} nodes. Walking the same conversation with the same picks always gives the same result.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DialogWalk {

    /**
     * The way on from where nothing has to be decided: a called scene, or a conversation that goes on for long. No id
     * of an answer can look like it.
     */
    @NotNull
    static final String CONTINUE = "*continue";

    /**
     * The way on when nobody can tell whether there is any answer. No id of an answer can look like it.
     */
    @NotNull
    static final String NONE = "*none";

    /**
     * How many lines are shown between two picks.
     */
    static final int MAX_LINES = 500;

    /**
     * How many nodes are passed between two picks.
     */
    static final int MAX_PASSED = 2_000;

    /**
     * How many nodes are passed in one play.
     */
    static final int MAX_STEPS = 10_000;

    /**
     * How much is worked out in one play, in parts of conditions.
     */
    static final long MAX_WORK = 200_000;

    /**
     * What is played.
     */
    @NotNull
    private final Play play;

    /**
     * The world as the conversation goes on.
     */
    @NotNull
    private final PlayWorld world;

    /**
     * The nodes that were passed.
     */
    @NotNull
    private final List<Played.Step> steps = new ArrayList<>();

    /**
     * What a person should know.
     */
    @NotNull
    private final List<Played.Note> notes = new ArrayList<>();

    /**
     * What was noted, so that a loop does not say it again and again.
     */
    @NotNull
    private final Set<List<String>> noted = new HashSet<>();

    /**
     * The answers that can be given only once and were given.
     */
    @NotNull
    private final Set<Played.Step> taken = new LinkedHashSet<>();

    /**
     * Where jumps led since the last pick, with what was true there.
     */
    @NotNull
    private final Set<Landing> landings = new HashSet<>();

    /**
     * How many picks fitted.
     */
    private int used;

    /**
     * How many lines were shown since the last pick.
     */
    private int lines;

    /**
     * How many nodes were passed since the last pick.
     */
    private int passed;

    /**
     * The node to play next, or {@code null} behind the last one.
     */
    @Nullable
    private Outline.Node at;

    /**
     * Why the conversation stands still, or {@code null} while it goes on.
     */
    @Nullable
    private Played.Stop stop;

    /**
     * Creates a walk that stands at the start.
     *
     * @param play what to play
     */
    private DialogWalk(@NotNull final Play play) {
        this.play = play;
        this.world = new PlayWorld(play.world(), play.start(), play.hidden());
    }

    /**
     * Plays a conversation.
     *
     * @param play what to play
     * @return how far it got
     */
    @NotNull
    static Walked of(@NotNull final Play play) {
        final DialogWalk walk = new DialogWalk(play);
        walk.run();
        return new Walked(walk.steps, walk.stop, walk.notes, List.copyOf(walk.taken), walk.used, walk.world.isSure(),
                walk.world.moment(), walk.world.work());
    }

    /**
     * Goes on until it stands still.
     */
    private void run() {
        this.at = this.play.from().isEmpty() ? this.play.outline().first().orElse(null)
                : this.play.from().flatMap(this.play.outline()::find).orElse(null);
        if (this.at == null && this.play.from().isPresent()) {
            this.stop = new Played.Stop("nowhere", this.play.from(), List.of());
        }
        while (this.stop == null) {
            this.play.watch().run();
            if (this.at == null) {
                this.stop = new Played.Stop("over", Optional.empty(), List.of());
            } else if (this.goesOn(this.at)) {
                this.world.count(1);
                this.pass(this.at);
            }
        }
    }

    /**
     * Checks that the conversation does not go on forever.
     *
     * @param node the node that is next
     * @return whether there is room for it; if not, the conversation stands still
     */
    private boolean goesOn(@NotNull final Outline.Node node) {
        if (this.steps.size() >= MAX_STEPS || this.world.work() >= MAX_WORK) {
            this.halt("too-long", node, List.of());
            return false;
        }
        if (this.lines < MAX_LINES && this.passed < MAX_PASSED) {
            return true;
        }
        return this.pick("too-long", node, List.of(offered(CONTINUE))) != null;
    }

    /**
     * Plays one node.
     *
     * @param node the node
     */
    private void pass(@NotNull final Outline.Node node) {
        this.passed++;
        switch (node.node().body()) {
            case NodeBody.Said ignored -> {
                this.lines++;
                this.leave(node);
            }
            case NodeBody.Asked(var choice) -> this.choose(node, choice);
            case NodeBody.IfBlock(var when) -> this.decide(node, when);
            case NodeBody.Changes(var effects) -> {
                this.change(node, effects);
                this.leave(node);
            }
            case NodeBody.Jump(var target) -> this.jump(node, target);
            case NodeBody.Calls ignored -> {
                if (this.pick("call", node, List.of(offered(CONTINUE))) != null) {
                    this.note(node, "call", Optional.empty());
                    this.world.doubt();
                    this.leave(node);
                }
            }
            case NodeBody.Added(var payload) -> node.meaning().ifPresentOrElse(meaning -> this.add(node, meaning),
                    () -> this.skip(node, this.play.outline().knows(payload) ? "unreadable" : "module-off"));
            case NodeBody.End ignored -> {
                this.step(node, null);
                this.halt("end", node, List.of());
            }
            case NodeBody.Unknown ignored -> this.skip(node, "unknown-node");
        }
    }

    /**
     * Passes a node that nobody can play.
     *
     * @param node the node
     * @param why  why not
     */
    private void skip(@NotNull final Outline.Node node, @NotNull final String why) {
        this.note(node, why, Optional.empty());
        this.world.doubt();
        this.leave(node);
    }

    /**
     * Follows a jump.
     *
     * @param node   the jump
     * @param target the id of the node it leads to
     */
    private void jump(@NotNull final Outline.Node node, @NotNull final String target) {
        this.step(node, null);
        final Optional<Outline.Node> goal = this.play.outline().find(target);
        this.world.countMoment();
        if (goal.isEmpty()) {
            this.halt("nowhere", node, List.of());
        } else if (this.landings.add(new Landing(target, this.world.moment(), this.taken.size()))) {
            this.at = goal.get();
        } else {
            this.halt("loop", node, List.of());
        }
    }

    /**
     * Goes into one side of an if, or lets the person decide.
     *
     * @param node the node
     * @param when its condition
     */
    private void decide(@NotNull final Outline.Node node, @NotNull final Condition when) {
        final Explanation answer = this.ask(node, when);
        final String way;
        if (answer.truth() == Truth.UNKNOWN) {
            final Optional<Explanation> why = this.world.told(when, answer);
            way = this.pick("ask", node, List.of(new Played.Option(Within.THEN, "maybe", Optional.empty(), why),
                    new Played.Option(Within.OTHERWISE, "maybe", Optional.empty(), why)));
        } else {
            way = answer.truth() == Truth.TRUE ? Within.THEN : Within.OTHERWISE;
        }
        if (way != null) {
            this.enter(node, way);
        }
    }

    /**
     * Lets the player answer.
     *
     * @param node   the node
     * @param choice its answers
     */
    private void choose(@NotNull final Outline.Node node, @NotNull final Choice choice) {
        final List<Played.Option> options = new ArrayList<>();
        for (final Answer answer : choice.answers()) {
            final Explanation why = this.ask(node, answer.when());
            final boolean gone = answer.once()
                    && this.taken.contains(new Played.Step(node.id(), Optional.of(answer.id())));
            options.add(new Played.Option(answer.id(), gone ? "taken" : state(why.truth()),
                    Optional.of(TextNames.ofAnswer(node.id(), answer.id())), this.world.told(answer.when(), why)));
        }
        final String way = this.answer("choice", node, options, true);
        for (final Answer answer : choice.answers()) {
            if (answer.id().equals(way)) {
                if (answer.once()) {
                    this.taken.add(new Played.Step(node.id(), Optional.of(way)));
                }
                this.change(node, answer.effects());
                this.enter(node, way);
            }
        }
    }

    /**
     * Plays a node of another module.
     *
     * @param node    the node
     * @param meaning what it does
     */
    private void add(@NotNull final Outline.Node node, @NotNull final KnownNodes.Meaning meaning) {
        // Asking for a way comes after the changes, and changing twice would be wrong: a walk that stands still here
        // is never continued but played anew.
        if (meaning.changes().isPresent()) {
            this.change(node, meaning.changes().get());
        } else {
            this.note(node, "unknown-change", meaning.whyUnknown());
            this.world.doubt();
        }
        if (meaning.outcomes().isEmpty()) {
            this.leave(node);
            return;
        }
        final List<Played.Option> options = new ArrayList<>();
        for (final Outcome outcome : meaning.outcomes()) {
            final Explanation why = this.ask(node, outcome.when());
            options.add(new Played.Option(outcome.id(), state(why.truth()),
                    outcome.text().map(name -> TextNames.ofAdded(node.id(), name)),
                    this.world.told(outcome.when(), why)));
        }
        final boolean spoken = options.stream().anyMatch(option -> option.text().isPresent());
        final List<Played.Option> open = options.stream().filter(DialogWalk::canBePicked).toList();
        final String way = !spoken && open.size() == 1 && "offered".equals(open.getFirst().state())
                ? open.getFirst().outcome() : this.answer(spoken ? "choice" : "ask", node, options, spoken);
        for (final Outcome outcome : meaning.outcomes()) {
            if (outcome.id().equals(way)) {
                this.change(node, outcome.changes());
                this.enter(node, way);
            }
        }
    }

    /**
     * Lets somebody pick one of several ways, or goes on behind the node when there is none.
     *
     * @param why     {@code choice} or {@code ask}
     * @param node    the node
     * @param options its ways
     * @param spoken  whether the player answers, who then notices that there is no answer
     * @return the way, or {@code null} if the conversation stands still or went on behind the node
     */
    @Nullable
    private String answer(@NotNull final String why, @NotNull final Outline.Node node,
                          @NotNull final List<Played.Option> options, final boolean spoken) {
        if (options.stream().noneMatch(DialogWalk::canBePicked)) {
            if (spoken) {
                this.note(node, "no-answer", Optional.empty());
            }
            this.leave(node);
            return null;
        }
        final List<Played.Option> ways = new ArrayList<>(options);
        if (options.stream().noneMatch(option -> "offered".equals(option.state()))) {
            ways.add(new Played.Option(NONE, "maybe", Optional.empty(), Optional.empty()));
        }
        final String way = this.pick(why, node, ways);
        if (NONE.equals(way)) {
            this.leave(node);
            return null;
        }
        return way;
    }

    /**
     * Takes the next pick if it fits, and stands still otherwise.
     *
     * @param why  why the conversation would stand still
     * @param node the node
     * @param ways the ways from here
     * @return the way that was picked, or {@code null} if the conversation stands still
     */
    @Nullable
    private String pick(@NotNull final String why, @NotNull final Outline.Node node,
                        @NotNull final List<Played.Option> ways) {
        final List<PlayRequest.Pick> picks = this.play.picks();
        if (this.used < picks.size() && picks.get(this.used).node().equals(node.id())) {
            final String picked = picks.get(this.used).outcome();
            for (final Played.Option option : ways) {
                if (option.outcome().equals(picked) && canBePicked(option)) {
                    this.used++;
                    this.lines = 0;
                    this.passed = 0;
                    this.landings.clear();
                    if ("maybe".equals(option.state())) {
                        this.note(node, "picked-maybe", Optional.empty());
                    }
                    return picked;
                }
            }
        }
        this.halt(why, node, ways);
        return null;
    }

    /**
     * Asks a condition, and notes when the world it is asked of may have changed unseen.
     *
     * @param node the node that asks
     * @param when the condition
     * @return the answer with its reason
     */
    @NotNull
    private Explanation ask(@NotNull final Outline.Node node, @NotNull final Condition when) {
        final Explanation answer = this.world.ask(when);
        if (!this.world.isSure() && answer.truth() != Truth.UNKNOWN && PlayWorld.isOpen(when)) {
            this.note(node, "unsure", Optional.empty());
        }
        return answer;
    }

    /**
     * Changes the world.
     *
     * @param node    the node that does
     * @param effects the changes
     */
    private void change(@NotNull final Outline.Node node, @NotNull final List<Effect> effects) {
        if (!this.world.apply(effects)) {
            this.note(node, "not-counted", Optional.empty());
        }
    }

    /**
     * Goes on on one way of a node.
     *
     * @param node the node
     * @param way  the id of the way
     */
    private void enter(@NotNull final Outline.Node node, @NotNull final String way) {
        this.step(node, way);
        this.at = node.into(way).orElse(null);
    }

    /**
     * Goes on behind a node.
     *
     * @param node the node
     */
    private void leave(@NotNull final Outline.Node node) {
        this.step(node, null);
        this.at = node.after().orElse(null);
    }

    /**
     * Writes down that a node was passed.
     *
     * @param node the node
     * @param way  the way it went, or {@code null} if it has none
     */
    private void step(@NotNull final Outline.Node node, @Nullable final String way) {
        this.steps.add(new Played.Step(node.id(), Optional.ofNullable(way)));
    }

    /**
     * Writes down something a person should know, unless the node said so already.
     *
     * @param node   the node
     * @param why    what it is
     * @param reason why, in words
     */
    private void note(@NotNull final Outline.Node node, @NotNull final String why,
                      @NotNull final Optional<LocalizedText> reason) {
        if (this.noted.add(List.of(node.id(), why))) {
            this.notes.add(new Played.Note(this.steps.size(), node.id(), why, reason));
        }
    }

    /**
     * Stands still.
     *
     * @param why     why
     * @param node    the node
     * @param options the ways from here
     */
    private void halt(@NotNull final String why, @NotNull final Outline.Node node,
                      @NotNull final List<Played.Option> options) {
        this.stop = new Played.Stop(why, Optional.of(node.id()), options);
    }

    /**
     * Returns a way that is always there.
     *
     * @param way its id
     * @return the option
     */
    @NotNull
    private static Played.Option offered(@NotNull final String way) {
        return new Played.Option(way, "offered", Optional.empty(), Optional.empty());
    }

    /**
     * Returns the word for how a condition was answered.
     *
     * @param truth the answer
     * @return the state of the option it belongs to
     */
    @NotNull
    private static String state(@NotNull final Truth truth) {
        return switch (truth) {
            case TRUE -> "offered";
            case FALSE -> "not-now";
            case UNKNOWN -> "maybe";
        };
    }

    /**
     * Tells whether somebody can take a way.
     *
     * @param option the way
     * @return whether it is offered, or may be
     */
    private static boolean canBePicked(@NotNull final Played.Option option) {
        return "offered".equals(option.state()) || "maybe".equals(option.state());
    }

    /**
     * Where a jump led, with everything the way from there depends on. Meeting it twice without a pick in between means
     * that the same happens forever.
     *
     * @param target the id of the node
     * @param moment what was true
     * @param taken  how many answers that exist only once were given; they are never taken back
     */
    private record Landing(@NotNull String target, @NotNull WorldMoment moment, int taken) {
    }

    /**
     * How far a conversation got.
     *
     * @param steps  the nodes that were passed
     * @param stop   why it stands still
     * @param notes  what a person should know
     * @param taken  the answers that can be given only once and were given
     * @param used   how many picks fitted
     * @param sure   whether nothing may have changed unseen
     * @param moment what is true there
     * @param work   how much was worked out, in parts of conditions
     */
    record Walked(@NotNull @Unmodifiable List<Played.Step> steps,
                  @NotNull Played.Stop stop,
                  @NotNull @Unmodifiable List<Played.Note> notes,
                  @NotNull @Unmodifiable List<Played.Step> taken,
                  int used,
                  boolean sure,
                  @NotNull WorldMoment moment,
                  long work) {
    }
}
