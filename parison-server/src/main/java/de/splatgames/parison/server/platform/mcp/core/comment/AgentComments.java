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

package de.splatgames.parison.server.platform.mcp.core.comment;

import de.splatgames.parison.server.common.actor.dto.AgentView;
import de.splatgames.parison.server.content.comment.dto.CommentViews;
import de.splatgames.parison.server.content.history.dto.HistoryViews;
import de.splatgames.parison.server.platform.mcp.core.CoreContext;
import de.splatgames.parison.server.platform.mcp.tool.EditCount;
import de.splatgames.parison.server.platform.mcp.tool.ProjectReach;
import de.splatgames.parison.server.platform.mcp.tool.ToolOutcome;
import de.splatgames.parison.server.platform.mcp.tool.core.CoreToolCall;
import de.splatgames.parison.server.workspace.project.permission.Action;
import de.splatgames.parison.server.workspace.project.permission.DocumentPlace;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * What the comment tools share: finding the document a call names, and describing threads for agents.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class AgentComments {

    /**
     * The name of the argument with the document's id.
     */
    @NotNull
    static final String DOCUMENT = "document";

    /**
     * The edit count of a comment written, resolved or deleted: one stored edit, so it counts against the agent's
     * edit budget and a confirmation says it was made.
     */
    @NotNull
    static final EditCount ONE_EDIT = new EditCount(1, 0, 0);

    /**
     * Not instantiable.
     */
    private AgentComments() {
    }

    /**
     * Finds the document a call names, in a project the agent reaches, and checks that the agent may read it and,
     * when it writes, comment on it.
     *
     * <p>A document of a module that is turned off in the project, or that the agent may not see, counts as none,
     * as it does in {@link #seen(ProjectReach, DocumentPlace)} for the overview.
     *
     * @param context what every core tool needs
     * @param call    the call
     * @param writes  whether the call writes, and so needs the right to comment
     * @return the project and the document, or the refusal
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static Target target(@NotNull final CoreContext context, @NotNull final CoreToolCall call, final boolean writes) {
        final Optional<ProjectReach> project = context.project(call);
        if (project.isEmpty()) {
            return Target.refused(context.noProject(call));
        }
        final String named = Objects.requireNonNullElse(CoreContext.text(call, DOCUMENT), "");
        final Optional<DocumentPlace> place = CoreContext.id(call, DOCUMENT)
                .flatMap(id -> context.readable(project.get(), id))
                .filter(found -> seen(project.get(), found));
        if (place.isEmpty()) {
            return Target.refused(CoreContext.noDocument(named));
        }
        if (writes && !project.get().access().may(Action.COMMENT, place.get())) {
            return Target.refused(CoreContext.refused("This agent may not comment on " + named + ": its person did "
                    + "not grant it the right to comment there, or the person may not comment there; nothing was "
                    + "written."));
        }
        return new Target(project.get(), place.get().documentId(), null);
    }

    /**
     * Tells whether a document the agent may read lies in a module it sees: one turned on in the project and part of
     * its reach.
     *
     * @param project the agent's reach in the project
     * @param place   where the document lies
     * @return {@code true} if the agent sees the document's module
     * @throws NullPointerException if an argument is {@code null}
     */
    static boolean seen(@NotNull final ProjectReach project, @NotNull final DocumentPlace place) {
        return project.modules().contains(Objects.requireNonNull(place, "place").moduleId());
    }

    /**
     * Describes a thread for an agent.
     *
     * @param thread     the thread as the service describes it
     * @param connection the agent's connection, to mark what it wrote itself
     * @return the thread
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static ObjectNode thread(@NotNull final CommentViews.CommentThread thread, @NotNull final UUID connection) {
        final ObjectNode node = JsonNodeFactory.instance.objectNode();
        node.put("id", thread.id().toString());
        if (thread.anchor() != null) {
            node.set("anchor", thread.anchor());
        }
        node.put("resolved", thread.resolved());
        if (thread.resolvedAt() != null) {
            node.put("resolvedAt", thread.resolvedAt().toString());
        }
        if (thread.resolvedBy() != null) {
            node.put("resolvedBy", thread.resolvedBy().displayName());
        }
        final ArrayNode comments = node.putArray("comments");
        for (final CommentViews.Comment comment : thread.comments()) {
            final ObjectNode entry = comments.addObject();
            entry.put("id", comment.id().toString());
            final HistoryViews.Person author = comment.author();
            entry.put("author", author == null ? "a former member" : author.displayName());
            final AgentView agent = author == null ? null : author.agent();
            if (agent != null) {
                entry.put("agent", agent.name());
            }
            entry.put("byThisAgent", agent != null && connection.equals(agent.connectionId()));
            entry.put("body", comment.body());
            entry.put("images", comment.images().size());
            entry.put("createdAt", comment.createdAt().toString());
            if (comment.editedAt() != null) {
                entry.put("editedAt", comment.editedAt().toString());
            }
            entry.put("deleted", comment.deleted());
        }
        return node;
    }

    /**
     * The document a comment tool works on, or why it does not.
     *
     * @param project  the project, or {@code null} when refused
     * @param document the document's id, or {@code null} when refused
     * @param refusal  the refusal, or {@code null} when found
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Target(@Nullable ProjectReach project, @Nullable UUID document, @Nullable ToolOutcome refusal) {

        /**
         * Returns a refused target.
         *
         * @param refusal the refusal
         * @return the target
         * @throws NullPointerException if {@code refusal} is {@code null}
         */
        @NotNull
        static Target refused(@NotNull final ToolOutcome refusal) {
            return new Target(null, null, Objects.requireNonNull(refusal, "refusal"));
        }
    }
}
