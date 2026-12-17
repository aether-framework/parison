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
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.suggestion.service.Suggestion;
import de.splatgames.parison.server.content.suggestion.service.SuggestionStatus;
import de.splatgames.parison.server.content.suggestion.service.Suggestions;
import de.splatgames.parison.server.platform.mcp.core.CoreContext;
import de.splatgames.parison.server.platform.mcp.core.Schemas;
import de.splatgames.parison.server.platform.mcp.tool.ProjectReach;
import de.splatgames.parison.server.platform.mcp.tool.RegisteredTool;
import de.splatgames.parison.server.platform.mcp.tool.ToolOutcome;
import de.splatgames.parison.server.platform.mcp.tool.core.CoreTool;
import de.splatgames.parison.server.platform.mcp.tool.core.CoreToolCall;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * The core tool {@code suggestions_withdraw}: takes back suggestions of this agent that still wait for review, by
 * their ids or all of one call.
 *
 * <p>Withdrawing rejects the suggestion in the agent's name; no document changes. Only the agent's own open or
 * out-of-date suggestions can be withdrawn: an id of another connection's suggestion, one already decided or one the
 * agent cannot see reads as unknown, and nothing is withdrawn when any id is unknown.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class SuggestionsWithdrawTool implements CoreTool {

    /**
     * The tool's name.
     */
    @NotNull
    public static final String NAME = "suggestions_withdraw";

    /**
     * The most suggestions one call names.
     */
    public static final int MAX_IDS = 200;

    /**
     * The tool as agents see it.
     */
    @NotNull
    private final RegisteredTool tool = new RegisteredTool(NAME, "Withdraw this agent's suggestions",
            "Withdraws suggestions this agent made that still wait for review, by their ids or all suggestions of "
                    + "one call. No document changes; a withdrawn suggestion cannot be accepted any more.",
            Schemas.object().project()
                    .strings("suggestions", "The ids of the suggestions to withdraw, as suggestions_read lists them.",
                            false, MAX_IDS, 64)
                    .string("call", "Withdraw every waiting suggestion of this call, by the call id "
                            + "suggestions_read lists.", false, 64)
                    .build(), null, ToolIntent.DELETE, true, null);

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
    public SuggestionsWithdrawTool(@NotNull final CoreContext context,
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
     * Withdraws suggestions.
     *
     * @param call the call
     * @return how many were withdrawn, or a refusal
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
        final JsonNode ids = call.arguments().get("suggestions");
        final String callText = CoreContext.text(call, "call");
        if ((ids == null) == (callText == null)) {
            return CoreContext.refused("Name the suggestions to withdraw or one call, not both and not neither.");
        }
        final UUID connection = Objects.requireNonNull(call.actor().agent()).connectionId();
        final ObjectNode result = JsonNodeFactory.instance.objectNode();
        try {
            if (callText != null) {
                final Optional<UUID> callId = CoreContext.id(call, "call");
                if (callId.isEmpty()) {
                    return CoreContext.refused("The call " + callText + " is no call id.");
                }
                result.put("withdrawn", store.rejectCall(call.actor(), project.get().projectId(), callId.get(),
                        null));
                return this.context.answer(result);
            }
            final List<UUID> chosen = new ArrayList<>();
            for (final JsonNode id : ids) {
                final Optional<Suggestion> found = parse(id.asString()).flatMap(value -> store.find(call.actor(),
                        value)).filter(suggestion -> suggestion.connectionId().equals(connection)
                        && suggestion.projectId().equals(project.get().projectId())
                        && (suggestion.status() == SuggestionStatus.OPEN
                        || suggestion.status() == SuggestionStatus.STALE));
                if (found.isEmpty()) {
                    return CoreContext.refused("There is no waiting suggestion " + id.asString() + " of this agent "
                            + "in this project; nothing was withdrawn. suggestions_read lists them.");
                }
                if (!chosen.contains(found.get().id())) {
                    chosen.add(found.get().id());
                }
            }
            final ArrayNode withdrawn = result.putArray("ids");
            for (final UUID id : chosen) {
                withdrawn.add(store.reject(call.actor(), id).id().toString());
            }
            result.put("withdrawn", chosen.size());
            return this.context.answer(result);
        } catch (final ApiException refused) {
            return CoreContext.refused(refused);
        }
    }

    /**
     * Reads an id.
     *
     * @param text the text
     * @return the id, or empty if the text is none
     */
    @NotNull
    private static Optional<UUID> parse(@NotNull final String text) {
        try {
            return Optional.of(UUID.fromString(text));
        } catch (final IllegalArgumentException malformed) {
            return Optional.empty();
        }
    }
}
