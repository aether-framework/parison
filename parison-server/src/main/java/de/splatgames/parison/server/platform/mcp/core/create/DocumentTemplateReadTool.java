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
package de.splatgames.parison.server.platform.mcp.core.create;

import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.server.common.actor.ActingAs;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.platform.mcp.core.CoreContext;
import de.splatgames.parison.server.platform.mcp.core.Schemas;
import de.splatgames.parison.server.platform.mcp.tool.ProjectReach;
import de.splatgames.parison.server.platform.mcp.tool.RegisteredTool;
import de.splatgames.parison.server.platform.mcp.tool.ToolOutcome;
import de.splatgames.parison.server.platform.mcp.tool.core.CoreTool;
import de.splatgames.parison.server.platform.mcp.tool.core.CoreToolCall;
import de.splatgames.parison.server.platform.mcp.tool.EditCount;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * The core tool {@code document_template_read}: shows the content a new document of a type starts with, in the
 * type's data model and the project's languages, so an agent can fill it in and pass it to
 * {@code document_create}.
 *
 * <p>The agent needs to read the module in the project; the project must use it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class DocumentTemplateReadTool implements CoreTool {

    /**
     * The tool's name.
     */
    @NotNull
    public static final String NAME = "document_template_read";

    /**
     * The tool as agents see it.
     */
    @NotNull
    private final RegisteredTool tool = new RegisteredTool(NAME, "Read a type's empty content",
            "Answers the content a new, empty document of a module's type starts with, in the type's data model: "
                    + "the shape document_create expects as content. Name the module and type as documents_read "
                    + "reports them, such as core.dialog and dialog. Types the module makes itself, such as "
                    + "characters, take no content in document_create; for them this shows what the document holds.",
            Schemas.object().project()
                    .string("module", "The module's id, such as core.dialog.", true, 128)
                    .string("type", "The document type's name within the module, such as dialog.", true, 128)
                    .build(), null, ToolIntent.READ, false, null);

    /**
     * What every core tool needs.
     */
    @NotNull
    private final CoreContext context;

    /**
     * Knows the types and their initial content.
     */
    @NotNull
    private final DocumentService documents;

    /**
     * Creates the tool.
     *
     * @param context   what every core tool needs
     * @param documents knows the types and their initial content
     * @throws NullPointerException if an argument is {@code null}
     */
    public DocumentTemplateReadTool(@NotNull final CoreContext context, @NotNull final DocumentService documents) {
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
     * Answers the type's initial content.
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
        final String module = CoreContext.text(call, "module");
        final String type = CoreContext.text(call, "type");
        if (module == null || type == null) {
            return CoreContext.refused("Name the module and the type; documents_read reports them.");
        }
        if (!project.get().allows(module, ToolIntent.READ)) {
            return CoreContext.refused("This agent may not read the module " + module + " in this project, or the "
                    + "project does not use it.");
        }
        final JsonNode content;
        try {
            content = ActingAs.call(call.actor(), () -> this.documents.initialContent(project.get().projectId(),
                    module, type));
        } catch (final ApiException refused) {
            return CoreContext.refused(refused.getMessage() + ".");
        }
        final ObjectNode result = JsonNodeFactory.instance.objectNode();
        result.put("module", module);
        result.put("type", type);
        result.set("content", content);
        return this.context.answer(result, EditCount.NONE);
    }
}
