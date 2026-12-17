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

package de.splatgames.parison.npc.check;

import de.splatgames.parison.npc.api.schedule.day.Assumptions;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * One day the schedule checks simulate: a game day and what is assumed to differ from the world's start values.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param day         the game day
 * @param assumptions the assumed flags, variables and inputs
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record CheckDay(long day, @NotNull Assumptions assumptions) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if {@code assumptions} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public CheckDay {
        Objects.requireNonNull(assumptions, "assumptions");
    }
}
