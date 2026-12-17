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

package de.splatgames.parison.world.api.declaration;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * A variable of the game, declared once for the project: a number or text the game changes as the story goes on, such
 * as "days since the storm".
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param id          the variable's stable id, which references hold
 * @param key         the key the game reads, valid by {@link DeclarationKeys#isValidKey(String)}
 * @param type        the type of its values
 * @param description what the variable means, for the people who use it; may be empty
 * @param start       the variable's value when a game starts, of {@code type}
 * @author Erik Pförtner
 * @since 0.1.0
 * @see VariableRef
 */
public record VariableDeclaration(@NotNull String id,
                                  @NotNull String key,
                                  @NotNull VariableType type,
                                  @NotNull String description,
                                  @NotNull VariableValue start) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException     if a component is {@code null}
     * @throws IllegalArgumentException if the id or the key is not valid, or the start value is of another type
     */
    @SuppressWarnings("RequireJavadocComplete")
    public VariableDeclaration {
        DeclarationKeys.require(id, key, "variable");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(description, "description");
        Objects.requireNonNull(start, "start");
        if (start.type() != type) {
            throw new IllegalArgumentException("The start value of the variable " + key + " is of the type "
                    + start.type() + ", not " + type);
        }
    }
}
