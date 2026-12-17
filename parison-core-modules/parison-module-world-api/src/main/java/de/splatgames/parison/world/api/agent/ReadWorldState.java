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


package de.splatgames.parison.world.api.agent;

import de.splatgames.parison.module.api.tool.ToolField;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * What {@link WorldAgents#STATE_READ} reads: the game day whose starting situation to describe.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param day the game day, counted from 0; absent for day 0
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ReadWorldState(
        @ToolField(value = "The game day whose start to describe, counted from 0; absent for day 0", min = 0)
        @NotNull Optional<Long> day) {

    /**
     * Validates the component.
     *
     * @throws NullPointerException     if the day is {@code null}
     * @throws IllegalArgumentException if the day is negative
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ReadWorldState {
        if (Objects.requireNonNull(day, "day").filter(value -> value < 0).isPresent()) {
            throw new IllegalArgumentException("day must not be negative: " + day.get());
        }
    }
}
