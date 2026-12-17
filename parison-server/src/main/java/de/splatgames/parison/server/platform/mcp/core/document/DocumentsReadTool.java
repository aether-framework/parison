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

package de.splatgames.parison.server.platform.mcp.core.document;

import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.platform.mcp.content.cursor.CursorSeal;
import de.splatgames.parison.server.platform.mcp.content.document.DocumentAddress;
import de.splatgames.parison.server.platform.mcp.content.document.DocumentResources;
import de.splatgames.parison.server.platform.mcp.core.CoreContext;
import de.splatgames.parison.server.platform.mcp.core.Schemas;
import de.splatgames.parison.server.platform.mcp.tool.ProjectReach;
import de.splatgames.parison.server.platform.mcp.tool.RegisteredTool;
import de.splatgames.parison.server.platform.mcp.tool.ToolOutcome;
import de.splatgames.parison.server.platform.mcp.tool.core.CoreTool;
import de.splatgames.parison.server.platform.mcp.tool.core.CoreToolCall;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.stereotype.Component;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * The core tool {@code documents_read}: the documents of a project the agent may read, without their content, in
 * pages.
 *
 * <p>The list is the one {@link DocumentResources#readable} gives: what the person sees, narrowed by the connection's
 * grant. Filters narrow it further. A page holds {@value #PAGE} documents; its cursor is sealed to the person, the
 * connection and the filters with {@link CursorSeal}, so another agent, another person or other filters cannot use
 * it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class DocumentsReadTool implements CoreTool {

    /**
     * The tool's name.
     */
    @NotNull
    public static final String NAME = "documents_read";

    /**
     * The documents one page holds.
     */
    public static final int PAGE = 100;

    /**
     * The tool as agents see it.
     */
    @NotNull
    private final RegisteredTool tool = new RegisteredTool(NAME, "List documents",
            "Lists the documents of a project this agent may read, without their content: id, name, module, type, "
                    + "folder, version and resource address. Filters narrow the list; a result with a cursor has "
                    + "more documents on the next page.",
            Schemas.object().project()
                    .string("module", "Only documents of this module, such as core.translation.", false, 200)
                    .string("type", "Only documents of this document type name, such as table.", false, 200)
                    .string("folder", "Only documents directly in this folder, by its id; \"top\" for the top of "
                            + "the project.", false, 64)
                    .string("name", "Only documents whose name contains this text, regardless of case.", false, 200)
                    .string("cursor", "The cursor of the previous page, to read the next one.", false, 1024)
                    .build(), null, ToolIntent.READ, true, null);

    /**
     * What every core tool needs.
     */
    @NotNull
    private final CoreContext context;

    /**
     * Lists the documents an agent may read.
     */
    @NotNull
    private final DocumentResources resources;

    /**
     * Knows how document types are stored.
     */
    @NotNull
    private final DocumentService documents;

    /**
     * Seals cursors.
     */
    @NotNull
    private final CursorSeal cursors;

    /**
     * Creates the tool.
     *
     * @param context   what every core tool needs
     * @param resources lists the documents an agent may read
     * @param documents knows how document types are stored
     * @param cursors   seals cursors
     * @throws NullPointerException if an argument is {@code null}
     */
    public DocumentsReadTool(@NotNull final CoreContext context,
                             @NotNull final DocumentResources resources,
                             @NotNull final DocumentService documents,
                             @NotNull final CursorSeal cursors) {
        this.context = Objects.requireNonNull(context, "context");
        this.resources = Objects.requireNonNull(resources, "resources");
        this.documents = Objects.requireNonNull(documents, "documents");
        this.cursors = Objects.requireNonNull(cursors, "cursors");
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
     * Lists one page of documents.
     *
     * @param call the call
     * @return the page, or a refusal
     */
    @NotNull
    @Override
    public ToolOutcome call(@NotNull final CoreToolCall call) {
        final Optional<ProjectReach> project = this.context.project(call);
        if (project.isEmpty()) {
            return this.context.noProject(call);
        }
        final String module = CoreContext.text(call, "module");
        final String type = CoreContext.text(call, "type");
        final String folder = CoreContext.text(call, "folder");
        final String name = CoreContext.text(call, "name");
        final String kind = "documents|" + project.get().projectId() + "|" + module + "|" + type + "|" + folder + "|"
                + name;
        final int start;
        try {
            start = this.cursors.open(call.actor(), kind, CoreContext.text(call, "cursor")).map(Integer::parseInt)
                    .orElse(0);
        } catch (final IllegalArgumentException unknown) {
            return CoreContext.refused("Unknown cursor for these filters; start again without one.");
        }
        final List<DocumentEntity> matching = this.resources.readable(call.actor(), project.get()).stream()
                .filter(document -> module == null || document.moduleId().equals(module))
                .filter(document -> type == null || document.typeName().equals(type))
                .filter(document -> folder == null || matchesFolder(document.folderId(), folder))
                .filter(document -> name == null || document.name().toLowerCase(Locale.ROOT)
                        .contains(name.toLowerCase(Locale.ROOT)))
                .toList();
        if (start < 0 || start > matching.size()) {
            return CoreContext.refused("Unknown cursor for these filters; start again without one.");
        }
        final int end = Math.min(matching.size(), start + PAGE);
        final ObjectNode result = JsonNodeFactory.instance.objectNode();
        final ArrayNode list = result.putArray("documents");
        for (final DocumentEntity document : matching.subList(start, end)) {
            final ObjectNode entry = list.addObject();
            entry.put("id", document.id().toString());
            entry.put("name", document.name());
            entry.put("module", document.moduleId());
            entry.put("type", document.typeName());
            entry.put("folder", document.folderId() == null ? null : document.folderId().toString());
            entry.put("version", document.version());
            entry.put("updatedAt", document.updatedAt().toString());
            entry.put("storedInParts", this.parted(document));
            entry.put("uri", DocumentAddress.json(document.projectId(), document.id()).uri());
        }
        result.put("total", matching.size());
        if (end < matching.size()) {
            result.put("cursor", this.cursors.seal(call.actor(), kind, Integer.toString(end)));
        }
        return this.context.answer(result);
    }

    /**
     * Tells whether a document's type is stored in parts.
     *
     * @param document the document
     * @return {@code true} if it is; {@code false} also when its module is not installed
     */
    private boolean parted(@NotNull final DocumentEntity document) {
        try {
            return this.documents.definition(document.moduleId(), document.typeName()).storedInParts();
        } catch (final ApiException missing) {
            return false;
        }
    }

    /**
     * Tells whether a document lies directly in the folder a filter names.
     *
     * @param folderId the document's folder, or {@code null} at the top
     * @param filter   the filter: a folder id or {@code top}
     * @return {@code true} if it does
     */
    private static boolean matchesFolder(@Nullable final UUID folderId, @NotNull final String filter) {
        if ("top".equalsIgnoreCase(filter)) {
            return folderId == null;
        }
        return folderId != null && folderId.toString().equalsIgnoreCase(filter);
    }
}
