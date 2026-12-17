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

package de.splatgames.parison.examples.release;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.examples.dialogue.DialogueModule;
import de.splatgames.parison.examples.tilemap.TileMap;
import de.splatgames.parison.examples.tilemap.TilemapData;
import de.splatgames.parison.examples.tilemap.TilemapModule;
import de.splatgames.parison.examples.tilemap.Tileset;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.activity.ActivityDefinition;
import de.splatgames.parison.module.api.media.Illustration;
import de.splatgames.parison.module.api.media.IllustrationDefinition;
import de.splatgames.parison.module.api.media.SceneStep;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Runs the examples for illustrations, scenes and activities done in the source language.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class IllustrationExamplesTest {

    @Test
    @DisplayName("the map editor's illustrations pass the file check, the cover among them")
    void checksTheFiles() {
        final Map<String, Illustration> illustrations = IllustrationExamples.testIllustrations();

        assertThat(illustrations).containsOnlyKeys("place-objects", "letter-signs", "tilemap");
        assertThat(illustrations.get("place-objects").layers()).containsExactly("spawn-tile", "spawn-point");
        assertThat(ModuleDefinition.of(new TilemapModule()).coverIllustration()).contains("tilemap");
    }

    @Test
    @DisplayName("the placing scene hides the spawn point at its start and stands still after it appears")
    void declaresAScene() {
        final IllustrationDefinition scene = ModuleDefinition.of(new TilemapModule()).illustration("place-objects")
                .orElseThrow();

        assertThat(scene.steps()).extracting(SceneStep::kind).containsExactly(SceneStep.Kind.POINT_TO,
                SceneStep.Kind.CLICK, SceneStep.Kind.LAYER_IN, SceneStep.Kind.STILL, SceneStep.Kind.HOLD);
        assertThat(scene.hiddenAtStart()).containsExactly("spawn-point");
        assertThat(scene.stillAfter()).isEqualTo(3);
        assertThat(scene.millis()).isEqualTo(600 + 300 + 400 + 1500);
    }

    @Test
    @DisplayName("an activity names its illustration, and writing dialogue is done in the source language")
    void illustratesActivities() {
        final ModuleDefinition painting = ModuleDefinition.of(new Painting());
        final ActivityDefinition paint = painting.activity("paint-maps").orElseThrow();
        final ActivityDefinition write = ModuleDefinition.of(new DialogueModule()).activity("write-dialogue")
                .orElseThrow();

        assertThat(paint.illustration()).contains("paint-maps");
        assertThat(write.inSourceLanguage()).isTrue();
        assertThat(write.perLanguage()).isFalse();
    }

    @Test
    @DisplayName("the cast scene links a line to its speaker and swaps the open speaker for the set one")
    void declaresTheCastScene() {
        final IllustrationDefinition scene = ModuleDefinition.of(new Painting()).illustration("keep-cast")
                .orElseThrow();

        assertThat(scene.hiddenAtStart()).containsExactly("link", "speaker-set");
        assertThat(scene.layers()).containsExactly("speaker", "link", "speaker-open", "speaker-set");
    }

    /**
     * A map editor that paints only, with a scene for its activity.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Painting implements ParisonModule {

        /**
         * Creates the module.
         */
        public Painting() {
        }

        /**
         * Declares the module.
         *
         * @param module the specification
         */
        @Override
        public void define(@NotNull final ModuleSpec module) {
            module.id(TilemapModule.ID).version("1.0.0").requiresHost("^0.1").displayName("Painting");
            module.document(TilemapModule.MAP).data(TilemapData.CURRENT, new TilemapData()).initial(TileMap::empty);
            module.document(TilemapModule.TILESET).data(TilemapData.CURRENT, new TilemapData())
                    .initial(Tileset::empty);
            IllustrationExamples.illustrateActivity(module);
            IllustrationExamples.declareScene(module);
        }
    }
}
