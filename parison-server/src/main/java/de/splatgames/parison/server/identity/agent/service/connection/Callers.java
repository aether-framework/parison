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

import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.identity.agent.service.AgentConnection;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;

/**
 * Who may act on a connection: its person, and an administrator for what the rules let administrators do; never an
 * agent.
 *
 * <p>A connection or key that belongs to someone else is answered as missing, so nobody learns which ids exist.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Callers {

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private Callers() {
    }

    /**
     * Refuses an agent: agents never connect, change, revoke or issue keys.
     *
     * @param by who acts
     * @throws ApiException with status 403 if {@code by} is an agent
     */
    public static void requirePerson(@NotNull final Actor by) {
        if (by.isAgent()) {
            throw ApiException.forbidden("An agent cannot manage agents or their keys; only its person can");
        }
    }

    /**
     * Tells whether someone is the connection's person.
     *
     * @param by         who acts
     * @param connection the connection
     * @return whether {@code by} is its person, acting in person
     */
    public static boolean isOwner(@NotNull final Actor by, @NotNull final AgentConnection connection) {
        return !by.isAgent() && by.person().id().equals(connection.personId());
    }

    /**
     * Tells whether someone is an active administrator acting in person.
     *
     * @param by who acts
     * @return whether {@code by} administers the server
     */
    public static boolean isAdministrator(@NotNull final Actor by) {
        return !by.isAgent() && by.person().active() && by.person().administrator();
    }

    /**
     * Returns the refusal for a connection someone may not see.
     *
     * @param id the connection
     * @return the refusal, status 404
     */
    @NotNull
    public static ApiException missing(@NotNull final UUID id) {
        return ApiException.notFound("You have no agent " + id);
    }
}
