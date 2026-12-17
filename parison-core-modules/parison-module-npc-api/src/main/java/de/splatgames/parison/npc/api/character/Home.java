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

package de.splatgames.parison.npc.api.character;

import de.splatgames.parison.map.api.LocationRef;
import de.splatgames.parison.npc.api.internal.Checks;
import de.splatgames.parison.world.api.condition.Condition;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * A place a character lives at when a condition holds; of a character's homes, the first whose condition holds
 * applies.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param id   the home's stable id
 * @param when when the home applies
 * @param at   the location on a map
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Home(@NotNull String id, @NotNull Condition when, @NotNull LocationRef at) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException     if a component is {@code null}
     * @throws IllegalArgumentException if the id is not a stable id
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Home {
        Checks.stableId(id, "A home");
        Objects.requireNonNull(when, "when");
        Objects.requireNonNull(at, "at");
    }
}
