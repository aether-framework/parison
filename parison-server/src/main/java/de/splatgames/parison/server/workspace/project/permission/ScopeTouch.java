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

package de.splatgames.parison.server.workspace.project.permission;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The scope values one change touches, as the module's scope resolver reported them.
 *
 * <p>A change to the Japanese text of a string touches the value {@code ja} of the translation module's scope
 * {@code language}. A change that touches no scope has an empty map and no whole scope; scope rules then do not hold
 * it back. A change that touches a scope as a whole, such as removing a string with all its languages, names the scope
 * in {@code whole}: it is allowed only to an actor through a way with no rule on that scope at all, since even a rule
 * listing every value known today would not cover the values the change takes along.
 *
 * @param moduleId the module whose scopes are meant
 * @param values   the touched values by scope id; a scope in {@code whole} is left out
 * @param whole    the ids of the scopes touched as a whole
 * @author Erik Pförtner
 * @since 0.1.0
 * @see EffectiveAccess#mayTouch(DocumentPlace, ScopeTouch)
 */
public record ScopeTouch(@NotNull String moduleId,
                         @NotNull @Unmodifiable Map<String, Set<String>> values,
                         @NotNull @Unmodifiable Set<String> whole) {

    /**
     * Validates the components and copies the values; a scope touched as a whole is dropped from the values.
     *
     * @throws NullPointerException if a component, a key, a value or a whole scope is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ScopeTouch {
        Objects.requireNonNull(moduleId, "moduleId");
        Objects.requireNonNull(values, "values");
        whole = Set.copyOf(Objects.requireNonNull(whole, "whole"));
        final Map<String, Set<String>> copy = new LinkedHashMap<>();
        for (final Map.Entry<String, Set<String>> entry : values.entrySet()) {
            final String scope = Objects.requireNonNull(entry.getKey(), "scope");
            if (!whole.contains(scope)) {
                copy.put(scope, Set.copyOf(entry.getValue()));
            }
        }
        values = Map.copyOf(copy);
    }

    /**
     * Creates a touch of some values and no whole scope.
     *
     * @param moduleId the module whose scopes are meant
     * @param values   the touched values by scope id
     * @throws NullPointerException if an argument, a key or a value is {@code null}
     */
    public ScopeTouch(@NotNull final String moduleId, @NotNull final Map<String, Set<String>> values) {
        this(moduleId, values, Set.of());
    }

    /**
     * Returns a touch of no scope.
     *
     * @param moduleId the module
     * @return the touch
     * @throws NullPointerException if {@code moduleId} is {@code null}
     */
    @NotNull
    public static ScopeTouch none(@NotNull final String moduleId) {
        return new ScopeTouch(moduleId, Map.of());
    }

    /**
     * Tells whether the touch names no value and no whole scope.
     *
     * @return {@code true} if scope rules never hold it back
     */
    public boolean isEmpty() {
        return this.whole.isEmpty() && this.values.values().stream().allMatch(Set::isEmpty);
    }
}
