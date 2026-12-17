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

package de.splatgames.parison.server.content.live.service.access;

import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A person as the live channel shows them to others: the id, the login name and the name people see, and the agent
 * when an agent acts for the person.
 *
 * <p>The value is taken when a connection opens, so a renamed person keeps the old name on connections that are
 * already open.
 *
 * <p>{@link #id()} is always the person's account: it decides what may be read and changed. {@link #participant()}
 * tells participants apart: the account id for the person in a browser, the connection's id for an agent, so an agent
 * is never its person's second tab, never makes the person's tab read-only and never suppresses a notice to its person.
 *
 * @param id          the account id
 * @param username    the login name
 * @param displayName the name people see
 * @param participant the key that tells participants apart: {@code id} for the person, the connection's id for an
 *                    agent
 * @param agent       the agent acting for the person, or {@code null} for the person themselves
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record LivePerson(@NotNull UUID id,
                         @NotNull String username,
                         @NotNull String displayName,
                         @NotNull UUID participant,
                         @Nullable LiveAgent agent) {

    /**
     * Checks that no part is missing, and that an agent is its own participant.
     *
     * @throws NullPointerException     if a part other than {@code agent} is {@code null}
     * @throws IllegalArgumentException if {@code participant} is not the agent's connection, or not {@code id} without
     *                                  an agent
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LivePerson {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(username, "username");
        Objects.requireNonNull(displayName, "displayName");
        Objects.requireNonNull(participant, "participant");
        if (!participant.equals(agent == null ? id : agent.connectionId())) {
            throw new IllegalArgumentException("A person is their own participant, an agent its connection");
        }
    }

    /**
     * Creates the person themselves, without an agent: the participant is the account.
     *
     * @param id          the account id
     * @param username    the login name
     * @param displayName the name people see
     * @throws NullPointerException if an argument is {@code null}
     */
    public LivePerson(@NotNull final UUID id, @NotNull final String username, @NotNull final String displayName) {
        this(id, username, displayName, id, null);
    }
}
