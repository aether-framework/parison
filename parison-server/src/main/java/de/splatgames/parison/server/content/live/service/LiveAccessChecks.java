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

package de.splatgames.parison.server.content.live.service;

import de.splatgames.parison.server.content.live.service.access.LiveDocumentAccess;
import de.splatgames.parison.server.content.live.service.access.LivePerson;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.node.ObjectNode;

/**
 * The hub's checks of what its connections may still do: the periodic check of sessions, accounts and access, and the
 * check at once when the rules of a project change.
 *
 * <p>Each check asks {@link de.splatgames.parison.server.content.live.service.access.LiveAccess} once per participant
 * and document and once per person and project, however many connections they hold. It runs on the scheduler's
 * worker, never under a stream's monitor.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LiveAccessChecks {

    /**
     * The hub whose connections are checked.
     */
    @NotNull
    private final LiveHub hub;

    /**
     * Creates the checks of a hub.
     *
     * @param hub the hub
     */
    LiveAccessChecks(@NotNull final LiveHub hub) {
        this.hub = Objects.requireNonNull(hub, "hub");
    }

    /**
     * Checks the session, the account and the access of every connection again, ending what is no longer allowed,
     * and keeps alive the sessions of connections that did more than ping since the last check.
     *
     * <p>Each participant's account, documents and projects are asked once, however many connections they have. An
     * agent's in-process connection has no session; it ends with its person's account, and its documents are checked
     * with the agent's own access. A person who has to agree to a legal document first is let go until they did. A
     * subscriber whose access to a document changed is told so with {@code access}.
     *
     * @param since when the last check ran
     */
    void checkAccess(@NotNull final Instant since) {
        final Map<UUID, Boolean> people = new HashMap<>();
        final Map<String, Boolean> sessions = new HashMap<>();
        final Map<UUID, Boolean> admitted = new HashMap<>();
        final Checks checks = new Checks();
        for (final LiveConnection connection : this.hub.openConnections()) {
            if (connection.isClosed()) {
                continue;
            }
            final boolean agent = connection.person().agent() != null;
            final boolean active = people.computeIfAbsent(connection.person().id(),
                    id -> this.hub.access().person(id) != null);
            final boolean alive = agent
                    || sessions.computeIfAbsent(connection.sessionId(), this.hub.access()::sessionAlive);
            if (!active || !alive) {
                this.hub.close(connection, LiveProtocol.SESSION_ENDED, "The session ended");
                continue;
            }
            if (this.closeUnlessAdmitted(connection, admitted)) {
                continue;
            }
            if (!agent && connection.lastActivity().isAfter(since)) {
                this.hub.access().keepAlive(connection.sessionId());
            }
            this.recheck(connection, null, false, checks);
        }
    }

    /**
     * Ends the connections of everyone who may not use the server until they agree to a legal document. Their client
     * keeps what it has not sent and connects again once they agreed.
     */
    void checkAdmission() {
        final Map<UUID, Boolean> admitted = new HashMap<>();
        for (final LiveConnection connection : this.hub.openConnections()) {
            if (!connection.isClosed()) {
                this.closeUnlessAdmitted(connection, admitted);
            }
        }
    }

    /**
     * Closes a browser's connection if its person may not use the server right now.
     *
     * @param connection the connection
     * @param admitted   the answers already asked during this check, by person
     * @return {@code true} if the connection was closed
     */
    private boolean closeUnlessAdmitted(@NotNull final LiveConnection connection,
                                        @NotNull final Map<UUID, Boolean> admitted) {
        final LivePerson person = connection.person();
        if (person.agent() != null
                || admitted.computeIfAbsent(person.id(), id -> this.hub.access().admitted(person))) {
            return false;
        }
        this.hub.close(connection, LiveProtocol.SESSION_ENDED, "Legal documents wait for an agreement");
        return true;
    }

    /**
     * Checks the access of every connection to one project, or to all, and tells every subscriber what they may do.
     *
     * @param projectId the project, or {@code null} for all
     */
    void recheck(@Nullable final UUID projectId) {
        final Checks checks = new Checks();
        for (final LiveConnection connection : this.hub.openConnections()) {
            if (!connection.isClosed()) {
                this.recheck(connection, projectId, true, checks);
            }
        }
    }

    /**
     * Checks a connection's subscriptions and watches again.
     *
     * @param connection the connection
     * @param projectId  the only project to check, or {@code null} for all
     * @param announce   whether to tell every subscriber what they may do, not only those whose access changed
     * @param checks     the answers already asked during this check
     */
    private void recheck(@NotNull final LiveConnection connection,
                         @Nullable final UUID projectId,
                         final boolean announce,
                         @NotNull final Checks checks) {
        final LivePerson person = connection.person();
        for (final Map.Entry<UUID, LiveConnection.Subscription> entry
                : List.copyOf(connection.subscriptions().entrySet())) {
            final UUID project = entry.getValue().projectId();
            if (projectId != null && !projectId.equals(project)) {
                continue;
            }
            final LiveDocumentAccess now = checks.documents.computeIfAbsent(List.of(person.participant(), project,
                    entry.getKey()), key -> this.hub.access().document(project, entry.getKey(), person));
            if (now == LiveDocumentAccess.NONE) {
                this.hub.leave(connection, entry.getKey());
                this.hub.refuse(connection, "doc", entry.getKey(), "not-found");
                continue;
            }
            final LiveDocumentAccess before = entry.getValue().access();
            entry.getValue().access(now);
            if (announce || before != now) {
                final ObjectNode message = LiveProtocol.message("access");
                message.put("doc", entry.getKey().toString());
                message.put("access", now == LiveDocumentAccess.CHANGE ? "change" : "read");
                this.hub.send(connection, message);
            }
        }
        for (final UUID watched : List.copyOf(connection.watches())) {
            if (projectId != null && !projectId.equals(watched)) {
                continue;
            }
            if (!checks.projects.computeIfAbsent(List.of(person.id(), watched),
                    key -> this.hub.access().member(watched, person.id()))) {
                this.hub.stopWatching(connection, watched);
                this.hub.refuse(connection, "project", watched, "not-found");
            } else {
                this.hub.overviewChanged(watched);
            }
        }
    }

    /**
     * The answers one access check already asked, so each participant's documents and projects are asked once.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Checks {

        /**
         * The access by participant, project and document.
         */
        @NotNull
        private final Map<List<UUID>, LiveDocumentAccess> documents = new HashMap<>();

        /**
         * The membership by person and project.
         */
        @NotNull
        private final Map<List<UUID>, Boolean> projects = new HashMap<>();

        /**
         * Creates an empty set of answers.
         */
        Checks() {
            // Nothing asked yet.
        }
    }
}
