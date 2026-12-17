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

package de.splatgames.parison.server.identity.agent.service.connection;

import de.splatgames.parison.server.identity.agent.service.RevokeResult;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * What revoking a connection did, with the follow-ups that were asked for but could not run on this server.
 *
 * @param result what revoking did
 * @param notRun the follow-ups asked for whose service this server does not have
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Revocation(@NotNull RevokeResult result, @NotNull @Unmodifiable Set<FollowUp> notRun) {

    /**
     * Checks and copies the parts.
     *
     * @throws NullPointerException if a part is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Revocation {
        Objects.requireNonNull(result, "result");
        notRun = Set.copyOf(notRun);
    }

    /**
     * A follow-up revoking can run.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum FollowUp {

        /**
         * Undo everything the agent did, as far as nobody built on it.
         */
        UNDO("undo"),

        /**
         * Reject the agent's open suggestions.
         */
        REJECT_SUGGESTIONS("rejectSuggestions");

        /**
         * The name the API uses.
         */
        @NotNull
        private final String wire;

        /**
         * Creates a follow-up.
         *
         * @param wire the name the API uses
         */
        FollowUp(@NotNull final String wire) {
            this.wire = wire;
        }

        /**
         * Returns the name the API uses.
         *
         * @return the name
         */
        @NotNull
        public String wire() {
            return this.wire;
        }
    }
}
