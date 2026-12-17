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

package de.splatgames.parison.server.content.suggestion.service;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * What accepting one suggestion did.
 *
 * @param suggestion the suggestion as it stands afterwards
 * @param outcome    what happened
 * @param message    why it was not applied, for people; {@code null} when accepted
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Suggestions#accept(de.splatgames.parison.server.common.actor.Actor, java.util.UUID)
 */
public record AcceptResult(@NotNull Suggestion suggestion, @NotNull AcceptOutcome outcome, @Nullable String message) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if {@code suggestion} or {@code outcome} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public AcceptResult {
        Objects.requireNonNull(suggestion, "suggestion");
        Objects.requireNonNull(outcome, "outcome");
    }
}
