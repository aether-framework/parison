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

package de.splatgames.parison.examples.maps.api;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * A spawn point of a map, as the example map editor passes it to contributions: only what they need.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param id   the stable id of the spawn point
 * @param kind the label of its kind, for example {@code NPC}
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Spawn(@NotNull String id, @NotNull String kind) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Spawn {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(kind, "kind");
    }
}
