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

package de.splatgames.parison.server.platform.mcp.core.document;

import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.server.common.actor.ActingAs;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.document.patch.JsonPaths;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.service.DocumentContent;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.platform.mcp.content.document.DocumentAddress;
import de.splatgames.parison.server.platform.mcp.core.CoreContext;
import de.splatgames.parison.server.platform.mcp.core.Schemas;
import de.splatgames.parison.server.platform.mcp.tool.ProjectReach;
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
 * The core tool {@code document_read}: a document's content as Parison stores it, whole or one value by its path.
 *
 * <p>The content is read as the agent, so a document it may not read is refused exactly as one that does not exist,
 * and pending suggestions are never part of it. A document stored in parts, such as a map, is read with its head
 * alone; its parts are read with {@code document_parts_read}. A content longer than {@value #MAX_CHARACTERS}
 * characters is not answered whole: the answer says so, and the agent reads a path or the parts instead, so no answer
 * overruns what a model can take in. The version the answer names is the one a later change is checked against.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class DocumentReadTool implements CoreTool {

    /**
     * The tool's name.
     */
    @NotNull
    public static final String NAME = "document_read";

    /**
     * The most characters of JSON one answer holds, about 25,000 tokens.
     */
    public static final int MAX_CHARACTERS = 100_000;

    /**
     * The tool as agents see it.
     */
    @NotNull
    private final RegisteredTool tool = new RegisteredTool(NAME, "Read a document",
            "Reads the content of one document as JSON, whole or the value at one path such as "
                    + "/entries/{id}/texts/ja/text. Values are exactly as stored; a change names the value it "
                    + "replaces exactly as read here. For a document stored in parts, such as a map, the head is "
                    + "returned and the parts are read with document_parts_read.",
            Schemas.object().project()
                    .string("document", "The document's id, as documents_read lists it.", true, 64)
                    .string("path", "The path of one value inside the content, such as /entries/{id}/texts/ja/text; "
                            + "an element of a list with ids is written as its id in braces. Absent for the whole "
                            + "content.", false, 2000)
                    .build(), null, ToolIntent.READ, true, null);

    /**
     * What every core tool needs.
     */
    @NotNull
    private final CoreContext context;

    /**
     * Reads documents as the agent.
     */
    @NotNull
    private final DocumentService documents;

    /**
     * Creates the tool.
     *
     * @param context   what every core tool needs
     * @param documents reads documents as the agent
     * @throws NullPointerException if an argument is {@code null}
     */
    public DocumentReadTool(@NotNull final CoreContext context, @NotNull final DocumentService documents) {
        this.context = Objects.requireNonNull(context, "context");
        this.documents = Objects.requireNonNull(documents, "documents");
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
     * Reads a document or one of its values.
     *
     * @param call the call
     * @return the content, or a refusal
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
        final String pathText = CoreContext.text(call, "path");
        final DocumentPath path;
        try {
            path = pathText == null ? DocumentPath.ROOT : DocumentPath.parse(pathText);
        } catch (final IllegalArgumentException malformed) {
            return CoreContext.refused("The path " + pathText + " is malformed: " + malformed.getMessage());
        }
        final DocumentContent content;
        try {
            content = ActingAs.call(call.actor(), () -> this.documents.read(project.get().projectId(), id.get(),
                    call.actor().person(), true));
        } catch (final ApiException refused) {
            return refused.status().value() == 404 ? CoreContext.noDocument(named) : CoreContext.refused(refused);
        }
        final DocumentEntity document = content.document();
        final ObjectNode result = JsonNodeFactory.instance.objectNode();
        result.put("document", document.id().toString());
        result.put("name", document.name());
        result.put("module", document.moduleId());
        result.put("type", document.typeName());
        result.put("version", document.version());
        result.put("storedInParts", content.headOnly());
        result.put("uri", DocumentAddress.json(document.projectId(), document.id()).uri());
        if (path.isRoot()) {
            if (this.context.json().writeValueAsString(content.content()).length() > MAX_CHARACTERS) {
                return CoreContext.refused("The document " + document.name() + " is too large to read whole here; "
                        + "read one path at a time" + (content.headOnly() ? ", and its parts with "
                        + "document_parts_read" : "") + ".");
            }
            result.set("content", content.content());
            return this.context.answer(result);
        }
        final JsonNode value = JsonPaths.valueAt(content.content(), path);
        result.put("path", path.toString());
        result.put("present", value != null);
        if (value != null) {
            if (this.context.json().writeValueAsString(value).length() > MAX_CHARACTERS) {
                return CoreContext.refused("The value at " + path + " is too large to read whole; read a path "
                        + "below it.");
            }
            result.set("value", value);
        }
        return this.context.answer(result);
    }
}
