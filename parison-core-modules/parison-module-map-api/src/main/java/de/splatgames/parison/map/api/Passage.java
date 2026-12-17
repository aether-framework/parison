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

package de.splatgames.parison.map.api;

import de.splatgames.parison.map.api.extension.PassageKind;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * A way from one place to another as {@link Maps#passages(String)} answers it: through a door, a warp or another object
 * of a {@linkplain PassageKind passage kind}, often onto another map.
 *
 * <p>A walker that reaches the entrance's cell may continue at the exit's cell. The entrance always lies on the map
 * asked about; the exit lies where the passage object's target property points. A passage of a two-way kind is
 * answered in both directions: from the object to its target, and, on the target's map, back from the target to the
 * object, with {@link #back()} set. A cross-map route search joins maps by these edges.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param kind     the id of the passage object's kind, {@code <module id>:<name>} as {@link PassageKind#objectKind()}
 *                 names it
 * @param entrance where the walker steps in, on the map asked about
 * @param exit     where the walker comes out
 * @param twoWay   {@code true} if the kind's way leads back as well
 * @param back     {@code true} if this is the way back of a two-way passage: the entrance is the passage's target and
 *                 the exit the passage object
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Maps#passages(String, VariantValues)
 */
public record Passage(@NotNull String kind,
                      @NotNull Location entrance,
                      @NotNull Location exit,
                      boolean twoWay,
                      boolean back) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException     if a component is {@code null}
     * @throws IllegalArgumentException if the way back is given for a one-way passage
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Passage {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(entrance, "entrance");
        Objects.requireNonNull(exit, "exit");
        if (back && !twoWay) {
            throw new IllegalArgumentException("Only a two-way passage has a way back");
        }
    }
}
