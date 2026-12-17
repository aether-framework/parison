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

package de.splatgames.parison.npc.appearance;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.npc.api.appearance.Look;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.reference.RigRef;
import de.splatgames.parison.npc.api.rig.Part;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Checks that every look the browser's look editor writes is one the server accepts. The editor's seeded test drives
 * the studio over random rigs - with no, one or many body types, slots, parts and palettes - and writes the
 * appearances it produced to a shared corpus; this test reads each of them into a character with the real character
 * codec, the same reading a save goes through, and expects no refusal. It also pins the form of a look that names no
 * body: the field is left out, never empty.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EditorLooksTest {

    /**
     * Reads and writes JSON text.
     */
    private static final ObjectMapper JSON = JsonMapper.builder().build();

    /**
     * A rig document's id.
     */
    private static final String RIG = "019a4f6f-0000-7000-8000-000000000001";

    /**
     * Lists the corpus' appearances.
     *
     * @return one argument per appearance
     */
    @NotNull
    static Stream<JsonNode> looks() {
        final List<JsonNode> looks = new ArrayList<>();
        read().get("looks").forEach(looks::add);
        return looks.stream();
    }

    @Test
    @DisplayName("the corpus holds looks without a body, with one, sheets and variants")
    void corpusCovers() {
        final List<JsonNode> all = looks().toList();
        assertThat(all).hasSizeGreaterThanOrEqualTo(40);
        assertThat(all).anyMatch(each -> each.path("look").has("layered")
                && !each.path("look").path("layered").has("bodyType"));
        assertThat(all).anyMatch(each -> each.path("look").path("layered").has("bodyType"));
        assertThat(all).anyMatch(each -> each.path("look").has("sheet"));
        assertThat(all).anyMatch(each -> !each.path("variants").isEmpty());
    }

    @ParameterizedTest
    @MethodSource("looks")
    @DisplayName("every look the editor writes is read into a character without a refusal")
    void accepted(@NotNull final JsonNode appearance) {
        final ObjectNode character = JSON.createObjectNode();
        character.put("key", "mira");
        character.putArray("formerKeys");
        character.putObject("values").set("appearance", appearance);
        character.putArray("aspects");
        character.putObject("fields");
        assertThat(CharacterContent.CODEC.parse(JsonNodeOps.INSTANCE, character).error())
                .as("%s", appearance).isEmpty();
    }

    @Test
    @DisplayName("a look without a body reads to none and writes the field out, not empty")
    void noBodyRoundTrip() {
        final JsonNode stored = JSON.readTree("{\"layered\":{\"rig\":{\"rig\":{\"document\":\"" + RIG
                + "\"}},\"parts\":{},\"locked\":false,\"recolors\":{}}}");
        final Look look = DrawListCasesTest.look(stored);
        assertThat(look).isInstanceOfSatisfying(Look.Layered.class,
                layered -> assertThat(layered.body()).isEmpty());
        final JsonNode written = Look.CODEC.encodeStart(JsonNodeOps.INSTANCE, look).result().orElseThrow();
        assertThat(written.path("layered").has("bodyType")).isFalse();
        assertThat(written).isEqualTo(stored);
    }

    @Test
    @DisplayName("an empty body type is still refused: absent is the only way to name none")
    void emptyBodyRefused() {
        final JsonNode stored = JSON.readTree("{\"layered\":{\"rig\":{\"rig\":{\"document\":\"" + RIG
                + "\"}},\"bodyType\":\"\",\"parts\":{},\"locked\":false,\"recolors\":{}}}");
        assertThat(Look.CODEC.parse(JsonNodeOps.INSTANCE, stored).error()).isPresent();
    }

    @Test
    @DisplayName("a look built without a body keeps the empty string in memory and writes the field out")
    void builtWithoutBody() {
        final Look look = new Look.Layered(RigRef.of(RIG), "", Map.of(), false);
        assertThat(((Look.Layered) look).body()).isEmpty();
        final JsonNode written = Look.CODEC.encodeStart(JsonNodeOps.INSTANCE, look).result().orElseThrow();
        assertThat(written.path("layered").has("bodyType")).isFalse();
        assertThat(DrawListCasesTest.look(written)).isEqualTo(look);
    }

    @Test
    @DisplayName("a stored look with an invalid slot is refused with an error, not thrown")
    void invalidSlotRefused() {
        final JsonNode stored = JSON.readTree("{\"layered\":{\"rig\":{\"rig\":{\"document\":\"" + RIG
                + "\"}},\"parts\":{\"Not A Key\":{\"part\":{\"rig\":{\"document\":\"" + RIG
                + "\"},\"part\":\"01900000-0000-7000-8000-000000000001\"}}},\"locked\":false,\"recolors\":{}}}");
        assertThat(Look.CODEC.parse(JsonNodeOps.INSTANCE, stored).error()).isPresent();
    }

    @Test
    @DisplayName("a look without a body fits only parts made for every body")
    void noBodyFits() {
        final Look.Layered none = (Look.Layered) DrawListCasesTest.look(JSON.readTree("{\"layered\":{\"rig\":{\"rig\":"
                + "{\"document\":\"" + RIG + "\"}},\"parts\":{},\"locked\":false,\"recolors\":{}}}"));
        final Look.Layered slim = (Look.Layered) DrawListCasesTest.look(JSON.readTree("{\"layered\":{\"rig\":{\"rig\":"
                + "{\"document\":\"" + RIG + "\"}},\"bodyType\":\"slim\",\"parts\":{},\"locked\":false,"
                + "\"recolors\":{}}}"));
        final AssetRef sheet = new AssetRef(UUID.fromString("a0000000-0000-4000-8000-000000000001"),
                null);
        final Part everyBody = new Part("01900000-0000-7000-8000-000000000001", "base", "Base", sheet);
        final Part slimOnly = new Part("01900000-0000-7000-8000-000000000002", "base", "Slim base", sheet,
                List.of("slim"), List.of(), Optional.empty(), Optional.empty());
        assertThat(none.fits(everyBody)).isTrue();
        assertThat(none.fits(slimOnly)).isFalse();
        assertThat(slim.fits(slimOnly)).isTrue();
        assertThat(slim.fits(everyBody)).isTrue();
    }

    /**
     * Reads the shared corpus.
     *
     * @return the corpus
     */
    @NotNull
    private static JsonNode read() {
        try (InputStream input = Objects.requireNonNull(
                EditorLooksTest.class.getResourceAsStream("/appearance/editor-looks.json"), "corpus")) {
            return JSON.readTree(input);
        } catch (final IOException failure) {
            throw new IllegalStateException("The shared editor looks cannot be read", failure);
        }
    }
}
