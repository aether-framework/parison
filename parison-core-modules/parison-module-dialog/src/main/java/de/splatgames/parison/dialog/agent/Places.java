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


package de.splatgames.parison.dialog.agent;

import de.splatgames.parison.dialog.api.Outcome;
import de.splatgames.parison.dialog.document.DialogDocuments;
import de.splatgames.parison.dialog.document.NodeBody;
import de.splatgames.parison.dialog.document.Within;
import de.splatgames.parison.dialog.play.KnownNodes;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Where the nodes of a dialog stand, read from the nodes as they are stored: the same rules the browser's editor
 * follows, so a change an agent makes leaves the dialog as the editor would.
 *
 * <p>A dialog stores its nodes as one list. A node without {@code in} stands at the top; a node with {@code in} stands
 * inside a way of another node: an answer of a choice, the {@code then} or {@code otherwise} of a condition, or an
 * outcome of a node another module adds. The nodes of one place keep their order in the list, and every node is stored
 * after the node that holds it, before whatever follows that holder in its own place.
 *
 * <p>The class only reads; it never changes a node it is given. It is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Places {

    /**
     * How many places deep a node may stand, counted as the browser's editor counts them.
     */
    static final int MOST_DEPTH = 7;

    /**
     * The kinds that hold no nodes: a node of these kinds has no way to stand in.
     */
    @NotNull
    private static final Set<String> HOLDS_NOTHING = Set.of("line", "change", "jump", "call", "end");

    /**
     * Not instantiable.
     */
    private Places() {
    }

    /**
     * A place a node can stand in: a way of the node that holds it.
     *
     * @param node    the id of the node that holds it
     * @param outcome the way of that node, such as an answer id or {@code then}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Place(@NotNull String node, @NotNull String outcome) {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        Place {
            Objects.requireNonNull(node, "node");
            Objects.requireNonNull(outcome, "outcome");
        }
    }

    /**
     * Where to put something within one place.
     *
     * @param in    the place; empty for the top of the dialog
     * @param after the id of the node it follows; empty to put it at the end, or first if {@code first} is set
     * @param first whether to put it before every other node of the place
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Spot(@NotNull Optional<Place> in, @NotNull Optional<String> after, boolean first) {

        /**
         * Checks the components.
         *
         * @throws NullPointerException     if a component is {@code null}
         * @throws IllegalArgumentException if both {@code after} and {@code first} are given
         */
        Spot {
            Objects.requireNonNull(in, "in");
            Objects.requireNonNull(after, "after");
            if (first && after.isPresent()) {
                throw new IllegalArgumentException("A spot is either first or after a node");
            }
        }

        /**
         * Returns the end of a place.
         *
         * @param in the place; empty for the top
         * @return the spot
         */
        @NotNull
        static Spot end(@NotNull final Optional<Place> in) {
            return new Spot(in, Optional.empty(), false);
        }

        /**
         * Returns the spot behind a node, or first in the place when there is no node.
         *
         * @param in    the place; empty for the top
         * @param after the node it follows; empty to put it first
         * @return the spot
         */
        @NotNull
        static Spot behind(@NotNull final Optional<Place> in, @NotNull final Optional<String> after) {
            return new Spot(in, after, after.isEmpty());
        }
    }

    /**
     * Returns the id of a node.
     *
     * @param node the node
     * @return its id
     */
    @NotNull
    static String id(@NotNull final JsonNode node) {
        return node.path("id").stringValue("");
    }

    /**
     * Finds a node by id.
     *
     * @param nodes the nodes
     * @param id    the id
     * @return the node, or {@code null} if there is none
     */
    @Nullable
    static ObjectNode nodeOf(@NotNull final List<ObjectNode> nodes, @NotNull final String id) {
        for (final ObjectNode node : nodes) {
            if (id(node).equals(id)) {
                return node;
            }
        }
        return null;
    }

    /**
     * Returns where a node stands. A stored place that cannot be read counts as a place nowhere, so the node is
     * astray, as the browser reads it.
     *
     * @param node the node
     * @return the place; empty at the top
     */
    @NotNull
    static Optional<Place> placeOf(@NotNull final JsonNode node) {
        final JsonNode in = node.get("in");
        if (in == null || in.isNull()) {
            return Optional.empty();
        }
        if (in.isObject() && in.path("node").isString() && in.path("outcome").isString()) {
            return Optional.of(new Place(in.get("node").stringValue(), in.get("outcome").stringValue()));
        }
        return Optional.of(new Place("", ""));
    }

    /**
     * Returns the readable answers of a choice: those with an id no other answer of it has.
     *
     * @param node the node
     * @return the answers in their order; empty for a node that is no choice
     */
    @NotNull
    static List<JsonNode> answersOf(@NotNull final JsonNode node) {
        if (!"choice".equals(node.path("kind").stringValue(null))) {
            return List.of();
        }
        final JsonNode stored = node.path("choice").path("answers");
        if (!stored.isArray()) {
            return List.of();
        }
        final List<JsonNode> named = new ArrayList<>();
        final Map<String, Integer> uses = new HashMap<>();
        for (final JsonNode answer : stored) {
            if (answer.isObject() && answer.path("id").isString()) {
                named.add(answer);
                uses.merge(answer.get("id").stringValue(), 1, Integer::sum);
            }
        }
        return named.stream().filter(answer -> uses.get(answer.get("id").stringValue()) == 1).toList();
    }

    /**
     * Returns the ways of a node that nodes can stand in.
     *
     * @param node the node
     * @return the ways in their order; empty for a kind that holds nothing; {@code null} for a kind this module does
     *         not know, whose every way counts
     */
    @Nullable
    static List<String> waysOf(@NotNull final JsonNode node) {
        final String kind = node.path("kind").stringValue(null);
        if ("choice".equals(kind)) {
            return answersOf(node).stream().map(answer -> answer.get("id").stringValue()).toList();
        }
        if ("if".equals(kind)) {
            return List.of(Within.THEN, Within.OTHERWISE);
        }
        return kind != null && HOLDS_NOTHING.contains(kind) ? List.of() : null;
    }

    /**
     * Returns the ways new nodes may go into, as the browser's editor offers them: those of a choice or a condition,
     * the outcomes a switched-on module names for its node, or none at all for a node no switched-on module can read.
     *
     * @param node  the node
     * @param kinds the kinds of nodes the switched-on modules add
     * @return the ways in their order; empty if the node is held: its module is off, it cannot be read, or its kind is
     *         one this version does not know, so nothing new may go in
     */
    @NotNull
    static Optional<List<String>> openWaysOf(@NotNull final JsonNode node, @NotNull final KnownNodes kinds) {
        final List<String> own = waysOf(node);
        if (own != null) {
            return Optional.of(own);
        }
        return payloadOf(node).flatMap(kinds::read)
                .map(meaning -> meaning.outcomes().stream().map(Outcome::id).toList());
    }

    /**
     * Returns what another module stored in its node.
     *
     * @param node the node
     * @return the payload; empty for a node of another kind or one whose payload cannot be read
     */
    @NotNull
    static Optional<ContributedPayload> payloadOf(@NotNull final JsonNode node) {
        if (!"contributed".equals(node.path("kind").stringValue(null))) {
            return Optional.empty();
        }
        try {
            return DialogDocuments.readBody(node) instanceof NodeBody.Added(final ContributedPayload payload)
                    ? Optional.of(payload) : Optional.empty();
        } catch (final IllegalArgumentException unreadable) {
            return Optional.empty();
        }
    }

    /**
     * Returns the nodes of one place in their order.
     *
     * @param nodes the nodes
     * @param place the place; empty for the top
     * @return the nodes standing there
     */
    @NotNull
    static List<ObjectNode> nodesIn(@NotNull final List<ObjectNode> nodes, @NotNull final Optional<Place> place) {
        return nodes.stream().filter(node -> placeOf(node).equals(place)).toList();
    }

    /**
     * Returns nodes with everything they hold, however deep.
     *
     * @param nodes the nodes
     * @param ids   the ids of the nodes to start from
     * @return the ids, with the ids of every node inside them
     */
    @NotNull
    static Set<String> withInner(@NotNull final List<ObjectNode> nodes, @NotNull final Iterable<String> ids) {
        final Map<String, ObjectNode> holders = new HashMap<>();
        for (final ObjectNode node : nodes) {
            holders.putIfAbsent(id(node), node);
        }
        final Map<String, List<String>> inner = new HashMap<>();
        for (final ObjectNode node : nodes) {
            final Optional<Place> place = placeOf(node);
            if (place.isEmpty()) {
                continue;
            }
            final ObjectNode holder = holders.get(place.get().node());
            if (holder == null) {
                continue;
            }
            final List<String> ways = waysOf(holder);
            if (ways != null && !ways.contains(place.get().outcome())) {
                continue;
            }
            inner.computeIfAbsent(place.get().node(), key -> new ArrayList<>()).add(id(node));
        }
        final Set<String> all = new LinkedHashSet<>();
        final ArrayDeque<String> open = new ArrayDeque<>();
        for (final String id : ids) {
            if (all.add(id)) {
                open.add(id);
            }
        }
        while (!open.isEmpty()) {
            for (final String each : inner.getOrDefault(open.poll(), List.of())) {
                if (all.add(each)) {
                    open.add(each);
                }
            }
        }
        return all;
    }

    /**
     * Returns how many holders a place lies in, the node holding it counted.
     *
     * @param nodes the nodes
     * @param place the place; empty for the top
     * @return {@code 0} for the top
     */
    static int depthOf(@NotNull final List<ObjectNode> nodes, @NotNull final Optional<Place> place) {
        final Set<String> seen = new HashSet<>();
        Optional<Place> at = place;
        while (at.isPresent() && seen.add(at.get().node())) {
            final ObjectNode holder = nodeOf(nodes, at.get().node());
            at = holder == null ? Optional.empty() : placeOf(holder);
        }
        return seen.size();
    }

    /**
     * Returns how many levels of nodes a node holds below itself.
     *
     * @param nodes the nodes
     * @param id    the id of the node
     * @return {@code 0} for a node that holds nothing
     */
    static int heightOf(@NotNull final List<ObjectNode> nodes, @NotNull final String id) {
        final Set<String> seen = new HashSet<>(Set.of(id));
        Set<String> level = Set.of(id);
        for (int height = 0; ; height++) {
            final Set<String> next = new HashSet<>();
            for (final ObjectNode node : nodes) {
                final Optional<Place> place = seen.contains(id(node)) ? Optional.empty() : placeOf(node);
                if (place.isPresent() && level.contains(place.get().node())) {
                    next.add(id(node));
                }
            }
            if (next.isEmpty()) {
                return height;
            }
            seen.addAll(next);
            level = next;
        }
    }

    /**
     * Returns whether a place is gone: its holder is gone or no longer has the way.
     *
     * @param nodes the nodes
     * @param place the place; empty for the top, which is never gone
     * @return whether nothing can stand there
     */
    static boolean isGone(@NotNull final List<ObjectNode> nodes, @NotNull final Optional<Place> place) {
        if (place.isEmpty()) {
            return false;
        }
        final ObjectNode holder = nodeOf(nodes, place.get().node());
        if (holder == null) {
            return true;
        }
        final List<String> ways = waysOf(holder);
        return ways != null && !ways.contains(place.get().outcome());
    }

    /**
     * Returns whether something of a height may stand in a place.
     *
     * @param nodes  the nodes
     * @param place  the place; empty for the top
     * @param height how many levels the thing holds below itself
     * @return {@code null} if it may; else {@code "gone"} or {@code "too-deep"}
     */
    @Nullable
    static String refusedAt(@NotNull final List<ObjectNode> nodes, @NotNull final Optional<Place> place,
                            final int height) {
        if (isGone(nodes, place)) {
            return "gone";
        }
        return depthOf(nodes, place) + height > MOST_DEPTH ? "too-deep" : null;
    }

    /**
     * Puts nodes into the list at a spot, behind everything the node they follow holds.
     *
     * @param nodes the nodes
     * @param spot  where; an {@code after} that is no node of the place puts them at the end
     * @param added the nodes to put there, in their order
     * @return a new list
     */
    @NotNull
    static List<ObjectNode> putAt(@NotNull final List<ObjectNode> nodes, @NotNull final Spot spot,
                                  @NotNull final List<ObjectNode> added) {
        final List<ObjectNode> siblings = nodesIn(nodes, spot.in());
        int before;
        if (spot.first()) {
            before = -1;
        } else if (spot.after().isEmpty()) {
            before = siblings.size() - 1;
        } else {
            before = indexOfId(siblings, spot.after().get());
            if (before == -1) {
                before = siblings.size() - 1;
            }
        }
        final ObjectNode previous = before >= 0 && before < siblings.size() ? siblings.get(before) : null;
        final ObjectNode next = before + 1 < siblings.size() ? siblings.get(before + 1) : null;
        int index = next == null ? nodes.size() : indexOfSame(nodes, next);
        if (previous != null) {
            index = Math.min(index, behind(nodes, id(previous)));
        } else if (next == null && spot.in().isPresent()) {
            index = behind(nodes, spot.in().get().node());
        }
        final List<ObjectNode> list = new ArrayList<>(nodes.subList(0, index));
        list.addAll(added);
        list.addAll(nodes.subList(index, nodes.size()));
        return list;
    }

    /**
     * Returns a node standing in a place.
     *
     * @param node  the node
     * @param place the place; empty for the top
     * @return the node itself if it stands there already, else a copy
     */
    @NotNull
    static ObjectNode placed(@NotNull final ObjectNode node, @NotNull final Optional<Place> place) {
        if (placeOf(node).equals(place)) {
            return node;
        }
        final ObjectNode copy = node.deepCopy();
        copy.remove("in");
        place.ifPresent(at -> {
            final ObjectNode in = copy.putObject("in");
            in.put("node", at.node());
            in.put("outcome", at.outcome());
        });
        return copy;
    }

    /**
     * Returns the id of the node before a node in its place.
     *
     * @param nodes the nodes
     * @param node  the node
     * @return the id; empty if the node comes first
     */
    @NotNull
    static Optional<String> siblingBefore(@NotNull final List<ObjectNode> nodes, @NotNull final ObjectNode node) {
        final List<ObjectNode> siblings = nodesIn(nodes, placeOf(node));
        final int at = indexOfSame(siblings, node);
        return at > 0 ? Optional.of(id(siblings.get(at - 1))) : Optional.empty();
    }

    /**
     * Returns the index in the list just behind a node and everything it holds.
     *
     * @param nodes the nodes
     * @param id    the id of the node
     * @return the index
     */
    private static int behind(@NotNull final List<ObjectNode> nodes, @NotNull final String id) {
        final Set<String> held = withInner(nodes, List.of(id));
        for (int index = nodes.size() - 1; index >= 0; index--) {
            if (held.contains(id(nodes.get(index)))) {
                return index + 1;
            }
        }
        return 0;
    }

    /**
     * Returns the index of the node with an id.
     *
     * @param nodes the nodes
     * @param id    the id
     * @return the index, or {@code -1}
     */
    static int indexOfId(@NotNull final List<ObjectNode> nodes, @NotNull final String id) {
        for (int index = 0; index < nodes.size(); index++) {
            if (id(nodes.get(index)).equals(id)) {
                return index;
            }
        }
        return -1;
    }

    /**
     * Returns the index of the very same node object.
     *
     * @param nodes the nodes
     * @param node  the node
     * @return the index, or {@code -1}
     */
    private static int indexOfSame(@NotNull final List<ObjectNode> nodes, @NotNull final ObjectNode node) {
        for (int index = 0; index < nodes.size(); index++) {
            if (isSame(nodes.get(index), node)) {
                return index;
            }
        }
        return -1;
    }

    /**
     * Returns whether two nodes are the very same object. The edits work on the list the change holds and tell a node
     * apart from an equal copy, so value equality would be wrong here.
     *
     * @param left  one node
     * @param right the other
     * @return whether they are one object
     */
    @SuppressWarnings("ReferenceEquality")
    static boolean isSame(@NotNull final JsonNode left, @NotNull final JsonNode right) {
        return left == right;
    }
}
