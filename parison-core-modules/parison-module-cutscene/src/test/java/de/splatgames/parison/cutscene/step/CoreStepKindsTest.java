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

package de.splatgames.parison.cutscene.step;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.cutscene.api.core.CoreSteps;
import de.splatgames.parison.cutscene.api.step.StepKind;
import de.splatgames.parison.cutscene.api.step.StepType;
import java.io.IOException;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;

/**
 * Checks that every kind of step Parison names is also described, on the server and in the browser.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CoreStepKindsTest {

    private static final JsonMapper JSON = JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build();

    @Test
    @DisplayName("every type of the API has one kind, in three languages")
    void everyTypeHasAKind() throws IllegalAccessException {
        final List<StepType<?>> types = new ArrayList<>();
        for (final var field : CoreSteps.class.getFields()) {
            if (Modifier.isStatic(field.getModifiers()) && field.get(null) instanceof final StepType<?> type) {
                types.add(type);
            }
        }

        assertThat(types).hasSizeGreaterThanOrEqualTo(6);
        assertThat(CoreStepKinds.all()).extracting(StepKind::type)
                .containsExactlyInAnyOrderElementsOf(types.stream().map(StepType::payload).toList());
        assertThat(CoreStepKinds.all()).allSatisfy(kind -> {
            assertThat(kind.title().translations()).containsOnlyKeys("de", "ja");
            assertThat(kind.sentence().translations()).containsOnlyKeys("de", "ja");
        });
    }

    @Test
    @DisplayName("the browser has the same descriptions; if not, target/core-kinds.json is what it should have")
    void browserKnowsThem() throws IOException {
        final ArrayNode described = JSON.createArrayNode();
        CoreStepKinds.all().forEach(kind -> described.add(kind.describe()));
        final Path expected = Path.of("target", "core-kinds.json");
        Files.writeString(expected, JSON.writeValueAsString(described).replace("\r\n", "\n") + "\n");
        final Path stored = Path.of("src", "main", "web", "src", "scene", "core-kinds.json");

        final JsonNode browser = Files.exists(stored) ? JSON.readTree(Files.readString(stored)) : JSON.nullNode();

        assertThat(browser).as("copy %s to %s", expected, stored).isEqualTo(JSON.readTree(Files.readString(expected)));
    }
}
