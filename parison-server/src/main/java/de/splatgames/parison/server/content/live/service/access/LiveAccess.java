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

import java.util.Collection;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The questions the live channel asks about people and access, answered from the current state of the server.
 *
 * <p>The hub asks them when a connection subscribes or watches, and again on every access check, so a person who
 * loses access, signs out or is disabled drops out within one check interval. Implementations must be thread-safe;
 * the hub calls them from the container's threads and from its own scheduler, never while it holds a lock.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LiveAccessService
 */
public interface LiveAccess {

    /**
     * Returns an active person.
     *
     * @param userId the account id
     * @return the person, or {@code null} if the account does not exist or is not active
     */
    @Nullable
    LivePerson person(@NotNull final UUID userId);

    /**
     * Tells what a person may do with a document, or with a file, whose tab shares presence like a document's.
     *
     * @param projectId  the project the client named
     * @param documentId the document
     * @param userId     the account id
     * @return the access; {@link LiveDocumentAccess#NONE} for a missing document, a hidden one, a document of another
     *         project, and a project the person cannot reach alike; at most {@link LiveDocumentAccess#READ} for a file
     */
    @NotNull
    LiveDocumentAccess document(@NotNull final UUID projectId,
                                @NotNull final UUID documentId,
                                @NotNull final UUID userId);

    /**
     * Tells what a participant may do with a document: a person in a browser, or an agent acting for a person.
     *
     * <p>The live channel asks this for every subscription and on every access check. For a person it is
     * {@link #document(UUID, UUID, UUID)}. For an agent it must be what the agent's own access allows, never more than
     * its person's: the person's rights narrowed by the agent's grant and the project's agent policy, and
     * {@link LiveDocumentAccess#NONE} once the agent's connection is revoked. The default answers the person's access,
     * which is right for people; an implementation that serves agents overrides it with the agent's access.
     *
     * @param projectId   the project the client named
     * @param documentId  the document
     * @param participant the participant, whose {@link LivePerson#agent()} names the agent if one acts
     * @return the access, as {@link #document(UUID, UUID, UUID)} describes it
     */
    @NotNull
    default LiveDocumentAccess document(@NotNull final UUID projectId,
                                        @NotNull final UUID documentId,
                                        @NotNull final LivePerson participant) {
        return this.document(projectId, documentId, participant.id());
    }

    /**
     * Tells whether a person can reach a project.
     *
     * @param projectId the project
     * @param userId    the account id
     * @return {@code true} if the person has a role in the project
     */
    boolean member(@NotNull final UUID projectId, @NotNull final UUID userId);

    /**
     * Returns the documents and files among the given ones that a person can read.
     *
     * @param projectId   the project
     * @param userId      the account id
     * @param documentIds the documents to check
     * @return the readable documents of the project among {@code documentIds}; empty if the person cannot reach the
     *         project
     */
    @NotNull
    @Unmodifiable
    Set<UUID> visible(@NotNull final UUID projectId,
                      @NotNull final UUID userId,
                      @NotNull final Collection<UUID> documentIds);

    /**
     * Tells whether the browser session a connection was opened with still exists.
     *
     * @param sessionId the id of the HTTP session
     * @return {@code false} once the person signed out or the session expired
     */
    boolean sessionAlive(@NotNull final String sessionId);

    /**
     * Tells whether a person may use the server right now, as their requests may: nobody works on over a connection
     * opened before new legal documents asked for their agreement.
     *
     * <p>The hub asks this for people in a browser, not for agents, whose calls each pass the server's own gate. The
     * default admits everyone.
     *
     * @param person the person
     * @return {@code false} while the person still has to agree to a legal document
     */
    default boolean admitted(@NotNull final LivePerson person) {
        return true;
    }

    /**
     * Keeps a browser session alive, as a request would, because the person works over the live channel only.
     *
     * @param sessionId the id of the HTTP session
     */
    void keepAlive(@NotNull final String sessionId);
}
