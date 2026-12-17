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
import de.splatgames.parison.server.content.comment.persistence.CommentStore;
import de.splatgames.parison.server.content.comment.service.CommentService;
import de.splatgames.parison.server.platform.mcp.core.CoreContext;
import de.splatgames.parison.server.platform.mcp.core.Schemas;
import de.splatgames.parison.server.platform.mcp.tool.ProjectReach;
import de.splatgames.parison.server.platform.mcp.tool.RegisteredTool;
import de.splatgames.parison.server.platform.mcp.tool.ToolOutcome;
import de.splatgames.parison.server.platform.mcp.tool.core.CoreTool;
import de.splatgames.parison.server.platform.mcp.tool.core.CoreToolCall;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.stereotype.Component;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * The core tool {@code comments_read}: reads the comment threads of a document, or, without a document, which
 * documents of a project have threads.
 *
 * <p>It reads what the person sees in the browser, narrowed to the documents the agent may read. Every comment names
 * its author, the agent that wrote it for its person if one did, and whether this agent wrote it: only those it may
 * resolve and delete.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class CommentsReadTool implements CoreTool {

    /**
     * The tool's name.
     */
    @NotNull
    public static final String NAME = "comments_read";

    /**
     * The most documents the overview of a project lists.
     */
    private static final int MAX_DOCUMENTS = 200;

    /**
     * The tool as agents see it.
     */
    @NotNull
    private final RegisteredTool tool = new RegisteredTool(NAME, "Read comments",
            "Reads the comment threads people and agents left on a document, the same ones the person sees in the "
                    + "browser. Without a document it lists which documents of the project have open or resolved "
                    + "threads. Each comment gives its author, the agent that wrote it for its person (\"agent\", "
                    + "absent when the person wrote it), whether this agent wrote it (\"byThisAgent\"), the text, "
                    + "the number of images and the times; a thread gives its anchor, the place in the document it "
                    + "is pinned to, absent when it is about the whole document. This agent may resolve, reopen and "
                    + "delete only what it wrote itself.",
            Schemas.object().project()
                    .string(AgentComments.DOCUMENT, "The document's id. Leave it out to list the documents with "
                            + "threads.", false, 64)
                    .choice("state", "Which threads of the document: open (the default), resolved or all.", false,
                            List.of("open", "resolved", "all"))
                    .build(), null, ToolIntent.READ, true, null);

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
    public CommentsReadTool(@NotNull final CoreContext context, @NotNull final CommentService comments) {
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
     * Reads the threads of a document, or the documents with threads.
     *
     * @param call the call
     * @return the threads or the documents, or a refusal
     */
    @NotNull
    @Override
    public ToolOutcome call(@NotNull final CoreToolCall call) {
        try {
            if (CoreContext.text(call, AgentComments.DOCUMENT) == null) {
                return this.overview(call);
            }
            final AgentComments.Target target = AgentComments.target(this.context, call, false);
            if (target.refusal() != null) {
                return target.refusal();
            }
            final UUID project = Objects.requireNonNull(target.project()).projectId();
            final UUID document = Objects.requireNonNull(target.document());
            final String state = CoreContext.text(call, "state");
            final CommentViews.Threads threads = ActingAs.call(call.actor(), () -> this.comments.list(project,
                    document, state, call.actor().person()));
            final UUID connection = Objects.requireNonNull(call.actor().agent()).connectionId();
            final ObjectNode result = JsonNodeFactory.instance.objectNode();
            result.put(AgentComments.DOCUMENT, document.toString());
            result.put("open", threads.open());
            result.put("resolved", threads.resolved());
            final ArrayNode list = result.putArray("threads");
            threads.threads().forEach(thread -> list.add(AgentComments.thread(thread, connection)));
            return this.context.answer(result);
        } catch (final ApiException refused) {
            return CoreContext.refused(refused);
        }
    }

    /**
     * Lists the documents of the project that have threads and that the agent may read.
     *
     * @param call the call
     * @return the documents, or a refusal
     */
    @NotNull
    private ToolOutcome overview(@NotNull final CoreToolCall call) {
        final Optional<ProjectReach> project = this.context.project(call);
        if (project.isEmpty()) {
            return this.context.noProject(call);
        }
        final UUID projectId = project.get().projectId();
        final List<CommentStore.Count> counts = ActingAs.call(call.actor(), () -> this.comments.counts(projectId,
                call.actor().person()));
        final ObjectNode result = JsonNodeFactory.instance.objectNode();
        final ArrayNode documents = result.putArray("documents");
        boolean more = false;
        for (final CommentStore.Count count : counts) {
            if (this.context.readable(project.get(), count.documentId())
                    .filter(place -> AgentComments.seen(project.get(), place)).isEmpty()) {
                continue;
            }
            if (documents.size() == MAX_DOCUMENTS) {
                more = true;
                break;
            }
            final ObjectNode entry = documents.addObject();
            entry.put(AgentComments.DOCUMENT, count.documentId().toString());
            entry.put("open", count.open());
            entry.put("resolved", count.resolved());
            final String link = this.context.link(projectId, count.documentId());
            if (link != null) {
                entry.put("link", link);
            }
        }
        result.put("more", more);
        return this.context.answer(result);
    }
}
