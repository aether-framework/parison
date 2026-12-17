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

package de.splatgames.parison.world.agent;

import de.splatgames.parison.module.api.field.Field;
import de.splatgames.parison.module.api.field.FieldType;
import de.splatgames.parison.world.api.extension.ConditionTerm;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Describes the condition tests for an agent: what each one asks, the params it takes, and an example condition that
 * uses it, so a condition can be written without guessing its form.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TermDocs {

    /**
     * Makes the JSON nodes of the examples.
     */
    @NotNull
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    /**
     * The value forms of the World's own custom param types, each with an example value.
     */
    @NotNull
    @Unmodifiable
    private static final Map<String, Custom> CUSTOM = Map.of(
            "core.world/weekdays", new Custom("a list of weekday keys of the calendar",
                    NODES.arrayNode().add("monday")),
            "core.world/periods", new Custom("a list of period keys of the calendar",
                    NODES.arrayNode().add("spring")),
            "core.world/flag", new Custom("the world document id and a declared flag's id",
                    reference("flag", "<flag id>")),
            "core.world/variable", new Custom("the world document id and a declared variable's id",
                    reference("variable", "<variable id>")),
            "core.world/variable-value", new Custom("a number or a text, as the variable's type",
                    NODES.numberNode(1)),
            "core.world/location", new Custom("a map document id and an object on that map",
                    location()));

    /**
     * Not instantiable.
     */
    private TermDocs() {
        // Utility class.
    }

    /**
     * The form of a custom param type in words, with an example value.
     *
     * @param words   the form in words
     * @param example an example value
     */
    private record Custom(@NotNull String words, @NotNull JsonNode example) {
    }

    /**
     * Describes the tests.
     *
     * @param terms the tests by id
     * @return one line per test by id: its title, its params and an example condition
     */
    @NotNull
    @Unmodifiable
    static Map<String, String> of(@NotNull final Map<String, ConditionTerm> terms) {
        final Map<String, String> docs = new LinkedHashMap<>();
        for (final Map.Entry<String, ConditionTerm> term : terms.entrySet()) {
            docs.put(term.getKey(), describe(term.getKey(), term.getValue()));
        }
        return docs;
    }

    /**
     * Describes one test.
     *
     * @param id   its id
     * @param term the test
     * @return its title, params and an example condition
     */
    @NotNull
    private static String describe(@NotNull final String id, @NotNull final ConditionTerm term) {
        final List<Field> fields;
        try {
            fields = term.parameters().fields();
        } catch (final RuntimeException | LinkageError failure) {
            return term.title().text() + ". Its module cannot describe its params.";
        }
        final List<String> params = new ArrayList<>();
        final ObjectNode example = NODES.objectNode();
        for (final Field field : fields) {
            params.add(field.id() + " (" + form(field.type()) + (field.mandatory() ? ", mandatory" : ", optional")
                    + field.defaultValue().map(value -> ", default " + value).orElse("") + ")");
            final JsonNode value = field.defaultValue().orElseGet(() -> sample(field));
            if (value != null) {
                example.set(field.id(), value);
            }
        }
        final ObjectNode condition = NODES.objectNode();
        final ObjectNode test = condition.putArray("all").addObject();
        test.put("term", id);
        test.put("subject", "here");
        if (!fields.isEmpty()) {
            test.set("params", example);
        }
        return term.title().text() + ". Params: " + (params.isEmpty() ? "none" : String.join("; ", params))
                + ". Example condition: " + condition + " (subject is here, this or player).";
    }

    /**
     * Returns the form of a param type in words.
     *
     * @param type the type
     * @return the form
     */
    @NotNull
    private static String form(@NotNull final FieldType type) {
        final String kind = type.kind().name().toLowerCase(Locale.ROOT);
        return switch (type.kind()) {
            case CHOICE -> "one of " + String.join(", ", type.options());
            case FLAGS -> "a list of some of " + String.join(", ", type.options());
            case LIST -> "a list of " + type.item().map(TermDocs::form).orElse("values");
            case CUSTOM -> type.custom().map(custom -> CUSTOM.containsKey(custom) ? CUSTOM.get(custom).words()
                    : "a value of the type " + custom).orElse(kind);
            default -> kind;
        };
    }

    /**
     * Returns an example value of a param without a default.
     *
     * @param field the param
     * @return the example, or {@code null} when there is none to give
     */
    @Nullable
    private static JsonNode sample(@NotNull final Field field) {
        final FieldType type = field.type();
        return switch (type.kind()) {
            case TEXT, MULTILINE -> NODES.stringNode("text");
            case INT -> NODES.numberNode((long) field.min().orElse(0));
            case FLOAT -> NODES.numberNode(field.min().orElse(0));
            case BOOL -> NODES.booleanNode(true);
            case CHOICE -> type.options().isEmpty() ? null : NODES.stringNode(type.options().getFirst());
            case FLAGS -> type.options().isEmpty() ? NODES.arrayNode()
                    : NODES.arrayNode().add(type.options().getLast());
            case LIST -> NODES.arrayNode();
            case CUSTOM -> type.custom().filter(CUSTOM::containsKey).map(custom -> CUSTOM.get(custom).example())
                    .orElse(null);
            default -> null;
        };
    }

    /**
     * Returns an example reference to a declaration of the world.
     *
     * @param kind the declaration's kind, {@code flag} or {@code variable}
     * @param id   the declaration's id in words
     * @return the example
     */
    @NotNull
    private static ObjectNode reference(@NotNull final String kind, @NotNull final String id) {
        final ObjectNode node = NODES.objectNode();
        node.putObject("world").put("document", "<world document id>");
        node.put(kind, id);
        return node;
    }

    /**
     * Returns an example place on a map.
     *
     * @return the example
     */
    @NotNull
    private static ObjectNode location() {
        final ObjectNode node = NODES.objectNode();
        node.putObject("map").put("document", "<map document id>");
        node.put("object", "<object id>");
        return node;
    }
}
