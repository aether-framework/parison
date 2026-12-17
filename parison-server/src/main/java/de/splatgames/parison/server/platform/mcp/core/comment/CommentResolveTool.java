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
import de.splatgames.parison.server.platform.mcp.tool.EditCount;
import de.splatgames.parison.server.platform.mcp.tool.RegisteredTool;
import de.splatgames.parison.server.platform.mcp.tool.ToolOutcome;
import de.splatgames.parison.server.platform.mcp.tool.core.CoreTool;
import de.splatgames.parison.server.platform.mcp.tool.core.CoreToolCall;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * The core tool {@code comment_resolve}: resolves a thread this agent started, or reopens it.
 *
 * <p>Threads of others, the person's own included, stay for people to resolve: the agent may not close a
 * conversation it did not open. Once someone else wrote in its thread, the agent no longer resolves or reopens it, and
 * it reopens only a thread it resolved itself. The checks run under the thread's lock, in the same transaction as the
 * change. The change lands at once in every agent mode, as every comment does.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class CommentResolveTool implements CoreTool {

    /**
     * The tool's name.
     */
    @NotNull
    public static final String NAME = "comment_resolve";

    /**
     * The tool as agents see it.
     */
    @NotNull
    private final RegisteredTool tool = new RegisteredTool(NAME, "Resolve this agent's comment thread",
            "Marks a comment thread this agent started as resolved, or with reopen as open again. Only threads whose "
                    + "first comment this agent wrote (byThisAgent in comments_read): people resolve the threads of "
                    + "others, and once anyone else wrote in a thread, its state is theirs to change too. It "
                    + "reopens only a thread it resolved itself, never one a person closed. Needs the right to "
                    + "comment on the document. Resolving a resolved thread changes nothing. Like every comment "
                    + "tool, it changes the thread at once in every mode; comments are never suggestions.",
            Schemas.object().project()
                    .string(AgentComments.DOCUMENT, "The document's id.", true, 64)
                    .string("thread", "The thread's id, as comments_read lists it.", true, 64)
                    .flag("reopen", "Reopen the thread instead of resolving it.")
                    .build(), null, ToolIntent.CHANGE, true, null);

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
    public CommentResolveTool(@NotNull final CoreContext context, @NotNull final CommentService comments) {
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
     * Resolves or reopens the thread.
     *
     * @param call the call
     * @return the thread in its new state, or a refusal
     */
    @NotNull
    @Override
    public ToolOutcome call(@NotNull final CoreToolCall call) {
        final Optional<UUID> thread = CoreContext.id(call, "thread");
        if (thread.isEmpty()) {
            return CoreContext.refused("Name the thread by its id, as comments_read lists it; nothing changed.");
        }
        final AgentComments.Target target = AgentComments.target(this.context, call, true);
        if (target.refusal() != null) {
            return target.refusal();
        }
        final JsonNode reopen = call.arguments().get("reopen");
        final boolean resolved = reopen == null || !reopen.asBoolean(false);
        final UUID connection = Objects.requireNonNull(call.actor().agent()).connectionId();
        final UUID project = Objects.requireNonNull(target.project()).projectId();
        final UUID document = Objects.requireNonNull(target.document());
        try {
            final boolean changes = ActingAs.call(call.actor(), () -> this.comments.thread(project, document,
                    thread.get(), call.actor().person())).resolved() != resolved;
            if (changes) {
                final Optional<ToolOutcome> budget = this.context.takeWrites(call, 1);
                if (budget.isPresent()) {
                    return budget.get();
                }
            }
            final CommentViews.CommentThread done = ActingAs.call(call.actor(), () -> this.comments.resolve(project,
                    document, thread.get(), resolved, call.actor().person(), connection));
            final ObjectNode result = JsonNodeFactory.instance.objectNode();
            result.set("thread", AgentComments.thread(done, connection));
            return this.context.answer(result, changes ? AgentComments.ONE_EDIT : EditCount.NONE);
        } catch (final ApiException refused) {
            return CoreContext.refused(refused);
        }
    }
}
