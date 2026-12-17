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
import de.splatgames.parison.server.content.document.persistence.DocumentRepository;
import de.splatgames.parison.server.content.folder.dto.FolderViews;
import de.splatgames.parison.server.content.folder.persistence.FolderEntity;
import de.splatgames.parison.server.content.folder.service.FolderService;
import de.splatgames.parison.server.platform.mcp.core.CoreContext;
import de.splatgames.parison.server.platform.mcp.core.Schemas;
import de.splatgames.parison.server.platform.mcp.tool.ProjectReach;
import de.splatgames.parison.server.platform.mcp.tool.RegisteredTool;
import de.splatgames.parison.server.platform.mcp.tool.ToolOutcome;
import de.splatgames.parison.server.platform.mcp.tool.core.CoreTool;
import de.splatgames.parison.server.platform.mcp.tool.core.CoreToolCall;
import de.splatgames.parison.server.workspace.project.permission.Action;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.stereotype.Component;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * The core tool {@code folders_trash}: moves folders with everything in them to the trash, as deleting them in the
 * explorer does. The trash keeps them for a day: within it {@code folders_restore} brings them back with their
 * contents; after it they can no longer be brought back, and the next deletion in Parison removes them for good. Every
 * folder, document and file the deletion takes counts against the agent's hourly limit of changes.
 *
 * <p>All named folders go or none does. The agent must see each folder and may change what is in it, and must be
 * allowed to delete every document inside; a document of a type changed only through its module's own tools inside
 * refuses the call, as does one that documents outside are built on. A deletion of folders cannot wait for review.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class FoldersTrashTool implements CoreTool {

    /**
     * The tool's name.
     */
    @NotNull
    public static final String NAME = "folders_trash";

    /**
     * The tool as agents see it.
     */
    @NotNull
    private final RegisteredTool tool = new RegisteredTool(NAME, "Move folders to the trash",
            "Moves folders with everything in them to the project's trash, as deleting them in Parison's explorer "
                    + "does. All of them go or none does. The trash keeps them for a day: within it folders_restore "
                    + "brings them back with their contents; after it they can no longer be brought back and are "
                    + "deleted for good. Every folder, document and file taken counts against this agent's hourly "
                    + "limit of changes. Needs the right to delete documents in some "
                    + "module of the project and of every document inside. Refused, with nothing changed, if a folder "
                    + "is unknown, hidden or in the trash, something inside is hidden from this agent or of a type "
                    + "changed only through its module's own tools, another document is built on a document inside, "
                    + "or this connection's settings make deletions wait for review, since a folder cannot be a "
                    + "suggestion. Answers the deletion's id and what went.",
            Schemas.object().project()
                    .strings("folders", "The ids of the folders to move to the trash, at most 200.", true,
                            EntryWork.MAX_ENTRIES, EntryWork.ID_LENGTH)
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
     * Lists the documents inside the folders.
     */
    @NotNull
    private final DocumentRepository documents;

    /**
     * Creates the tool.
     *
     * @param work      what the entry tools share
     * @param folders   deletes entries as the explorer does
     * @param documents lists the documents inside the folders
     * @throws NullPointerException if an argument is {@code null}
     */
    public FoldersTrashTool(@NotNull final EntryWork work,
                            @NotNull final FolderService folders,
                            @NotNull final DocumentRepository documents) {
        this.work = Objects.requireNonNull(work, "work");
        this.folders = Objects.requireNonNull(folders, "folders");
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
     * Checks and trashes the folders.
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
     * Checks and trashes the folders in the project.
     *
     * @param call    the call
     * @param project the project
     * @return the deletion, or a refusal
     */
    @NotNull
    private ToolOutcome trash(@NotNull final CoreToolCall call, @NotNull final ProjectReach project) {
        final List<UUID> ids = EntryWork.ids(call, "folders");
        if (ids.isEmpty()) {
            return CoreContext.refused("Name at least one folder to move to the trash. Nothing was changed.");
        }
        final List<EntryWork.Named> named = new ArrayList<>();
        for (final UUID id : ids) {
            named.add(this.work.folder(project, id));
        }
        EntryWork.requireStructure(project, ToolIntent.DELETE, Action.DELETE, false, "Moving folders to the trash");
        final Set<UUID> below = this.below(project, ids);
        final List<EntryWork.Named> inside = this.work.inside(call, project,
                this.documents.findByFolderIdInOrderByIdAsc(below));
        for (final EntryWork.Named checked : inside) {
            DocumentsTrashTool.requireDelete(project, checked);
            if (project.access().mustSuggest(Action.DELETE, Objects.requireNonNull(checked.place()))) {
                return CoreContext.refused("Moving folders to the trash cannot wait for review as a suggestion, and "
                        + "this connection's settings make deleting " + checked.name() + " inside wait. A person can "
                        + "do it in Parison's explorer. Nothing was changed.");
            }
        }
        // Every folder, document and file the deletion takes counts against the hourly limit of changes.
        final long files = this.work.files(project).values().stream()
                .filter(file -> file.folderId() != null && below.contains(file.folderId())).count();
        final int changes = (int) Math.min(Integer.MAX_VALUE, below.size() + inside.size() + files);
        return this.work.direct(call, changes, () -> {
            final FolderViews.EntriesDeleted deleted = this.folders.deleteEntries(project.projectId(),
                    EntryWork.references(named), call.actor().person());
            final ObjectNode result = JsonNodeFactory.instance.objectNode();
            final ArrayNode trashed = result.putArray("entries");
            named.forEach(folder -> EntryWork.describe(trashed, folder, folder.folder(), folder.name()));
            result.put("deletion", deleted.deletion().toString());
            result.put("folders", deleted.folders());
            result.put("documents", deleted.documents());
            result.put("files", deleted.files());
            return result;
        });
    }

    /**
     * Returns the folders and every folder below them that the agent sees.
     *
     * @param project the project
     * @param roots   the folders
     * @return the folders and those below them
     */
    @NotNull
    private Set<UUID> below(@NotNull final ProjectReach project, @NotNull final List<UUID> roots) {
        final Set<UUID> found = new LinkedHashSet<>(roots);
        final List<FolderEntity> visible = project.access().folders().visibleFolders();
        boolean grew = true;
        while (grew) {
            grew = false;
            for (final FolderEntity folder : visible) {
                if (folder.parentId() != null && found.contains(folder.parentId()) && found.add(folder.id())) {
                    grew = true;
                }
            }
        }
        return found;
    }

}
