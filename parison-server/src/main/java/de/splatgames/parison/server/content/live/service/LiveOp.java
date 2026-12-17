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

import de.splatgames.parison.server.common.actor.AgentRef;
import de.splatgames.parison.server.content.live.service.access.LivePerson;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * One operation a client sent on a document, as a {@link LiveOpHandler} sees it.
 *
 * <p>An operation an agent sent through {@link de.splatgames.parison.server.content.live.agent.AgentLive} names the
 * agent twice: {@code by} is the participant the others see (the person, with the agent and its connection as the
 * participant key), and {@code agent} carries the whole reference, the tool call included, which a handler that
 * stores the operation writes down with it.
 *
 * @param projectId  the project of the document
 * @param documentId the document
 * @param by         the participant who sent it; they may change the document
 * @param kind       the kind of operation, which picked the handler
 * @param data       the payload the client sent
 * @param agent      the agent that sent it with its tool call, or {@code null} when a person sent it from a browser
 * @param id         the id a person's client gave the operation and gives it again when it repeats it, or {@code null}
 *                   for one that is never repeated, as an agent's
 * @param late       whether it waited out a lost connection, so others may have changed since what its sender saw
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record LiveOp(@NotNull UUID projectId,
                     @NotNull UUID documentId,
                     @NotNull LivePerson by,
                     @NotNull String kind,
                     @NotNull JsonNode data,
                     @Nullable AgentRef agent,
                     @Nullable String id,
                     boolean late) {

    /**
     * Checks that no part is missing and that the agent is the participant who sent the operation.
     *
     * @throws NullPointerException     if a part other than {@code agent} and {@code id} is {@code null}
     * @throws IllegalArgumentException if {@code agent} and {@code by} name different agents, or only one of them
     *                                  names one
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LiveOp {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(documentId, "documentId");
        Objects.requireNonNull(by, "by");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(data, "data");
        if (agent == null ? by.agent() != null : !agent.connectionId().equals(by.participant())) {
            throw new IllegalArgumentException("The operation's agent is not the participant who sent it");
        }
    }

    /**
     * Creates an operation that did not wait for a connection.
     *
     * @param projectId  the project of the document
     * @param documentId the document
     * @param by         the participant who sent it
     * @param kind       the kind of operation
     * @param data       the payload
     * @param agent      the agent that sent it with its tool call, or {@code null} for a person
     * @param id         the id the person's client gave it, or {@code null} for one that is never repeated
     * @throws NullPointerException     if an argument other than {@code agent} and {@code id} is {@code null}
     * @throws IllegalArgumentException if {@code agent} and {@code by} do not name the same agent
     */
    public LiveOp(@NotNull final UUID projectId,
                  @NotNull final UUID documentId,
                  @NotNull final LivePerson by,
                  @NotNull final String kind,
                  @NotNull final JsonNode data,
                  @Nullable final AgentRef agent,
                  @Nullable final String id) {
        this(projectId, documentId, by, kind, data, agent, id, false);
    }

    /**
     * Creates an operation that is never repeated.
     *
     * @param projectId  the project of the document
     * @param documentId the document
     * @param by         the participant who sent it
     * @param kind       the kind of operation
     * @param data       the payload
     * @param agent      the agent that sent it with its tool call, or {@code null} for a person
     * @throws NullPointerException     if an argument other than {@code agent} is {@code null}
     * @throws IllegalArgumentException if {@code agent} and {@code by} do not name the same agent
     */
    public LiveOp(@NotNull final UUID projectId,
                  @NotNull final UUID documentId,
                  @NotNull final LivePerson by,
                  @NotNull final String kind,
                  @NotNull final JsonNode data,
                  @Nullable final AgentRef agent) {
        this(projectId, documentId, by, kind, data, agent, null);
    }

    /**
     * Creates an operation a person sent from a browser.
     *
     * @param projectId  the project of the document
     * @param documentId the document
     * @param by         the person who sent it
     * @param kind       the kind of operation
     * @param data       the payload
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if {@code by} is an agent
     */
    public LiveOp(@NotNull final UUID projectId,
                  @NotNull final UUID documentId,
                  @NotNull final LivePerson by,
                  @NotNull final String kind,
                  @NotNull final JsonNode data) {
        this(projectId, documentId, by, kind, data, null);
    }

    /**
     * Returns the key that tells the sender apart from everyone else: the person's account id, or the agent's
     * connection id.
     *
     * @return the participant key
     */
    @NotNull
    public UUID participant() {
        return this.by.participant();
    }
}
