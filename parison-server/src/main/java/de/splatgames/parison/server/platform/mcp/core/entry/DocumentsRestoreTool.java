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
 * The core tool {@code documents_restore}: brings documents, and files, back from the trash, as the explorer's undo of
 * a deletion does.
 *
 * <p>For each named entry the newest deletion that keeps it is undone whole, so what went with it in that deletion
 * comes back too, each into the folder it was in, with a number added to its name if the name was taken meanwhile;
 * the platform brings back what other documents, such as translation tables, keep for it. Only the agent's person's
 * own deletions, at most a day old, can be undone, and the agent must be allowed to add documents of every module
 * that comes back. Restoring cannot wait for review.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class DocumentsRestoreTool implements CoreTool {

    /**
     * The tool's name.
     */
    @NotNull
    public static final String NAME = "documents_restore";

    /**
     * The tool as agents see it.
     */
    @NotNull
    private final RegisteredTool tool = new RegisteredTool(NAME, "Restore documents and files from the trash",
            "Brings documents, and files, back from the project's trash, as undoing their deletion in Parison's "
                    + "explorer does: the whole deletion that took each of them comes back, everything that went "
                    + "with it included, each into the folder it was in, with a number added to its name if the name "
                    + "was taken meanwhile. All of it comes back or nothing does. Works for deletions this agent's "
                    + "person made, for a day; after it the trash deletes them for good. Needs the right to add "
                    + "documents of every module that comes back, types changed only through their module's own "
                    + "tools included, and to change directly any document a folder's undo moves back into it. "
                    + "Every folder, document and file that comes back counts against this agent's hourly limit of "
                    + "changes. "
                    + "Refused, with nothing changed, if an entry is not in the trash or its deletion is older than a "
                    + "day or someone else's, or if this connection's settings make adding wait for review, since a "
                    + "restore cannot be a suggestion. Answers the deletions undone and how much came back.",
            Schemas.object().project()
                    .strings("documents", "The ids of the documents to bring back, at most 200.", false,
                            EntryWork.MAX_ENTRIES, EntryWork.ID_LENGTH)
                    .strings("files", "The ids of the files to bring back, at most 200 with the documents.", false,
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
    public DocumentsRestoreTool(@NotNull final EntryWork work) {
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
     * Brings the entries back.
     *
     * @param call the call
     * @return what came back, or a refusal
     */
    @NotNull
    @Override
    public ToolOutcome call(@NotNull final CoreToolCall call) {
        return this.work.run(call, project -> {
            final List<UUID> documents = EntryWork.ids(call, "documents");
            final List<UUID> files = EntryWork.ids(call, "files");
            if (documents.size() + files.size() > EntryWork.MAX_ENTRIES) {
                return CoreContext.refused("One call restores at most " + EntryWork.MAX_ENTRIES + " entries; split "
                        + "the work into several calls. Nothing was changed.");
            }
            final Map<UUID, String> named = new LinkedHashMap<>();
            documents.forEach(id -> named.put(id, EntryWork.DOCUMENT));
            files.forEach(id -> named.put(id, EntryWork.FILE));
            return this.work.restore(call, project, named);
        });
    }
}
