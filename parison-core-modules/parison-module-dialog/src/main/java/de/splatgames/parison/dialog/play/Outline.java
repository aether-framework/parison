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
import de.splatgames.parison.dialog.document.DialogDocument;
import de.splatgames.parison.dialog.document.DialogNode;
import de.splatgames.parison.dialog.document.NodeBody;
import de.splatgames.parison.dialog.document.Within;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.npc.api.speech.Answer;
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
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The nodes of a conversation as they lie in each other.
 *
 * <p>A conversation stores its nodes in one list, and each names the one it lies in. Every node of the list is in
 * exactly one of three places here:
 * <ul>
 *   <li>{@link #order()}: it lies at the top, or in a way that the node around it has, up to the top</li>
 *   <li>{@link #held()}: it lies in a node that cannot be understood, such as one of a module that is switched off, and
 *       has its place again once that one is understood</li>
 *   <li>{@link #astray()}: the node around it is gone, has no such way or lies in the node itself</li>
 * </ul>
 * The work grows with the number of the nodes, however deep they lie. Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Outline {

    /**
     * The kinds of nodes other modules add.
     */
    @NotNull
    private final KnownNodes kinds;

    /**
     * The nodes that have a place, by their ids.
     */
    @NotNull
    private final Map<String, Node> placed;

    /**
     * The nodes that have a place, in the order people read them.
     */
    @NotNull
    @Unmodifiable
    private final List<Node> order;

    /**
     * The nodes inside something that cannot be understood.
     */
    @NotNull
    @Unmodifiable
    private final List<DialogNode> held;

    /**
     * The nodes without a place.
     */
    @NotNull
    @Unmodifiable
    private final List<DialogNode> astray;

    /**
     * Sorts the nodes of a conversation.
     *
     * @param dialog the conversation
     * @param kinds  the kinds of nodes other modules add
     */
    private Outline(@NotNull final DialogDocument dialog, @NotNull final KnownNodes kinds) {
        this.kinds = kinds;
        final Map<String, Node> all = new LinkedHashMap<>();
        dialog.nodes().forEach(node -> all.put(node.id(), new Node(node, kinds)));
        final Map<String, Place> places = new HashMap<>();
        all.values().forEach(node -> settle(node, all, places));
        final List<DialogNode> inside = new ArrayList<>();
        final List<DialogNode> lost = new ArrayList<>();
        final List<Node> top = new ArrayList<>();
        this.placed = new HashMap<>();
        for (final Node node : all.values()) {
            switch (places.get(node.id())) {
                case PLACED -> {
                    this.placed.put(node.id(), node);
                    final Optional<Within> in = node.node.in();
                    node.around = in.map(within -> all.get(within.node())).orElse(null);
                    append(in.isEmpty() ? top : node.around.ways.get(in.get().outcome()), node);
                }
                case HELD -> inside.add(node.node);
                case ASTRAY -> lost.add(node.node);
            }
        }
        this.held = Collections.unmodifiableList(inside);
        this.astray = Collections.unmodifiableList(lost);
        this.order = read(top);
    }

    /**
     * Sorts the nodes of a conversation.
     *
     * @param dialog the conversation
     * @param kinds  the kinds of nodes other modules add
     * @return the nodes as they lie in each other
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static Outline of(@NotNull final DialogDocument dialog, @NotNull final KnownNodes kinds) {
        return new Outline(dialog, kinds);
    }

    /**
     * Finds out where a node and everything around it lie.
     *
     * @param node   the node
     * @param all    every node by its id
     * @param places the places found so far; gets those of the node and of what is around it
     */
    private static void settle(@NotNull final Node node, @NotNull final Map<String, Node> all,
                               @NotNull final Map<String, Place> places) {
        final Deque<Node> open = new ArrayDeque<>();
        final Set<String> climbed = new HashSet<>();
        Node at = node;
        Place place = null;
        while (place == null) {
            final Place known = places.get(at.id());
            final Optional<Within> in = at.node.in();
            if (known != null) {
                place = known;
            } else if (!climbed.add(at.id())) {
                // It lies in itself: whoever is on the way here has no way up to the top.
                place = Place.ASTRAY;
            } else if (in.isEmpty()) {
                place = Place.PLACED;
                places.put(at.id(), place);
            } else if (all.containsKey(in.get().node())) {
                open.push(at);
                at = all.get(in.get().node());
            } else {
                place = Place.ASTRAY;
                places.put(at.id(), place);
            }
        }
        // From the top down: each node lies where the one around it lets it.
        while (!open.isEmpty()) {
            final Node inner = open.pop();
            final Within in = inner.node.in().orElseThrow();
            final Node outer = all.get(in.node());
            if (place != Place.ASTRAY) {
                place = outer.isClosed() ? Place.HELD
                        : outer.ways.containsKey(in.outcome()) ? place : Place.ASTRAY;
            }
            places.put(inner.id(), place);
        }
    }

    /**
     * Adds a node behind its neighbors.
     *
     * @param neighbors the nodes before it on the same way
     * @param node      the node
     */
    private static void append(@NotNull final List<Node> neighbors, @NotNull final Node node) {
        if (!neighbors.isEmpty()) {
            neighbors.getLast().next = node;
        }
        neighbors.add(node);
    }

    /**
     * Returns nodes and everything inside in the order people read them.
     *
     * @param top the nodes at the top
     * @return all of them, each with its depth
     */
    @NotNull
    @Unmodifiable
    private static List<Node> read(@NotNull final List<Node> top) {
        final List<Node> order = new ArrayList<>();
        final Deque<Node> open = new ArrayDeque<>();
        top.reversed().forEach(open::push);
        while (!open.isEmpty()) {
            final Node node = open.pop();
            node.depth = node.around == null ? 1 : node.around.depth + 1;
            node.after = node.next != null || node.around == null ? node.next : node.around.after;
            order.add(node);
            List.copyOf(node.ways.values()).reversed().forEach(way -> way.reversed().forEach(open::push));
        }
        return Collections.unmodifiableList(order);
    }

    /**
     * Returns the nodes that have a place.
     *
     * @return the nodes in the order people read them: each before what lies inside, and that before its neighbor
     */
    @NotNull
    @Unmodifiable
    public List<Node> order() {
        return this.order;
    }

    /**
     * Returns the nodes inside something that cannot be understood.
     *
     * @return the nodes in the order they are stored
     */
    @NotNull
    @Unmodifiable
    public List<DialogNode> held() {
        return this.held;
    }

    /**
     * Returns the nodes without a place.
     *
     * @return the nodes in the order they are stored
     */
    @NotNull
    @Unmodifiable
    public List<DialogNode> astray() {
        return this.astray;
    }

    /**
     * Returns a node that has a place.
     *
     * @param id its id
     * @return the node, or empty if there is none or it has no place
     */
    @NotNull
    public Optional<Node> find(@NotNull final String id) {
        return Optional.ofNullable(this.placed.get(id));
    }

    /**
     * Tells whether an enabled module has the kind of a node.
     *
     * @param payload the data of the node
     * @return whether its kind is known, whatever the data holds
     */
    boolean knows(@NotNull final ContributedPayload payload) {
        return this.kinds.isKnown(payload);
    }

    /**
     * Returns the first node.
     *
     * @return the node a conversation starts with, or empty if it has none
     */
    @NotNull
    public Optional<Node> first() {
        return this.order.stream().findFirst();
    }

    /**
     * Counts the nodes.
     *
     * @return how many nodes are in each of the three places
     */
    @NotNull
    @Override
    public String toString() {
        return "Outline[" + this.order.size() + " placed, " + this.held.size() + " held, " + this.astray.size()
                + " astray]";
    }

    /**
     * Where a node lies.
     */
    private enum Place {

        /**
         * On a way up to the top.
         */
        PLACED,

        /**
         * In something that cannot be understood.
         */
        HELD,

        /**
         * Nowhere.
         */
        ASTRAY
    }

    /**
     * A node with what is around it.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Node {

        /**
         * The node as it is stored.
         */
        @NotNull
        private final DialogNode node;

        /**
         * What it does if another module added it and it can be understood, otherwise {@code null}.
         */
        @Nullable
        private final KnownNodes.Meaning meaning;

        /**
         * The nodes inside by the ways they lie in.
         */
        @NotNull
        private final Map<String, List<Node>> ways = new LinkedHashMap<>();

        /**
         * The node it lies in, or {@code null} at the top.
         */
        @Nullable
        private Node around;

        /**
         * The neighbor behind it on the same way, or {@code null} if it is the last one.
         */
        @Nullable
        private Node next;

        /**
         * What comes once it is over, or {@code null} at the very end.
         */
        @Nullable
        private Node after;

        /**
         * How deep it lies; 1 at the top.
         */
        private int depth;

        /**
         * Creates a node that nothing is around of yet.
         *
         * @param node  the node as it is stored
         * @param kinds the kinds of nodes other modules add
         */
        private Node(@NotNull final DialogNode node, @NotNull final KnownNodes kinds) {
            this.node = node;
            this.meaning = node.body() instanceof NodeBody.Added(var payload) ? kinds.read(payload).orElse(null)
                    : null;
            switch (node.body()) {
                case NodeBody.Asked(var choice) -> choice.answers().stream().map(Answer::id).forEach(this::open);
                case NodeBody.IfBlock ignored -> List.of(Within.THEN, Within.OTHERWISE).forEach(this::open);
                case NodeBody.Added ignored when this.meaning != null ->
                        this.meaning.outcomes().stream().map(Outcome::id).forEach(this::open);
                default -> {
                    // Nothing lies inside.
                }
            }
        }

        /**
         * Gives the node a way that others can lie in.
         *
         * @param way the id of the way
         */
        private void open(@NotNull final String way) {
            this.ways.put(way, new ArrayList<>());
        }

        /**
         * Tells whether nobody knows which ways the node has.
         *
         * @return whether it cannot be understood
         */
        public boolean isClosed() {
            return this.node.body() instanceof NodeBody.Unknown
                    || (this.node.body() instanceof NodeBody.Added && this.meaning == null);
        }

        /**
         * Returns the id.
         *
         * @return the id of the node
         */
        @NotNull
        public String id() {
            return this.node.id();
        }

        /**
         * Returns the node.
         *
         * @return the node as it is stored
         */
        @NotNull
        public DialogNode node() {
            return this.node;
        }

        /**
         * Returns what the node of another module does.
         *
         * @return what it does, or empty if it is a node of this module or cannot be understood
         */
        @NotNull
        public Optional<KnownNodes.Meaning> meaning() {
            return Optional.ofNullable(this.meaning);
        }

        /**
         * Returns how deep the node lies.
         *
         * @return 1 at the top, one more in each node around it
         */
        public int depth() {
            return this.depth;
        }

        /**
         * Returns where the conversation goes when it takes a way of this node.
         *
         * @param way the id of the way
         * @return the first node on the way, or what comes {@link #after()} this node if the way is empty
         */
        @NotNull
        public Optional<Node> into(@NotNull final String way) {
            final List<Node> inside = this.ways.getOrDefault(way, List.of());
            return inside.isEmpty() ? this.after() : Optional.of(inside.getFirst());
        }

        /**
         * Returns where the conversation goes once this node and everything inside is over.
         *
         * @return the neighbor behind it, or the one behind the node around it, or empty at the very end
         */
        @NotNull
        public Optional<Node> after() {
            return Optional.ofNullable(this.after);
        }

        /**
         * Names the node.
         *
         * @return its id and how deep it lies
         */
        @NotNull
        @Override
        public String toString() {
            return "Node[" + this.id() + ", depth " + this.depth + "]";
        }
    }
}
