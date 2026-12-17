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

package de.splatgames.parison.world.api.effect;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.world.api.declaration.FlagRef;
import de.splatgames.parison.world.api.declaration.VariableRef;
import de.splatgames.parison.world.api.declaration.VariableValue;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * The stored form of changes and overrides.
 *
 * <p>A change whose {@code set} names a kind of this version is read strictly; every other one is kept as it is, and
 * so is every field beside the known ones.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class EffectJson {

    /**
     * The field that names the kind.
     */
    @NotNull
    private static final String SET = "set";

    /**
     * Not instantiated.
     */
    private EffectJson() {
    }

    /**
     * Writes a change.
     *
     * @param effect the change
     * @return its JSON
     */
    @NotNull
    static JsonNode write(@NotNull final Effect effect) {
        final ObjectNode node = JsonNodeFactory.instance.objectNode();
        node.put(SET, effect.name());
        effect.as(Effect.FLAG).ifPresent(flag -> {
            node.set("flag", encode(FlagRef.CODEC, flag.flag()));
            node.put("value", flag.value());
        });
        effect.as(Effect.VARIABLE).ifPresent(variable -> {
            node.set("variable", encode(VariableRef.CODEC, variable.variable()));
            writeAmount(node, variable.change(), variable.value());
        });
        effect.as(Effect.INPUT).ifPresent(input -> node.put("input", input.input()).put("value", input.value()));
        effect.as(Effect.TIME).ifPresent(time -> node.put("minute", time.minute()));
        effect.as(Effect.FACT).ifPresent(fact -> {
            node.set("fact", write(fact.fact()));
            writeAmount(node, fact.change(), fact.value());
        });
        effect.unknown().forEach((name, value) -> node.set(name, value.deepCopy()));
        return node;
    }

    /**
     * Writes how a value changes.
     *
     * @param node   the object to write into
     * @param change whether the value is set or added
     * @param value  the value
     */
    private static void writeAmount(@NotNull final ObjectNode node, @NotNull final Effect.Change change,
                                    @NotNull final VariableValue value) {
        node.put("change", change.name().toLowerCase(Locale.ROOT));
        node.set("value", encode(VariableValue.CODEC, value));
    }

    /**
     * Writes a fact's key.
     *
     * @param key the key
     * @return its JSON, with {@code count} only for a count
     */
    @NotNull
    private static ObjectNode write(@NotNull final FactKey key) {
        final ObjectNode node = JsonNodeFactory.instance.objectNode();
        node.put("kind", key.kind()).put("subject", key.subject());
        if (key.counted()) {
            node.put("count", true);
        }
        return node;
    }

    /**
     * Reads a change.
     *
     * @param node the JSON
     * @return the change
     * @throws IllegalArgumentException if the JSON is no change, or a malformed one of a known kind
     */
    @NotNull
    static Effect read(@NotNull final JsonNode node) {
        final String name = text(object(node, "a change"), SET);
        final Map.Entry<Object, Set<String>> known = switch (name) {
            case "flag" -> Map.entry(new FlagChange(decode(FlagRef.CODEC, node, "flag"), bool(node, "value")),
                    Set.of("flag", "value"));
            case "variable" -> Map.entry(new VariableChange(decode(VariableRef.CODEC, node, "variable"),
                    change(node), decode(VariableValue.CODEC, node, "value")), Set.of("variable", "change", "value"));
            case "input" -> Map.entry(new InputChange(text(node, "input"), text(node, "value")),
                    Set.of("input", "value"));
            case "time" -> Map.entry(new TimeChange(integer(node, "minute")), Set.of("minute"));
            case "fact" -> Map.entry(new FactChange(readKey(field(node, "fact")), change(node),
                    decode(VariableValue.CODEC, node, "value")), Set.of("fact", "change", "value"));
            default -> null;
        };
        final Map<String, JsonNode> unknown = unknown(node, known == null ? Set.of(SET) : known.getValue());
        unknown.remove(SET);
        return new Effect(name, known == null ? null : known.getKey(), unknown);
    }

    /**
     * Reads a fact's key.
     *
     * @param node the JSON
     * @return the key
     * @throws IllegalArgumentException if the JSON is no key, or one with a field this version does not know: two
     *                                  facts must never look like one
     */
    @NotNull
    private static FactKey readKey(@NotNull final JsonNode node) {
        final boolean counted = object(node, "a fact").has("count") && bool(node, "count");
        final Map<String, JsonNode> unknown = unknown(node, Set.of("kind", "subject", "count"));
        if (!unknown.isEmpty()) {
            throw new IllegalArgumentException("a fact has no field " + unknown.keySet());
        }
        return counted ? FactKey.count(text(node, "kind"), text(node, "subject"))
                : FactKey.of(text(node, "kind"), text(node, "subject"));
    }

    /**
     * Writes an override.
     *
     * @param override the override
     * @return its JSON, with only the fields it names
     */
    @NotNull
    static JsonNode write(@NotNull final WorldOverride override) {
        final ObjectNode node = JsonNodeFactory.instance.objectNode();
        override.minute().ifPresent(minute -> node.put("minute", minute));
        override.weekday().ifPresent(weekday -> node.put("weekday", weekday));
        override.period().ifPresent(period -> node.put("period", period));
        override.dayOfPeriod().ifPresent(day -> node.put("dayOfPeriod", day));
        if (!override.flags().isEmpty()) {
            final ArrayNode flags = node.putArray("flags");
            override.flags().forEach((flag, value) -> {
                final ObjectNode entry = flags.addObject();
                entry.set("flag", encode(FlagRef.CODEC, flag));
                entry.put("value", value.booleanValue());
            });
        }
        if (!override.variables().isEmpty()) {
            final ArrayNode variables = node.putArray("variables");
            override.variables().forEach((variable, value) -> {
                final ObjectNode entry = variables.addObject();
                entry.set("variable", encode(VariableRef.CODEC, variable));
                entry.set("value", encode(VariableValue.CODEC, value));
            });
        }
        if (!override.inputs().isEmpty()) {
            final ObjectNode inputs = node.putObject("inputs");
            override.inputs().forEach(inputs::put);
        }
        if (!override.facts().isEmpty()) {
            final ArrayNode facts = node.putArray("facts");
            override.facts().forEach((key, value) -> {
                final ObjectNode fact = facts.addObject();
                fact.set("fact", write(key));
                fact.set("value", encode(VariableValue.CODEC, value));
            });
        }
        override.unknown().forEach((name, value) -> node.set(name, value.deepCopy()));
        return node;
    }

    /**
     * Reads an override.
     *
     * @param node the JSON
     * @return the override
     * @throws IllegalArgumentException if the JSON is no override, or sets a flag, a variable or a fact twice
     */
    @NotNull
    static WorldOverride readOverride(@NotNull final JsonNode node) {
        object(node, "an override");
        final WorldOverride.Builder builder = WorldOverride.builder();
        if (node.has("minute")) {
            builder.minute(integer(node, "minute"));
        }
        if (node.has("weekday")) {
            builder.weekday(text(node, "weekday"));
        }
        if (node.has("period")) {
            builder.period(text(node, "period"));
        }
        if (node.has("dayOfPeriod")) {
            builder.dayOfPeriod(integer(node, "dayOfPeriod"));
        }
        entries(node, "flags", "flag", entry -> decode(FlagRef.CODEC, entry, "flag"),
                (flag, entry) -> builder.flag(flag, bool(entry, "value")));
        entries(node, "variables", "variable", entry -> decode(VariableRef.CODEC, entry, "variable"),
                (variable, entry) -> builder.variable(variable, decode(VariableValue.CODEC, entry, "value")));
        if (node.has("inputs")) {
            final JsonNode inputs = object(node.get("inputs"), "\"inputs\"");
            inputs.propertyNames().forEach(id -> builder.input(id, text(inputs, id)));
        }
        entries(node, "facts", "fact", entry -> readKey(field(entry, "fact")),
                (fact, entry) -> builder.fact(fact, decode(VariableValue.CODEC, entry, "value")));
        return builder.unknown(unknown(node, Set.of("minute", "weekday", "period", "dayOfPeriod", "flags",
                "variables", "inputs", "facts"))).build();
    }

    /**
     * Reads a list, which may be missing, of what is set to which value.
     *
     * @param <K>   the type of what is set
     * @param node  the object that holds the list
     * @param name  the list's name
     * @param what  what is set, for the message
     * @param key   reads what an entry sets
     * @param entry takes what an entry sets, and the entry
     * @throws IllegalArgumentException if the field is there and no list, an entry is malformed, or two entries set
     *                                  the same: one of the two values would be lost
     */
    private static <K> void entries(@NotNull final JsonNode node, @NotNull final String name,
                                    @NotNull final String what, @NotNull final Function<JsonNode, K> key,
                                    @NotNull final BiConsumer<K, JsonNode> entry) {
        if (!node.has(name)) {
            return;
        }
        if (!node.get(name).isArray()) {
            throw new IllegalArgumentException("\"" + name + "\" is a list");
        }
        final Set<K> seen = new HashSet<>();
        for (final JsonNode element : node.get(name)) {
            final K set = key.apply(object(element, "a " + what + " with its value"));
            if (!seen.add(set)) {
                throw new IllegalArgumentException("The " + what + " " + set + " is set twice");
            }
            entry.accept(set, element);
        }
    }

    /**
     * Returns the fields of an object beside the known ones.
     *
     * @param node  the object
     * @param known the names of the known fields
     * @return copies of the others, in stored order
     */
    @NotNull
    private static Map<String, JsonNode> unknown(@NotNull final JsonNode node, @NotNull final Set<String> known) {
        final Map<String, JsonNode> unknown = new LinkedHashMap<>();
        for (final Map.Entry<String, JsonNode> field : node.properties()) {
            if (!known.contains(field.getKey())) {
                unknown.put(field.getKey(), field.getValue().deepCopy());
            }
        }
        return unknown;
    }

    /**
     * Encodes a value whose codec never fails for a value that exists.
     *
     * @param <A>   the value type
     * @param codec the codec
     * @param value the value
     * @return the JSON
     */
    @NotNull
    private static <A> JsonNode encode(@NotNull final Codec<A> codec, @NotNull final A value) {
        return codec.encodeStart(JsonNodeOps.INSTANCE, value).result().orElseThrow();
    }

    /**
     * Decodes a field.
     *
     * @param <A>   the value type
     * @param codec the codec
     * @param node  the object
     * @param name  the field's name
     * @return the value
     * @throws IllegalArgumentException if the field is missing or malformed
     */
    @NotNull
    private static <A> A decode(@NotNull final Codec<A> codec, @NotNull final JsonNode node,
                                @NotNull final String name) {
        final DataResult<A> result = codec.parse(JsonNodeOps.INSTANCE, field(node, name));
        final Optional<A> value = result.isError() ? Optional.empty() : result.result();
        return value.orElseThrow(() -> new IllegalArgumentException("\"" + name + "\": "
                + result.error().orElse("no value")));
    }

    /**
     * Returns an object.
     *
     * @param node the JSON
     * @param what what it should be, for the message
     * @return the JSON
     * @throws IllegalArgumentException if it is no object
     */
    @NotNull
    private static JsonNode object(@NotNull final JsonNode node, @NotNull final String what) {
        if (!node.isObject()) {
            throw new IllegalArgumentException(what + " is an object, not " + node.getNodeType());
        }
        return node;
    }

    /**
     * Returns a field.
     *
     * @param node the object
     * @param name the field's name
     * @return its value
     * @throws IllegalArgumentException if it is missing
     */
    @NotNull
    private static JsonNode field(@NotNull final JsonNode node, @NotNull final String name) {
        final JsonNode value = node.get(name);
        if (value == null) {
            throw new IllegalArgumentException("\"" + name + "\" is missing");
        }
        return value;
    }

    /**
     * Returns a field that is a text.
     *
     * @param node the object
     * @param name the field's name
     * @return the text
     * @throws IllegalArgumentException if it is missing or no text
     */
    @NotNull
    private static String text(@NotNull final JsonNode node, @NotNull final String name) {
        if (!field(node, name).isString()) {
            throw new IllegalArgumentException("\"" + name + "\" is a text");
        }
        return node.get(name).stringValue();
    }

    /**
     * Returns a field that is true or false.
     *
     * @param node the object
     * @param name the field's name
     * @return the value
     * @throws IllegalArgumentException if it is missing or something else
     */
    private static boolean bool(@NotNull final JsonNode node, @NotNull final String name) {
        if (!field(node, name).isBoolean()) {
            throw new IllegalArgumentException("\"" + name + "\" is true or false");
        }
        return node.get(name).booleanValue();
    }

    /**
     * Returns a field that is a whole number.
     *
     * @param node the object
     * @param name the field's name
     * @return the number
     * @throws IllegalArgumentException if it is missing, no whole number or too large
     */
    private static int integer(@NotNull final JsonNode node, @NotNull final String name) {
        if (!field(node, name).isIntegralNumber() || !node.get(name).canConvertToInt()) {
            throw new IllegalArgumentException("\"" + name + "\" is a whole number");
        }
        return node.get(name).intValue();
    }

    /**
     * Reads how a value changes.
     *
     * @param node the change
     * @return whether the value is set or added
     * @throws IllegalArgumentException if the field is neither
     */
    @NotNull
    private static Effect.Change change(@NotNull final JsonNode node) {
        return switch (text(node, "change")) {
            case "set" -> Effect.Change.SET;
            case "add" -> Effect.Change.ADD;
            default -> throw new IllegalArgumentException("a value is set or added, not \""
                    + node.get("change").stringValue() + "\"");
        };
    }

    /**
     * Builds the JSON Schema of changes. It names the fields of every kind and leaves further kinds open, as the codec
     * does.
     *
     * @return a new schema tree
     */
    @NotNull
    static JsonNode schema() {
        final ObjectNode root = JsonNodeFactory.instance.objectNode();
        root.put("type", "object");
        root.put("description", "One change of the game. set is flag (flag, value), variable (variable, change, "
                + "value), input (input, value), time (minute) or fact (fact, change, value)");
        final ObjectNode fields = root.putObject("properties");
        fields.putObject(SET).put("type", "string");
        reference(fields.putObject("flag"), "flag");
        reference(fields.putObject("variable"), "variable");
        described(fields, "input", "string", "The input as <module id>/<name>");
        described(fields, "minute", "integer", "Minutes after midnight, up to 2879 on a day that runs past midnight")
                .put("minimum", 0).put("maximum", 2879);
        final ObjectNode fact = fields.putObject("fact");
        fact.put("type", "object");
        final ObjectNode key = fact.putObject("properties");
        described(key, "kind", "string", "What the fact tells, as <module id>:<name>");
        described(key, "subject", "string", "What the fact is about");
        described(key, "count", "boolean", "Whether the fact counts something and is never below zero");
        fact.putArray("required").add("kind").add("subject");
        fields.putObject("change").putArray("enum").add("set").add("add");
        described(fields, "value", null, "true or false for a flag, a text for an input, else a typed value")
                .putArray("anyOf").add(type("boolean")).add(type("string")).add(VariableValue.SCHEMA.deepCopy());
        root.putArray("required").add(SET);
        return root;
    }

    /**
     * Describes a reference to an element of the world.
     *
     * @param node    the schema to fill
     * @param element the name of the field that holds the element's id
     */
    private static void reference(@NotNull final ObjectNode node, @NotNull final String element) {
        node.put("type", "object");
        final ObjectNode fields = node.putObject("properties");
        final ObjectNode world = fields.putObject("world");
        world.put("type", "object").putObject("properties").set("document", type("string"));
        world.putArray("required").add("document");
        fields.set(element, type("string"));
        node.putArray("required").add("world").add(element);
    }

    /**
     * Adds a described field.
     *
     * @param fields      the fields to add to
     * @param name        the field's name
     * @param type        its type, or {@code null} to leave it open
     * @param description what it holds
     * @return the field's schema
     */
    @NotNull
    private static ObjectNode described(@NotNull final ObjectNode fields, @NotNull final String name,
                                        @Nullable final String type, @NotNull final String description) {
        final ObjectNode field = fields.putObject(name);
        if (type != null) {
            field.put("type", type);
        }
        return field.put("description", description);
    }

    /**
     * Returns the schema of a plain type.
     *
     * @param type the type
     * @return the schema
     */
    @NotNull
    private static ObjectNode type(@NotNull final String type) {
        return JsonNodeFactory.instance.objectNode().put("type", type);
    }
}
