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

package de.splatgames.parison.cutscene.api.scene;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import de.splatgames.parison.module.api.data.JsonNodeOps;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Checks that the settings of the scenes keep what they cannot read.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SceneSettingsTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @ParameterizedTest
    @ValueSource(strings = {
            "{}",
            "{\"picture\":{\"width\":480,\"height\":270}}",
            "{\"picture\":{\"width\":480,\"height\":270,\"zoom\":2},\"later\":[1]}",
            "{\"picture\":{\"width\":0,\"height\":270}}",
            "{\"picture\":\"large\",\"player\":7}"
    })
    @DisplayName("settings are written as they were stored, readable or not")
    void survives(@NotNull final String stored) {
        assertThat(write(read(stored))).isEqualTo(JSON.readTree(stored));
    }

    @Test
    @DisplayName("a size that makes no picture is none, and the rest is still read")
    void readsWhatItCan() {
        assertThat(read("{\"picture\":{\"width\":480,\"height\":270}}").picture())
                .contains(new SceneSettings.Picture(480, 270));
        assertThat(read("{\"picture\":{\"width\":0,\"height\":270}}").picture()).isEmpty();
        assertThatIllegalArgumentException().isThrownBy(() -> new SceneSettings.Picture(1, 0));
    }

    @Test
    @DisplayName("a new size replaces one that could not be read and keeps the other fields")
    void replaces() {
        final SceneSettings settings = read("{\"picture\":\"large\",\"later\":1}");

        assertThat(write(settings.withPicture(new SceneSettings.Picture(320, 180)))).isEqualTo(
                JSON.readTree("{\"picture\":{\"width\":320,\"height\":180},\"later\":1}"));
        assertThat(write(settings.withPicture(null))).isEqualTo(JSON.readTree("{\"later\":1}"));
    }

    @NotNull
    private static SceneSettings read(@NotNull final String stored) {
        return SceneSettings.CODEC.parse(JsonNodeOps.INSTANCE, JSON.readTree(stored)).result().orElseThrow();
    }

    @NotNull
    private static JsonNode write(@NotNull final SceneSettings settings) {
        return SceneSettings.CODEC.encodeStart(JsonNodeOps.INSTANCE, settings).result().orElseThrow();
    }
}
