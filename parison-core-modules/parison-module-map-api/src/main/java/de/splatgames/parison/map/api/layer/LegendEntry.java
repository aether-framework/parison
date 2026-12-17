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

package de.splatgames.parison.map.api.layer;

import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * What one value of a data layer means, such as {@code 1} for "solid".
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param value the cell value, at least 1; 0 is always "nothing"
 * @param name  the name people read
 * @param color the color the value is shown in, as {@code #RRGGBB} or {@code #AARRGGBB}, if one is chosen
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DataLayerSpec
 */
public record LegendEntry(int value, @NotNull String name, @NotNull Optional<String> color) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     * @throws IllegalArgumentException if the value is below 1 or above 65,535
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LegendEntry {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(color, "color");
        if (value < 1 || value > 0xFFFF) {
            throw new IllegalArgumentException("A legend value lies from 1 to 65535, not " + value);
        }
    }
}
