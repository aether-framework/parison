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

package de.splatgames.parison.server.content.document.guard;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.tool.internal.GuardTargets;
import de.splatgames.parison.server.content.history.service.ContentDiff;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * The write guard and the module test kit list a write's leaves with one walk ({@link GuardTargets}); that walk must
 * list exactly the leaves the content history records ({@link ContentDiff}), on random documents and changes, so
 * the guard judges what the history will say was changed and a module's test judges what the guard does.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class GuardTargetsAgreementTest {

    /**
     * The random documents compared.
     */
    private static final int SEEDS = 3000;

    /**
     * Property names, with the characters a path must escape.
     */
    private static final List<String> NAMES = List.of("title", "texts", "de", "ja", "a/b", "{x}", "~0", "x~1y",
            "id", "Ü", "with space", "1");

    /**
     * The node factory.
     */
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    /**
     * Creates the test class.
     */
    GuardTargetsAgreementTest() {
        // JUnit instantiates it.
    }

    @Test
    @DisplayName("on random documents and changes, the shared walk lists exactly the history's leaves, in order")
    void agreesWithHistory() {
        for (long seed = 0; seed < SEEDS; seed++) {
            final Random random = new Random(seed);
            final JsonNode before = random.nextInt(10) == 0 ? null : value(random, 0);
            final JsonNode after = random.nextInt(10) == 0 ? null : mutate(random, before, 0);
            if (before == null && after == null) {
                continue;
            }
            final List<DocumentPath> history = new ArrayList<>();
            for (final ContentDiff.Change change : ContentDiff.between(before, after)) {
                history.add(DocumentPath.parse(change.path()));
            }
            assertThat(GuardTargets.leaves(DocumentPath.ROOT, before, after)).as("seed %d: %s -> %s", seed, before,
                    after).isEqualTo(history);
        }
    }

    @Test
    @DisplayName("below a prefix the leaves are the history's below it, and a part is named by kind, layer and rest")
    void prefixAndParts() {
        final DocumentPath head = DocumentPath.ROOT.property("head");
        final ObjectNode before = NODES.objectNode().put("name", "Wilds");
        final ObjectNode after = NODES.objectNode().put("name", "Woods");
        assertThat(GuardTargets.leaves(head, before, after)).containsExactly(DocumentPath.parse("/head/name"));
        assertThat(GuardTargets.leaves(head, before, before)).isEmpty();
        assertThat(GuardTargets.part("objects/npcs/0_0", null).toString()).contains("objects", "npcs", "0_0");
        assertThat(GuardTargets.part("objects/npcs/0_0", "guard-1").toString()).contains("guard-1");
    }

    /**
     * Returns a random value.
     *
     * @param random the source
     * @param depth  how deep it lies
     * @return the value
     */
    @NotNull
    private static JsonNode value(@NotNull final Random random, final int depth) {
        final int kind = depth > 3 ? 3 + random.nextInt(4) : random.nextInt(7);
        return switch (kind) {
            case 0 -> {
                final ObjectNode object = NODES.objectNode();
                for (int count = random.nextInt(4); count > 0; count--) {
                    object.set(NAMES.get(random.nextInt(NAMES.size())), value(random, depth + 1));
                }
                yield object;
            }
            case 1 -> {
                final ArrayNode identified = NODES.arrayNode();
                for (int count = random.nextInt(4); count > 0; count--) {
                    final ObjectNode element = NODES.objectNode().put("id", NAMES.get(random.nextInt(NAMES.size())));
                    element.set("v", value(random, depth + 1));
                    identified.add(element);
                }
                yield identified;
            }
            case 2 -> {
                final ArrayNode plain = NODES.arrayNode();
                for (int count = random.nextInt(3); count > 0; count--) {
                    plain.add(value(random, depth + 1));
                }
                yield plain;
            }
            case 3 -> NODES.stringNode(NAMES.get(random.nextInt(NAMES.size())));
            case 4 -> NODES.numberNode(random.nextInt(3));
            case 5 -> NODES.booleanNode(random.nextBoolean());
            default -> NODES.nullNode();
        };
    }

    /**
     * Returns a value changed at random places, sometimes in shape.
     *
     * @param random the source
     * @param value  the value, or {@code null}
     * @param depth  how deep it lies
     * @return the changed value
     */
    @NotNull
    private static JsonNode mutate(@NotNull final Random random, @Nullable final JsonNode value, final int depth) {
        if (value == null || random.nextInt(6) == 0) {
            return value(random, depth);
        }
        if (value instanceof final ObjectNode object) {
            final ObjectNode changed = object.deepCopy();
            for (final String name : NAMES) {
                final int roll = random.nextInt(8);
                if (roll == 0) {
                    changed.remove(name);
                } else if (roll == 1 && object.has(name)) {
                    changed.set(name, mutate(random, object.get(name), depth + 1));
                } else if (roll == 2) {
                    changed.set(name, value(random, depth + 1));
                }
            }
            return changed;
        }
        if (value instanceof final ArrayNode array && random.nextBoolean()) {
            final ArrayNode changed = NODES.arrayNode();
            for (final JsonNode element : array) {
                if (random.nextInt(4) != 0) {
                    changed.add(element instanceof final ObjectNode object && random.nextBoolean()
                            ? mutate(random, object, depth + 1) : element.deepCopy());
                }
            }
            return changed;
        }
        return value.deepCopy();
    }
}
