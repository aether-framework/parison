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
import de.splatgames.parison.server.content.folder.service.FolderService;
import de.splatgames.parison.server.platform.mcp.core.CoreContext;
import de.splatgames.parison.server.platform.mcp.core.Schemas;
import de.splatgames.parison.server.platform.mcp.tool.RegisteredTool;
import de.splatgames.parison.server.platform.mcp.tool.ToolOutcome;
import de.splatgames.parison.server.platform.mcp.tool.core.CoreTool;
import de.splatgames.parison.server.platform.mcp.tool.core.CoreToolCall;
import de.splatgames.parison.server.workspace.project.permission.Action;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.stereotype.Component;

/**
 * The core tool {@code folder_rename}: renames a folder, as renaming it in the explorer does.
 *
 * <p>The agent must see the folder and be allowed to change what is in the folder it sits in, and must be allowed to
 * change documents in some module of the project; the name must be valid and free there. A renaming cannot wait for
 * review.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class FolderRenameTool implements CoreTool {

    /**
     * The tool's name.
     */
    @NotNull
    public static final String NAME = "folder_rename";

    /**
     * The tool as agents see it.
     */
    @NotNull
    private final RegisteredTool tool = new RegisteredTool(NAME, "Rename a folder",
            "Renames a folder of the project's explorer, as renaming it in the explorer does. Needs the right to "
                    + "change documents in some module of the project, and the folder it sits in must be one this "
                    + "agent may change. Refused, with nothing changed, if the name is not a valid name or is taken "
                    + "next to it, the folder is unknown, hidden or in the trash, or this connection's settings make "
                    + "changes wait for review, since a folder cannot be a suggestion. Answers the folder.",
            Schemas.object().project()
                    .string("folder", "The id of the folder to rename.", true, EntryWork.ID_LENGTH)
                    .string("name", "The new name as people see it in the explorer.", true, EntryWork.NAME_LENGTH)
                    .build(), null, ToolIntent.CHANGE, false, null);

    /**
     * What the entry tools share.
     */
    @NotNull
    private final EntryWork work;

    /**
     * Renames folders as the explorer does.
     */
    @NotNull
    private final FolderService folders;

    /**
     * Creates the tool.
     *
     * @param work    what the entry tools share
     * @param folders renames folders as the explorer does
     * @throws NullPointerException if an argument is {@code null}
     */
    public FolderRenameTool(@NotNull final EntryWork work, @NotNull final FolderService folders) {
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
     * Checks and renames the folder.
     *
     * @param call the call
     * @return the folder, or a refusal
     */
    @NotNull
    @Override
    public ToolOutcome call(@NotNull final CoreToolCall call) {
        return this.work.run(call, project -> {
            final UUID id = CoreContext.id(call, "folder").orElse(null);
            if (id == null) {
                return CoreContext.refused("Name the folder by its id; folders_read lists them. Nothing was "
                        + "changed.");
            }
            final EntryWork.Named folder = this.work.folder(project, id);
            final String name = this.work.freeName(project, folder.folder(), "folder name",
                    call.arguments().path("name").asString(null), id);
            EntryWork.requireStructure(project, ToolIntent.CHANGE, Action.CHANGE, false, "Renaming folders");
            return this.work.direct(call, 1, () -> FolderCreateTool.describe(project, this.folders.change(
                    project.projectId(), id, name, false, null, folder.version(), call.actor().person())));
        });
    }
}
