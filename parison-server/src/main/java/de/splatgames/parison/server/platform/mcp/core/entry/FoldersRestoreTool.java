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
import de.splatgames.parison.server.platform.mcp.core.CoreContext;
import de.splatgames.parison.server.platform.mcp.core.Schemas;
import de.splatgames.parison.server.platform.mcp.tool.RegisteredTool;
import de.splatgames.parison.server.platform.mcp.tool.ToolOutcome;
import de.splatgames.parison.server.platform.mcp.tool.core.CoreTool;
import de.splatgames.parison.server.platform.mcp.tool.core.CoreToolCall;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.stereotype.Component;

/**
 * The core tool {@code folders_restore}: brings folders back from the trash with everything that went with them, as
 * the explorer's undo of a deletion does.
 *
 * <p>For each named folder the newest deletion that keeps it is undone whole, the deletion of one folder made in the
 * explorer as well as one of several entries. Only the agent's person's own deletions, at most a day old, can be
 * undone, and the agent must be allowed to add documents of every module that comes back. Restoring cannot wait for
 * review. What a deletion moved up and was renamed or moved elsewhere since keeps that change, and the answer
 * says so as far as the agent sees it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class FoldersRestoreTool implements CoreTool {

    /**
     * The tool's name.
     */
    @NotNull
    public static final String NAME = "folders_restore";

    /**
     * The tool as agents see it.
     */
    @NotNull
    private final RegisteredTool tool = new RegisteredTool(NAME, "Restore folders from the trash",
            "Brings folders back from the project's trash with everything that went with them, as undoing their "
                    + "deletion in Parison's explorer does: each comes back where it was, with a number added to its "
                    + "name if the name was taken meanwhile. All of it comes back or nothing does. Works for "
                    + "deletions this agent's person made, for a day; after it the trash deletes them for good. Needs "
                    + "the right to add documents of every module that comes back, types changed only through their "
                    + "module's own tools included, and in some module for the folders and files; a deletion that "
                    + "kept a folder's documents moves them back into it, which needs the right to change each of "
                    + "them directly. Every folder, document and file that comes back counts against this agent's "
                    + "hourly limit of changes. Refused, with nothing changed, if "
                    + "a folder is not in the trash or its deletion is older than a day or someone else's, or if this "
                    + "connection's settings make adding wait for review, since a restore cannot be a suggestion. "
                    + "Answers the deletions undone and how much came back. A deletion that kept a folder's "
                    + "contents is undone without undoing what was changed since: what was renamed after it moves "
                    + "back with its new name and is listed under kept, and what was moved elsewhere stays there and "
                    + "is counted under stayedElsewhere; what this agent does not see, or what is gone, is only "
                    + "counted under notListed.",
            Schemas.object().project()
                    .strings("folders", "The ids of the folders to bring back, at most 200.", true,
                            EntryWork.MAX_ENTRIES, EntryWork.ID_LENGTH)
                    .build(), null, ToolIntent.ADD, false, null);

    /**
     * What the entry tools share.
     */
    @NotNull
    private final EntryWork work;

    /**
     * Creates the tool.
     *
     * @param work what the entry tools share
     * @throws NullPointerException if {@code work} is {@code null}
     */
    public FoldersRestoreTool(@NotNull final EntryWork work) {
        this.work = Objects.requireNonNull(work, "work");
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
     * Brings the folders back.
     *
     * @param call the call
     * @return what came back, or a refusal
     */
    @NotNull
    @Override
    public ToolOutcome call(@NotNull final CoreToolCall call) {
        return this.work.run(call, project -> {
            final List<UUID> folders = EntryWork.ids(call, "folders");
            if (folders.isEmpty()) {
                return CoreContext.refused("Name at least one folder to restore. Nothing was changed.");
            }
            final Map<UUID, String> named = new LinkedHashMap<>();
            folders.forEach(id -> named.put(id, EntryWork.FOLDER));
            return this.work.restore(call, project, named);
        });
    }
}
