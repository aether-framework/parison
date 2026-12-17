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

import de.splatgames.parison.dialog.document.DialogDocument;
import de.splatgames.parison.dialog.document.DialogNode;
import de.splatgames.parison.dialog.document.NodeBody;
import de.splatgames.parison.npc.api.speech.Answer;
import de.splatgames.parison.world.api.condition.Condition;
import de.splatgames.parison.world.api.declaration.VariableValue.IntegerValue;
import de.splatgames.parison.world.api.effect.Effect;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Plays a conversation the slow way, by reading the list of nodes again for every question. It shares no code with the
 * walk, so a fault of one shows against the other.
 *
 * <p>It knows the kinds of nodes of {@link Talk} by heart.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SlowTalk {

    /**
     * The conversation.
     */
    @NotNull
    private final DialogDocument dialog;

    /**
     * The flags that are on.
     */
    @NotNull
    final Set<String> on = new HashSet<>();

    /**
     * How many coins there are.
     */
    long coins;

    /**
     * Each node that was passed, as {@code node} or {@code node:way}.
     */
    @NotNull
    final List<String> steps = new ArrayList<>();

    /**
     * Why it stands still, with the node, as {@code why@node}.
     */
    @NotNull
    String stop = "";

    /**
     * The ways from here, with their states.
     */
    @NotNull
    Map<String, String> options = Map.of();

    /**
     * Creates a model.
     *
     * @param dialog the conversation
     */
    SlowTalk(@NotNull final DialogDocument dialog) {
        this.dialog = dialog;
    }

    /**
     * Plays the conversation from its first node.
     *
     * @param picks what is picked
     * @return how many picks fitted
     */
    int play(@NotNull final List<PlayRequest.Pick> picks) {
        int used = 0;
        int lines = 0;
        int passed = 0;
        final Set<String> given = new HashSet<>();
        final Set<List<Object>> seen = new HashSet<>();
        String at = this.firstIn(null, null, -1);
        while (true) {
            this.options = Map.of();
            if (at == null) {
                this.stop = "over";
                return used;
            }
            final String here = at;
            if (this.steps.size() >= 10_000) {
                this.stop = "too-long@" + here;
                return used;
            }
            if (lines >= 500 || passed >= 2_000) {
                if (used == picks.size() || !picks.get(used).equals(new PlayRequest.Pick(here, "*continue"))) {
                    this.stop = "too-long@" + here;
                    this.options = Map.of("*continue", "offered");
                    return used;
                }
                used++;
                lines = 0;
                passed = 0;
                seen.clear();
            }
            passed++;
            final Map<String, String> ways = new LinkedHashMap<>();
            String why = "choice";
            boolean asks = true;
            switch (this.node(here).body()) {
                case NodeBody.Said ignored -> {
                    lines++;
                    asks = false;
                }
                case NodeBody.Unknown ignored -> asks = false;
                case NodeBody.Changes(var effects) -> {
                    effects.forEach(this::change);
                    asks = false;
                }
                case NodeBody.End ignored -> {
                    this.steps.add(here);
                    this.stop = "end@" + here;
                    return used;
                }
                case NodeBody.Jump(var target) -> {
                    this.steps.add(here);
                    if (!this.isPlayed(target)) {
                        this.stop = "nowhere@" + here;
                        return used;
                    }
                    if (!seen.add(List.of(target, Set.copyOf(this.on), this.coins, Set.copyOf(given)))) {
                        this.stop = "loop@" + here;
                        return used;
                    }
                    at = target;
                    continue;
                }
                case NodeBody.Calls ignored -> {
                    why = "call";
                    ways.put("*continue", "offered");
                }
                case NodeBody.IfBlock(var when) -> {
                    final Boolean answer = this.ask(when);
                    if (answer != null) {
                        at = this.go(here, answer ? "then" : "otherwise");
                        continue;
                    }
                    why = "ask";
                    ways.put("then", "maybe");
                    ways.put("otherwise", "maybe");
                }
                case NodeBody.Asked(var choice) -> {
                    for (final Answer answer : choice.answers()) {
                        final Boolean open = this.ask(answer.when());
                        ways.put(answer.id(), answer.once() && given.contains(here + ":" + answer.id()) ? "taken"
                                : open == null ? "maybe" : open ? "offered" : "not-now");
                    }
                }
                case NodeBody.Added(var payload) -> {
                    final int count = gate(this.node(here));
                    asks = count > 0;
                    for (int way = 0; way < count; way++) {
                        ways.put("w" + way, "offered");
                    }
                    if (!isSpoken(this.node(here))) {
                        why = "ask";
                        if (count == 1) {
                            this.on.add(Talk.FLAGS.get(2));
                            at = this.go(here, "w0");
                            continue;
                        }
                    }
                }
            }
            if (asks && !ways.containsValue("offered") && ways.containsValue("maybe") && !"ask".equals(why)) {
                ways.put("*none", "maybe");
            }
            if (!asks || (!ways.containsValue("offered") && !ways.containsValue("maybe"))) {
                this.steps.add(here);
                at = this.behind(here);
                continue;
            }
            final PlayRequest.Pick pick = used < picks.size() ? picks.get(used) : null;
            if (pick == null || !pick.node().equals(here)
                    || !Set.of("offered", "maybe").contains(ways.getOrDefault(pick.outcome(), "no"))) {
                this.stop = why + "@" + here;
                this.options = ways;
                return used;
            }
            used++;
            lines = 0;
            passed = 0;
            seen.clear();
            if (pick.outcome().startsWith("*")) {
                this.steps.add(here);
                at = this.behind(here);
                continue;
            }
            if (this.node(here).body() instanceof NodeBody.Asked(var choice)) {
                for (final Answer answer : choice.answers()) {
                    if (answer.id().equals(pick.outcome())) {
                        if (answer.once()) {
                            given.add(here + ":" + answer.id());
                        }
                        answer.effects().forEach(this::change);
                    }
                }
            } else if ("w0".equals(pick.outcome())) {
                this.on.add(Talk.FLAGS.get(2));
            }
            at = this.go(here, pick.outcome());
        }
    }

    /**
     * Tells which nodes are played at all: those whose containers all let them lie there.
     *
     * @return the ids, in the order of the list
     */
    @NotNull
    List<String> played() {
        return this.dialog.nodes().stream().map(DialogNode::id).filter(this::isPlayed).toList();
    }

    /**
     * Tells whether a node has a place, climbing up to the top.
     *
     * @param id the id of the node
     * @return whether it has one
     */
    private boolean isPlayed(@NotNull final String id) {
        Optional<DialogNode> at = this.find(id);
        for (int climbed = 0; climbed <= this.dialog.nodes().size(); climbed++) {
            if (at.isEmpty()) {
                return false;
            }
            if (at.get().in().isEmpty()) {
                return true;
            }
            final var in = at.get().in().get();
            at = this.find(in.node()).filter(outer -> offers(outer, in.outcome()));
        }
        return false;
    }

    /**
     * Tells whether a node has a way.
     *
     * @param node the node
     * @param way  the way
     * @return whether it has it
     */
    private static boolean offers(@NotNull final DialogNode node, @NotNull final String way) {
        return switch (node.body()) {
            case NodeBody.IfBlock ignored -> "then".equals(way) || "otherwise".equals(way);
            case NodeBody.Asked(var choice) -> choice.answers().stream().anyMatch(answer -> answer.id().equals(way));
            case NodeBody.Added ignored -> {
                boolean found = false;
                for (int number = 0; number < gate(node); number++) {
                    found |= way.equals("w" + number);
                }
                yield found;
            }
            default -> false;
        };
    }

    /**
     * Counts the ways of a gate.
     *
     * @param node a node of another module
     * @return how many ways it has, 0 if it is no gate, or a broken one
     */
    private static int gate(@NotNull final DialogNode node) {
        final String data = ((NodeBody.Added) node.body()).payload().data().toString();
        for (int ways = 1; ways < 10; ways++) {
            if (data.contains("\"ways\":" + ways)) {
                return ways;
            }
        }
        return 0;
    }

    /**
     * Tells whether the ways of a gate have texts.
     *
     * @param node a node of another module
     * @return whether they do
     */
    private static boolean isSpoken(@NotNull final DialogNode node) {
        return ((NodeBody.Added) node.body()).payload().data().toString().contains("\"spoken\":true");
    }

    /**
     * Goes into a way.
     *
     * @param id  the id of the node
     * @param way the way
     * @return the id of the next node, or {@code null} at the end
     */
    @Nullable
    private String go(@NotNull final String id, @NotNull final String way) {
        this.steps.add(id + ":" + way);
        final String inside = this.firstIn(id, way, -1);
        return inside != null ? inside : this.behind(id);
    }

    /**
     * Finds what comes behind a node.
     *
     * @param id the id of the node
     * @return the id of the next node, or {@code null} at the end
     */
    @Nullable
    private String behind(@NotNull final String id) {
        final DialogNode node = this.node(id);
        final String around = node.in().map(in -> in.node()).orElse(null);
        final String next = this.firstIn(around, node.in().map(in -> in.outcome()).orElse(null),
                this.dialog.nodes().indexOf(node));
        return next != null || around == null ? next : this.behind(around);
    }

    /**
     * Finds the next node of a way.
     *
     * @param around the id of the container, or {@code null} for the top
     * @param way    the way, or {@code null} for the top
     * @param after  the index in the list to look behind
     * @return the id of the node, or {@code null} if there is none
     */
    @Nullable
    private String firstIn(@Nullable final String around, @Nullable final String way, final int after) {
        for (int index = after + 1; index < this.dialog.nodes().size(); index++) {
            final DialogNode node = this.dialog.nodes().get(index);
            final boolean fits = around == null ? node.in().isEmpty() : node.in().isPresent()
                    && node.in().get().node().equals(around) && node.in().get().outcome().equals(way);
            if (fits) {
                return node.id();
            }
        }
        return null;
    }

    /**
     * Finds a node that exists.
     *
     * @param id its id
     * @return the node
     */
    @NotNull
    private DialogNode node(@NotNull final String id) {
        return this.find(id).orElseThrow();
    }

    /**
     * Finds a node.
     *
     * @param id its id
     * @return the node, or empty if there is none
     */
    @NotNull
    private Optional<DialogNode> find(@NotNull final String id) {
        return this.dialog.nodes().stream().filter(node -> node.id().equals(id)).findFirst();
    }

    /**
     * Changes the world.
     *
     * @param effect the change of a flag or of the coins
     */
    private void change(@NotNull final Effect effect) {
        effect.as(Effect.FLAG).ifPresent(flag -> {
            if (flag.value()) {
                this.on.add(flag.flag().flag());
            } else {
                this.on.remove(flag.flag().flag());
            }
        });
        effect.as(Effect.VARIABLE).ifPresent(coin -> this.coins += ((IntegerValue) coin.value()).value());
    }

    /**
     * Answers a condition.
     *
     * @param condition a condition of flags and of the term nobody knows
     * @return the answer, or {@code null} if nobody can tell
     */
    @Nullable
    private Boolean ask(@NotNull final Condition condition) {
        return switch (condition) {
            case Condition.Not(var part) -> {
                final Boolean answer = this.ask(part);
                yield answer == null ? null : Boolean.valueOf(!answer);
            }
            case Condition.All(var parts) -> {
                final List<String> answers = parts.stream().map(part -> String.valueOf(this.ask(part))).toList();
                yield answers.contains("false") ? Boolean.FALSE : answers.contains("null") ? null : Boolean.TRUE;
            }
            case Condition.Any(var parts) -> {
                final List<String> answers = parts.stream().map(part -> String.valueOf(this.ask(part))).toList();
                yield answers.contains("true") ? Boolean.TRUE : answers.contains("null") ? null : Boolean.FALSE;
            }
            case Condition.Term term -> Talk.FLAGS.stream().filter(flag -> term.params().toString().contains(flag))
                    .findFirst().map(this.on::contains).orElse(null);
        };
    }
}
