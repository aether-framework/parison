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
package de.splatgames.parison.module.api.scope;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * One value of a scope that a project offers, such as the language {@code ja}, with the name people choose it by.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param id          the value as rules store it and resolvers report it, for example {@code ja}; not blank, at most
 *                    {@value #MAX_LENGTH} characters
 * @param displayName the name people see, for example {@code Japanese}; not blank
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ScopeValues
 */
public record ScopeValue(@NotNull String id, @NotNull String displayName) {

    /**
     * The most characters of a value's id.
     */
    public static final int MAX_LENGTH = 128;

    /**
     * Validates the components.
     *
     * @throws NullPointerException     if a component is {@code null}
     * @throws IllegalArgumentException if a component is blank or {@code id} is too long
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ScopeValue {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(displayName, "displayName");
        if (id.isBlank() || id.length() > MAX_LENGTH || displayName.isBlank()) {
            throw new IllegalArgumentException("A scope value has an id of 1 to " + MAX_LENGTH
                    + " characters and a display name, neither blank");
        }
    }
}
