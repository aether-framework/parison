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

package de.splatgames.parison.server.platform.mcp.core.history;

import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.server.common.actor.ActingAs;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.history.dto.HistoryViews;
import de.splatgames.parison.server.content.history.service.HistoryService;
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
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * The core tool {@code document_history_read}: the changes of one document's content, newest first, optionally only
 * those this agent made.
 *
 * <p>Each change names the path, the value before and after, when, and who: the person, and the agent when one made
 * it. With {@code mine}, only the changes of this connection are listed, which is how an agent sees what it did to a
 * document. The history is read as the agent, so a document it may not read is refused as one that does not exist.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class DocumentHistoryReadTool implements CoreTool {

    /**
     * The tool's name.
     */
    @NotNull
    public static final String NAME = "document_history_read";

    /**
     * The changes one page holds by default.
     */
    public static final int PAGE = 50;

    /**
     * The tool as agents see it.
     */
    @NotNull
    private final RegisteredTool tool = new RegisteredTool(NAME, "Read a document's history",
            "Lists the changes of a document's content, newest first: path, value before and after, time, and the "
                    + "person and agent who made each. With mine, only this agent's changes.",
            Schemas.object().project()
                    .string("document", "The document's id, as documents_read lists it.", true, 64)
                    .string("path", "Only changes at or below this path.", false, 2000)
                    .flag("mine", "Only the changes this agent made.")
                    .string("before", "The id of the last change of the previous page, to read the next one.", false,
                            64)
                    .integer("limit", "The most changes to return.", false, 1, 200)
                    .build(), null, ToolIntent.READ, true, null);

    /**
     * What every core tool needs.
     */
    @NotNull
    private final CoreContext context;

    /**
     * Reads the history.
     */
    @NotNull
    private final HistoryService history;

    /**
     * Creates the tool.
     *
     * @param context what every core tool needs
     * @param history reads the history
     * @throws NullPointerException if an argument is {@code null}
     */
    public DocumentHistoryReadTool(@NotNull final CoreContext context, @NotNull final HistoryService history) {
        this.context = Objects.requireNonNull(context, "context");
        this.history = Objects.requireNonNull(history, "history");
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
     * Reads one page of the history.
     *
     * @param call the call
     * @return the changes, or a refusal
     */
    @NotNull
    @Override
    public ToolOutcome call(@NotNull final CoreToolCall call) {
        final Optional<ProjectReach> project = this.context.project(call);
        if (project.isEmpty()) {
            return this.context.noProject(call);
        }
        final String named = Objects.requireNonNullElse(CoreContext.text(call, "document"), "");
        final Optional<UUID> id = CoreContext.id(call, "document");
        if (id.isEmpty() || this.context.readable(project.get(), id.get()).isEmpty()) {
            return CoreContext.noDocument(named);
        }
        final String before = CoreContext.text(call, "before");
        final Optional<UUID> cursor = CoreContext.id(call, "before");
        if (before != null && cursor.isEmpty()) {
            return CoreContext.refused("The change " + before + " to continue before is no change id.");
        }
        final int limit = call.arguments().path("limit").asInt(PAGE);
        final UUID agent = call.arguments().path("mine").asBoolean(false)
                ? Objects.requireNonNull(call.actor().agent()).connectionId() : null;
        final List<HistoryViews.Revision> revisions;
        try {
            revisions = ActingAs.call(call.actor(), () -> this.history.revisions(project.get().projectId(),
                    id.get(), CoreContext.text(call, "path"), cursor.orElse(null), limit, null, agent, null, null,
                    call.actor().person()));
        } catch (final ApiException refused) {
            return refused.status().value() == 404 ? CoreContext.noDocument(named) : CoreContext.refused(refused);
        }
        final ObjectNode result = JsonNodeFactory.instance.objectNode();
        result.put("document", id.get().toString());
        result.set("changes", this.context.json().valueToTree(revisions));
        if (revisions.size() == limit) {
            result.put("before", revisions.getLast().id().toString());
        }
        return this.context.answer(result);
    }
}
