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
package de.splatgames.parison.translation.api.agent;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.data.RecordCodecs;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests that the agent records of translation still accept calls and results made before strings named their speaker
 * by a document.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SpeakerRefCompatibilityTest {

    /**
     * Reads a JSON text.
     *
     * @param json the text
     * @return the tree
     */
    @NotNull
    private static JsonNode json(@NotNull final String json) {
        return JsonMapper.builder().build().readTree(json);
    }

    @Test
    @DisplayName("a strings_add call without speakerRef is read as before, with no speaker document")
    void oldAddCallIsAccepted() {
        final JsonNode call = json("""
                {"table":"t1","strings":[{"key":"dialog.fire","source":"Fire!","speaker":"Mira",
                "translations":{"de":"Feuer!"}}]}""");

        final AddStrings read = RecordCodecs.derive(AddStrings.class).parse(JsonNodeOps.INSTANCE, call)
                .result().orElseThrow();

        assertThat(read).isEqualTo(new AddStrings("t1", List.of(new AddStrings.NewString("dialog.fire", "Fire!",
                Optional.empty(), Optional.of("Mira"), Optional.empty(), Map.of("de", "Feuer!")))));
        assertThat(read.strings().getFirst().speakerRef()).isEmpty();
    }

    @Test
    @DisplayName("a strings_add call with speakerRef keeps it beside the typed speaker, and writes it back")
    void newAddCallRoundTrips() {
        final AddStrings call = new AddStrings("t1", List.of(new AddStrings.NewString("dialog.fire", "Fire!",
                Optional.empty(), Optional.of("Mira"), Optional.of("char-mira"), Optional.empty(), Map.of())));

        final JsonNode encoded = RecordCodecs.derive(AddStrings.class).encodeStart(JsonNodeOps.INSTANCE, call)
                .result().orElseThrow();

        assertThat(encoded.get("strings").get(0).get("speaker").asString()).isEqualTo("Mira");
        assertThat(encoded.get("strings").get(0).get("speakerRef").asString()).isEqualTo("char-mira");
        assertThat(RecordCodecs.derive(AddStrings.class).parse(JsonNodeOps.INSTANCE, encoded).result())
                .contains(call);
    }

    @Test
    @DisplayName("a found string made the old way has no speaker document and leaves the field out")
    void oldFoundStringLeavesTheFieldOut() {
        final FoundStrings.FoundString old = new FoundStrings.FoundString("t1", "e1", "dialog.fire",
                Optional.of("Fire!"), Optional.empty(), Optional.of("Mira"), Optional.empty(), List.of());

        final JsonNode encoded = RecordCodecs.derive(FoundStrings.FoundString.class)
                .encodeStart(JsonNodeOps.INSTANCE, old).result().orElseThrow();

        assertThat(old.speakerRef()).isEmpty();
        assertThat(encoded.has("speakerRef")).isFalse();
        assertThat(encoded.get("speaker").asString()).isEqualTo("Mira");
    }
}
