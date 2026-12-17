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


package de.splatgames.parison.npc.inherit;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * Where a chain of archetypes stops before its end: at an archetype it reaches a second time, or at one that does not
 * exist (deleted, in the trash, or not an archetype).
 *
 * <p>Everything the chain held before the break is still inherited; nothing after it is.
 *
 * @param kind      why the chain stops
 * @param archetype the id of the archetype named at the break: the one reached again, or the missing one
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Break(@NotNull Kind kind, @NotNull String archetype) {

    /**
     * Validates the components.
     *
     * @param kind      why the chain stops
     * @param archetype the id of the archetype named at the break
     * @throws NullPointerException if an argument is {@code null}
     */
    public Break {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(archetype, "archetype");
    }

    /**
     * Why a chain of archetypes stops.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Kind {

        /**
         * The chain reaches an archetype it passed already: archetypes inherit from each other in a loop, which two
         * saves at the same time can make.
         */
        CYCLE,

        /**
         * The chain names an archetype that does not exist or is in the trash.
         */
        MISSING
    }
}
