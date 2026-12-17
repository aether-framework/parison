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

package de.splatgames.parison.cutscene.document;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.cutscene.api.scene.Scene;
import de.splatgames.parison.cutscene.api.scene.SceneStep;
import de.splatgames.parison.cutscene.step.KnownSteps;
import de.splatgames.parison.cutscene.text.SceneTexts;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.reference.FoundReference;
import de.splatgames.parison.module.api.reference.References;
import de.splatgames.parison.translation.api.owned.OwnedSlot;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads three stored scenes and writes them again: a greeting, a festival and a memory. The files are the stored form
 * of version 1 and never change, so a test that fails here means that a later version needs a migration.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SceneGoldenTest {

    private static final String DOCUMENT = "0193b0a0-0000-7000-8000-000000000";

    private static final String STEP = "step." + DOCUMENT + "a0";

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final KnownSteps KINDS = KnownSteps.of(Extensions.none());

    @ParameterizedTest
    @ValueSource(strings = {"greeting", "festival", "flashback"})
    @DisplayName("a stored scene is written again exactly as it was, and every step Parison brings is understood")
    void survives(@NotNull final String name) throws IOException {
        final JsonNode stored = golden(name);
        final Scene scene = read(stored);

        assertThat(JSON.writeValueAsString(Scene.CODEC.encodeStart(JsonNodeOps.INSTANCE, scene).result()
                .orElseThrow())).isEqualTo(JSON.writeValueAsString(stored));
        assertThat(scene.unreadFields()).isEmpty();
        assertThat(scene.unknownFields()).isEmpty();
        assertThat(scene.cast()).allSatisfy(member -> {
            assertThat(member.participant()).isPresent();
            assertThat(member.unreadFields()).isEmpty();
            assertThat(member.unknownFields()).isEmpty();
        });
        assertThat(scene.steps()).allSatisfy(step -> {
            assertThat(step.unreadFields()).isEmpty();
            assertThat(step.unknownFields()).isEmpty();
            assertThat(KINDS.reading(step.payload().orElseThrow()).isPresent())
                    .isEqualTo(step.payload().orElseThrow().type().id().startsWith("core.cutscene:"));
        });
    }

    @Test
    @DisplayName("the greeting owns one line, which names its speaker")
    void greeting() throws IOException {
        final List<OwnedSlot> slots = SceneTexts.of(read(golden("greeting")), Extensions.none()).slots();

        assertThat(slots).singleElement().satisfies(slot -> {
            assertThat(slot.name()).isEqualTo(STEP + "1.text");
            assertThat(slot.speaker()).hasValueSatisfying(speaker ->
                    assertThat(speaker.speaker().id()).isEqualTo(DOCUMENT + "103"));
        });
    }

    @Test
    @DisplayName("the festival uses its people, map, place, sound and flag, and owns its lines and answers")
    void festival() throws IOException {
        final JsonNode stored = golden("festival");

        assertThat(references(stored)).containsOnly(DOCUMENT + "100", DOCUMENT + "100#" + DOCUMENT + "108",
                DOCUMENT + "102", DOCUMENT + "102#" + DOCUMENT + "10a", DOCUMENT + "103", DOCUMENT + "104",
                DOCUMENT + "107", DOCUMENT + "10d", DOCUMENT + "10d#" + DOCUMENT + "0e1");
        assertThat(SceneTexts.of(read(stored), Extensions.none()).slots()).extracting(OwnedSlot::name)
                .containsExactly(STEP + "4.text", STEP + "5.answer." + DOCUMENT + "a51",
                        STEP + "5.answer." + DOCUMENT + "a52", STEP + "7.text", STEP + "8.text");
        assertThat(SceneTexts.of(read(stored), Extensions.none()).mayHold(STEP + "9.title"))
                .as("a text of a step that only its own module understands").isTrue();
    }

    @Test
    @DisplayName("the memory uses the scene before it, both maps and both flags, and its steps are inside it")
    void flashback() throws IOException {
        final JsonNode stored = golden("flashback");
        final Scene scene = read(stored);

        assertThat(references(stored)).contains(DOCUMENT + "100", DOCUMENT + "101", DOCUMENT + "105",
                DOCUMENT + "106", DOCUMENT + "101#" + DOCUMENT + "109", DOCUMENT + "102#" + DOCUMENT + "10b",
                DOCUMENT + "102#" + DOCUMENT + "10c");
        assertThat(scene.steps()).filteredOn(step -> step.inside().isPresent()).extracting(SceneStep::id)
                .containsExactly(DOCUMENT + "a02", DOCUMENT + "a03", DOCUMENT + "a04");
        assertThat(scene.isSkippable()).isFalse();
    }

    @NotNull
    private static List<String> references(@NotNull final JsonNode stored) {
        final List<FoundReference> found = new ArrayList<>(References.find(Scene.CODEC, stored).result()
                .orElseThrow());
        for (final SceneStep step : read(stored).steps()) {
            final ContributedPayload payload = step.payload().orElseThrow();
            KINDS.reading(payload).ifPresent(kind -> found.addAll(References.find(kind.stepType().codec(),
                    payload.data()).result().orElseThrow()));
        }
        return found.stream().map(FoundReference::target).toList();
    }

    @NotNull
    private static Scene read(@NotNull final JsonNode stored) {
        final var result = Scene.CODEC.parse(JsonNodeOps.INSTANCE, stored);
        assertThat(result.error()).isEmpty();
        return result.result().orElseThrow();
    }

    @NotNull
    private static JsonNode golden(@NotNull final String name) throws IOException {
        try (InputStream stream = Objects.requireNonNull(
                SceneGoldenTest.class.getResourceAsStream("/golden/" + name + "-v1.json"))) {
            return JSON.readTree(stream);
        }
    }
}
