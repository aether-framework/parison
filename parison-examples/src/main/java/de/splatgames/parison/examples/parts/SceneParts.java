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

import de.splatgames.parison.module.api.parts.PartKind;
import de.splatgames.parison.module.api.parts.grid.Grid;
import de.splatgames.parison.module.api.parts.grid.GridChunk;
import de.splatgames.parison.module.api.parts.object.ObjectBucket;
import de.splatgames.parison.module.api.parts.object.ObjectSet;
import org.jetbrains.annotations.NotNull;

/**
 * The part kinds of the example scene: a grid kind for its tile layers and an object kind for its markers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SceneParts {

    /**
     * The chunks of the scene's tile layers.
     */
    @NotNull
    public static final PartKind<GridChunk> TILES = Grid.kind("tiles");

    /**
     * The buckets of the scene's markers.
     */
    @NotNull
    public static final PartKind<ObjectBucket<Pin>> PINS = ObjectSet.kind("pins", Pin.class);

    /**
     * Prevents instantiation; the class only holds constants.
     */
    private SceneParts() {
    }
}
