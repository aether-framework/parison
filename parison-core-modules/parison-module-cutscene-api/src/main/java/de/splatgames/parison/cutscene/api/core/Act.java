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

package de.splatgames.parison.cutscene.api.core;

import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * What {@link CoreSteps#ACT} stores: who does something where they stand, such as waving.
 *
 * @param who    the id of the cast member
 * @param action the key of the animation in the character's rig, such as {@code "wave"}
 * @param times  how often; empty for once
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Act(@NotNull String who, @NotNull String action, @NotNull Optional<Integer> times) {

    /**
     * Checks the components.
     *
     * @throws NullPointerException     if a component is {@code null}
     * @throws IllegalArgumentException if a number is out of its range
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Act {
        Objects.requireNonNull(who, "who");
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(times, "times");
        if (times.isPresent() && times.get() < 1) {
            throw new IllegalArgumentException("An action is done once or more, not " + times.get() + " times");
        }
    }
}
