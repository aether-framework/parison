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

package de.splatgames.parison.dialog.document;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.dynamic.DynamicOps;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.aether.datafixers.api.util.Pair;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.npc.api.speech.Answer;
import de.splatgames.parison.npc.api.speech.Choice;
import de.splatgames.parison.npc.api.speech.Line;
import de.splatgames.parison.npc.api.speech.PartId;
import de.splatgames.parison.npc.api.speech.Participant;
import de.splatgames.parison.world.api.condition.Condition;
import de.splatgames.parison.world.api.effect.Effect;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * The stored form of a conversation. A node is {@code {"id": ..., "in": {"node": ..., "outcome": ...}, "name": ...,
 * "kind": "line", "line": {...}}}; what the other kinds hold beside their kind is {@code "choice"}, {@code "when"},
 * {@code "effects"}, {@code "target"}, {@code "scene"} and {@code "waits"}, or {@code "payload"} for a kind another
 * module brought.
 *
 * <p>A body that cannot be read becomes a {@link NodeBody.Unknown}, a participant who cannot be read an
 * {@link UnreadParticipant}, and both are written back unchanged. A field that is {@code null} counts as missing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DocumentJson implements Codec<DialogDocument> {

    /**
     * The fields of every node, whatever its kind.
     */
    @NotNull
    private static final Set<String> NODE_FIELDS = Set.of("id", "in", "name");

    /**
     * The fields that may be missing. Stored as {@code null} they are read as missing and kept.
     */
    @NotNull
    private static final Set<String> OPTIONAL_FIELDS = Set.of("in", "name", "note");

    /**
     * Creates the codec.
     */
    DocumentJson() {
        // No state.
    }

    /**
     * Returns the answers of a choice that can be read although the choice as a whole cannot. An answer whose id
     * another one also has is left out: nobody can say which of the two the id means.
     *
     * @param raw the fields of the node
     * @return the answers, in stored order; empty if the node is no choice
     */
    @NotNull
    @Unmodifiable
    static List<Answer> readableAnswers(@NotNull final JsonNode raw) {
        if (!"choice".equals(raw.path("kind").stringValue(""))) {
            return List.of();
        }
        final JsonNode stored = raw.path("choice").path("answers");
        final Map<String, Integer> uses = new HashMap<>();
        for (int index = 0; stored.isArray() && index < stored.size(); index++) {
            uses.merge(stored.get(index).path("id").stringValue(""), 1, Integer::sum);
        }
        final List<Answer> answers = new ArrayList<>();
        for (int index = 0; stored.isArray() && index < stored.size(); index++) {
            tryDecode(Answer.CODEC, stored.get(index)).filter(answer -> uses.get(answer.id()) == 1)
                    .ifPresent(answers::add);
        }
        return List.copyOf(answers);
    }

    /**
     * Copies kept fields.
     *
     * @param fields the fields
     * @return copies in the same order, in a map nobody can change
     */
    @NotNull
    @Unmodifiable
    static Map<String, JsonNode> copy(@NotNull final Map<String, JsonNode> fields) {
        final Map<String, JsonNode> copy = new LinkedHashMap<>();
        fields.forEach((name, value) -> copy.put(name, value.deepCopy()));
        return Collections.unmodifiableMap(copy);
    }

    /**
     * Encodes a conversation; with Parison's JSON operations the nodes are returned as they are, so the references
     * inside them are found.
     *
     * @param <T>    the data representation
     * @param input  the conversation
     * @param ops    the operations
     * @param prefix ignored: a conversation is a whole object
     * @return the encoding, or an error naming the fault
     */
    @NotNull
    @Override
    @SuppressWarnings("unchecked")
    public <T> DataResult<T> encode(@NotNull final DialogDocument input, @NotNull final DynamicOps<T> ops,
                                    @NotNull final T prefix) {
        try {
            final JsonNode node = write(input);
            return DataResult.success(ops == JsonNodeOps.INSTANCE ? (T) node
                    : ops.convertTo(JsonNodeOps.INSTANCE, node));
        } catch (final IllegalArgumentException failure) {
            return DataResult.error("Invalid dialog: " + failure.getMessage());
        }
    }

    /**
     * Decodes a conversation.
     *
     * @param <T>   the data representation
     * @param ops   the operations
     * @param input the data
     * @return the conversation and an empty rest, or an error naming the fault
     */
    @NotNull
    @Override
    public <T> DataResult<Pair<DialogDocument, T>> decode(@NotNull final DynamicOps<T> ops, @NotNull final T input) {
        try {
            return DataResult.success(Pair.of(read(JsonNodeOps.INSTANCE.convertTo(ops, input)), ops.empty()));
        } catch (final IllegalArgumentException failure) {
            return DataResult.error("Invalid dialog: " + failure.getMessage());
        }
    }

    /**
     * Writes a conversation.
     *
     * @param dialog the conversation
     * @return its JSON
     * @throws IllegalArgumentException if a condition is nested too deeply to be stored
     */
    @NotNull
    private static ObjectNode write(@NotNull final DialogDocument dialog) {
        final ObjectNode node = JsonNodeFactory.instance.objectNode();
        node.put("key", dialog.key());
        dialog.note().ifPresent(note -> node.put("note", note));
        final ArrayNode cast = encode(Participant.CODEC, dialog.cast());
        dialog.unread().forEach(kept -> cast.insert(Math.min(kept.index(), cast.size()), kept.raw()));
        node.set("cast", cast);
        final ArrayNode nodes = node.putArray("nodes");
        dialog.nodes().forEach(child -> nodes.add(write(child)));
        return keep(node, dialog.unknown());
    }

    /**
     * Writes a node.
     *
     * @param dialogNode the node
     * @return its JSON
     * @throws IllegalArgumentException if a condition is nested too deeply to be stored
     */
    @NotNull
    private static ObjectNode write(@NotNull final DialogNode dialogNode) {
        final ObjectNode node = JsonNodeFactory.instance.objectNode();
        node.put("id", dialogNode.id());
        dialogNode.in().ifPresent(place -> {
            final ObjectNode in = node.putObject("in");
            in.put("node", place.node());
            in.put("outcome", place.outcome());
            keep(in, place.unknown());
        });
        dialogNode.name().ifPresent(name -> node.put("name", name));
        switch (dialogNode.body()) {
            case NodeBody.Said(final Line line) -> node.put("kind", "line").set("line", encode(Line.CODEC, line));
            case NodeBody.Asked(final Choice choice) ->
                    node.put("kind", "choice").set("choice", encode(Choice.CODEC, choice));
            case NodeBody.IfBlock(final Condition when) ->
                    node.put("kind", "if").set("when", encode(Condition.CODEC, when));
            case NodeBody.Changes(final List<Effect> effects) ->
                    node.put("kind", "change").set("effects", encode(Effect.CODEC, effects));
            case NodeBody.Jump(final String target) -> node.put("kind", "jump").put("target", target);
            case NodeBody.Calls(final DocumentRef scene, final boolean waits) ->
                    node.put("kind", "call").put("waits", waits).set("scene", encode(DocumentRef.CODEC, scene));
            case NodeBody.Added(final ContributedPayload payload) ->
                    node.put("kind", "contributed").set("payload", encode(ContributedPayload.CODEC, payload));
            case NodeBody.End() -> node.put("kind", "end");
            case final NodeBody.Unknown unknown ->
                    unknown.raw().properties().forEach(field -> node.set(field.getKey(), field.getValue()));
        }
        return keep(node, dialogNode.unknown());
    }

    /**
     * Reads a conversation.
     *
     * @param node the JSON
     * @return the conversation
     * @throws IllegalArgumentException if the JSON is no conversation
     */
    @NotNull
    private static DialogDocument read(@NotNull final JsonNode node) {
        requireObject(node, "a dialog");
        final List<Participant> cast = new ArrayList<>();
        final List<UnreadParticipant> unread = new ArrayList<>();
        for (final JsonNode stored : elements(node, "cast")) {
            final Optional<Participant> participant = tryDecode(Participant.CODEC, stored);
            if (participant.isPresent()) {
                cast.add(participant.get());
            } else {
                unread.add(unread(cast.size() + unread.size(), stored));
            }
        }
        final List<DialogNode> nodes = new ArrayList<>();
        for (final JsonNode child : elements(node, "nodes")) {
            nodes.add(readNode(child));
        }
        return new DialogDocument(text(node, "key").orElse(""), text(node, "note"), cast, unread, nodes,
                others(node, Set.of("key", "note", "cast", "nodes")));
    }

    /**
     * Keeps somebody in the cast who cannot be read.
     *
     * @param index the place in the cast
     * @param node  the JSON
     * @return the participant as it is stored
     * @throws IllegalArgumentException if it is no object or its id is missing or malformed, so that nobody could say
     *                                  whom a line means
     */
    @NotNull
    private static UnreadParticipant unread(final int index, @NotNull final JsonNode node) {
        requireObject(node, "a participant");
        final String id = text(node, "id")
                .orElseThrow(() -> new IllegalArgumentException("a participant has no \"id\""));
        PartId.require(id, "a participant");
        return new UnreadParticipant(index, id, (ObjectNode) node);
    }

    /**
     * Reads what a new node does and refuses what could only be kept as an unknown node.
     *
     * @param node the JSON of the node
     * @return what it does
     * @throws IllegalArgumentException if its kind is not one this module knows, or a field has another form; the
     *                                  message says which
     */
    @NotNull
    static NodeBody readKnownBody(@NotNull final JsonNode node) {
        requireObject(node, "a node");
        return readBody(node).orElseThrow(() -> new IllegalArgumentException("the kind \""
                + text(node, "kind").orElse("") + "\" is not one of line, choice, if, change, jump, call, "
                + "contributed and end"));
    }

    /**
     * Reads a node.
     *
     * @param node the JSON
     * @return the node, with an unknown body if its kind or the form of its fields is not known
     * @throws IllegalArgumentException if the id is missing or malformed, or the place or the name has another form
     */
    @NotNull
    static DialogNode readNode(@NotNull final JsonNode node) {
        requireObject(node, "a node");
        final String id = text(node, "id").orElseThrow(() -> new IllegalArgumentException("a node has no \"id\""));
        Optional<Within> place = Optional.empty();
        if (node.hasNonNull("in")) {
            final JsonNode in = requireObject(node.get("in"), "\"in\"");
            place = Optional.of(new Within(text(in, "node").orElse(""), text(in, "outcome").orElse(""),
                    others(in, Set.of("node", "outcome"))));
        }
        final Optional<String> name = text(node, "name");
        final Map<String, JsonNode> rest = others(node, NODE_FIELDS);
        try {
            final Optional<NodeBody> body = readBody(node);
            if (body.isPresent()) {
                final Set<String> known = Set.copyOf(write(DialogNode.of(id, body.get())).propertyNames());
                rest.keySet().removeAll(known);
                return new DialogNode(id, place, name, body.get(), rest);
            }
        } catch (final IllegalArgumentException malformed) {
            // Kept below exactly as it is stored: refusing it would lock everybody out of the whole conversation.
        }
        final Map<String, JsonNode> raw = others(node, NODE_FIELDS);
        raw.keySet().removeAll(NODE_FIELDS);
        rest.keySet().retainAll(NODE_FIELDS);
        return new DialogNode(id, place, name,
                new NodeBody.Unknown(keep(JsonNodeFactory.instance.objectNode(), raw)), rest);
    }

    /**
     * Reads what a node does.
     *
     * @param node the JSON of the node
     * @return the body, or nothing if this version does not know the kind
     * @throws IllegalArgumentException if the kind is known and its fields are malformed
     */
    @NotNull
    private static Optional<NodeBody> readBody(@NotNull final JsonNode node) {
        return switch (text(node, "kind").orElse("")) {
            case "line" -> Optional.of(new NodeBody.Said(decode(Line.CODEC, required(node, "line"), "line")));
            case "choice" ->
                    Optional.of(new NodeBody.Asked(decode(Choice.CODEC, required(node, "choice"), "choice")));
            case "if" -> Optional.of(new NodeBody.IfBlock(decode(Condition.CODEC, required(node, "when"), "when")));
            case "change" -> {
                required(node, "effects");
                final List<Effect> effects = new ArrayList<>();
                for (final JsonNode effect : elements(node, "effects")) {
                    effects.add(decode(Effect.CODEC, effect, "effects"));
                }
                yield Optional.of(new NodeBody.Changes(effects));
            }
            case "jump" -> Optional.of(new NodeBody.Jump(text(node, "target")
                    .orElseThrow(() -> new IllegalArgumentException("\"target\" is missing"))));
            case "call" -> {
                if (!required(node, "waits").isBoolean()) {
                    throw new IllegalArgumentException("\"waits\" is true or false");
                }
                yield Optional.of(new NodeBody.Calls(decode(DocumentRef.CODEC, required(node, "scene"), "scene"),
                        node.get("waits").booleanValue()));
            }
            case "contributed" -> Optional.of(new NodeBody.Added(
                    decode(ContributedPayload.CODEC, required(node, "payload"), "payload")));
            case "end" -> Optional.of(new NodeBody.End());
            default -> Optional.empty();
        };
    }

    /**
     * Refuses JSON that is no object.
     *
     * @param node the JSON
     * @param what what is expected, for the message
     * @return the JSON
     * @throws IllegalArgumentException if it is no object
     */
    @NotNull
    private static JsonNode requireObject(@NotNull final JsonNode node, @NotNull final String what) {
        if (!node.isObject()) {
            throw new IllegalArgumentException(what + " is an object, not " + node.getNodeType());
        }
        return node;
    }

    /**
     * Returns a field that must be there.
     *
     * @param node the object
     * @param name the field's name
     * @return the value
     * @throws IllegalArgumentException if it is missing or {@code null}
     */
    @NotNull
    private static JsonNode required(@NotNull final JsonNode node, @NotNull final String name) {
        if (!node.hasNonNull(name)) {
            throw new IllegalArgumentException("\"" + name + "\" is missing");
        }
        return node.get(name);
    }

    /**
     * Reads a text that may be missing.
     *
     * @param node the object
     * @param name the field's name
     * @return the text, or nothing if the field is missing or {@code null}
     * @throws IllegalArgumentException if the field is there and no text
     */
    @NotNull
    private static Optional<String> text(@NotNull final JsonNode node, @NotNull final String name) {
        if (!node.hasNonNull(name)) {
            return Optional.empty();
        }
        if (!node.get(name).isString()) {
            throw new IllegalArgumentException("\"" + name + "\" is a text");
        }
        return Optional.of(node.get(name).stringValue());
    }

    /**
     * Returns the elements of a list that may be missing.
     *
     * @param node the object
     * @param name the field's name
     * @return the elements; none if the field is missing or {@code null}
     * @throws IllegalArgumentException if the field is there and no list
     */
    @NotNull
    private static Iterable<JsonNode> elements(@NotNull final JsonNode node, @NotNull final String name) {
        if (!node.hasNonNull(name)) {
            return List.of();
        }
        if (!node.get(name).isArray()) {
            throw new IllegalArgumentException("\"" + name + "\" is a list");
        }
        return node.get(name);
    }

    /**
     * Returns the fields to keep of an object: those beside the known ones, and one that may be missing and is
     * {@code null}.
     *
     * @param node  the object
     * @param known the names of the known fields
     * @return the others, in stored order, in a map the caller may change
     */
    @NotNull
    private static Map<String, JsonNode> others(@NotNull final JsonNode node, @NotNull final Set<String> known) {
        final Map<String, JsonNode> others = new LinkedHashMap<>();
        for (final Map.Entry<String, JsonNode> field : node.properties()) {
            if (!known.contains(field.getKey())
                    || (field.getValue().isNull() && OPTIONAL_FIELDS.contains(field.getKey()))) {
                others.put(field.getKey(), field.getValue());
            }
        }
        return others;
    }

    /**
     * Writes fields that were kept. A field that has got a value since keeps the value.
     *
     * @param node   the object to write into
     * @param fields the fields
     * @return the object
     */
    @NotNull
    private static ObjectNode keep(@NotNull final ObjectNode node, @NotNull final Map<String, JsonNode> fields) {
        fields.forEach((name, value) -> {
            if (!node.has(name)) {
                node.set(name, value.deepCopy());
            }
        });
        return node;
    }

    /**
     * Decodes a value.
     *
     * @param <A>   the value type
     * @param codec the codec
     * @param node  the JSON
     * @param name  the name of the field that holds it, for the message
     * @return the value
     * @throws IllegalArgumentException if it is malformed
     */
    @NotNull
    private static <A> A decode(@NotNull final Codec<A> codec, @NotNull final JsonNode node,
                                @NotNull final String name) {
        final DataResult<A> result = codec.parse(JsonNodeOps.INSTANCE, node);
        return (result.isError() ? Optional.<A>empty() : result.result())
                .orElseThrow(() -> new IllegalArgumentException("\"" + name + "\": "
                        + result.error().orElse("no value")));
    }

    /**
     * Decodes a value that may have another form.
     *
     * @param <A>   the value type
     * @param codec the codec
     * @param node  the JSON
     * @return the value, or nothing if the codec refuses the JSON
     */
    @NotNull
    static <A> Optional<A> tryDecode(@NotNull final Codec<A> codec, @NotNull final JsonNode node) {
        final DataResult<A> result = codec.parse(JsonNodeOps.INSTANCE, node);
        return result.isError() ? Optional.empty() : result.result();
    }

    /**
     * Encodes a value.
     *
     * @param <A>   the value type
     * @param codec the codec
     * @param value the value
     * @return the JSON as the codec made it, so a reference inside it is found
     * @throws IllegalArgumentException if the codec refuses the value
     */
    @NotNull
    private static <A> JsonNode encode(@NotNull final Codec<A> codec, @NotNull final A value) {
        final DataResult<JsonNode> result = codec.encodeStart(JsonNodeOps.INSTANCE, value);
        if (result.isError()) {
            throw new IllegalArgumentException(result.error().orElse("no value"));
        }
        return result.result().orElseThrow();
    }

    /**
     * Encodes a list.
     *
     * @param <A>    the element type
     * @param codec  the codec of an element
     * @param values the elements
     * @return the JSON
     * @throws IllegalArgumentException if the codec refuses an element
     */
    @NotNull
    private static <A> ArrayNode encode(@NotNull final Codec<A> codec, @NotNull final List<A> values) {
        final ArrayNode array = JsonNodeFactory.instance.arrayNode();
        values.forEach(value -> array.add(encode(codec, value)));
        return array;
    }
}
