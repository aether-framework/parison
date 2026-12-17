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

import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.server.common.actor.ActingAs;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.comment.dto.CommentViews;
import de.splatgames.parison.server.content.comment.service.CommentService;
import de.splatgames.parison.server.platform.mcp.core.CoreContext;
import de.splatgames.parison.server.platform.mcp.core.Schemas;
import de.splatgames.parison.server.platform.mcp.tool.RegisteredTool;
import de.splatgames.parison.server.platform.mcp.tool.ToolOutcome;
import de.splatgames.parison.server.platform.mcp.tool.core.CoreTool;
import de.splatgames.parison.server.platform.mcp.tool.core.CoreToolCall;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.stereotype.Component;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * The core tool {@code comment_delete}: deletes a comment this agent wrote.
 *
 * <p>Deleting works as in the browser: a thread's first comment with replies keeps its place and says nothing, a
 * comment without replies goes. Comments of others, the person's own included, and a comment the person rewrote stay;
 * the check runs under the comment's lock, in the same transaction as the deletion.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class CommentDeleteTool implements CoreTool {

    /**
     * The tool's name.
     */
    @NotNull
    public static final String NAME = "comment_delete";

    /**
     * The tool as agents see it.
     */
    @NotNull
    private final RegisteredTool tool = new RegisteredTool(NAME, "Delete this agent's comment",
            "Deletes a comment this agent wrote (byThisAgent in comments_read). A first comment that has replies "
                    + "stays as a deleted placeholder so the replies keep their thread; otherwise the comment, and "
                    + "a thread left empty, goes. Comments of others stay, the person's own included. Needs the "
                    + "right to comment on the document.",
            Schemas.object().project()
                    .string(AgentComments.DOCUMENT, "The document's id.", true, 64)
                    .string("comment", "The comment's id, as comments_read lists it; a thread's id is the id of "
                            + "its first comment.", true, 64)
                    .build(), null, ToolIntent.DELETE, true, null);

    /**
     * What every core tool needs.
     */
    @NotNull
    private final CoreContext context;

    /**
     * The comments, as the browser reaches them.
     */
    @NotNull
    private final CommentService comments;

    /**
     * Creates the tool.
     *
     * @param context  what every core tool needs
     * @param comments the comments, as the browser reaches them
     * @throws NullPointerException if an argument is {@code null}
     */
    public CommentDeleteTool(@NotNull final CoreContext context, @NotNull final CommentService comments) {
        this.context = Objects.requireNonNull(context, "context");
        this.comments = Objects.requireNonNull(comments, "comments");
    }

    /**
     * Returns the tool as agents see it.
     *
     * @return the tool
     */
    @NotNull
    @Override
    public RegisteredTool registered() {
        return this.tool;
    }

    /**
     * Deletes the comment.
     *
     * @param call the call
     * @return the thread after the deletion, or a refusal
     */
    @NotNull
    @Override
    public ToolOutcome call(@NotNull final CoreToolCall call) {
        final Optional<UUID> comment = CoreContext.id(call, "comment");
        if (comment.isEmpty()) {
            return CoreContext.refused("Name the comment by its id, as comments_read lists it; nothing was deleted.");
        }
        final AgentComments.Target target = AgentComments.target(this.context, call, true);
        if (target.refusal() != null) {
            return target.refusal();
        }
        final UUID connection = Objects.requireNonNull(call.actor().agent()).connectionId();
        final UUID project = Objects.requireNonNull(target.project()).projectId();
        final UUID document = Objects.requireNonNull(target.document());
        final Optional<ToolOutcome> budget = this.context.takeWrites(call, 1);
        if (budget.isPresent()) {
            return budget.get();
        }
        try {
            final Optional<CommentViews.CommentThread> left = ActingAs.call(call.actor(), () -> {
                final UUID thread = this.threadOf(project, document, comment.get(), call);
                return this.comments.delete(project, document, thread, comment.get(), call.actor().person(),
                        connection);
            });
            final ObjectNode result = JsonNodeFactory.instance.objectNode();
            result.put("deleted", comment.get().toString());
            result.put("threadGone", left.isEmpty());
            left.ifPresent(thread -> result.set("thread", AgentComments.thread(thread, connection)));
            return this.context.answer(result, AgentComments.ONE_EDIT);
        } catch (final ApiException refused) {
            return CoreContext.refused(refused);
        }
    }

    /**
     * Finds the thread a comment belongs to, among the open and resolved threads the person sees.
     *
     * @param project  the project
     * @param document the document
     * @param comment  the comment
     * @param call     the call
     * @return the thread's id
     * @throws ApiException with status 404 if the document has no such comment
     */
    @NotNull
    private UUID threadOf(@NotNull final UUID project,
                          @NotNull final UUID document,
                          @NotNull final UUID comment,
                          @NotNull final CoreToolCall call) {
        for (final CommentViews.CommentThread thread : this.comments.list(project, document, "all",
                call.actor().person()).threads()) {
            for (final CommentViews.Comment each : thread.comments()) {
                if (each.id().equals(comment)) {
                    return thread.id();
                }
            }
        }
        throw ApiException.notFound("The document has no comment " + comment + "; nothing was deleted.");
    }
}
