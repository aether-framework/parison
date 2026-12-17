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

package de.splatgames.parison.examples.parts;

import de.splatgames.parison.module.api.parts.PartedContent;
import de.splatgames.parison.module.api.parts.grid.Grid;
import de.splatgames.parison.module.api.parts.object.ObjectSet;
import org.jetbrains.annotations.NotNull;

/**
 * The example scene, a document stored in parts: a head, one tile layer as a grid and one layer of markers as an
 * object set.
 *
 * @param head   the head
 * @param ground the tile layer {@code ground}
 * @param pins   the markers of the layer {@code markers}
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Scene(@NotNull SceneHead head, @NotNull Grid ground, @NotNull ObjectSet<Pin> pins) {

    /**
     * Splits a scene into its head, one part per chunk of the tile layer and one per bucket of markers.
     *
     * @param scene the scene
     * @return the head and the parts
     */
    @NotNull
    public static PartedContent<SceneHead> split(@NotNull final Scene scene) {
        final PartedContent.Builder<SceneHead> content = PartedContent.builder(scene.head());
        scene.ground().toParts(content, SceneParts.TILES, "ground");
        scene.pins().toParts(content, SceneParts.PINS, "markers");
        return content.build();
    }

    /**
     * Assembles a scene from its head and parts.
     *
     * @param content the head and the parts
     * @return the scene
     */
    @NotNull
    public static Scene assemble(@NotNull final PartedContent<SceneHead> content) {
        return new Scene(content.head(), Grid.fromParts(content, SceneParts.TILES, "ground"),
                ObjectSet.fromParts(content, SceneParts.PINS, "markers"));
    }
}
