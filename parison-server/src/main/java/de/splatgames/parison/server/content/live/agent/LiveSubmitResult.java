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

package de.splatgames.parison.server.content.live.agent;

import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * What became of the operations an agent submitted.
 *
 * @param outcomes one outcome per submitted operation, in order
 * @author Erik Pförtner
 * @since 0.1.0
 * @see AgentLive
 */
public record LiveSubmitResult(@NotNull @Unmodifiable List<Outcome> outcomes) {

    /**
     * Copies the outcomes.
     *
     * @throws NullPointerException if {@code outcomes} or one of them is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LiveSubmitResult {
        outcomes = List.copyOf(outcomes);
    }

    /**
     * Tells whether every operation was applied.
     *
     * @return {@code true} if no outcome was refused
     */
    public boolean applied() {
        return this.outcomes.stream().allMatch(Outcome::applied);
    }

    /**
     * What became of one operation.
     *
     * @param applied whether it was applied
     * @param reason  the live channel's reason for a refusal, such as {@code conflict}; {@code null} when applied
     * @param echo    the acknowledgment the live channel sends its sender, such as what painted cells held before;
     *                {@code null} if there is none
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Outcome(boolean applied, @Nullable String reason, @Nullable JsonNode echo) {

        /**
         * Validates that a refusal has a reason.
         *
         * @throws IllegalArgumentException if a refused outcome has no reason, or an applied one has one
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Outcome {
            if (applied == (reason != null)) {
                throw new IllegalArgumentException("A refused operation has a reason, an applied one none");
            }
        }
    }
}
