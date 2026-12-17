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

package de.splatgames.parison.server.platform.mcp.core.search;

import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.platform.mcp.content.document.DocumentAddress;
import de.splatgames.parison.server.platform.mcp.content.document.DocumentResources;
import de.splatgames.parison.server.platform.mcp.core.CoreContext;
import de.splatgames.parison.server.platform.mcp.core.Schemas;
import de.splatgames.parison.server.platform.mcp.tool.ProjectReach;
import de.splatgames.parison.server.platform.mcp.tool.RegisteredTool;
import de.splatgames.parison.server.platform.mcp.tool.ToolOutcome;
import de.splatgames.parison.server.platform.mcp.tool.core.CoreTool;
import de.splatgames.parison.server.platform.mcp.tool.core.CoreToolCall;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.springframework.stereotype.Component;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * The core tool {@code search}: finds documents by a text in their name or content, in every project the agent may
 * work in, in the shape ChatGPT's deep research and company knowledge expect.
 *
 * <p>The answer is {@code {"results": [{"id", "title", "url"}]}}: the id is the document's resource address, which
 * {@code fetch} reads; the title names the document and its project; the url opens the document in Parison, or is the
 * resource address while the server's public address is not set. Only documents the agent may read are searched,
 * with the stored content, which never holds pending suggestions. Documents whose name matches come first, then those
 * whose content does, at most {@value #RESULTS}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class SearchTool implements CoreTool {

    /**
     * The tool's name, as ChatGPT expects it.
     */
    @NotNull
    public static final String NAME = "search";

    /**
     * The most results one search answers.
     */
    public static final int RESULTS = 20;

    /**
     * The tool as agents see it.
     */
    @NotNull
    private final RegisteredTool tool = new RegisteredTool(NAME, "Search documents",
            "Searches the documents of every project this agent may read for a text in their name or content. "
                    + "Each result's id is the document's address, which the fetch tool reads.",
            Schemas.object().string("query", "The text to find, regardless of case.", true, 200).build(), null,
            ToolIntent.READ, true, null);

    /**
     * What every core tool needs.
     */
    @NotNull
    private final CoreContext context;

    /**
     * Lists the documents an agent may read.
     */
    @NotNull
    private final DocumentResources resources;

    /**
     * Creates the tool.
     *
     * @param context   what every core tool needs
     * @param resources lists the documents an agent may read
     * @throws NullPointerException if an argument is {@code null}
     */
    public SearchTool(@NotNull final CoreContext context, @NotNull final DocumentResources resources) {
        this.context = Objects.requireNonNull(context, "context");
        this.resources = Objects.requireNonNull(resources, "resources");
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
     * Searches.
     *
     * @param call the call
     * @return the results
     */
    @NotNull
    @Override
    public ToolOutcome call(@NotNull final CoreToolCall call) {
        final String query = Objects.requireNonNullElse(CoreContext.text(call, "query"), "")
                .toLowerCase(Locale.ROOT);
        final List<Found> byName = new ArrayList<>();
        final List<Found> byContent = new ArrayList<>();
        if (!query.isEmpty()) {
            for (final ProjectReach project : this.context.reach(call.actor())) {
                if (!call.projects().contains(project.projectId())) {
                    continue;
                }
                for (final DocumentEntity document : this.resources.readable(call.actor(), project)) {
                    if (document.name().toLowerCase(Locale.ROOT).contains(query)) {
                        byName.add(new Found(project, document));
                    } else if (byContent.size() < RESULTS
                            && this.resources.searchText(call.actor(), project, document).toLowerCase(Locale.ROOT)
                            .contains(query)) {
                        byContent.add(new Found(project, document));
                    }
                }
            }
        }
        final List<Found> found = new ArrayList<>(byName);
        found.addAll(byContent);
        final ObjectNode result = JsonNodeFactory.instance.objectNode();
        final ArrayNode results = result.putArray("results");
        for (final Found hit : found.subList(0, Math.min(found.size(), RESULTS))) {
            final String uri = DocumentAddress.json(hit.project.projectId(), hit.document.id()).uri();
            final ObjectNode entry = results.addObject();
            entry.put("id", uri);
            entry.put("title", hit.document.name() + " (" + hit.project.name() + ")");
            entry.put("url", Objects.requireNonNullElse(this.context.link(hit.project.projectId(),
                    hit.document.id()), uri));
        }
        return this.context.answer(result);
    }

    /**
     * A document found.
     *
     * @param project  its project
     * @param document the document
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Found(@NotNull ProjectReach project, @NotNull DocumentEntity document) {
    }
}
