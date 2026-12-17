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
 * A checked scope declaration, as the server reads it from a module's definition.
 *
 * <p>Instances are immutable and thread-safe as far as the function is.
 *
 * @param ref    the scope
 * @param title  the name people see
 * @param values lists the values a project offers
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ScopeSpec
 */
public record ScopeDefinition(@NotNull ScopeRef ref, @NotNull String title, @NotNull ScopeValues values) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ScopeDefinition {
        Objects.requireNonNull(ref, "ref");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(values, "values");
    }
}
