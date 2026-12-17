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

package de.splatgames.parison.npc.api.schedule;

import de.splatgames.parison.npc.api.internal.Checks;
import de.splatgames.parison.world.api.condition.Condition;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * One way a character spends a day, such as "a weekday" or "rain", and when it applies.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param id   the plan's stable id, which {@link de.splatgames.parison.npc.api.reference.PlanRef}s hold
 * @param name the name people read; not blank
 * @param when when the plan applies
 * @param body what the plan does
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Plan(@NotNull String id, @NotNull String name, @NotNull Condition when, @NotNull PlanBody body) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException     if a component is {@code null}
     * @throws IllegalArgumentException if the id is not a stable id or the name is blank
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Plan {
        Checks.stableId(id, "A plan");
        Checks.name(name, "A plan");
        Objects.requireNonNull(when, "when");
        Objects.requireNonNull(body, "body");
    }
}
