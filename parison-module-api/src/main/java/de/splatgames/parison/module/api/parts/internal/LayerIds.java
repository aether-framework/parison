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

package de.splatgames.parison.module.api.parts.internal;

import de.splatgames.parison.module.api.parts.grid.Grid;
import java.util.Objects;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Checks the layer ids that grids and object sets take, by the rule of {@link Grid#isLayerId(String)}.
 *
 * <p>The class is thread-safe. It is internal to Parison and not for modules; a module tests a layer id with
 * {@link Grid#isLayerId(String)}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class LayerIds {

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private LayerIds() {
    }

    /**
     * Checks a layer id.
     *
     * @param layer the layer id
     * @throws NullPointerException     if {@code layer} is {@code null}
     * @throws IllegalArgumentException if it is invalid
     */
    public static void require(@NotNull final String layer) {
        Objects.requireNonNull(layer, "layer");
        if (!Grid.isLayerId(layer)) {
            throw new IllegalArgumentException("\"" + layer + "\" is no layer id: 1 to " + Grid.MAX_LAYER_LENGTH
                    + " letters, digits, dots, underscores, colons and hyphens");
        }
    }
}
