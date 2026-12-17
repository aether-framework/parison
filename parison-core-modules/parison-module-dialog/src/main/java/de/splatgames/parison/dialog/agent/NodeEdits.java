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

import de.splatgames.parison.dialog.agent.Places.Place;
import de.splatgames.parison.dialog.agent.Places.Spot;
import de.splatgames.parison.dialog.play.DialogLimits;
import de.splatgames.parison.dialog.play.KnownNodes;
import de.splatgames.parison.module.api.tool.ToolFailure;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The changes an agent makes to the nodes and answers of a dialog, with the rules of the browser's editor: a node
 * moves and goes with everything inside it, a place deeper than the editor allows or a way that is gone is refused, and
 * a choice holds at most as many answers as a dialog can play.
 *
 * <p>Each method takes the nodes as they are and returns a new list; it never changes a node it is given. Where the
 * editor quietly does nothing or puts a node elsewhere, these methods refuse with a sentence that says why, so an
 * agent never believes a change was made that was not.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class NodeEdits {

    /**
     * Not instantiable.
     */
    private NodeEdits() {
    }

    /**
     * Adds a node at a spot.
     *
     * @param nodes the nodes
     * @param node  the new node, without a place
     * @param spot  where it goes
     * @param kinds the kinds of nodes the switched-on modules add
     * @return the new list
     * @throws ToolFailure if the id is taken, the dialog is full, or the spot is gone, held, too deep or unknown
     */
    @NotNull
    static List<ObjectNode> add(@NotNull final List<ObjectNode> nodes, @NotNull final ObjectNode node,
                                @NotNull final Spot spot, @NotNull final KnownNodes kinds) throws ToolFailure {
        final String id = Places.id(node);
        if (Places.nodeOf(nodes, id) != null) {
            throw new ToolFailure("Nothing was written: the dialog already has a node " + id
                    + ". Leave the id out to get a new one");
        }
        if (nodes.size() >= DialogLimits.MAX_NODES) {
            throw new ToolFailure("Nothing was written: a dialog holds at most " + DialogLimits.MAX_NODES
                    + " nodes. Start a second dialog and lead there");
        }
        refuseSpot(nodes, spot, 0, Set.of(), kinds);
        return Places.putAt(nodes, spot, List.of(Places.placed(node, spot.in())));
    }

    /**
     * Moves a node with everything inside it to a spot.
     *
     * @param nodes the nodes
     * @param id    the id of the node
     * @param spot  where it goes; {@code after} may name the node itself, which keeps it where it is
     * @param kinds the kinds of nodes the switched-on modules add
     * @return the new list; the same list if the node already stands there
     * @throws ToolFailure if the node is unknown, or the spot lies inside it, is gone, held, too deep or unknown
     */
    @NotNull
    static List<ObjectNode> move(@NotNull final List<ObjectNode> nodes, @NotNull final String id,
                                 @NotNull final Spot spot, @NotNull final KnownNodes kinds) throws ToolFailure {
        final ObjectNode node = require(nodes, id);
        final Set<String> moved = Places.withInner(nodes, List.of(id));
        if (spot.in().isPresent() && moved.contains(spot.in().get().node())) {
            throw new ToolFailure("Nothing was written: the node " + id + " cannot move into "
                    + spot.in().get().node() + ", which lies inside it");
        }
        final Set<String> self = spot.after().filter(id::equals).isPresent() ? Set.of(id) : Set.of();
        refuseSpot(nodes, spot, Places.heightOf(nodes, id), self, kinds);
        final List<ObjectNode> taken = new ArrayList<>();
        final List<ObjectNode> rest = new ArrayList<>();
        for (final ObjectNode each : nodes) {
            if (moved.contains(Places.id(each))) {
                taken.add(Places.isSame(each, node) ? Places.placed(each, spot.in()) : each);
            } else {
                rest.add(each);
            }
        }
        final Spot target = spot.after().filter(id::equals).isPresent()
                ? Spot.behind(spot.in(), Places.siblingBefore(nodes, node)) : spot;
        final List<ObjectNode> list = Places.putAt(rest, target, taken);
        return same(list, nodes) ? nodes : list;
    }

    /**
     * Removes a node with everything inside it.
     *
     * @param nodes the nodes
     * @param id    the id of the node
     * @return the new list
     * @throws ToolFailure if the node is unknown
     */
    @NotNull
    static List<ObjectNode> remove(@NotNull final List<ObjectNode> nodes, @NotNull final String id)
            throws ToolFailure {
        require(nodes, id);
        final Set<String> gone = Places.withInner(nodes, List.of(id));
        return nodes.stream().filter(node -> !gone.contains(Places.id(node))).toList();
    }

    /**
     * Removes a node and keeps what was inside it: the nodes of its ways take its place, the ways in their order.
     *
     * @param nodes the nodes
     * @param id    the id of the node
     * @return the new list
     * @throws ToolFailure if the node is unknown, or it stands inside itself, so what it holds would have no place
     */
    @NotNull
    static List<ObjectNode> dissolve(@NotNull final List<ObjectNode> nodes, @NotNull final String id)
            throws ToolFailure {
        final ObjectNode holder = require(nodes, id);
        final Set<String> all = Places.withInner(nodes, List.of(id));
        final Optional<Place> place = Places.placeOf(holder);
        if (place.isPresent() && all.contains(place.get().node())) {
            throw new ToolFailure("Nothing was written: the node " + id + " stands inside itself, through "
                    + place.get().node() + ", so what it holds would have no place to go. Remove it with what it "
                    + "holds, or move it to the top first");
        }
        final List<String> ways = Optional.ofNullable(Places.waysOf(holder)).orElse(List.of());
        final Comparator<ObjectNode> byWay = Comparator.comparingInt(node -> {
            final int at = ways.indexOf(Places.placeOf(node).map(Place::outcome).orElse(""));
            return at == -1 ? ways.size() : at;
        });
        final List<ObjectNode> roots = nodes.stream()
                .filter(node -> Places.placeOf(node).filter(in -> in.node().equals(id)).isPresent()
                        && !Places.isGone(nodes, Places.placeOf(node)))
                .sorted(byWay).toList();
        final List<ObjectNode> taken = new ArrayList<>();
        for (final ObjectNode root : roots) {
            final Set<String> held = Places.withInner(nodes, List.of(Places.id(root)));
            for (final ObjectNode node : nodes) {
                if (held.contains(Places.id(node))) {
                    taken.add(Places.isSame(node, root) ? Places.placed(node, place) : node);
                }
            }
        }
        final List<ObjectNode> rest = nodes.stream().filter(node -> !all.contains(Places.id(node))).toList();
        return Places.putAt(rest, Spot.behind(place, Places.siblingBefore(nodes, holder)), taken);
    }

    /**
     * Adds an answer to a choice.
     *
     * @param nodes  the nodes
     * @param choice the id of the choice
     * @param answer the answer as it is stored, with its id
     * @param after  the id of the answer it follows; empty to put it at the end, unless {@code first}
     * @param first  whether to put it before every other answer
     * @return the new list
     * @throws ToolFailure if the choice is unknown, the id is taken, the choice is full or {@code after} is unknown
     */
    @NotNull
    static List<ObjectNode> addAnswer(@NotNull final List<ObjectNode> nodes, @NotNull final String choice,
                                      @NotNull final ObjectNode answer, @NotNull final Optional<String> after,
                                      final boolean first) throws ToolFailure {
        final ObjectNode node = requireChoice(nodes, choice);
        final List<JsonNode> answers = stored(node);
        final String id = answer.path("id").stringValue("");
        if (indexOf(answers, id) != -1) {
            throw new ToolFailure("Nothing was written: the choice " + choice + " already has an answer " + id);
        }
        if (answers.size() >= DialogLimits.MAX_ANSWERS) {
            throw new ToolFailure("Nothing was written: a choice holds at most " + DialogLimits.MAX_ANSWERS
                    + " answers. Add a second choice");
        }
        final int at = first ? 0 : after.isEmpty() ? answers.size() : requireAnswer(answers, choice, after.get()) + 1;
        answers.add(at, answer);
        return replaced(nodes, node, answering(node, answers));
    }

    /**
     * Moves an answer within its choice.
     *
     * @param nodes  the nodes
     * @param choice the id of the choice
     * @param id     the id of the answer
     * @param after  the id of the answer it follows; empty to put it first
     * @return the new list; the same list if the answer already stands there
     * @throws ToolFailure if the choice or an answer is unknown
     */
    @NotNull
    static List<ObjectNode> moveAnswer(@NotNull final List<ObjectNode> nodes, @NotNull final String choice,
                                       @NotNull final String id, @NotNull final Optional<String> after)
            throws ToolFailure {
        final ObjectNode node = requireChoice(nodes, choice);
        final List<JsonNode> answers = stored(node);
        final int from = requireAnswer(answers, choice, id);
        if (after.filter(id::equals).isPresent()) {
            return nodes;
        }
        if (after.isPresent()) {
            requireAnswer(answers, choice, after.get());
        }
        final JsonNode answer = answers.remove(from);
        answers.add(after.isEmpty() ? 0 : indexOf(answers, after.get()) + 1, answer);
        final ObjectNode changed = answering(node, answers);
        return changed.equals(node) ? nodes : replaced(nodes, node, changed);
    }

    /**
     * Removes an answer of a choice with every node inside it.
     *
     * @param nodes  the nodes
     * @param choice the id of the choice
     * @param id     the id of the answer
     * @return the new list
     * @throws ToolFailure if the choice or the answer is unknown
     */
    @NotNull
    static List<ObjectNode> removeAnswer(@NotNull final List<ObjectNode> nodes, @NotNull final String choice,
                                         @NotNull final String id) throws ToolFailure {
        final ObjectNode node = requireChoice(nodes, choice);
        final List<JsonNode> answers = stored(node);
        final int at = requireAnswer(answers, choice, id);
        final Set<String> inner = innerOfAnswer(nodes, choice, id);
        answers.remove(at);
        final ObjectNode changed = answering(node, answers);
        final List<ObjectNode> left = new ArrayList<>();
        for (final ObjectNode each : nodes) {
            if (Places.isSame(each, node)) {
                left.add(changed);
            } else if (!inner.contains(Places.id(each))) {
                left.add(each);
            }
        }
        return left;
    }

    /**
     * Returns the nodes inside an answer, however deep.
     *
     * @param nodes  the nodes
     * @param choice the id of the choice
     * @param id     the id of the answer
     * @return their ids
     */
    @NotNull
    static Set<String> innerOfAnswer(@NotNull final List<ObjectNode> nodes, @NotNull final String choice,
                                     @NotNull final String id) {
        final Optional<Place> place = Optional.of(new Place(choice, id));
        return Places.withInner(nodes, Places.nodesIn(nodes, place).stream().map(Places::id).toList());
    }

    /**
     * Returns the refusal of a place that is not there.
     *
     * @param place the place
     * @return the refusal, naming the ways the dialog_read tool shows
     */
    @NotNull
    private static ToolFailure noPlace(@NotNull final Place place) {
        return new ToolFailure("Nothing was written: there is no place " + place.outcome() + " in the node "
                + place.node() + ". A choice holds nodes in its answers, a condition in then and otherwise, another "
                + "module's node in the ways dialog__dialog_read lists for it");
    }

    /**
     * Refuses a spot nothing of a height may take.
     *
     * @param nodes  the nodes
     * @param spot   the spot
     * @param height how many levels the thing holds below itself
     * @param self   ids {@code after} may name even though they stand elsewhere
     * @param kinds  the kinds of nodes the switched-on modules add
     * @throws ToolFailure if the place is gone, held or too deep, or {@code after} is no node of the place
     */
    private static void refuseSpot(@NotNull final List<ObjectNode> nodes, @NotNull final Spot spot, final int height,
                                   @NotNull final Set<String> self, @NotNull final KnownNodes kinds)
            throws ToolFailure {
        final String refused = Places.refusedAt(nodes, spot.in(), height);
        if ("gone".equals(refused)) {
            throw noPlace(spot.in().orElseThrow());
        }
        if (spot.in().isPresent()) {
            final Place place = spot.in().get();
            final Optional<List<String>> open = Places.openWaysOf(Objects.requireNonNull(
                    Places.nodeOf(nodes, place.node())), kinds);
            if (open.isEmpty()) {
                throw new ToolFailure("Nothing was written: no module that is turned on knows the node "
                        + place.node() + ", so nothing new may go into it. Turn its module on, or put the nodes "
                        + "elsewhere");
            }
            if (!open.get().contains(place.outcome())) {
                throw noPlace(place);
            }
        }
        if (refused != null) {
            throw new ToolFailure("Nothing was written: that would put nodes more than " + Places.MOST_DEPTH
                    + " places deep. Put them further out and lead there with a jump");
        }
        if (spot.after().isPresent() && !self.contains(spot.after().get())
                && Places.indexOfId(Places.nodesIn(nodes, spot.in()), spot.after().get()) == -1) {
            throw new ToolFailure("Nothing was written: the node " + spot.after().get() + " does not stand "
                    + spot.in().map(place -> "in " + place.outcome() + " of " + place.node())
                    .orElse("at the top of the dialog") + ", so nothing can follow it there");
        }
    }

    /**
     * Returns a node that must exist.
     *
     * @param nodes the nodes
     * @param id    its id
     * @return the node
     * @throws ToolFailure if there is none
     */
    @NotNull
    private static ObjectNode require(@NotNull final List<ObjectNode> nodes, @NotNull final String id)
            throws ToolFailure {
        final ObjectNode node = Places.nodeOf(nodes, id);
        if (node == null) {
            throw new ToolFailure("Nothing was written: the dialog has no node " + id);
        }
        return node;
    }

    /**
     * Returns a choice that must exist.
     *
     * @param nodes the nodes
     * @param id    its id
     * @return the node
     * @throws ToolFailure if there is none, or the node is no choice
     */
    @NotNull
    private static ObjectNode requireChoice(@NotNull final List<ObjectNode> nodes, @NotNull final String id)
            throws ToolFailure {
        final ObjectNode node = require(nodes, id);
        if (!"choice".equals(node.path("kind").stringValue(null))) {
            throw new ToolFailure("Nothing was written: the node " + id + " is no choice, so it has no answers");
        }
        return node;
    }

    /**
     * Returns the index of an answer that must exist.
     *
     * @param answers the stored answers
     * @param choice  the id of the choice, for the message
     * @param id      the id of the answer
     * @return its index
     * @throws ToolFailure if there is none
     */
    private static int requireAnswer(@NotNull final List<JsonNode> answers, @NotNull final String choice,
                                     @NotNull final String id) throws ToolFailure {
        final int at = indexOf(answers, id);
        if (at == -1) {
            throw new ToolFailure("Nothing was written: the choice " + choice + " has no answer " + id);
        }
        return at;
    }

    /**
     * Returns the answers a choice stores, as a list to change.
     *
     * @param node the choice
     * @return a new list
     */
    @NotNull
    private static List<JsonNode> stored(@NotNull final ObjectNode node) {
        final List<JsonNode> answers = new ArrayList<>();
        final JsonNode stored = node.path("choice").path("answers");
        if (stored.isArray()) {
            stored.forEach(answers::add);
        }
        return answers;
    }

    /**
     * Returns a choice with other answers.
     *
     * @param node    the choice
     * @param answers its answers
     * @return a copy
     */
    @NotNull
    private static ObjectNode answering(@NotNull final ObjectNode node, @NotNull final List<JsonNode> answers) {
        final ObjectNode copy = node.deepCopy();
        final ObjectNode choice = copy.path("choice").isObject() ? (ObjectNode) copy.get("choice")
                : copy.putObject("choice");
        final ArrayNode list = choice.putArray("answers");
        answers.forEach(answer -> list.add(answer.deepCopy()));
        return copy;
    }

    /**
     * Returns the index of the first answer with an id.
     *
     * @param answers the answers
     * @param id      the id
     * @return the index, or {@code -1}
     */
    private static int indexOf(@NotNull final List<JsonNode> answers, @NotNull final String id) {
        for (int index = 0; index < answers.size(); index++) {
            if (answers.get(index).isObject() && id.equals(answers.get(index).path("id").stringValue(null))) {
                return index;
            }
        }
        return -1;
    }

    /**
     * Returns the list with one node replaced.
     *
     * @param nodes   the nodes
     * @param node    the node to replace
     * @param changed what replaces it
     * @return a new list
     */
    @NotNull
    private static List<ObjectNode> replaced(@NotNull final List<ObjectNode> nodes, @NotNull final ObjectNode node,
                                             @NotNull final ObjectNode changed) {
        return nodes.stream().map(each -> Places.isSame(each, node) ? changed : each).toList();
    }

    /**
     * Returns whether two lists hold the very same nodes in the same order.
     *
     * @param left  one list
     * @param right the other
     * @return whether nothing changed
     */
    private static boolean same(@NotNull final List<ObjectNode> left, @NotNull final List<ObjectNode> right) {
        if (left.size() != right.size()) {
            return false;
        }
        for (int index = 0; index < left.size(); index++) {
            if (!Places.isSame(left.get(index), right.get(index))) {
                return false;
            }
        }
        return true;
    }
}
