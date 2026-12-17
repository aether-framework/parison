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
import de.splatgames.parison.server.content.entry.service.EntryMoves;
import de.splatgames.parison.server.content.folder.dto.FolderViews;
import de.splatgames.parison.server.platform.mcp.core.CoreContext;
import de.splatgames.parison.server.platform.mcp.core.Schemas;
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
 * The core tool {@code folder_move}: moves a folder with everything in it into another folder, as dragging it in the
 * explorer does.
 *
 * <p>The agent must see the folder and the target, be allowed to change what is in both, and be allowed to change
 * documents in some module of the project; the explorer refuses a move into the folder itself or below it, a name
 * taken in the target, a move past the path limits and one that leaves a folder only some people see. A move cannot
 * wait for review.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class FolderMoveTool implements CoreTool {

    /**
     * The tool's name.
     */
    @NotNull
    public static final String NAME = "folder_move";

    /**
     * The tool as agents see it.
     */
    @NotNull
    private final RegisteredTool tool = new RegisteredTool(NAME, "Move a folder",
            "Moves a folder with everything in it into another folder or to the top level, as dragging it in "
                    + "Parison's explorer does. Needs the right to change documents in some module of the project, "
                    + "and both the folder's place and the target must be ones this agent may change (folders_read "
                    + "lists them). Refused, with nothing changed, if the target is the folder itself or lies inside "
                    + "it, the name is taken in the target, a folder is unknown, hidden or in the trash, the folders "
                    + "would nest deeper than the project allows, or this connection's settings make changes wait "
                    + "for review, since a folder cannot be a suggestion. Answers the folder in its new place.",
            Schemas.object().project()
                    .string("folder", "The id of the folder to move.", true, EntryWork.ID_LENGTH)
                    .string("parent", "The id of the folder to move it into, or top for the top level.", true,
                            EntryWork.ID_LENGTH)
                    .build(), null, ToolIntent.CHANGE, false, null);

    /**
     * What the entry tools share.
     */
    @NotNull
    private final EntryWork work;

    /**
     * Moves entries as the explorer does.
     */
    @NotNull
    private final EntryMoves moves;

    /**
     * Creates the tool.
     *
     * @param work  what the entry tools share
     * @param moves moves entries as the explorer does
     * @throws NullPointerException if an argument is {@code null}
     */
    public FolderMoveTool(@NotNull final EntryWork work, @NotNull final EntryMoves moves) {
        this.work = Objects.requireNonNull(work, "work");
        this.moves = Objects.requireNonNull(moves, "moves");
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
     * Checks and moves the folder.
     *
     * @param call the call
     * @return the folder in its new place, or a refusal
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
            final UUID parent = this.work.target(call, project, "parent");
            this.work.freeName(project, parent, "folder name", folder.name(), id);
            EntryWork.requireStructure(project, ToolIntent.CHANGE, Action.CHANGE, false, "Moving folders");
            return this.work.direct(call, 1, () -> {
                final FolderViews.MovedEntry moved = this.moves.move(project.projectId(), List.of(
                        new FolderViews.EntryMove(EntryWork.FOLDER, id, parent, folder.version())),
                        call.actor().person()).moved().getFirst();
                final ObjectNode result = JsonNodeFactory.instance.objectNode();
                result.put("folder", id.toString());
                result.put("name", moved.name());
                result.put("parent", FolderCreateTool.place(moved.folder()));
                result.put("from", FolderCreateTool.place(moved.from()));
                return result;
            });
        });
    }
}
