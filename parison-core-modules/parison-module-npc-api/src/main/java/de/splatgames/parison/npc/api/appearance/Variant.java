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

package de.splatgames.parison.npc.api.appearance;

import de.splatgames.parison.npc.api.internal.Checks;
import de.splatgames.parison.world.api.condition.Condition;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * Another look a character takes on when a condition holds, such as a coat in winter.
 *
 * <p>Of the variants whose condition holds, those with the highest precedence apply; among them the game picks one by
 * weight.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param id         the variant's stable id
 * @param name       the name people read; not blank
 * @param when       when the variant applies
 * @param precedence the variant's rank against others that apply at the same time; higher wins
 * @param weight     the variant's share among equal ranks, at least 1
 * @param look       the look
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Variant(@NotNull String id,
                      @NotNull String name,
                      @NotNull Condition when,
                      int precedence,
                      int weight,
                      @NotNull Look look) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException     if a component is {@code null}
     * @throws IllegalArgumentException if the id is not a stable id, the name is blank or the weight is below 1
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Variant {
        Checks.stableId(id, "A variant");
        Checks.name(name, "A variant");
        Objects.requireNonNull(when, "when");
        Objects.requireNonNull(look, "look");
        if (weight < 1) {
            throw new IllegalArgumentException("A variant's weight is at least 1, not " + weight);
        }
    }
}
