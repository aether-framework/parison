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

package de.splatgames.parison.cutscene.settings;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.cutscene.CutsceneModule;
import de.splatgames.parison.cutscene.api.CutsceneApi;
import de.splatgames.parison.cutscene.api.export.ExportedScene;
import de.splatgames.parison.cutscene.api.export.SceneFormat;
import de.splatgames.parison.cutscene.api.export.SceneTarget;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.extension.Contributed;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.testing.ModuleTester;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * What the browser learns about the engines a project exports to, so that their picture size can be offered.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class EngineOffersTest {

    /**
     * The module as the browser reads its points.
     */
    @NotNull
    private static final ModuleDefinition DEFINITION = ModuleTester.of(CutsceneModule.class).definition();

    @Test
    @DisplayName("an engine that knows its picture is described with its name in every language and the size")
    void engineWithPicture() {
        final JsonNode described = describe(SceneTarget.of("acme", LocalizedText.of("Acme", Map.of("de", "Acme DE",
                "ja", "アクメ"))).picture(480, 270).build());
        assertThat(described.get("format").asString()).isEqualTo("acme");
        assertThat(described.get("title").get("en").asString()).isEqualTo("Acme");
        assertThat(described.get("title").get("de").asString()).isEqualTo("Acme DE");
        assertThat(described.get("title").get("ja").asString()).isEqualTo("アクメ");
        assertThat(described.get("picture").get("width").asInt()).isEqualTo(480);
        assertThat(described.get("picture").get("height").asInt()).isEqualTo(270);
    }

    @Test
    @DisplayName("an engine that does not say how large its picture is offers none")
    void engineWithoutPicture() {
        final JsonNode described = describe(SceneTarget.of("plain", LocalizedText.of("Plain")).build());
        assertThat(described.get("format").asString()).isEqualTo("plain");
        assertThat(described.has("picture")).isFalse();
    }

    /**
     * Describes a format of an add-on as the browser reads it.
     *
     * @param target what the format plays
     * @return its description
     */
    @NotNull
    private static JsonNode describe(@NotNull final SceneTarget target) {
        final SceneFormat format = new Engine(target);
        assertThat(DEFINITION.describes(CutsceneApi.FORMATS.id())).isTrue();
        return DEFINITION.describe(Contributed.of(CutsceneApi.FORMATS, ModuleId.of("acme.engine"), format))
                .orElseThrow();
    }

    /**
     * An engine that says what it shows and writes nothing.
     *
     * @param target what the engine shows
     */
    private record Engine(@NotNull SceneTarget target) implements SceneFormat {

        /**
         * Is never called: describing an engine writes no files.
         *
         * @param scene the scene, unused
         * @return never
         * @throws UnsupportedOperationException always
         */
        @NotNull
        @Override
        public FileSet write(@NotNull final ExportedScene scene) {
            throw new UnsupportedOperationException("not written in this test");
        }
    }
}
