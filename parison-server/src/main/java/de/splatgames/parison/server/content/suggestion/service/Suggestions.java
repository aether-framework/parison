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

import de.splatgames.parison.server.common.actor.Actor;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Makes, lists and decides suggestions, under the rules of the package comment.
 *
 * <p>Implementations are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Suggestion
 */
public interface Suggestions {

    /**
     * Makes a suggestion, replacing the same connection's open one on the same target.
     *
     * @param agent the agent that suggests, with its person
     * @param draft the suggestion
     * @return the stored suggestion
     * @throws IllegalArgumentException if {@code agent} has no agent
     */
    @NotNull
    Suggestion propose(@NotNull final Actor agent, @NotNull final SuggestionDraft draft);

    /**
     * Accepts a suggestion: applies exactly its proposal, or nothing.
     *
     * @param by who accepts
     * @param id the suggestion
     * @return what accepting did
     */
    @NotNull
    AcceptResult accept(@NotNull final Actor by, @NotNull final UUID id);

    /**
     * Accepts every pending suggestion of one tool call, each on its own; a stale one is answered as stale and
     * changes nothing.
     *
     * @param by     who accepts
     * @param callId the call
     * @return what accepting did, one result per open or stale suggestion of the call
     */
    @NotNull
    @Unmodifiable
    List<AcceptResult> acceptAll(@NotNull final Actor by, @NotNull final UUID callId);

    /**
     * Accepts every pending suggestion of one tool call, each on its own, in one document or in the whole project; a
     * stale one is answered as stale and changes nothing.
     *
     * @param by         who accepts
     * @param callId     the call
     * @param documentId one document, or {@code null} for every suggestion of the call
     * @return what accepting did, one result per open or stale suggestion of the call that {@code by} sees
     */
    @NotNull
    @Unmodifiable
    List<AcceptResult> acceptAll(@NotNull final Actor by, @NotNull final UUID callId, @Nullable final UUID documentId);

    /**
     * Accepts every pending suggestion of one tool call in one project, each on its own, in one document or in the
     * whole project; suggestions the call left in other projects stay as they are. A stale one is answered as stale
     * and changes nothing.
     *
     * @param by         who accepts
     * @param projectId  the project
     * @param callId     the call
     * @param documentId one document, or {@code null} for every suggestion of the call in the project
     * @return what accepting did, one result per open or stale suggestion of the call in the project that {@code by}
     *         sees
     */
    @NotNull
    @Unmodifiable
    List<AcceptResult> acceptCall(@NotNull final Actor by,
                                  @NotNull final UUID projectId,
                                  @NotNull final UUID callId,
                                  @Nullable final UUID documentId);

    /**
     * Rejects a suggestion; no document changes.
     *
     * @param by who rejects
     * @param id the suggestion
     * @return the rejected suggestion
     */
    @NotNull
    Suggestion reject(@NotNull final Actor by, @NotNull final UUID id);

    /**
     * Rejects every open suggestion of a connection, as revoking it may ask.
     *
     * @param by           who rejects
     * @param connectionId the connection
     * @return how many were rejected
     */
    int rejectAll(@NotNull final Actor by, @NotNull final UUID connectionId);

    /**
     * Rejects every open and stale suggestion of one tool call that {@code by} may reject.
     *
     * @param by         who rejects
     * @param projectId  the project
     * @param callId     the call
     * @param documentId one document, or {@code null} for every suggestion of the call
     * @return how many were rejected
     */
    int rejectCall(@NotNull final Actor by,
                   @NotNull final UUID projectId,
                   @NotNull final UUID callId,
                   @Nullable final UUID documentId);

    /**
     * Finds one suggestion that {@code viewer} sees.
     *
     * @param viewer who looks
     * @param id     the suggestion
     * @return the suggestion, or empty if there is none or {@code viewer} may not see it
     */
    @NotNull
    Optional<Suggestion> find(@NotNull final Actor viewer, @NotNull final UUID id);

    /**
     * Lists the open and stale suggestions a person sees.
     *
     * @param viewer     who looks
     * @param projectId  the project
     * @param documentId one document, or {@code null} for the whole project
     * @return the suggestions, oldest first
     */
    @NotNull
    @Unmodifiable
    List<Suggestion> open(@NotNull final Actor viewer, @NotNull final UUID projectId, @Nullable final UUID documentId);

    /**
     * Clears the stale suggestions of a project.
     *
     * @param by        who clears them
     * @param projectId the project
     * @return how many were cleared
     */
    int clearStale(@NotNull final Actor by, @NotNull final UUID projectId);

    /**
     * Clears the stale suggestions of one document, or of a project.
     *
     * @param by         who clears them
     * @param projectId  the project
     * @param documentId one document, or {@code null} for the whole project
     * @return how many were cleared
     */
    int clearStale(@NotNull final Actor by, @NotNull final UUID projectId, @Nullable final UUID documentId);
}
