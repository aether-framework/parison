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

import de.splatgames.parison.dialog.agent.DialogAgents.AddParts;
import de.splatgames.parison.dialog.agent.DialogAgents.Added;
import de.splatgames.parison.dialog.agent.DialogAgents.At;
import de.splatgames.parison.dialog.agent.DialogAgents.ChangedDialog;
import de.splatgames.parison.dialog.agent.DialogAgents.NewPart;
import de.splatgames.parison.dialog.agent.DialogChange.Work;
import de.splatgames.parison.dialog.agent.Places.Place;
import de.splatgames.parison.dialog.agent.Places.Spot;
import de.splatgames.parison.dialog.document.TextNames;
import de.splatgames.parison.dialog.document.UnreadParticipant;
import de.splatgames.parison.dialog.play.DialogLimits;
import de.splatgames.parison.dialog.play.KnownNodes;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.tool.ToolCall;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.module.api.tool.ToolProvider;
import de.splatgames.parison.module.api.tool.ToolResult;
import de.splatgames.parison.npc.api.speech.PartId;
import de.splatgames.parison.npc.api.speech.Participant;
import de.splatgames.parison.npc.api.speech.TextSlot;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Adds nodes of every kind the editor offers, and answers to choices, at the places the agent names.
 *
 * <p>A new node starts as the editor starts it: a line with no words, a choice with two answers, a condition with no
 * terms, a change that changes nothing. A part may stand in or after a part added before it in the same call, so a
 * choice with lines in its answers is one call. The answer names the text slots of every line and answer added, for
 * {@code document_texts_change}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class NodesAddTool implements ToolProvider<AddParts, ChangedDialog> {

    /**
     * Reads the extra fields an agent gives.
     */
    @NotNull
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * The fields of a node that the tool's own inputs set and the extra fields may not.
     */
    @NotNull
    private static final Set<String> OWN_FIELDS = Set.of("id", "in", "kind", "choice", "answers", "target", "scene",
            "waits");

    /**
     * The extra fields every node takes.
     */
    @NotNull
    private static final Set<String> NODE_FIELDS = Set.of("name", "note");

    /**
     * The extra fields each kind takes besides those every node takes.
     */
    @NotNull
    private static final Map<String, Set<String>> KIND_FIELDS = Map.of("line", Set.of("line"), "if", Set.of("when"),
            "change", Set.of("effects"), "contributed", Set.of("payload"), "answer", Set.of("when", "once",
                    "effects"));

    /**
     * The fields of a line the extra field {@code line} may set.
     */
    @NotNull
    private static final Set<String> LINE_FIELDS = Set.of("speaker", "expression", "voice");

    /**
     * Separates a choice from an answer in the key of a named answer.
     */
    @NotNull
    private static final String BETWEEN = "\n";

    /**
     * Makes the tool.
     */
    NodesAddTool() {
        // Nothing to set up.
    }

    /**
     * Adds the parts in the given order, all or none, and returns their ids and text slots.
     *
     * @param call the call
     * @return the new version, the new ids and their text slots
     * @throws ToolFailure if a part is refused or the dialog would not read; nothing is written then
     */
    @NotNull
    @Override
    public ToolResult<ChangedDialog> call(@NotNull final ToolCall<AddParts> call) throws ToolFailure {
        final AddParts input = call.input();
        DialogChange.bounded(input.parts().size());
        return DialogChange.apply(call, input.dialog(), input.version(), work -> {
            final Names names = new Names();
            for (final NewPart part : input.parts()) {
                if ("answer".equals(part.kind())) {
                    answer(work, names, part);
                } else {
                    node(work, names, part);
                }
            }
        });
    }

    /**
     * Adds one node.
     *
     * <p>The node gets a new id the agent cannot choose: a removed node's id stays its own, so a person's undo
     * brings it back with its words and never finds its place taken. An id the agent gives names the node only within
     * the call.
     *
     * @param work  the change
     * @param names the names the call gave so far
     * @param part  the node
     * @throws ToolFailure if it is refused
     */
    private static void node(@NotNull final Work work, @NotNull final Names names, @NotNull final NewPart part)
            throws ToolFailure {
        final Optional<String> label = names.label(work, part.id());
        final String id = fresh();
        if (part.choice().isPresent()) {
            throw new ToolFailure("Nothing was written: only an answer names a choice; a node goes in an answer "
                    + "with in");
        }
        only(part.speaker(), part.kind(), "line", "speaker");
        only(part.answers(), part.kind(), "choice", "answers");
        only(part.target(), part.kind(), "jump", "target");
        only(part.scene(), part.kind(), "call", "scene");
        only(part.waits(), part.kind(), "call", "waits");
        final ObjectNode node = JsonNodeFactory.instance.objectNode();
        node.put("id", id);
        node.put("kind", part.kind());
        final List<String> slots = new ArrayList<>();
        switch (part.kind()) {
            case "line" -> {
                final ObjectNode line = node.putObject("line");
                part.speaker().ifPresent(speaker -> line.put("speaker", speaker));
            }
            case "choice" -> {
                final ArrayNode answers = node.putObject("choice").putArray("answers");
                final List<String> ids = part.answers().isPresent() ? part.answers().get()
                        : List.of(fresh(), fresh());
                if (ids.size() > DialogLimits.MAX_ANSWERS) {
                    throw new ToolFailure("Nothing was written: a choice holds at most " + DialogLimits.MAX_ANSWERS
                            + " answers");
                }
                final Set<String> seen = new HashSet<>();
                for (final String answer : ids) {
                    if (!PartId.isValid(answer) || !seen.add(answer)) {
                        throw new ToolFailure("Nothing was written: the answers of a choice need different ids of 1 "
                                + "to 36 lower-case letters, digits, _ and -, unlike " + answer);
                    }
                    answers.addObject().put("id", answer);
                }
            }
            case "if" -> node.putObject("when").putArray("all");
            case "change" -> node.putArray("effects");
            case "jump" -> node.put("target", names.node(part.target().orElseThrow(() -> new ToolFailure(
                    "Nothing was written: a jump needs the target node it leads to"))));
            case "call" -> {
                node.putObject("scene").put("document", part.scene().orElseThrow(() -> new ToolFailure(
                        "Nothing was written: a call needs the id of the scene it plays")));
                node.put("waits", part.waits().orElse(true));
            }
            case "end", "contributed" -> {
                // An end holds nothing; a contributed node takes its payload from the fields.
            }
            default -> throw new ToolFailure("Nothing was written: " + part.kind() + " is no kind of node; give "
                    + "line, choice, if, change, jump, call, end, contributed, or answer");
        }
        merge(node, part.kind(), part.fields(), label.orElse(id));
        switch (part.kind()) {
            case "line" -> slots.add(TextNames.ofLine(id));
            case "choice" -> {
                for (final JsonNode answer : node.path("choice").path("answers")) {
                    slots.add(TextNames.ofAnswer(id, answer.path("id").stringValue()));
                }
            }
            case "contributed" -> slots.addAll(contributed(work, node, label.orElse(id)));
            default -> {
                // No other kind has words of its own.
            }
        }
        speaks(work, node);
        final Optional<Place> in = part.in().map(names::place);
        work.nodes = NodeEdits.add(work.nodes, node, new Spot(in, part.after().map(names::node), first(part)),
                work.kinds);
        label.ifPresent(given -> names.nodes.put(given, id));
        work.checked.add(id);
        work.added.add(new Added(id, label, part.kind(), Optional.empty(), List.copyOf(slots)));
    }

    /**
     * Returns the text slots of another module's node, and refuses one no switched-on module adds.
     *
     * @param work the change
     * @param node the new node
     * @param name how the agent knows the node, for the message
     * @return the names of its texts
     * @throws ToolFailure if its payload is missing or cannot be read, or its kind's module is off
     */
    @NotNull
    private static List<String> contributed(@NotNull final Work work, @NotNull final ObjectNode node,
                                            @NotNull final String name) throws ToolFailure {
        if (!node.path("payload").isObject()) {
            throw new ToolFailure("Nothing was written: the node " + name + " needs fields with a payload: "
                    + "{\"payload\":{\"$payload\":\"<type>\",\"version\":<version>,\"data\":{...}}}, of a kind "
                    + "dialog__dialog_read lists");
        }
        final ContributedPayload payload = Places.payloadOf(node).orElseThrow(() -> new ToolFailure(
                "Nothing was written: the payload of " + name + " cannot be read; it is {\"$payload\":\"<type>\","
                        + "\"version\":<version>,\"data\":{...}}"));
        final KnownNodes.Meaning meaning = work.kinds.read(payload).orElseThrow(() -> new ToolFailure(
                "Nothing was written: no module that is turned on adds nodes of the type " + payload.type()
                        + ", or its data does not fit the kind; dialog__dialog_read lists the kinds and their "
                        + "fields"));
        final List<String> slots = new ArrayList<>();
        for (final TextSlot slot : meaning.texts()) {
            slots.add(TextNames.ofAdded(node.path("id").stringValue(), slot.name()));
        }
        return slots;
    }

    /**
     * Adds one answer to a choice.
     *
     * <p>The answer gets a new id, as a node does; an id the agent gives names it only within the call.
     *
     * @param work  the change
     * @param names the names the call gave so far
     * @param part  the answer
     * @throws ToolFailure if it is refused
     */
    private static void answer(@NotNull final Work work, @NotNull final Names names, @NotNull final NewPart part)
            throws ToolFailure {
        final String choice = names.node(part.choice().orElseThrow(() -> new ToolFailure("Nothing was written: an "
                + "answer needs the choice it belongs to")));
        if (part.in().isPresent() || part.speaker().isPresent() || part.answers().isPresent()
                || part.target().isPresent() || part.scene().isPresent() || part.waits().isPresent()) {
            throw new ToolFailure("Nothing was written: an answer takes only id, choice, after, first and fields");
        }
        final Optional<String> label = names.answerLabel(work, choice, part.id());
        final String id = fresh();
        final ObjectNode answer = JsonNodeFactory.instance.objectNode();
        answer.put("id", id);
        merge(answer, "answer", part.fields(), label.orElse(id));
        work.nodes = NodeEdits.addAnswer(work.nodes, choice, answer,
                part.after().map(after -> names.answer(choice, after)), first(part));
        label.ifPresent(given -> names.answers.put(choice + BETWEEN + given, id));
        work.checked.add(choice);
        work.added.add(new Added(id, label, "answer", Optional.of(choice), List.of(TextNames.ofAnswer(choice, id))));
    }

    /**
     * Returns whether a part goes first.
     *
     * @param part the part
     * @return whether it goes first
     * @throws ToolFailure if it also names what it follows
     */
    private static boolean first(@NotNull final NewPart part) throws ToolFailure {
        final boolean first = part.first().orElse(false);
        if (first && part.after().isPresent()) {
            throw new ToolFailure("Nothing was written: give either after or first, not both");
        }
        return first;
    }

    /**
     * Returns a new id.
     *
     * @return the id
     */
    @NotNull
    private static String fresh() {
        return UUID.randomUUID().toString();
    }

    /**
     * Refuses an input that belongs to another kind.
     *
     * @param value the input
     * @param kind  the kind of the part
     * @param owner the kind the input belongs to
     * @param name  the name of the input
     * @throws ToolFailure if the input is given for another kind
     */
    private static void only(@NotNull final Optional<?> value, @NotNull final String kind,
                             @NotNull final String owner, @NotNull final String name) throws ToolFailure {
        if (value.isPresent() && !owner.equals(kind)) {
            throw new ToolFailure("Nothing was written: only a " + owner + " takes " + name + ", not a " + kind);
        }
    }

    /**
     * Adds the extra fields an agent gave, those its kind takes and no other.
     *
     * <p>The extra fields never replace what the tool's own inputs build, so a choice keeps the answers the tool
     * checked and a jump the target it was given; a line's field {@code line} adds to the line the tool started.
     *
     * @param target the node or answer
     * @param kind   its kind, or {@code answer}
     * @param fields the fields as JSON text
     * @param name   how the agent knows the part, for the message
     * @throws ToolFailure if they are no JSON object, or set a field the tool sets itself or the kind does not take
     */
    private static void merge(@NotNull final ObjectNode target, @NotNull final String kind,
                              @NotNull final Optional<String> fields, @NotNull final String name)
            throws ToolFailure {
        if (fields.isEmpty()) {
            return;
        }
        final JsonNode read;
        try {
            read = JSON.readTree(fields.get());
        } catch (final JacksonException malformed) {
            throw new ToolFailure("Nothing was written: the fields of " + name + " are no JSON: "
                    + malformed.getOriginalMessage());
        }
        if (read == null || !read.isObject()) {
            throw new ToolFailure("Nothing was written: the fields of " + name + " are no JSON object");
        }
        final Set<String> takes = new TreeSet<>(KIND_FIELDS.getOrDefault(kind, Set.of()));
        if (!"answer".equals(kind)) {
            takes.addAll(NODE_FIELDS);
        }
        for (final Map.Entry<String, JsonNode> field : read.properties()) {
            final String key = field.getKey();
            if (OWN_FIELDS.contains(key)) {
                throw new ToolFailure("Nothing was written: the fields of " + name + " may not set " + key
                        + "; the tool's own inputs set it");
            }
            if (!takes.contains(key)) {
                throw new ToolFailure("Nothing was written: the fields of " + name + " may not set " + key + "; "
                        + ("answer".equals(kind) ? "an answer" : "a " + kind + " node") + " takes "
                        + String.join(", ", takes) + " in its fields");
            }
            if ("line".equals(key)) {
                line((ObjectNode) target.path("line"), field.getValue(), name);
            } else {
                target.set(key, field.getValue());
            }
        }
    }

    /**
     * Adds the fields of a line an agent gave to the line the tool started.
     *
     * @param line   the line
     * @param fields the fields
     * @param name   how the agent knows the node, for the message
     * @throws ToolFailure if they are no object, set another field, or name another speaker than the input
     */
    private static void line(@NotNull final ObjectNode line, @NotNull final JsonNode fields,
                             @NotNull final String name) throws ToolFailure {
        if (!fields.isObject()) {
            throw new ToolFailure("Nothing was written: the field line of " + name + " is no JSON object");
        }
        for (final Map.Entry<String, JsonNode> field : fields.properties()) {
            if (!LINE_FIELDS.contains(field.getKey())) {
                throw new ToolFailure("Nothing was written: the line of " + name + " may not set " + field.getKey()
                        + "; a line takes speaker, expression and voice");
            }
            if ("speaker".equals(field.getKey()) && line.has("speaker")
                    && !line.get("speaker").equals(field.getValue())) {
                throw new ToolFailure("Nothing was written: " + name + " names two speakers; give it once");
            }
            line.set(field.getKey(), field.getValue());
        }
    }

    /**
     * Refuses a line said by someone who does not take part.
     *
     * @param work the change
     * @param node the new node
     * @throws ToolFailure if its speaker is not in the cast
     */
    private static void speaks(@NotNull final Work work, @NotNull final ObjectNode node) throws ToolFailure {
        final JsonNode speaker = node.path("line").path("speaker");
        if (!"line".equals(node.path("kind").stringValue(null)) || !speaker.isString()) {
            return;
        }
        final Set<String> cast = new HashSet<>();
        work.dialog.cast().stream().map(Participant::id).forEach(cast::add);
        work.dialog.unread().stream().map(UnreadParticipant::id).forEach(cast::add);
        if (!cast.contains(speaker.stringValue())) {
            throw new ToolFailure("Nothing was written: " + speaker.stringValue() + " does not take part in the "
                    + "dialog; its cast is " + (cast.isEmpty() ? "empty" : String.join(", ", cast.stream().sorted()
                    .toList())) + ". Add them to the cast first");
        }
    }

    /**
     * Turns a place an agent gave into a place.
     *
     * @param at the place
     * @return the place
     */
    @NotNull
    static Place placeOf(@NotNull final At at) {
        return new Place(at.node(), at.outcome());
    }

    /**
     * The ids an agent gave the parts of one call, each standing for the new id the part got.
     *
     * <p>A given id names a new part only within its call, so later parts can stand in it, after it, or jump to it.
     * It may not be the id of a node the dialog has, so a name never stands for two parts.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Names {

        /**
         * The new id of each node an agent named.
         */
        @NotNull
        private final Map<String, String> nodes = new HashMap<>();

        /**
         * The new id of each answer an agent named, by its choice and its name.
         */
        @NotNull
        private final Map<String, String> answers = new HashMap<>();

        /**
         * Starts with no names.
         */
        private Names() {
            // Nothing to set up.
        }

        /**
         * Checks the id an agent gave a new node.
         *
         * @param work  the change
         * @param given the id, if one was given
         * @return the id; empty if none was given
         * @throws ToolFailure if it has another form, names a node the dialog has, or names an earlier part
         */
        @NotNull
        Optional<String> label(@NotNull final Work work, @NotNull final Optional<String> given) throws ToolFailure {
            if (given.isEmpty()) {
                return given;
            }
            final String name = formed(given.get());
            if (this.nodes.containsKey(name) || Places.nodeOf(work.nodes, name) != null) {
                throw new ToolFailure("Nothing was written: the dialog already has a node " + name + ". An id you "
                        + "give names a new part only within the call, and the part gets an id of its own; give "
                        + "another, or leave it out");
            }
            return given;
        }

        /**
         * Checks the id an agent gave a new answer.
         *
         * @param work   the change
         * @param choice the id of its choice
         * @param given  the id, if one was given
         * @return the id; empty if none was given
         * @throws ToolFailure if it has another form, or names an answer the choice has or an earlier part
         */
        @NotNull
        Optional<String> answerLabel(@NotNull final Work work, @NotNull final String choice,
                                     @NotNull final Optional<String> given) throws ToolFailure {
            if (given.isEmpty()) {
                return given;
            }
            final String name = formed(given.get());
            final ObjectNode holder = Places.nodeOf(work.nodes, choice);
            boolean taken = this.answers.containsKey(choice + BETWEEN + name);
            if (holder != null) {
                for (final JsonNode answer : Places.answersOf(holder)) {
                    taken |= name.equals(answer.path("id").stringValue(null));
                }
            }
            if (taken) {
                throw new ToolFailure("Nothing was written: the choice " + choice + " already has an answer " + name
                        + ". An id you give names a new answer only within the call; give another, or leave it out");
            }
            return given;
        }

        /**
         * Returns the node a name stands for.
         *
         * @param name a name given earlier in the call, or the id of a node
         * @return the id of the node
         */
        @NotNull
        String node(@NotNull final String name) {
            return this.nodes.getOrDefault(name, name);
        }

        /**
         * Returns the answer a name stands for.
         *
         * @param choice the id of the choice
         * @param name   a name given earlier in the call, or the id of an answer
         * @return the id of the answer
         */
        @NotNull
        String answer(@NotNull final String choice, @NotNull final String name) {
            return this.answers.getOrDefault(choice + BETWEEN + name, name);
        }

        /**
         * Returns the place a place given with names stands for.
         *
         * @param at the place
         * @return the place with ids
         */
        @NotNull
        Place place(@NotNull final At at) {
            final String node = node(at.node());
            return new Place(node, answer(node, at.outcome()));
        }

        /**
         * Refuses an id of another form.
         *
         * @param given the id
         * @return the id
         * @throws ToolFailure if it has another form
         */
        @NotNull
        private static String formed(@NotNull final String given) throws ToolFailure {
            if (!PartId.isValid(given)) {
                throw new ToolFailure("Nothing was written: an id has 1 to " + PartId.MAX_LENGTH + " lower-case "
                        + "letters, digits, _ and - and starts with a letter or a digit, unlike " + given);
            }
            return given;
        }
    }
}
