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
import de.splatgames.parison.server.content.folder.dto.FolderViews;
import de.splatgames.parison.server.content.folder.service.FolderService;
import de.splatgames.parison.server.platform.mcp.core.Schemas;
import de.splatgames.parison.server.platform.mcp.tool.ProjectReach;
import de.splatgames.parison.server.platform.mcp.tool.RegisteredTool;
import de.splatgames.parison.server.platform.mcp.tool.ToolOutcome;
import de.splatgames.parison.server.platform.mcp.tool.core.CoreTool;
import de.splatgames.parison.server.platform.mcp.tool.core.CoreToolCall;
import de.splatgames.parison.server.workspace.project.permission.Action;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.stereotype.Component;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * The core tool {@code folder_create}: creates a folder, as the explorer's new folder does.
 *
 * <p>The agent must see the parent and be allowed to change what is in it, and must be allowed to add documents in
 * some module of the project; the name must be valid and free in the parent, and the explorer's path limits hold.
 * A folder cannot wait for review, so a connection whose settings make adding wait in every module is refused.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class FolderCreateTool implements CoreTool {

    /**
     * The tool's name.
     */
    @NotNull
    public static final String NAME = "folder_create";

    /**
     * The tool as agents see it.
     */
    @NotNull
    private final RegisteredTool tool = new RegisteredTool(NAME, "Create a folder",
            "Creates a folder in the project's explorer, at the top level or inside a folder this agent sees and may "
                    + "change (folders_read lists them), as the explorer's new folder does. Needs the right to add "
                    + "documents in some module of the project. Refused, with nothing changed, if the name is not a "
                    + "valid name or is taken in the parent, the parent is unknown, hidden or in the trash, the "
                    + "folders would nest deeper than the project allows, or this connection's settings make adding "
                    + "wait for review, since a folder cannot be a suggestion. Answers the new folder's id.",
            Schemas.object().project()
                    .string("name", "The new folder's name as people see it in the explorer.", true,
                            EntryWork.NAME_LENGTH)
                    .string("parent", "The id of the folder to create it in, or top for the top level; top when "
                            + "absent.", false, EntryWork.ID_LENGTH)
                    .build(), null, ToolIntent.ADD, false, null);

    /**
     * What the entry tools share.
     */
    @NotNull
    private final EntryWork work;

    /**
     * Creates folders as the explorer does.
     */
    @NotNull
    private final FolderService folders;

    /**
     * Creates the tool.
     *
     * @param work    what the entry tools share
     * @param folders creates folders as the explorer does
     * @throws NullPointerException if an argument is {@code null}
     */
    public FolderCreateTool(@NotNull final EntryWork work, @NotNull final FolderService folders) {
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
     * Checks and creates the folder.
     *
     * @param call the call
     * @return the new folder, or a refusal
     */
    @NotNull
    @Override
    public ToolOutcome call(@NotNull final CoreToolCall call) {
        return this.work.run(call, project -> {
            final UUID parent = this.work.target(call, project, "parent");
            final String name = this.work.freeName(project, parent, "folder name",
                    call.arguments().path("name").asString(null), null);
            EntryWork.requireStructure(project, ToolIntent.ADD, Action.ADD, false, "Creating folders");
            return this.work.direct(call, 1, () -> describe(project, this.folders.create(project.projectId(),
                    parent, name, call.actor().person())));
        });
    }

    /**
     * Writes a folder for the agent.
     *
     * @param project the project
     * @param folder  the folder
     * @return the description
     */
    @NotNull
    static ObjectNode describe(@NotNull final ProjectReach project, @NotNull final FolderViews.Folder folder) {
        final ObjectNode result = JsonNodeFactory.instance.objectNode();
        result.put("folder", folder.id().toString());
        result.put("name", folder.name());
        result.put("parent", place(folder.parent()));
        result.put("project", project.projectId().toString());
        return result;
    }

    /**
     * Returns the value that names a folder, {@code top} for the top level.
     *
     * @param folder the folder, or {@code null} for the top level
     * @return the value
     */
    @NotNull
    static String place(@Nullable final UUID folder) {
        return folder == null ? EntryWork.TOP : folder.toString();
    }
}
