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

package de.splatgames.parison.world.api.condition;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * A fault in a condition found without a situation: a term no active module provides, a broken parameter, a flag
 * that is not declared.
 *
 * <p>A module's check turns issues into problems on the document that holds the condition. Instances are immutable
 * and thread-safe.
 *
 * @param path    where in the condition, such as {@code all[1].not}; empty for the condition itself
 * @param message what is wrong, in English
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ConditionIssue(@NotNull String path, @NotNull String message) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException     if a component is {@code null}
     * @throws IllegalArgumentException if {@code message} is blank
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ConditionIssue {
        Objects.requireNonNull(path, "path");
        if (Objects.requireNonNull(message, "message").isBlank()) {
            throw new IllegalArgumentException("An issue says what is wrong");
        }
    }
}
