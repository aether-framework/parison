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


package de.splatgames.parison.npc.inherit;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.npc.api.character.CharacterContent;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Runs the shared cases of inheritance resolution, which the browser's resolution runs as well, so both resolve a
 * character the same way.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class InheritanceCasesTest {

    /**
     * Reads and writes JSON text.
     */
    private static final ObjectMapper JSON = JsonMapper.builder().build();

    /**
     * Lists the shared cases.
     *
     * @return every case of the shared file
     * @throws IOException if the file cannot be read
     */
    @NotNull
    static Stream<JsonNode> cases() throws IOException {
        try (InputStream input = Objects.requireNonNull(
                InheritanceCasesTest.class.getResourceAsStream("/inherit/inheritance-cases.json"), "cases")) {
            final List<JsonNode> cases = new ArrayList<>();
            JSON.readTree(input).get("cases").forEach(cases::add);
            return cases.stream();
        }
    }

    /**
     * Resolves the subject of a case and compares every part of the answer with the expected one.
     *
     * @param testCase the case
     */
    @ParameterizedTest(name = "{index}")
    @MethodSource("cases")
    @DisplayName("Java resolves every shared case as expected")
    void resolvesAsExpected(@NotNull final JsonNode testCase) {
        final String name = testCase.get("name").stringValue();
        final Map<String, CharacterContent> archetypes = new LinkedHashMap<>();
        final Set<String> characters = new HashSet<>();
        testCase.get("characters").forEach(id -> characters.add(id.stringValue()));
        final Map<String, CharacterContent> all = new LinkedHashMap<>();
        testCase.get("documents").properties().forEach(entry -> {
            final CharacterContent content = CharacterContent.CODEC.parse(JsonNodeOps.INSTANCE, entry.getValue())
                    .result().orElseThrow(() -> new AssertionError(name + ": " + entry.getKey() + " does not load"));
            all.put(entry.getKey(), content);
            if (!characters.contains(entry.getKey())) {
                archetypes.put(entry.getKey(), content);
            }
        });
        final String subject = testCase.get("subject").stringValue();
        final CharacterContent content = all.get(subject);
        final Resolution resolution = Inheritance.resolve(subject, content, Archetypes.of(archetypes));
        final JsonNode expect = testCase.get("expect");

        final JsonNode stored = stored(new CharacterContent("resolved", List.of(), Optional.empty(),
                resolution.values(), resolution.aspects(), resolution.fields(), OptionalInt.empty()));
        assertThat(stored.get("values")).as(name + ": values").isEqualTo(expect.get("values"));
        assertThat(stored.get("aspects")).as(name + ": aspects").isEqualTo(expect.get("aspects"));
        assertThat(stored.get("fields")).as(name + ": fields").isEqualTo(expect.get("fields"));

        final Map<String, String> valueFrom = new LinkedHashMap<>();
        resolution.valueFrom().forEach((slot, from) -> valueFrom.put(slot.key(), from));
        assertThat(valueFrom).as(name + ": valueFrom").isEqualTo(strings(expect.get("valueFrom")));
        assertThat(resolution.aspectFrom()).as(name + ": aspectFrom").isEqualTo(strings(expect.get("aspectFrom")));
        assertThat(resolution.fieldFrom()).as(name + ": fieldFrom").isEqualTo(strings(expect.get("fieldFrom")));

        final List<String> chain = new ArrayList<>();
        expect.get("chain").forEach(id -> chain.add(id.stringValue()));
        assertThat(resolution.chain()).as(name + ": chain").isEqualTo(chain);

        final JsonNode broken = expect.get("broken");
        if (broken.isNull()) {
            assertThat(resolution.broken()).as(name + ": broken").isEmpty();
        } else {
            assertThat(resolution.broken()).as(name + ": broken").contains(new Break(
                    Break.Kind.valueOf(broken.get("kind").stringValue().toUpperCase(Locale.ROOT)),
                    broken.get("archetype").stringValue()));
        }

        final JsonNode cast = testCase.get("cast");
        final List<String> misfits = new ArrayList<>();
        if (cast != null) {
            final Vocabulary vocabulary = new Vocabulary(strings((ArrayNode) cast.get("roles")),
                    strings((ArrayNode) cast.get("expressions")), strings((ArrayNode) cast.get("fields")));
            for (final Misfit misfit : Misfits.of(content, vocabulary)) {
                misfits.add(misfit.kind().name().toLowerCase(Locale.ROOT) + " " + misfit.path());
            }
        }
        final List<String> expected = new ArrayList<>();
        expect.get("misfits").forEach(misfit ->
                expected.add(misfit.get("kind").stringValue() + " " + misfit.get("path").stringValue()));
        assertThat(misfits).as(name + ": misfits").isEqualTo(expected);
        assertThat(all.get(subject)).as(name + ": resolution leaves the content alone").isEqualTo(content);
    }

    /**
     * Stores content as text and reads it back, so numbers compare as the file has them.
     *
     * @param content the content
     * @return the stored form
     */
    @NotNull
    private static JsonNode stored(@NotNull final CharacterContent content) {
        final JsonNode encoded = CharacterContent.CODEC.encodeStart(JsonNodeOps.INSTANCE, content).result()
                .orElseThrow();
        return JSON.readTree(JSON.writeValueAsString(encoded));
    }

    /**
     * Reads an object of texts.
     *
     * @param node the object
     * @return its properties in order
     */
    @NotNull
    private static Map<String, String> strings(@NotNull final JsonNode node) {
        final Map<String, String> map = new LinkedHashMap<>();
        ((ObjectNode) node).properties().forEach(entry -> map.put(entry.getKey(), entry.getValue().stringValue()));
        return map;
    }

    /**
     * Reads an array of texts.
     *
     * @param node the array
     * @return its texts
     */
    @NotNull
    private static Set<String> strings(@NotNull final ArrayNode node) {
        final Set<String> set = new LinkedHashSet<>();
        node.forEach(text -> set.add(text.stringValue()));
        return set;
    }
}
