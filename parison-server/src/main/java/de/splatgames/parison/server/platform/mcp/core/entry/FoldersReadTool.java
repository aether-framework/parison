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
import de.splatgames.parison.server.common.actor.ActingAs;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.folder.dto.FolderViews;
import de.splatgames.parison.server.content.folder.service.FolderService;
import de.splatgames.parison.server.platform.mcp.core.CoreContext;
import de.splatgames.parison.server.platform.mcp.core.Schemas;
import de.splatgames.parison.server.platform.mcp.tool.RegisteredTool;
import de.splatgames.parison.server.platform.mcp.tool.ToolOutcome;
import de.splatgames.parison.server.platform.mcp.tool.core.CoreTool;
import de.splatgames.parison.server.platform.mcp.tool.core.CoreToolCall;
import java.util.Comparator;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.springframework.stereotype.Component;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * The core tool {@code folders_read}: lists the project's folders this agent sees, as the explorer's tree shows them.
 *
 * <p>The tree is the explorer's own, read with the agent as the actor, so a folder the agent's grant or a folder rule
 * hides is not listed, and folders in the trash never are. Each folder says whether the agent may change what is in
 * it, which is where it can create, move and rename things.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class FoldersReadTool implements CoreTool {

    /**
     * The tool's name.
     */
    @NotNull
    public static final String NAME = "folders_read";

    /**
     * The tool as agents see it.
     */
    @NotNull
    private final RegisteredTool tool = new RegisteredTool(NAME, "Read the folders",
            "Lists the folders of the project's explorer that this agent sees, empty ones included, each with its "
                    + "id, name, the folder it sits in (top for the top level) and whether this agent may create, "
                    + "move and rename things in it; topChangeable says the same of the top level. Folders in the "
                    + "trash are not listed. Use the ids as the folder of document_create and documents_move and as "
                    + "the parent of folder_create and folder_move.",
            Schemas.object().project().build(), null, ToolIntent.READ, true, null);

    /**
     * What the entry tools share.
     */
    @NotNull
    private final EntryWork work;

    /**
     * Reads the explorer's tree.
     */
    @NotNull
    private final FolderService folders;

    /**
     * Creates the tool.
     *
     * @param work    what the entry tools share
     * @param folders reads the explorer's tree
     * @throws NullPointerException if an argument is {@code null}
     */
    public FoldersReadTool(@NotNull final EntryWork work, @NotNull final FolderService folders) {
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
     * Lists the folders.
     *
     * @param call the call
     * @return the folders, or a refusal
     */
    @NotNull
    @Override
    public ToolOutcome call(@NotNull final CoreToolCall call) {
        return this.work.run(call, project -> {
            final FolderViews.Tree tree;
            try {
                tree = ActingAs.call(call.actor(), () -> this.folders.tree(project.projectId(),
                        call.actor().person()));
            } catch (final ApiException refused) {
                return CoreContext.refused(refused);
            }
            final ObjectNode result = JsonNodeFactory.instance.objectNode();
            result.put("topChangeable", tree.canChange());
            final ArrayNode listed = result.putArray("folders");
            tree.folders().stream().sorted(Comparator.comparing(FolderViews.Folder::name)).forEach(folder -> {
                final ObjectNode item = listed.addObject();
                item.put("id", folder.id().toString());
                item.put("name", folder.name());
                item.put("parent", FolderCreateTool.place(folder.parent()));
                item.put("changeable", folder.canChange());
            });
            return this.work.context().answer(result);
        });
    }
}
