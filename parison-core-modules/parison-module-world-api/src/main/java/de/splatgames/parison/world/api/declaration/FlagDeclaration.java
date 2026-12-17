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
 * A flag of the game, declared once for the project: a yes or no the game sets as the story goes on, such as "met the
 * mayor".
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param id          the flag's stable id, which references hold
 * @param key         the key the game reads, valid by {@link DeclarationKeys#isValidKey(String)}
 * @param description what the flag means, for the people who use it; may be empty
 * @param start       the flag's value when a game starts
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FlagRef
 */
public record FlagDeclaration(@NotNull String id, @NotNull String key, @NotNull String description, boolean start) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException     if a component is {@code null}
     * @throws IllegalArgumentException if the id or the key is not valid
     */
    @SuppressWarnings("RequireJavadocComplete")
    public FlagDeclaration {
        DeclarationKeys.require(id, key, "flag");
        Objects.requireNonNull(description, "description");
    }
}
