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

package de.splatgames.parison.server.platform.mcp.core.suggestion;

import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.server.content.suggestion.service.Suggestion;
import de.splatgames.parison.server.content.suggestion.service.Suggestions;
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
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * The core tool {@code suggestions_read}: this agent's own suggestions in a project that still wait for review, open
 * or out of date.
 *
 * <p>An agent sees only its own connection's suggestions, never another agent's or a person's view of the inbox. A
 * suggestion is out of date ({@code STALE}) when what it would change changed since; it can no longer be accepted, and
 * the agent may withdraw it with {@code suggestions_withdraw} and suggest again from what the document holds now.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class SuggestionsReadTool implements CoreTool {

    /**
     * The tool's name.
     */
    @NotNull
    public static final String NAME = "suggestions_read";

    /**
     * The tool as agents see it.
     */
    @NotNull
    private final RegisteredTool tool = new RegisteredTool(NAME, "Read this agent's suggestions",
            "Lists this agent's own suggestions in a project that wait for review: open ones, and those out of date "
                    + "because what they would change changed since. Each names its document, what it changes, "
                    + "from what to what, and the call that made it.",
            Schemas.object().project()
                    .string("document", "Only suggestions for this document, by its id.", false, 64)
                    .build(), null, ToolIntent.READ, true, null);

    /**
     * What every core tool needs.
     */
    @NotNull
    private final CoreContext context;

    /**
     * The suggestions, when they are installed.
     */
    @NotNull
    private final ObjectProvider<Suggestions> suggestions;

    /**
     * Creates the tool.
     *
     * @param context     what every core tool needs
     * @param suggestions the suggestions, when they are installed
     * @throws NullPointerException if an argument is {@code null}
     */
    public SuggestionsReadTool(@NotNull final CoreContext context,
                               @NotNull final ObjectProvider<Suggestions> suggestions) {
        this.context = Objects.requireNonNull(context, "context");
        this.suggestions = Objects.requireNonNull(suggestions, "suggestions");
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
     * Lists the agent's waiting suggestions.
     *
     * @param call the call
     * @return the suggestions, or a refusal
     */
    @NotNull
    @Override
    public ToolOutcome call(@NotNull final CoreToolCall call) {
        final Optional<ProjectReach> project = this.context.project(call);
        if (project.isEmpty()) {
            return this.context.noProject(call);
        }
        final Suggestions store = this.suggestions.getIfAvailable();
        if (store == null) {
            return CoreContext.refused("This server keeps no suggestions.");
        }
        final String document = CoreContext.text(call, "document");
        final Optional<UUID> documentId = CoreContext.id(call, "document");
        if (document != null && documentId.isEmpty()) {
            return CoreContext.noDocument(document);
        }
        final UUID connection = Objects.requireNonNull(call.actor().agent()).connectionId();
        final List<Suggestion> own = store.open(call.actor(), project.get().projectId(), documentId.orElse(null))
                .stream().filter(suggestion -> suggestion.connectionId().equals(connection)).toList();
        final ObjectNode result = JsonNodeFactory.instance.objectNode();
        final ArrayNode list = result.putArray("suggestions");
        for (final Suggestion suggestion : own) {
            list.add(view(suggestion));
        }
        return this.context.answer(result);
    }

    /**
     * Writes a suggestion as the agent reads it.
     *
     * @param suggestion the suggestion
     * @return the view
     * @throws NullPointerException if {@code suggestion} is {@code null}
     */
    @NotNull
    public static ObjectNode view(@NotNull final Suggestion suggestion) {
        final ObjectNode entry = JsonNodeFactory.instance.objectNode();
        entry.put("id", suggestion.id().toString());
        entry.put("document", suggestion.documentId() == null ? null : suggestion.documentId().toString());
        entry.put("kind", suggestion.kind().name());
        entry.put("status", suggestion.status().name());
        entry.set("target", suggestion.target());
        if (suggestion.base() != null && !suggestion.base().isMissingNode()) {
            entry.set("from", suggestion.base());
        }
        if (!suggestion.proposed().isMissingNode()) {
            entry.set("to", suggestion.proposed());
        }
        entry.put("reason", suggestion.reason());
        entry.put("call", suggestion.callId().toString());
        entry.put("created", suggestion.created().toString());
        return entry;
    }
}
