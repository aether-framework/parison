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
import de.splatgames.parison.server.content.asset.persistence.AssetStore;
import de.splatgames.parison.server.content.folder.dto.FolderViews;
import de.splatgames.parison.server.content.folder.service.FolderService;
import de.splatgames.parison.server.platform.mcp.core.CoreContext;
import de.splatgames.parison.server.platform.mcp.core.Schemas;
import de.splatgames.parison.server.platform.mcp.tool.HostToolRegistry;
import de.splatgames.parison.server.platform.mcp.tool.ProjectReach;
import de.splatgames.parison.server.platform.mcp.tool.RegisteredTool;
import de.splatgames.parison.server.platform.mcp.tool.ToolOutcome;
import de.splatgames.parison.server.platform.mcp.tool.core.CoreTool;
import de.splatgames.parison.server.platform.mcp.tool.core.CoreToolCall;
import de.splatgames.parison.server.workspace.project.permission.Action;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.stereotype.Component;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * The core tool {@code documents_trash}: moves documents, and files, to the trash, as deleting them in the explorer
 * does. The trash keeps them for a day: within it {@code documents_restore} brings them back, with their ids, history
 * and the texts translation tables keep for them; after it they can no longer be brought back, and the next deletion
 * in Parison removes them for good.
 *
 * <p>All named entries go or none does. The agent must read each document and may delete documents of its module; an
 * entry in the trash, a type changed only through its module's own tools, a document other documents are built on and
 * a file documents outside the call use are refused. The connection's settings decide whether the deletion is stored
 * at once or waits for review; files cannot wait.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class DocumentsTrashTool implements CoreTool {

    /**
     * The tool's name.
     */
    @NotNull
    public static final String NAME = "documents_trash";

    /**
     * The tool as agents see it.
     */
    @NotNull
    private final RegisteredTool tool = new RegisteredTool(NAME, "Move documents and files to the trash",
            "Moves documents, and files, to the project's trash, as deleting them in Parison's explorer does. "
                    + "All of them go or none does. The trash keeps them for a day: within it documents_restore "
                    + "brings them back with their ids, history and texts; after it they can no longer be brought "
                    + "back and are deleted for good. Needs the right to delete "
                    + "documents of their modules. Refused, with nothing changed, if an entry is in the trash or "
                    + "unknown, a type is changed only through its module's own tools, another document is built on "
                    + "one of them, or a document outside the call uses one of the files. Depending on this "
                    + "connection's settings the deletion is stored at once or waits as suggestions for review; files "
                    + "cannot wait, so a call with files is then refused. Answers the deletion's id.",
            Schemas.object().project()
                    .strings("documents", "The ids of the documents to move to the trash, at most 200.", false,
                            EntryWork.MAX_ENTRIES, EntryWork.ID_LENGTH)
                    .strings("files", "The ids of the files to move to the trash, at most 200 with the documents.",
                            false, EntryWork.MAX_ENTRIES, EntryWork.ID_LENGTH)
                    .flag("suggest", "Let the deletion wait for review as suggestions, whatever this connection's "
                            + "settings allow; not for files.")
                    .string(HostToolRegistry.REASON, HostToolRegistry.REASON_DESCRIPTION, false,
                            EntryWork.REASON_LENGTH)
                    .build(), null, ToolIntent.DELETE, false, null);

    /**
     * What the entry tools share.
     */
    @NotNull
    private final EntryWork work;

    /**
     * Deletes entries as the explorer does.
     */
    @NotNull
    private final FolderService folders;

    /**
     * Creates the tool.
     *
     * @param work    what the entry tools share
     * @param folders deletes entries as the explorer does
     * @throws NullPointerException if an argument is {@code null}
     */
    public DocumentsTrashTool(@NotNull final EntryWork work, @NotNull final FolderService folders) {
        this.work = Objects.requireNonNull(work, "work");
        this.folders = Objects.requireNonNull(folders, "folders");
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
     * Checks and trashes the entries.
     *
     * @param call the call
     * @return the deletion, or a refusal
     */
    @NotNull
    @Override
    public ToolOutcome call(@NotNull final CoreToolCall call) {
        return this.work.run(call, project -> this.trash(call, project));
    }

    /**
     * Checks and trashes the entries in the project.
     *
     * @param call    the call
     * @param project the project
     * @return the deletion, or a refusal
     */
    @NotNull
    private ToolOutcome trash(@NotNull final CoreToolCall call, @NotNull final ProjectReach project) {
        final List<UUID> documentIds = EntryWork.ids(call, "documents");
        final List<UUID> fileIds = EntryWork.ids(call, "files");
        if (documentIds.isEmpty() && fileIds.isEmpty()) {
            return CoreContext.refused("Name at least one document or file to move to the trash. Nothing was "
                    + "changed.");
        }
        if (documentIds.size() + fileIds.size() > EntryWork.MAX_ENTRIES) {
            return CoreContext.refused("One call moves at most " + EntryWork.MAX_ENTRIES + " entries to the trash; "
                    + "split the work into several calls. Nothing was changed.");
        }
        final List<EntryWork.Named> documents = new ArrayList<>();
        for (final UUID id : documentIds) {
            final EntryWork.Named document = this.work.document(call, project, id);
            requireDelete(project, document);
            documents.add(document);
        }
        final List<EntryWork.Named> files = new ArrayList<>();
        final Map<UUID, AssetStore.Asset> visible = fileIds.isEmpty() ? Map.of() : this.work.files(project);
        for (final UUID id : fileIds) {
            files.add(EntryWork.file(visible, id));
        }
        final boolean asked = call.arguments().path("suggest").asBoolean(false);
        final ObjectNode result = JsonNodeFactory.instance.objectNode();
        final ArrayNode trashed = result.putArray("entries");
        if (EntryWork.waits(project, Action.DELETE, asked, documents)) {
            if (!files.isEmpty()) {
                return CoreContext.refused("Moving files to the trash cannot wait for review as a suggestion, and "
                        + (asked ? "this call asked for one" : "this connection's settings make these deletions "
                        + "wait") + "; trash the files in a call of their own. Nothing was changed.");
            }
            EntryWork.requireSuggestible(documents);
            documents.forEach(document -> EntryWork.describe(trashed, document, document.folder(), document.name()));
            return this.work.suggest(call, project, documents.stream().map(document -> EntryWork.edit(
                    Edit.DocumentAction.DELETE, document, null, null)).toList(), result);
        }
        if (!files.isEmpty()) {
            EntryWork.requireStructure(project, ToolIntent.DELETE, Action.DELETE, false,
                    "Moving files to the trash");
        }
        final List<EntryWork.Named> all = new ArrayList<>(documents);
        all.addAll(files);
        return this.work.direct(call, all.size(), () -> {
            final FolderViews.EntriesDeleted deleted = this.folders.deleteEntries(project.projectId(),
                    EntryWork.references(all), call.actor().person());
            all.forEach(entry -> EntryWork.describe(trashed, entry, entry.folder(), entry.name()));
            result.put("deletion", deleted.deletion().toString());
            return result;
        });
    }

    /**
     * Refuses the deletion of a document whose module the agent may not delete in.
     *
     * @param project  the project
     * @param document the document
     * @throws EntryWork.Refused if the agent may not
     */
    static void requireDelete(@NotNull final ProjectReach project, @NotNull final EntryWork.Named document) {
        final String module = Objects.requireNonNull(document.place()).moduleId();
        if (!project.allows(module, ToolIntent.DELETE) || !project.access().may(Action.DELETE, document.place())) {
            throw new EntryWork.Refused("This agent may not move the document " + document.name() + " to the trash: "
                    + "that needs the right to delete documents of the module " + module + " where it is. Its person "
                    + "can allow that on the Agents page in Parison. Nothing was changed.");
        }
    }
}
