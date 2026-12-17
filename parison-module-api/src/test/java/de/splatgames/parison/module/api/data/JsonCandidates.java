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

package de.splatgames.parison.module.api.data;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Map;
import java.util.Random;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Generates JSON values near a schema: mostly what it describes, with values at and just past every bound, every
 * number representation, texts measured in code points, missing and extra fields, and now and then a value of another
 * type altogether.
 *
 * <p>The generator reads the schema only to aim; whether a value is valid is decided by the oracles under test.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class JsonCandidates {

    /**
     * The deepest level a value nests before the generator writes only what is required.
     */
    private static final int MAX_DEPTH = 4;

    /**
     * The node factory.
     */
    @NotNull
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    /**
     * Characters for texts, a supplementary character among them, which takes two UTF-16 units and one code point.
     */
    @NotNull
    private static final String[] CHARACTERS = {"a", "b", "ä", "😀", " ", "ü", "~", "/"};

    /**
     * The source of chance.
     */
    @NotNull
    private final Random random;

    /**
     * The whole schema, for references.
     */
    @NotNull
    private final JsonNode root;

    /**
     * Creates a generator.
     *
     * @param random the source of chance
     * @param root   the whole schema
     */
    JsonCandidates(@NotNull final Random random, @NotNull final JsonNode root) {
        this.random = random;
        this.root = root;
    }

    /**
     * Generates one value for the whole schema.
     *
     * @return the value
     */
    @NotNull
    JsonNode next() {
        return this.value(this.root, 0);
    }

    /**
     * Generates a value for a subschema.
     *
     * @param schema the subschema
     * @param depth  the nesting level
     * @return the value
     */
    @NotNull
    private JsonNode value(@NotNull final JsonNode schema, final int depth) {
        if (this.random.nextInt(25) == 0) {
            return this.stray(depth);
        }
        final JsonNode ref = schema.get("$ref");
        if (ref != null) {
            final String target = ref.stringValue();
            return this.value(target.equals("#") ? this.root
                    : this.root.path("$defs").path(target.substring("#/$defs/".length())), depth + 1);
        }
        final JsonNode choices = schema.get("enum");
        if (choices != null) {
            return this.random.nextInt(8) == 0 ? NODES.stringNode("PURPLE")
                    : choices.get(this.random.nextInt(choices.size()));
        }
        return switch (schema.path("type").stringValue("")) {
            case "boolean" -> NODES.booleanNode(this.random.nextBoolean());
            case "string" -> this.text(schema.path("maxLength").asLong(-1));
            case "integer", "number" -> this.number(schema);
            case "array" -> {
                final ArrayNode array = NODES.arrayNode();
                final int size = this.size(schema.path("maxItems").asLong(-1), depth);
                for (int index = 0; index < size; index++) {
                    array.add(this.value(schema.get("items"), depth + 1));
                }
                yield array;
            }
            case "object" -> this.object(schema, depth);
            default -> throw new AssertionError("Unexpected schema " + schema);
        };
    }

    /**
     * Generates an object for a record or a map schema.
     *
     * @param schema the subschema
     * @param depth  the nesting level
     * @return the object
     */
    @NotNull
    private ObjectNode object(@NotNull final JsonNode schema, final int depth) {
        final ObjectNode object = NODES.objectNode();
        final JsonNode properties = schema.get("properties");
        if (properties != null) {
            final JsonNode required = schema.path("required");
            for (final Map.Entry<String, JsonNode> property : properties.properties()) {
                boolean mandatory = false;
                for (final JsonNode name : required) {
                    mandatory |= name.stringValue().equals(property.getKey());
                }
                final boolean include = mandatory ? this.random.nextInt(30) != 0
                        : depth < MAX_DEPTH && this.random.nextBoolean();
                if (include) {
                    object.set(property.getKey(), this.value(property.getValue(), depth + 1));
                }
            }
            if (this.random.nextInt(6) == 0) {
                object.put("unknown", this.random.nextInt());
            }
        }
        final JsonNode additional = schema.get("additionalProperties");
        if (additional != null) {
            final int size = this.size(schema.path("maxProperties").asLong(-1), depth);
            for (int index = 0; index < size; index++) {
                object.set("k" + this.random.nextInt(6), this.value(additional, depth + 1));
            }
        }
        return object;
    }

    /**
     * Chooses the size of a list or map: around its bound, or small.
     *
     * @param max   the bound, or -1
     * @param depth the nesting level
     * @return the size
     */
    private int size(final long max, final int depth) {
        if (depth >= MAX_DEPTH) {
            return this.random.nextInt(10) == 0 ? 1 : 0;
        }
        if (max >= 0 && this.random.nextInt(3) == 0) {
            return (int) Math.max(0, max - 1 + this.random.nextInt(3));
        }
        return this.random.nextInt(max >= 0 ? (int) Math.min(max, 3) + 1 : 4);
    }

    /**
     * Generates a text: around its bound, or short.
     *
     * @param maxLength the bound in code points, or -1
     * @return the text node
     */
    @NotNull
    private JsonNode text(final long maxLength) {
        final int length;
        if (maxLength >= 0 && this.random.nextInt(3) == 0) {
            length = (int) Math.max(0, maxLength - 1 + this.random.nextInt(3));
        } else {
            length = this.random.nextInt(maxLength >= 0 ? (int) maxLength + 1 : 6);
        }
        final StringBuilder text = new StringBuilder();
        for (int index = 0; index < length; index++) {
            text.append(CHARACTERS[this.random.nextInt(CHARACTERS.length)]);
        }
        return NODES.stringNode(text.toString());
    }

    /**
     * Generates a number: at and just past its bounds, fractions, wholes written as decimals, every node type.
     *
     * @param schema the number's schema
     * @return the number node
     */
    @NotNull
    private JsonNode number(@NotNull final JsonNode schema) {
        final BigDecimal min = schema.has("minimum") ? schema.get("minimum").decimalValue() : null;
        final BigDecimal max = schema.has("maximum") ? schema.get("maximum").decimalValue() : null;
        final BigDecimal tiny = new BigDecimal("0.000001");
        if (this.random.nextBoolean()) {
            final long low = min == null ? -1000 : min.max(BigDecimal.valueOf(-1000)).longValue();
            final long high = max == null ? 1000 : max.min(BigDecimal.valueOf(1000)).longValue();
            if (low <= high) {
                return NODES.numberNode(low + (long) this.random.nextInt((int) (high - low + 1)));
            }
        }
        final BigDecimal value = switch (this.random.nextInt(12)) {
            case 0 -> min != null ? min : BigDecimal.valueOf(-1_000_000);
            case 1 -> max != null ? max : BigDecimal.valueOf(1_000_000);
            case 2 -> min != null ? min.subtract(BigDecimal.ONE) : BigDecimal.ZERO;
            case 3 -> max != null ? max.add(BigDecimal.ONE) : BigDecimal.ONE;
            case 4 -> max != null ? max.add(tiny) : tiny;
            case 5 -> min != null ? min.subtract(tiny) : tiny.negate();
            case 6 -> BigDecimal.valueOf(this.random.nextInt(7) - 3).add(new BigDecimal("0.5"));
            case 7 -> new BigDecimal(BigInteger.TEN.pow(20 + this.random.nextInt(300)));
            case 8 -> new BigDecimal(this.random.nextInt(5) + ".000");
            default -> BigDecimal.valueOf(this.random.nextInt(401) - 200);
        };
        return switch (this.random.nextInt(4)) {
            case 0 -> NODES.numberNode(value);
            case 1 -> {
                final double real = value.doubleValue();
                yield Double.isFinite(real) ? NODES.numberNode(real) : NODES.numberNode(value);
            }
            case 2 -> value.stripTrailingZeros().scale() <= 0 ? NODES.numberNode(value.toBigInteger())
                    : NODES.numberNode(value);
            default -> {
                try {
                    yield NODES.numberNode(value.longValueExact());
                } catch (final ArithmeticException notALong) {
                    yield NODES.numberNode(value);
                }
            }
        };
    }

    /**
     * Generates a value of any type, which the schema most likely does not describe.
     *
     * @param depth the nesting level
     * @return the value
     */
    @NotNull
    private JsonNode stray(final int depth) {
        return switch (this.random.nextInt(6)) {
            case 0 -> NODES.nullNode();
            case 1 -> NODES.stringNode("stray");
            case 2 -> NODES.numberNode(this.random.nextInt(10));
            case 3 -> NODES.booleanNode(true);
            case 4 -> depth < MAX_DEPTH ? NODES.arrayNode().add(NODES.nullNode()) : NODES.arrayNode();
            default -> NODES.objectNode();
        };
    }
}
