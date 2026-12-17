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

package de.splatgames.parison.world.api.condition;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.dynamic.DynamicOps;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.aether.datafixers.api.util.Pair;
import de.splatgames.parison.map.api.LocationRef;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.world.api.declaration.FlagRef;
import de.splatgames.parison.world.api.declaration.VariableRef;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * The stored form of conditions and subjects.
 *
 * <p>A condition is one of {@code {"all": [...]}}, {@code {"any": [...]}}, {@code {"not": {...}}} and
 * {@code {"term": "<module id>/<name>", "subject": ..., "params": {...}}}, where an empty {@code params} is left out.
 * A subject is {@code "this"}, {@code "here"}, {@code "player"} or {@code {"character": {"document": "<id>"}}}.
 * Decoding refuses unknown shapes and nesting deeper than {@value #MAX_DEPTH}, so a hostile document cannot exhaust
 * the stack.
 *
 * <p>The parameters of the world's own flag, variable and location terms are encoded through the codecs of
 * {@link FlagRef}, {@link VariableRef} and {@link LocationRef}, so the flags, variables and places a condition names
 * count as references of the document that holds it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ConditionJson {

    /**
     * The deepest nesting of conditions a stored condition may have.
     */
    static final int MAX_DEPTH = 32;

    /**
     * Makes the JSON nodes.
     */
    @NotNull
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    /**
     * Not instantiated.
     */
    private ConditionJson() {
    }

    /**
     * Writes a condition.
     *
     * @param condition the condition
     * @return its JSON
     */
    @NotNull
    static JsonNode write(@NotNull final Condition condition) {
        final ObjectNode node = NODES.objectNode();
        switch (condition) {
            case Condition.All all -> node.set("all", writeList(all.conditions()));
            case Condition.Any any -> node.set("any", writeList(any.conditions()));
            case Condition.Not not -> node.set("not", write(not.condition()));
            case Condition.Term term -> {
                node.put("term", term.term());
                node.set("subject", write(term.subject()));
                if (!term.params().isEmpty()) {
                    final ObjectNode params = node.putObject("params");
                    term.params().forEach((name, value) -> params.set(name, marked(term.term(), name, value)));
                }
            }
        }
        return node;
    }

    /**
     * Writes a list of conditions.
     *
     * @param conditions the conditions
     * @return the JSON array
     */
    @NotNull
    private static ArrayNode writeList(@NotNull final List<Condition> conditions) {
        final ArrayNode array = NODES.arrayNode();
        conditions.forEach(condition -> array.add(write(condition)));
        return array;
    }

    /**
     * Writes a subject.
     *
     * @param subject the subject
     * @return its JSON
     */
    @NotNull
    static JsonNode write(@NotNull final Subject subject) {
        return switch (subject) {
            case Subject.This ignored -> NODES.stringNode("this");
            case Subject.Here ignored -> NODES.stringNode("here");
            case Subject.Player ignored -> NODES.stringNode("player");
            case Subject.Named named -> {
                final ObjectNode node = NODES.objectNode();
                node.set("character", DocumentRef.CODEC.encodeStart(JsonNodeOps.INSTANCE, named.character())
                        .result().orElseThrow());
                yield node;
            }
        };
    }

    /**
     * Re-encodes a reference parameter of the world's own terms through its marked codec, so a reference search sees
     * it; any other parameter, and one that does not decode, is written as it is.
     *
     * @param term  the term's id
     * @param name  the parameter's name
     * @param value the parameter's value
     * @return the value to write
     */
    @NotNull
    private static JsonNode marked(@NotNull final String term, @NotNull final String name,
                                   @NotNull final JsonNode value) {
        if (Terms.FLAG.equals(term) && Terms.FLAG_PARAM.equals(name)) {
            return remarked(FlagRef.CODEC, value);
        }
        if (Terms.VARIABLE.equals(term) && Terms.VARIABLE_PARAM.equals(name)) {
            return remarked(VariableRef.CODEC, value);
        }
        if (Terms.AT.equals(term) && Terms.LOCATION_PARAM.equals(name)) {
            return remarked(LocationRef.CODEC, value);
        }
        return value;
    }

    /**
     * Decodes a value with a codec and encodes it again, falling back to the value itself.
     *
     * @param <A>   the value type
     * @param codec the codec
     * @param value the JSON
     * @return the re-encoded JSON, or {@code value}
     */
    @NotNull
    private static <A> JsonNode remarked(@NotNull final Codec<A> codec, @NotNull final JsonNode value) {
        final DataResult<A> decoded = codec.parse(JsonNodeOps.INSTANCE, value);
        if (decoded.isError()) {
            return value;
        }
        return codec.encodeStart(JsonNodeOps.INSTANCE, decoded.result().orElseThrow()).result().orElse(value);
    }

    /**
     * Reads a condition.
     *
     * @param node  the JSON
     * @param depth the nesting so far
     * @return the condition
     * @throws IllegalArgumentException if the JSON is no condition
     */
    @NotNull
    static Condition read(@NotNull final JsonNode node, final int depth) {
        if (depth > MAX_DEPTH) {
            throw new IllegalArgumentException("conditions nest at most " + MAX_DEPTH + " deep");
        }
        if (!node.isObject()) {
            throw new IllegalArgumentException("a condition is an object, not " + node.getNodeType());
        }
        if (node.has("all")) {
            only(node, "all");
            return new Condition.All(readList(node.get("all"), depth));
        }
        if (node.has("any")) {
            only(node, "any");
            return new Condition.Any(readList(node.get("any"), depth));
        }
        if (node.has("not")) {
            only(node, "not");
            return new Condition.Not(read(node.get("not"), depth + 1));
        }
        if (node.has("term")) {
            final JsonNode term = node.get("term");
            if (!term.isString()) {
                throw new IllegalArgumentException("a term is named by text");
            }
            final JsonNode subject = node.get("subject");
            if (subject == null) {
                throw new IllegalArgumentException("the term " + term.stringValue() + " names no subject");
            }
            final Map<String, JsonNode> params = new LinkedHashMap<>();
            final JsonNode given = node.get("params");
            if (given != null) {
                if (!given.isObject()) {
                    throw new IllegalArgumentException("a term's params are an object");
                }
                given.properties().forEach(entry -> params.put(entry.getKey(), entry.getValue()));
            }
            for (final Map.Entry<String, JsonNode> entry : node.properties()) {
                final String field = entry.getKey();
                if (!"term".equals(field) && !"subject".equals(field) && !"params".equals(field)) {
                    throw new IllegalArgumentException("a term has no field \"" + field + "\"");
                }
            }
            return new Condition.Term(term.stringValue(), readSubject(subject), params);
        }
        throw new IllegalArgumentException("a condition is all, any, not or a term");
    }

    /**
     * Refuses an object with other fields than one.
     *
     * @param node  the object
     * @param field the one field it may have
     * @throws IllegalArgumentException if it has another
     */
    private static void only(@NotNull final JsonNode node, @NotNull final String field) {
        if (node.size() != 1) {
            throw new IllegalArgumentException("\"" + field + "\" stands alone in its object");
        }
    }

    /**
     * Reads a list of conditions.
     *
     * @param node  the JSON
     * @param depth the nesting so far
     * @return the conditions
     * @throws IllegalArgumentException if the JSON is no list of conditions
     */
    @NotNull
    private static List<Condition> readList(@NotNull final JsonNode node, final int depth) {
        if (!node.isArray()) {
            throw new IllegalArgumentException("all and any hold a list");
        }
        final List<Condition> conditions = new ArrayList<>();
        for (final JsonNode element : node) {
            conditions.add(read(element, depth + 1));
        }
        return conditions;
    }

    /**
     * Reads a subject.
     *
     * @param node the JSON
     * @return the subject
     * @throws IllegalArgumentException if the JSON is no subject
     */
    @NotNull
    static Subject readSubject(@NotNull final JsonNode node) {
        if (node.isString()) {
            return switch (node.stringValue()) {
                case "this" -> Subject.THIS;
                case "here" -> Subject.HERE;
                case "player" -> Subject.PLAYER;
                default -> throw new IllegalArgumentException("no subject \"" + node.stringValue() + "\"");
            };
        }
        if (node.isObject() && node.size() == 1 && node.has("character")) {
            final DataResult<DocumentRef> character = DocumentRef.CODEC.parse(JsonNodeOps.INSTANCE,
                    node.get("character"));
            return new Subject.Named(character.result().orElseThrow(() -> new IllegalArgumentException(
                    "a character subject names a document: " + character.error().orElse(""))));
        }
        throw new IllegalArgumentException("a subject is this, here, player or a character");
    }

    /**
     * Builds the JSON Schema of the condition form: a self-contained resource with its own {@code $id}, so that its
     * {@code $ref}s resolve inside it wherever a derived schema embeds it.
     *
     * @return a new schema tree
     */
    @NotNull
    static JsonNode schema() {
        final JsonNodeFactory json = JsonNodeFactory.instance;
        final ObjectNode root = json.objectNode();
        root.put("$id", "urn:parison:core.world:condition");
        root.put("$ref", "#/$defs/condition");
        final ObjectNode defs = root.putObject("$defs");
        final ArrayNode forms = defs.putObject("condition").putArray("oneOf");
        for (final String list : List.of("all", "any")) {
            final ObjectNode form = forms.addObject();
            form.put("type", "object");
            form.putObject("properties").putObject(list).put("type", "array").putObject("items")
                    .put("$ref", "#/$defs/condition");
            form.putArray("required").add(list);
            form.put("additionalProperties", false);
        }
        final ObjectNode not = forms.addObject();
        not.put("type", "object");
        not.putObject("properties").putObject("not").put("$ref", "#/$defs/condition");
        not.putArray("required").add("not");
        not.put("additionalProperties", false);
        final ObjectNode term = forms.addObject();
        term.put("type", "object");
        final ObjectNode properties = term.putObject("properties");
        properties.putObject("term").put("type", "string").put("description",
                "The term as <module id>/<name>, such as core.world/time");
        properties.putObject("subject").put("$ref", "#/$defs/subject");
        properties.putObject("params").put("type", "object");
        term.putArray("required").add("term").add("subject");
        term.put("additionalProperties", false);
        final ArrayNode subjects = defs.putObject("subject").putArray("oneOf");
        final ObjectNode named = subjects.addObject();
        named.put("type", "string");
        named.putArray("enum").add("this").add("here").add("player");
        final ObjectNode character = subjects.addObject();
        character.put("type", "object");
        final ObjectNode document = character.putObject("properties").putObject("character");
        document.put("type", "object");
        document.putObject("properties").putObject("document").put("type", "string");
        document.putArray("required").add("document");
        character.putArray("required").add("character");
        character.put("additionalProperties", false);
        return root;
    }

    /**
     * A codec over the JSON form.
     *
     * @param <A> the value type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Json<A> implements Codec<A> {

        /**
         * Writes a value.
         */
        @NotNull
        private final Function<A, JsonNode> writer;

        /**
         * Reads a value.
         */
        @NotNull
        private final Function<JsonNode, A> reader;

        /**
         * What the codec handles, for messages.
         */
        @NotNull
        private final String what;

        /**
         * Creates the codec.
         *
         * @param writer writes a value
         * @param reader reads a value, throwing {@link IllegalArgumentException} for bad JSON
         * @param what   what the codec handles, for messages
         */
        Json(@NotNull final Function<A, JsonNode> writer, @NotNull final Function<JsonNode, A> reader,
             @NotNull final String what) {
            this.writer = writer;
            this.reader = reader;
            this.what = what;
        }

        /**
         * Encodes a value; with Parison's JSON operations the written nodes are returned as they are, so reference
         * marks inside them keep their identity.
         *
         * @param <T>    the data representation
         * @param input  the value
         * @param ops    the operations
         * @param prefix ignored: the value is a whole node
         * @return the encoding
         */
        @NotNull
        @Override
        @SuppressWarnings("unchecked")
        public <T> DataResult<T> encode(@NotNull final A input, @NotNull final DynamicOps<T> ops,
                                        @NotNull final T prefix) {
            final JsonNode node;
            try {
                node = this.writer.apply(input);
            } catch (final RuntimeException failure) {
                return DataResult.error("The " + this.what + " does not encode: " + failure.getMessage());
            }
            if (ops == JsonNodeOps.INSTANCE) {
                return DataResult.success((T) node);
            }
            return DataResult.success(ops.convertTo(JsonNodeOps.INSTANCE, node));
        }

        /**
         * Decodes a value.
         *
         * @param <T>   the data representation
         * @param ops   the operations
         * @param input the data
         * @return the value and an empty rest, or an error naming the fault
         */
        @NotNull
        @Override
        public <T> DataResult<Pair<A, T>> decode(@NotNull final DynamicOps<T> ops, @NotNull final T input) {
            try {
                return DataResult.success(Pair.of(this.reader.apply(JsonNodeOps.INSTANCE.convertTo(ops, input)),
                        ops.empty()));
            } catch (final IllegalArgumentException | NullPointerException failure) {
                return DataResult.error("Invalid " + this.what + ": " + failure.getMessage());
            }
        }

        /**
         * Names the codec.
         *
         * @return the name
         */
        @NotNull
        @Override
        public String toString() {
            return "Codec[" + this.what + "]";
        }
    }
}
