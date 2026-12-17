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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.cutscene.api.core.CoreSteps;
import de.splatgames.parison.cutscene.api.scene.Scene;
import de.splatgames.parison.cutscene.api.scene.SceneStep;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import org.junit.jupiter.api.Test;
import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads the list of scenes that the server accepts and refuses for the form of their ids. The browser's check reads
 * the same file ({@code scene-ids.json}), so the two cannot drift apart: a scene the browser calls fine but the server
 * refuses would stay unsaved, and the other way round the person would be stopped for nothing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SceneIdCasesTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * Lists the cases.
     *
     * @return each case with its name, its scene and whether the server accepts it
     * @throws IOException if the file cannot be read
     */
    @NotNull
    static Stream<JsonNode> cases() throws IOException {
        try (InputStream stream = Objects.requireNonNull(
                SceneIdCasesTest.class.getResourceAsStream("/scene-ids.json"))) {
            return JSON.readTree(stream).valueStream().toList().stream();
        }
    }

    @ParameterizedTest(name = "case {index}")
    @MethodSource("cases")
    @DisplayName("the codec accepts exactly the scenes the list says")
    void codecAgrees(@NotNull final JsonNode each) {
        final var result = Scene.CODEC.parse(JsonNodeOps.INSTANCE, each.get("scene"));

        assertThat(result.result().isPresent()).as(each.get("name").stringValue())
                .isEqualTo(each.get("accepted").asBoolean());
    }

    @Test
    @DisplayName("a raw payload with a bad answer id is refused when it is set, so no scene is stored that cannot open")
    void builderRefuses() {
        final ContributedPayload raw = new ContributedPayload(CoreSteps.CHOICE.payload(),
                CoreSteps.CHOICE.version(), JSON.readTree("{\"answers\":[{\"id\":\"Bad Id\"}]}"));
        final ContributedPayload kept = new ContributedPayload(CoreSteps.CHOICE.payload(),
                CoreSteps.CHOICE.version(), JSON.readTree("{\"answers\":[{\"text\":\"no id\"}]}"));

        assertThatThrownBy(() -> SceneStep.builder("a", raw)).isInstanceOf(IllegalArgumentException.class);
        assertThat(SceneStep.builder("a", kept).build().payload()).contains(kept);
    }
}
