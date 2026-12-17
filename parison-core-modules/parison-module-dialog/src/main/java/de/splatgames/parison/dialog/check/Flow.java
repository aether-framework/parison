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
package de.splatgames.parison.dialog.check;

import de.splatgames.parison.dialog.api.Outcome;
import de.splatgames.parison.dialog.document.NodeBody;
import de.splatgames.parison.dialog.document.Within;
import de.splatgames.parison.dialog.play.KnownNodes;
import de.splatgames.parison.dialog.play.Outline;
import de.splatgames.parison.npc.api.speech.Answer;
import de.splatgames.parison.world.api.condition.Truth;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Where a conversation can go from each node, whatever is true in the world.
 *
 * <p>A condition can go both ways unless it is settled by itself, such as an empty one. So a node this finds no way to
 * is not reached in any game. The work grows with the number of nodes and ways.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Flow {

    /**
     * The nodes with their places.
     */
    @NotNull
    private final Outline outline;

    /**
     * Where each node leads, by its id.
     */
    @NotNull
    private final Map<String, Ways> ways = new LinkedHashMap<>();

    /**
     * The nodes that can be reached.
     */
    @NotNull
    private final Set<String> reached = new HashSet<>();

    /**
     * Works out the ways of a conversation.
     *
     * @param outline the nodes with their places
     */
    Flow(@NotNull final Outline outline) {
        this.outline = outline;
        outline.order().forEach(node -> this.ways.put(node.id(), this.from(node)));
        final Deque<String> open = new ArrayDeque<>();
        outline.first().ifPresent(first -> open.push(first.id()));
        while (!open.isEmpty()) {
            final String id = open.pop();
            if (this.reached.add(id)) {
                this.ways.get(id).to().forEach(open::push);
            }
        }
    }

    /**
     * Tells whether a conversation that starts at the first node can come to a node.
     *
     * @param id the id of the node
     * @return whether there is a way
     */
    boolean isReached(@NotNull final String id) {
        return this.reached.contains(id);
    }

    /**
     * Finds the circles a conversation goes through without asking anybody.
     *
     * @return each with its nodes in the order people read them; only those that can be reached, and of those a
     *         condition can lead out of only the ones that change nothing, so that the condition never gets another
     *         answer
     */
    @NotNull
    @Unmodifiable
    List<Circle> circles() {
        final List<String> nodes = this.outline.order().stream().map(Outline.Node::id)
                .filter(id -> this.isReached(id) && !this.ways.get(id).asks()).toList();
        final Map<String, List<String>> back = new LinkedHashMap<>();
        nodes.forEach(id -> back.put(id, new ArrayList<>()));
        nodes.forEach(id -> this.ways.get(id).to().stream().filter(back::containsKey)
                .forEach(target -> back.get(target).add(id)));
        final Set<String> seen = new HashSet<>();
        final List<List<String>> circles = new ArrayList<>();
        for (final String start : this.lastLeft(nodes, back.keySet())) {
            final List<String> group = new ArrayList<>();
            final Deque<String> open = new ArrayDeque<>(List.of(start));
            while (!open.isEmpty()) {
                final String id = open.pop();
                if (seen.add(id)) {
                    group.add(id);
                    back.get(id).forEach(open::push);
                }
            }
            if (group.size() > 1 || (group.size() == 1 && this.ways.get(start).to().contains(start))) {
                circles.add(group);
            }
        }
        return circles.stream().map(group -> this.circle(group, nodes))
                .filter(circle -> !circle.leavable()
                        || circle.nodes().stream().noneMatch(id -> this.ways.get(id).changes()))
                .toList();
    }

    /**
     * Describes a circle.
     *
     * @param group the ids of its nodes
     * @param order every id in the order people read them
     * @return the circle
     */
    @NotNull
    private Circle circle(@NotNull final List<String> group, @NotNull final List<String> order) {
        final Set<String> inside = new HashSet<>(group);
        return new Circle(order.stream().filter(inside::contains).toList(), group.stream().map(this.ways::get)
                .anyMatch(way -> way.ends() || !inside.containsAll(way.to())));
    }

    /**
     * Walks through some nodes, each deep before wide.
     *
     * @param nodes the nodes to start from, in order
     * @param among the nodes to stay in
     * @return the nodes, the one that was left last first
     */
    @NotNull
    @Unmodifiable
    private List<String> lastLeft(@NotNull final List<String> nodes, @NotNull final Set<String> among) {
        final List<String> left = new ArrayList<>();
        final Set<String> seen = new HashSet<>();
        for (final String start : nodes) {
            final Deque<Map.Entry<String, Integer>> open = new ArrayDeque<>();
            if (seen.add(start)) {
                open.push(Map.entry(start, 0));
            }
            while (!open.isEmpty()) {
                final Map.Entry<String, Integer> at = open.pop();
                final List<String> to = this.ways.get(at.getKey()).to();
                if (at.getValue() == to.size()) {
                    left.add(at.getKey());
                    continue;
                }
                open.push(Map.entry(at.getKey(), at.getValue() + 1));
                final String next = to.get(at.getValue());
                if (among.contains(next) && seen.add(next)) {
                    open.push(Map.entry(next, 0));
                }
            }
        }
        Collections.reverse(left);
        return Collections.unmodifiableList(left);
    }

    /**
     * Works out where one node leads.
     *
     * @param node the node
     * @return its ways
     */
    @NotNull
    private Ways from(@NotNull final Outline.Node node) {
        return switch (node.node().body()) {
            case NodeBody.Said ignored -> Ways.to(false, false, List.of(node.after()));
            case NodeBody.Changes(var effects) -> Ways.to(false, !effects.isEmpty(), List.of(node.after()));
            case NodeBody.Calls ignored -> Ways.to(true, true, List.of(node.after()));
            case NodeBody.Unknown ignored -> Ways.to(true, true, List.of(node.after()));
            case NodeBody.End ignored -> Ways.to(false, false, List.of(Optional.empty()));
            case NodeBody.Jump(var target) -> Ways.to(false, false, List.of(this.outline.find(target)));
            case NodeBody.IfBlock(var when) -> {
                final List<Optional<Outline.Node>> to = new ArrayList<>();
                final Truth settled = Settled.truth(when);
                if (settled != Truth.FALSE) {
                    to.add(node.into(Within.THEN));
                }
                if (settled != Truth.TRUE) {
                    to.add(node.into(Within.OTHERWISE));
                }
                yield Ways.to(false, false, to);
            }
            case NodeBody.Asked(var choice) -> {
                final List<Optional<Outline.Node>> to = new ArrayList<>();
                boolean certain = false;
                for (final Answer answer : choice.answers()) {
                    final Truth settled = Settled.truth(answer.when());
                    certain |= settled == Truth.TRUE && !answer.once();
                    if (settled != Truth.FALSE) {
                        to.add(node.into(answer.id()));
                    }
                }
                final boolean asks = !to.isEmpty();
                if (!certain) {
                    to.add(node.after());
                }
                yield Ways.to(asks, asks, to);
            }
            case NodeBody.Added ignored -> node.meaning().map(meaning -> added(node, meaning))
                    .orElseGet(() -> Ways.to(true, true, List.of(node.after())));
        };
    }

    /**
     * Works out where a node of another module leads.
     *
     * @param node    the node
     * @param meaning what it does
     * @return its ways
     */
    @NotNull
    private static Ways added(@NotNull final Outline.Node node, @NotNull final KnownNodes.Meaning meaning) {
        final List<Optional<Outline.Node>> to = new ArrayList<>();
        boolean certain = false;
        boolean changes = meaning.changes().filter(List::isEmpty).isEmpty();
        boolean spoken = false;
        for (final Outcome outcome : meaning.outcomes()) {
            final Truth settled = Settled.truth(outcome.when());
            certain |= settled == Truth.TRUE;
            changes |= !outcome.changes().isEmpty();
            spoken |= outcome.text().isPresent();
            if (settled != Truth.FALSE) {
                to.add(node.into(outcome.id()));
            }
        }
        // Which of several ways it takes is up to its module, so it may well leave a circle by itself.
        final boolean asks = to.size() > 1 || (spoken && !to.isEmpty());
        if (!certain) {
            to.add(node.after());
        }
        return Ways.to(asks, changes, to);
    }

    /**
     * Counts the nodes.
     *
     * @return how many there are and how many can be reached
     */
    @NotNull
    @Override
    public String toString() {
        return "Flow[" + this.reached.size() + " of " + this.ways.size() + " nodes reached]";
    }

    /**
     * Nodes that lead to each other without asking anybody.
     *
     * @param nodes    the ids of the nodes
     * @param leavable whether a condition can lead out of it
     */
    record Circle(@NotNull @Unmodifiable List<String> nodes, boolean leavable) {
    }

    /**
     * Where a node leads.
     *
     * @param asks    whether somebody or something nobody knows decides there
     * @param changes whether something may change there
     * @param to      the ids of the nodes that can come next
     * @param ends    whether the conversation can be over there
     */
    private record Ways(boolean asks, boolean changes, @NotNull @Unmodifiable List<String> to, boolean ends) {

        /**
         * Sorts ways into nodes and ends.
         *
         * @param asks    whether somebody decides there
         * @param changes whether something may change there
         * @param to      the nodes that can come next; an empty one is the end of the conversation
         * @return the ways, each node once
         */
        @NotNull
        private static Ways to(final boolean asks, final boolean changes,
                               @NotNull final List<Optional<Outline.Node>> to) {
            return new Ways(asks, changes, to.stream().flatMap(Optional::stream).map(Outline.Node::id).distinct()
                    .toList(), to.stream().anyMatch(Optional::isEmpty));
        }
    }
}
