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

package de.splatgames.parison.examples.definition;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.examples.tilemap.TileMap;
import de.splatgames.parison.examples.tilemap.TilemapData;
import de.splatgames.parison.examples.tilemap.TilemapModule;
import de.splatgames.parison.examples.tilemap.Tileset;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.release.ReleaseEntry;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Runs the examples for live demos named by an activity and by a highlight.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DemoExamplesTest {

    @Test
    @DisplayName("the activity and the highlight name their demos beside the illustration")
    void namesDemos() {
        final ModuleDefinition definition = ModuleDefinition.of(new Painting());
        final ReleaseEntry fill = definition.releases().getFirst().highlights().getFirst();

        assertThat(definition.activity("paint-maps").orElseThrow().demo()).contains("paint-a-tile");
        assertThat(fill.demo()).contains("fill-area");
        assertThat(fill.illustration()).contains("paint-maps");
    }

    /**
     * A map editor whose painting and its newest highlight have live demos.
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
            module.id(TilemapModule.ID).version("1.1.0").requiresHost("^0.1").displayName("Painting");
            module.document(TilemapModule.MAP).data(TilemapData.CURRENT, new TilemapData()).initial(TileMap::empty);
            module.document(TilemapModule.TILESET).data(TilemapData.CURRENT, new TilemapData())
                    .initial(Tileset::empty);
            DemoExamples.demoActivity(module);
            DemoExamples.demoHighlight(module);
        }
    }
}
