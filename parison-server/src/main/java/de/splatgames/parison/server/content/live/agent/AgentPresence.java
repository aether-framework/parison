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

import de.splatgames.parison.server.common.actor.Actor;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;

/**
 * Shows agents in the presence of the documents they work on, as long as they work there.
 *
 * <p>An agent appears in a document's presence and in its project's overview the moment it reads or changes the
 * document, as its own participant: its person's avatar with an agent badge, or the agent's own avatar when it
 * appears as its own participant. It is gone two minutes after its last call on that document. It never counts as
 * its person's second tab: its person's tab keeps writing, and the two are told of each other's painting as two
 * people are.
 *
 * <p>{@link AgentLive#submit} marks the agent as working by itself. Every other path an agent reads or changes a
 * document through (path patches, whole saves, reads by tools) calls {@link #working} so the agent shows there too.
 *
 * <p>Implementations are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public interface AgentPresence {

    /**
     * Shows the agent in a document's presence and starts its two minutes again.
     *
     * @param actor      the agent and its person
     * @param projectId  the project of the document
     * @param documentId the document
     * @return {@code true} if the agent shows there now; {@code false} if the agent cannot read the document, or the
     *         live channel is closed
     * @throws IllegalArgumentException if {@code actor} has no agent
     * @throws NullPointerException     if an argument is {@code null}
     */
    boolean working(@NotNull final Actor actor, @NotNull final UUID projectId, @NotNull final UUID documentId);

    /**
     * Takes an agent out of every document's presence at once, as when its connection is revoked.
     *
     * @param connectionId the agent's connection
     * @throws NullPointerException if {@code connectionId} is {@code null}
     */
    void gone(@NotNull final UUID connectionId);
}
