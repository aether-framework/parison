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
import de.splatgames.parison.server.platform.mcp.content.ResourceRead;
import de.splatgames.parison.server.platform.mcp.content.document.DocumentAddress;
import de.splatgames.parison.server.platform.mcp.content.document.DocumentResources;
import de.splatgames.parison.server.platform.mcp.core.CoreContext;
import de.splatgames.parison.server.platform.mcp.core.Schemas;
import de.splatgames.parison.server.platform.mcp.tool.ProjectReach;
import de.splatgames.parison.server.platform.mcp.tool.RegisteredTool;
import de.splatgames.parison.server.platform.mcp.tool.ToolOutcome;
import de.splatgames.parison.server.platform.mcp.tool.core.CoreTool;
import de.splatgames.parison.server.platform.mcp.tool.core.CoreToolCall;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.springframework.stereotype.Component;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * The core tool {@code fetch}: reads one document a {@code search} found, in the shape ChatGPT's deep research and
 * company knowledge expect.
 *
 * <p>The id is a document's resource address, as {@code search} answers it, or the address of one of its formats.
 * The answer is {@code {"id", "title", "text", "url", "metadata"}}: the text is the resource's content (the
 * document's JSON, or the format's text), cut after {@value #MAX_CHARACTERS} characters with
 * {@code metadata.truncated} set. A document the agent may not read, or one of a project the connection does not
 * reach, is refused exactly as one that does not exist.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class FetchTool implements CoreTool {

    /**
     * The tool's name, as ChatGPT expects it.
     */
    @NotNull
    public static final String NAME = "fetch";

    /**
     * The most characters of text one answer holds.
     */
    public static final int MAX_CHARACTERS = 100_000;

    /**
     * The tool as agents see it.
     */
    @NotNull
    private final RegisteredTool tool = new RegisteredTool(NAME, "Fetch a document",
            "Reads the document a search result names, by the result's id, and returns its content as text.",
            Schemas.object().string("id", "The id of a search result: a document's address, "
                    + "parison://projects/<project>/documents/<document>.", true, 2000).build(), null,
            ToolIntent.READ, true, null);

    /**
     * What every core tool needs.
     */
    @NotNull
    private final CoreContext context;

    /**
     * Reads documents' resources.
     */
    @NotNull
    private final DocumentResources resources;

    /**
     * Creates the tool.
     *
     * @param context   what every core tool needs
     * @param resources reads documents' resources
     * @throws NullPointerException if an argument is {@code null}
     */
    public FetchTool(@NotNull final CoreContext context, @NotNull final DocumentResources resources) {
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
     * Reads one document.
     *
     * @param call the call
     * @return the document, or a refusal
     */
    @NotNull
    @Override
    public ToolOutcome call(@NotNull final CoreToolCall call) {
        final String id = Objects.requireNonNullElse(CoreContext.text(call, "id"), "");
        final Optional<DocumentAddress> address = DocumentAddress.parse(id);
        if (address.isEmpty()) {
            return missing(id);
        }
        final Optional<ProjectReach> project = this.context.reach(call.actor()).stream()
                .filter(found -> found.projectId().equals(address.get().project())
                        && call.projects().contains(found.projectId())).findFirst();
        if (project.isEmpty()) {
            return missing(id);
        }
        final Optional<DocumentEntity> document = this.resources.readable(call.actor(), project.get()).stream()
                .filter(found -> found.id().equals(address.get().document())).findFirst();
        if (document.isEmpty()) {
            return missing(id);
        }
        final ResourceRead read;
        try {
            read = this.resources.read(call.actor(), project.get(), address.get());
        } catch (final IllegalArgumentException refused) {
            return CoreContext.refused(Objects.requireNonNullElse(refused.getMessage(),
                    DocumentResources.missing(id)));
        }
        final String text = read.text() != null ? read.text()
                : "(" + Objects.requireNonNull(read.bytes()).length + " bytes of " + read.mimeType() + ")";
        final boolean truncated = text.length() > MAX_CHARACTERS;
        final ObjectNode result = JsonNodeFactory.instance.objectNode();
        result.put("id", address.get().uri());
        result.put("title", document.get().name() + " (" + project.get().name() + ")");
        result.put("text", truncated ? text.substring(0, MAX_CHARACTERS) : text);
        result.put("url", Objects.requireNonNullElse(this.context.link(project.get().projectId(),
                document.get().id()), address.get().uri()));
        final ObjectNode metadata = result.putObject("metadata");
        metadata.put("project", project.get().name());
        metadata.put("module", document.get().moduleId());
        metadata.put("type", document.get().typeName());
        metadata.put("version", document.get().version());
        metadata.put("mimeType", read.mimeType());
        metadata.put("truncated", truncated);
        return this.context.answer(result);
    }

    /**
     * Returns the refusal of an id that names nothing the agent may read.
     *
     * @param id the id
     * @return the refusal
     */
    @NotNull
    private static ToolOutcome missing(@NotNull final String id) {
        return CoreContext.refused(DocumentResources.missing(id) + "; search answers the ids fetch reads.");
    }
}
