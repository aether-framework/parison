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
import de.splatgames.parison.server.common.names.EntryNames;
import de.splatgames.parison.server.content.asset.persistence.AssetStore;
import de.splatgames.parison.server.content.entry.service.EntryMoves;
import de.splatgames.parison.server.content.folder.dto.FolderViews;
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
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.springframework.stereotype.Component;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * The core tool {@code documents_move}: moves documents, and files, into a folder, as dragging them in the explorer
 * does.
 *
 * <p>All named entries move or none does. The agent must read each document, may change documents of its module, and
 * must see the target and be allowed to change what is in it; a name taken in the target, a type changed only through
 * its module's own tools and an entry in the trash are refused before anything runs. The explorer's move then checks
 * everything again, with the path limits and the folder rules. If the connection's settings make a move wait for
 * review, every move waits as a suggestion; a call that would store some and suggest others is refused, and files
 * cannot wait.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class DocumentsMoveTool implements CoreTool {

    /**
     * The tool's name.
     */
    @NotNull
    public static final String NAME = "documents_move";

    /**
     * The tool as agents see it.
     */
    @NotNull
    private final RegisteredTool tool = new RegisteredTool(NAME, "Move documents and files",
            "Moves documents, and files, into a folder or to the top level, as dragging them in Parison's explorer "
                    + "does. All of them move or none does. Needs the right to change documents of their modules, "
                    + "and the target folder must be one this agent sees and may change (folders_read lists them). "
                    + "Refused, with nothing changed, if a name is taken in the target, an entry is in the trash or "
                    + "unknown, a type is changed only through its module's own tools, or the move would leave a "
                    + "folder only some people see. Depending on this connection's settings the moves are stored at "
                    + "once or all wait as suggestions for review; files cannot wait, so a call with files is then "
                    + "refused. Answers each entry with its new place.",
            Schemas.object().project()
                    .strings("documents", "The ids of the documents to move, at most 200.", false,
                            EntryWork.MAX_ENTRIES, EntryWork.ID_LENGTH)
                    .strings("files", "The ids of the files to move, at most 200 with the documents.", false,
                            EntryWork.MAX_ENTRIES, EntryWork.ID_LENGTH)
                    .string("folder", "The id of the folder to move them into, or top for the top level.", true,
                            EntryWork.ID_LENGTH)
                    .flag("suggest", "Let the moves wait for review as suggestions, whatever this connection's "
                            + "settings allow; not for files.")
                    .string(HostToolRegistry.REASON, HostToolRegistry.REASON_DESCRIPTION, false,
                            EntryWork.REASON_LENGTH)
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
    public DocumentsMoveTool(@NotNull final EntryWork work, @NotNull final EntryMoves moves) {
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
     * Checks and moves the entries.
     *
     * @param call the call
     * @return the entries in their new places, or a refusal
     */
    @NotNull
    @Override
    public ToolOutcome call(@NotNull final CoreToolCall call) {
        return this.work.run(call, project -> this.move(call, project));
    }

    /**
     * Checks and moves the entries in the project.
     *
     * @param call    the call
     * @param project the project
     * @return the entries in their new places, or a refusal
     */
    @NotNull
    private ToolOutcome move(@NotNull final CoreToolCall call, @NotNull final ProjectReach project) {
        final List<UUID> documentIds = EntryWork.ids(call, "documents");
        final List<UUID> fileIds = EntryWork.ids(call, "files");
        if (documentIds.isEmpty() && fileIds.isEmpty()) {
            return CoreContext.refused("Name at least one document or file to move. Nothing was changed.");
        }
        if (documentIds.size() + fileIds.size() > EntryWork.MAX_ENTRIES) {
            return CoreContext.refused("One call moves at most " + EntryWork.MAX_ENTRIES + " entries; split the work "
                    + "into several calls. Nothing was changed.");
        }
        final UUID target = this.work.target(call, project, "folder");
        final List<EntryWork.Named> documents = new ArrayList<>();
        for (final UUID id : documentIds) {
            final EntryWork.Named document = this.work.document(call, project, id);
            DocumentRenameTool.requireChange(project, document, "move");
            this.work.freeName(project, target, "document name", document.name(), document.id());
            documents.add(document);
        }
        final List<EntryWork.Named> files = new ArrayList<>();
        final Map<UUID, AssetStore.Asset> visible = fileIds.isEmpty() ? Map.of() : this.work.files(project);
        for (final UUID id : fileIds) {
            final EntryWork.Named file = EntryWork.file(visible, id);
            this.work.freeName(project, target, "file name", file.name(), file.id());
            files.add(file);
        }
        final boolean asked = call.arguments().path("suggest").asBoolean(false);
        if (EntryWork.waits(project, Action.CHANGE, asked, documents)) {
            if (!files.isEmpty()) {
                return CoreContext.refused("Moving files cannot wait for review as a suggestion, and "
                        + (asked ? "this call asked for one" : "this connection's settings make these moves wait")
                        + "; move the files in a call of their own. Nothing was changed.");
            }
            EntryWork.requireSuggestible(documents);
            // Each suggestion is checked against the folder alone, so two of one name would both pass and the
            // second would fail only when a person accepts it.
            final Set<String> claimed = new HashSet<>();
            for (final EntryWork.Named document : documents) {
                if (!claimed.add(EntryNames.key(document.name()))) {
                    return CoreContext.refused("The name " + document.name() + " is taken in this folder by another "
                            + "document this call moves there; rename one of them first. Nothing was changed.");
                }
            }
            final ObjectNode result = JsonNodeFactory.instance.objectNode();
            final ArrayNode moved = result.putArray("entries");
            documents.forEach(document -> EntryWork.describe(moved, document, target, document.name()));
            return this.work.suggest(call, project, documents.stream().map(document -> EntryWork.edit(
                    Edit.DocumentAction.MOVE, document, target, null)).toList(), result);
        }
        if (!files.isEmpty()) {
            EntryWork.requireStructure(project, ToolIntent.CHANGE, Action.CHANGE, false, "Moving files");
        }
        final List<EntryWork.Named> all = new ArrayList<>(documents);
        all.addAll(files);
        final Map<UUID, EntryWork.Named> byId = all.stream().collect(Collectors.toMap(
                EntryWork.Named::id, Function.identity()));
        return this.work.direct(call, all.size(), () -> {
            final FolderViews.EntriesMoved moved = this.moves.move(project.projectId(), all.stream()
                    .map(entry -> new FolderViews.EntryMove(entry.kind(), entry.id(), target, entry.version()))
                    .toList(), call.actor().person());
            final ObjectNode result = JsonNodeFactory.instance.objectNode();
            final ArrayNode entries = result.putArray("entries");
            for (final FolderViews.MovedEntry entry : moved.moved()) {
                EntryWork.describe(entries, Objects.requireNonNull(byId.get(entry.id())), entry.folder(),
                        entry.name());
            }
            return result;
        });
    }
}
