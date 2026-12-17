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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * The core tool {@code comment_add}: starts a comment thread on a document, pinned to the whole document or to a
 * place in it, or replies to a thread.
 *
 * <p>The comment is the person's, written through the same service as in the browser, and names the agent: everyone
 * sees "Aiko (via Claude)", or "Claude (for Aiko)" when the agent appears as its own participant. It lands at once in
 * every agent mode; comments are never suggestions. The agent needs the right to comment on the document,
 * and the person must be allowed to comment there; the text and the anchor face the same checks as in the browser,
 * and a refused call writes nothing. Comments mention no one; people see a new comment live, as one a person wrote.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class CommentAddTool implements CoreTool {

    /**
     * The tool's name.
     */
    @NotNull
    public static final String NAME = "comment_add";

    /**
     * The name of the argument with the thread to reply to.
     */
    @NotNull
    private static final String REPLY_TO = "reply_to";

    /**
     * The tool as agents see it.
     */
    @NotNull
    private final RegisteredTool tool = new RegisteredTool(NAME, "Comment on a document",
            "Writes a comment on a document for this agent's person, the way a person comments in the browser: a "
                    + "new thread, or with reply_to a reply to a thread comments_read lists. People see the comment "
                    + "as the person's, written by this agent. A new thread is about the whole document unless it "
                    + "has an anchor: the place in the document it is pinned to, given in the same form as the "
                    + "anchor of a thread comments_read returns ({\"type\", \"version\", \"data\"}), and only where "
                    + "the document's kind takes one. Needs the right to comment on the document. Plain text, at most "
                    + CommentService.MAX_BODY + " characters; nothing is written when the call is refused.",
            Schemas.object().project()
                    .string(AgentComments.DOCUMENT, "The document's id.", true, 64)
                    .string("text", "The comment's text.", true, CommentService.MAX_BODY)
                    .string(REPLY_TO, "The id of the thread to reply to; leave it out to start a thread.", false, 64)
                    .any("anchor", "Where in the document a new thread is pinned, as comments_read shows anchors; "
                            + "leave it out for the whole document. Not with reply_to.")
                    .build(), null, ToolIntent.ADD, false, null);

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
    public CommentAddTool(@NotNull final CoreContext context, @NotNull final CommentService comments) {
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
     * Writes the comment.
     *
     * @param call the call
     * @return the thread with the new comment, or a refusal
     */
    @NotNull
    @Override
    public ToolOutcome call(@NotNull final CoreToolCall call) {
        final String text = CoreContext.text(call, "text");
        if (text == null || text.isBlank()) {
            return CoreContext.refused("A comment needs a text; nothing was written.");
        }
        final JsonNode anchor = call.arguments().get("anchor");
        final boolean anchored = anchor != null && !anchor.isNull();
        final String replyTo = CoreContext.text(call, REPLY_TO);
        if (replyTo != null && anchored) {
            return CoreContext.refused("A reply takes the anchor of its thread; give reply_to or an anchor, not "
                    + "both. Nothing was written.");
        }
        final Optional<UUID> thread = CoreContext.id(call, REPLY_TO);
        if (replyTo != null && thread.isEmpty()) {
            return CoreContext.refused("The thread " + replyTo + " is no thread id; nothing was written.");
        }
        final AgentComments.Target target = AgentComments.target(this.context, call, true);
        if (target.refusal() != null) {
            return target.refusal();
        }
        final UUID project = Objects.requireNonNull(target.project()).projectId();
        final UUID document = Objects.requireNonNull(target.document());
        final Optional<ToolOutcome> budget = this.context.takeWrites(call, 1);
        if (budget.isPresent()) {
            return budget.get();
        }
        try {
            final CommentViews.Written done = ActingAs.call(call.actor(), () -> thread.isPresent()
                    ? this.comments.replyWritten(project, document, thread.get(), new CommentViews.Text(text, null),
                    call.actor().person())
                    : this.comments.createWritten(project, document, new CommentViews.NewThread(text,
                    anchored ? anchor : null, null), call.actor().person()));
            final CommentViews.CommentThread written = done.thread();
            final UUID connection = Objects.requireNonNull(call.actor().agent()).connectionId();
            final ObjectNode result = JsonNodeFactory.instance.objectNode();
            result.put("comment", done.comment().toString());
            result.put("threadId", written.id().toString());
            result.set("thread", AgentComments.thread(written, connection));
            final String link = this.context.link(project, document);
            if (link != null) {
                result.put("link", link);
            }
            return this.context.answer(result, AgentComments.ONE_EDIT);
        } catch (final ApiException refused) {
            return CoreContext.refused(refused);
        }
    }
}
