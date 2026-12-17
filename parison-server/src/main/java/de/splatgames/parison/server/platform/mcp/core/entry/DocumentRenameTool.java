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
package de.splatgames.parison.server.platform.mcp.core.entry;

import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.module.api.tool.edit.Edit;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.platform.mcp.core.CoreContext;
import de.splatgames.parison.server.platform.mcp.core.Schemas;
import de.splatgames.parison.server.platform.mcp.tool.HostToolRegistry;
import de.splatgames.parison.server.platform.mcp.tool.ProjectReach;
import de.splatgames.parison.server.platform.mcp.tool.RegisteredTool;
import de.splatgames.parison.server.platform.mcp.tool.ToolOutcome;
import de.splatgames.parison.server.platform.mcp.tool.core.CoreTool;
import de.splatgames.parison.server.platform.mcp.tool.core.CoreToolCall;
import de.splatgames.parison.server.workspace.project.permission.Action;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.stereotype.Component;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * The core tool {@code document_rename}: renames a document, as renaming it in the explorer does.
 *
 * <p>The agent must read the document and may change documents of its module where it is; an invalid name, a name
 * taken in the folder, a type changed only through its module's own tools and a document in the trash are refused
 * before anything runs. The connection's settings decide whether the renaming is stored at once or waits for review.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class DocumentRenameTool implements CoreTool {

    /**
     * The tool's name.
     */
    @NotNull
    public static final String NAME = "document_rename";

    /**
     * The tool as agents see it.
     */
    @NotNull
    private final RegisteredTool tool = new RegisteredTool(NAME, "Rename a document",
            "Renames a document, as renaming it in Parison's explorer does. Needs the right to change documents of "
                    + "its module. Refused, with nothing changed, if the name is not a valid name or is taken in the "
                    + "document's folder, the document is in the trash or unknown, or its type is changed only "
                    + "through its module's own tools. Depending on this connection's settings the renaming is "
                    + "stored at once or waits as a suggestion for review. Answers the document with its new name.",
            Schemas.object().project()
                    .string("document", "The id of the document to rename.", true, EntryWork.ID_LENGTH)
                    .string("name", "The new name as people see it in the explorer.", true, EntryWork.NAME_LENGTH)
                    .flag("suggest", "Let the renaming wait for review as a suggestion, whatever this connection's "
                            + "settings allow.")
                    .string(HostToolRegistry.REASON, HostToolRegistry.REASON_DESCRIPTION, false,
                            EntryWork.REASON_LENGTH)
                    .build(), null, ToolIntent.CHANGE, false, null);

    /**
     * What the entry tools share.
     */
    @NotNull
    private final EntryWork work;

    /**
     * Renames documents as the explorer does.
     */
    @NotNull
    private final DocumentService documents;

    /**
     * Creates the tool.
     *
     * @param work      what the entry tools share
     * @param documents renames documents as the explorer does
     * @throws NullPointerException if an argument is {@code null}
     */
    public DocumentRenameTool(@NotNull final EntryWork work, @NotNull final DocumentService documents) {
        this.work = Objects.requireNonNull(work, "work");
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
     * Checks and renames the document.
     *
     * @param call the call
     * @return the document with its new name, or a refusal
     */
    @NotNull
    @Override
    public ToolOutcome call(@NotNull final CoreToolCall call) {
        return this.work.run(call, project -> this.rename(call, project));
    }

    /**
     * Refuses a change of a document whose module the agent may not change.
     *
     * @param project  the project
     * @param document the document
     * @param verb     what the agent wants, such as {@code move}
     * @throws EntryWork.Refused if the agent may not
     */
    static void requireChange(@NotNull final ProjectReach project,
                              @NotNull final EntryWork.Named document,
                              @NotNull final String verb) {
        final String module = Objects.requireNonNull(document.place()).moduleId();
        if (!project.allows(module, ToolIntent.CHANGE) || !project.access().may(Action.CHANGE, document.place())) {
            throw new EntryWork.Refused("This agent may not " + verb + " the document " + document.name() + ": that "
                    + "needs the right to change documents of the module " + module + " where it is. Its person can "
                    + "allow that on the Agents page in Parison. Nothing was changed.");
        }
    }

    /**
     * Checks and renames the document in the project.
     *
     * @param call    the call
     * @param project the project
     * @return the document with its new name, or a refusal
     */
    @NotNull
    private ToolOutcome rename(@NotNull final CoreToolCall call, @NotNull final ProjectReach project) {
        final UUID id = CoreContext.id(call, "document").orElse(null);
        if (id == null) {
            return CoreContext.refused("Name the document by its id. Nothing was changed.");
        }
        final EntryWork.Named document = this.work.document(call, project, id);
        requireChange(project, document, "rename");
        final String name = this.work.freeName(project, document.folder(), "document name",
                CoreContext.text(call, "name"), document.id());
        final ObjectNode result = JsonNodeFactory.instance.objectNode();
        result.put("document", id.toString());
        result.put("name", name);
        result.put("before", document.name());
        if (EntryWork.waits(project, Action.CHANGE, call.arguments().path("suggest").asBoolean(false),
                List.of(document))) {
            EntryWork.requireSuggestible(List.of(document));
            return this.work.suggest(call, project, List.of(EntryWork.edit(Edit.DocumentAction.RENAME, document,
                    null, name)), result);
        }
        return this.work.direct(call, 1, () -> {
            final DocumentEntity renamed = this.documents.rename(project.projectId(), id, name, document.version(),
                    call.actor().person());
            result.put("name", renamed.name());
            return result;
        });
    }
}
