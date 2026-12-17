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
package de.splatgames.parison.server.platform.mcp.core.create;

import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.action.ActionDefinition;
import de.splatgames.parison.module.api.action.ActionFailure;
import de.splatgames.parison.module.api.action.NewDocument;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.module.api.tool.edit.Edit;
import de.splatgames.parison.server.common.actor.ActingAs;
import de.splatgames.parison.server.common.names.EntryNames;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.content.folder.service.FolderService;
import de.splatgames.parison.server.platform.mcp.core.CoreActions;
import de.splatgames.parison.server.platform.mcp.core.CoreContext;
import de.splatgames.parison.server.platform.mcp.core.Schemas;
import de.splatgames.parison.server.platform.mcp.tool.HostToolRegistry;
import de.splatgames.parison.server.platform.mcp.tool.ProjectReach;
import de.splatgames.parison.server.platform.mcp.tool.RegisteredTool;
import de.splatgames.parison.server.platform.mcp.tool.ToolOutcome;
import de.splatgames.parison.server.platform.mcp.tool.core.CoreTool;
import de.splatgames.parison.server.platform.mcp.tool.core.CoreToolCall;
import de.splatgames.parison.server.platform.mcp.tool.edit.EditApplication;
import de.splatgames.parison.server.platform.mcp.tool.edit.ToolEditRouter;
import de.splatgames.parison.server.platform.modules.action.ActionRunner;
import de.splatgames.parison.server.platform.modules.agent.ActiveDefinitions;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * The core tool {@code document_create}: creates a document of a module's type in a project, by the same rules as
 * the explorer's "New" and the module's own editor.
 *
 * <h2>How a document is made</h2>
 * <ul>
 *   <li>If the module makes documents of the type with an action of its own, declared with
 *       {@link de.splatgames.parison.module.api.action.ActionSpec#creates}, that action makes it, exactly as the
 *       module's editor does; a character, for example, gets its unique export key. Such a type takes no content:
 *       the agent sets values afterwards with {@code document_values_change} and texts with
 *       {@code document_texts_change}.</li>
 *   <li>Otherwise the document starts from the content the agent gives, or from the type's initial content in the
 *       project's languages when it gives none.</li>
 * </ul>
 *
 * <h2>What it checks before anything is written</h2>
 * The project uses the module, the module has the type, and the type is not one its module keeps to its own tools.
 * Everything else is the same as for every agent write, through {@link ToolEditRouter}: the agent needs the right to
 * add documents of the type where the folder is, and the connection's mode decides whether the document is created
 * or waits as a suggestion for review; the content is migrated to and checked against the type's data model, a type
 * allowed once per project is refused a second time, and the creation is in the history under the agent. A name
 * that is not a valid document name or that something in the folder already has is refused before anything runs,
 * as in the explorer, rather than numbered; the refusal tells only that the name is taken, since the entry may be
 * hidden from the agent. The check runs before the creation is applied, so a document of the same name created in
 * between by someone else is not refused: the creation then numbers the name, as two people creating at once in the
 * explorer get.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class DocumentCreateTool implements CoreTool {

    /**
     * The tool's name.
     */
    @NotNull
    public static final String NAME = "document_create";

    /**
     * The folder value that names the top level of the explorer.
     */
    @NotNull
    public static final String TOP = "top";

    /**
     * The most characters of the reason the schema admits.
     */
    private static final int REASON_LENGTH = 2000;

    /**
     * The tool as agents see it.
     */
    @NotNull
    private final RegisteredTool tool = new RegisteredTool(NAME, "Create a document",
            "Creates a document of a module's type, such as a character (module core.npc, type character), a dialog "
                    + "(core.dialog, dialog) or a scene (core.cutscene, scene), with the module and type names as "
                    + "documents_read reports them. It is made exactly as Parison's own editor makes it: where the "
                    + "module makes such documents itself, as for characters, it takes no content, and you set values "
                    + "afterwards with document_values_change and the texts people read, such as names and lines, "
                    + "with document_texts_change. Otherwise the document starts from the content you give, which "
                    + "must fit the type's data model (read an empty one with document_template_read), or from the "
                    + "empty content. Needs the right to add documents of the module in the folder; the name must "
                    + "be free in the folder, and a type allowed once per project is refused a second time. "
                    + "Depending on this connection's settings the document is created at once or waits as a "
                    + "suggestion for review in Parison. Answers the new document's id.",
            Schemas.object().project()
                    .string("module", "The module's id, such as core.npc.", true, 128)
                    .string("type", "The document type's name within the module, such as character.", true, 128)
                    .string("name", "The new document's name as people see it in the explorer.", true, 100)
                    .string("folder", "The id of the folder to create it in, or top for the top level; top when "
                            + "absent.", false, 64)
                    .any("content", "The new document's content as a JSON object in the type's data model; absent "
                            + "for the empty content. Not accepted for types the module makes itself.")
                    .flag("suggest", "Let the creation wait for review as a suggestion, whatever this connection's "
                            + "settings allow.")
                    .string(HostToolRegistry.REASON, HostToolRegistry.REASON_DESCRIPTION, false, REASON_LENGTH)
                    .build(), null, ToolIntent.ADD, false, null);

    /**
     * What every core tool needs.
     */
    @NotNull
    private final CoreContext context;

    /**
     * Knows the types and their initial content.
     */
    @NotNull
    private final DocumentService documents;

    /**
     * Routes and applies the creation.
     */
    @NotNull
    private final ToolEditRouter router;

    /**
     * Lists the module tools the agent may use, for the refusal of a type kept to them.
     */
    @NotNull
    private final HostToolRegistry tools;

    /**
     * Finds the modules' declarations, for their creation actions.
     */
    @NotNull
    private final ActiveDefinitions definitions;

    /**
     * Runs a module's creation action.
     */
    @NotNull
    private final CoreActions actions;

    /**
     * Checks that the name is free in the folder.
     */
    @NotNull
    private final FolderService folders;

    /**
     * Creates the tool.
     *
     * @param context     what every core tool needs
     * @param documents   knows the types and their initial content
     * @param router      routes and applies the creation
     * @param tools       lists the module tools the agent may use
     * @param definitions finds the modules' declarations
     * @param actions     runs a module's creation action
     * @param folders     checks that the name is free in the folder
     * @throws NullPointerException if an argument is {@code null}
     */
    public DocumentCreateTool(@NotNull final CoreContext context,
                              @NotNull final DocumentService documents,
                              @NotNull final ToolEditRouter router,
                              @NotNull final HostToolRegistry tools,
                              @NotNull final ActiveDefinitions definitions,
                              @NotNull final CoreActions actions,
                              @NotNull final FolderService folders) {
        this.context = Objects.requireNonNull(context, "context");
        this.documents = Objects.requireNonNull(documents, "documents");
        this.router = Objects.requireNonNull(router, "router");
        this.tools = Objects.requireNonNull(tools, "tools");
        this.definitions = Objects.requireNonNull(definitions, "definitions");
        this.actions = Objects.requireNonNull(actions, "actions");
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
     * Checks and creates the document.
     *
     * @param call the call
     * @return the new document, or a refusal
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
        final String name = CoreContext.text(call, "name");
        if (module == null || type == null || name == null) {
            return CoreContext.refused("Name the module, the type and the name; nothing was changed.");
        }
        final String folderText = call.arguments().path("folder").asString(TOP).strip();
        final JsonNode content = call.arguments().get("content");
        final UUID folder;
        if (folderText.isEmpty() || TOP.equals(folderText)) {
            folder = null;
        } else {
            folder = CoreContext.id(call, "folder").orElse(null);
            if (folder == null) {
                return CoreContext.refused("There is no folder " + folderText + " in this project; name a folder's "
                        + "id or top. Nothing was changed.");
            }
        }
        if (content != null && !content.isNull() && !content.isObject()) {
            return CoreContext.refused("The content is a JSON object in the type's data model; read an empty one "
                    + "with document_template_read. Nothing was changed.");
        }
        final DocumentDefinition<?> definition;
        try {
            this.documents.requireUsed(project.get().projectId(), module);
            definition = this.documents.definition(module, type);
        } catch (final ApiException refused) {
            return CoreContext.refused(refused.getMessage() + ". Nothing was changed.");
        }
        if (!project.get().allows(module, ToolIntent.ADD)) {
            return CoreContext.refused("This agent may not add documents of the module " + module + " in this "
                    + "project. Its person can allow that on the Agents page in Parison; nothing was changed.");
        }
        if (definition.onlyThroughTools()) {
            final List<String> own = this.tools.visible(call.actor()).stream()
                    .filter(candidate -> module.equals(candidate.moduleId()) && candidate.intent() != ToolIntent.READ)
                    .map(RegisteredTool::name).toList();
            return CoreContext.refused("Documents of the type " + type + " of the module " + module + " are made "
                    + "only through that module's own tools" + (own.isEmpty() ? ", and this agent may use none of "
                    + "them" : ": " + String.join(", ", own)) + ". Nothing was changed.");
        }
        if (folder != null && !project.get().access().folders().sees(folder)) {
            return CoreContext.refused("There is no folder " + folder + " in this project; name a folder's id or "
                    + "top. Nothing was changed.");
        }
        final String checked;
        try {
            checked = EntryNames.require("document name", name);
        } catch (final ApiException refused) {
            return CoreContext.refused(refused.getMessage() + ". Nothing was changed.");
        }
        try {
            this.folders.requireFree(project.get().access().folders(), folder, checked, null);
        } catch (final ApiException taken) {
            // The entry that holds the name may be one this agent does not see, so the answer names nothing of it.
            return CoreContext.refused("The name " + checked + " is taken in this folder; choose another name. "
                    + "Nothing was changed.");
        }
        final boolean suggest = call.arguments().path("suggest").asBoolean(false);
        final String reason = call.arguments().path(HostToolRegistry.REASON).isString()
                ? call.arguments().path(HostToolRegistry.REASON).asString() : null;
        final Optional<ActionDefinition<?, ?>> maker = this.definitions.find(module).stream()
                .map(ModuleDefinition::actions).flatMap(List::stream)
                .filter(action -> action.creates().containsKey(definition.type())).findFirst();
        final EditApplication applied;
        final String created;
        String named = checked;
        if (maker.isPresent()) {
            if (content != null && !content.isNull()) {
                return CoreContext.refused("Documents of the type " + type + " are made by the module " + module
                        + " itself, as its editor makes them, so they take no content. Create it without content, "
                        + "then set values with document_values_change and texts with document_texts_change. "
                        + "Nothing was changed.");
            }
            final NewDocument wanted = new NewDocument(checked, Optional.ofNullable(folder).map(UUID::toString));
            final CoreActions.Ran ran = this.actions.run(call, project.get(), ModuleId.of(module),
                    List.of(nested -> make(nested, maker.get(), definition.type(), wanted)));
            if (ran.failure() != null) {
                return CoreContext.refused(ran.failure());
            }
            final Optional<Edit.DocumentEdit> creation = ran.produced().stream().map(ToolEditRouter.Produced::edit)
                    .filter(Edit.DocumentEdit.class::isInstance).map(Edit.DocumentEdit.class::cast)
                    .filter(edit -> edit.action().creates() && edit.document() != null
                            && definition.type().equals(edit.type()))
                    .findFirst();
            if (creation.isEmpty()) {
                return CoreContext.refused("The module " + module + " made no document of the type " + type
                        + " when asked to; this is a fault of the module. Nothing was changed.");
            }
            created = Objects.requireNonNull(creation.get().document()).id();
            // The module may shape the name, such as a long title cut short; the stored name is checked and answered.
            final String made = Objects.requireNonNullElse(creation.get().name(), checked);
            if (!made.equals(checked)) {
                try {
                    this.folders.requireFree(project.get().access().folders(), folder, made, null);
                } catch (final ApiException taken) {
                    return CoreContext.refused("The module " + module + " names the document " + made + ", and "
                            + "that name is taken in this folder; choose another name. Nothing was changed.");
                }
                named = made;
            }
            applied = this.router.applyUnit(call.actor(), project.get().projectId(), project.get().access(),
                    ran.produced(), ran.followed(), suggest, reason, call.cancellation());
        } else {
            final JsonNode start;
            try {
                start = content != null && !content.isNull() ? content
                        : ActingAs.call(call.actor(), () -> this.documents.initialContent(project.get().projectId(),
                        module, type));
            } catch (final ApiException refused) {
                return CoreContext.refused(refused.getMessage() + ". Nothing was changed.");
            }
            created = StableIds.next();
            applied = this.router.apply(call.actor(), project.get().projectId(), project.get().access(), null,
                    List.of(new Edit.DocumentEdit(Edit.DocumentAction.CREATE, DocumentRef.of(created), 0,
                            definition.type(), folder == null ? null : folder.toString(), checked, start)),
                    suggest, reason, call.cancellation());
        }
        if (!applied.complete()) {
            return new ToolOutcome(true, null, Objects.requireNonNull(applied.sentence()), applied.edits());
        }
        return this.context.answer(this.result(project.get(), created, module, type, named, folder, applied),
                applied.edits());
    }

    /**
     * Runs a module's creation action.
     *
     * @param <I>     the action's input
     * @param <O>     the action's output
     * @param nested  runs actions inside the unit
     * @param action  the creation action
     * @param type    the type to make
     * @param wanted  what the agent asked for
     * @throws ActionFailure if the action refuses
     */
    private static <I extends Record, O extends Record> void make(@NotNull final ActionRunner.ToolActions nested,
                                                                  @NotNull final ActionDefinition<I, O> action,
                                                                  @NotNull final DocumentType<?> type,
                                                                  @NotNull final NewDocument wanted)
            throws ActionFailure {
        final Function<? super NewDocument, ? extends I> input = Objects.requireNonNull(action.creates().get(type));
        nested.run(action.ref(), input.apply(wanted));
    }

    /**
     * Describes the creation for the agent.
     *
     * @param project the project
     * @param created the new document's id, or {@code null} if it is not known
     * @param module  the module
     * @param type    the type
     * @param name    the name
     * @param folder  the folder, or {@code null} for the top level
     * @param applied what became of the creation
     * @return the result
     */
    @NotNull
    private ObjectNode result(@NotNull final ProjectReach project,
                              @Nullable final String created,
                              @NotNull final String module,
                              @NotNull final String type,
                              @NotNull final String name,
                              @Nullable final UUID folder,
                              @NotNull final EditApplication applied) {
        final ObjectNode result = JsonNodeFactory.instance.objectNode();
        final boolean stored = applied.edits().stored() > 0;
        if (created != null && stored) {
            result.put("document", created);
            result.put("link", this.context.link(project.projectId(), UUID.fromString(created)));
        }
        result.put("module", module);
        result.put("type", type);
        result.put("name", name);
        result.put("folder", folder == null ? TOP : folder.toString());
        result.put("stored", applied.edits().stored());
        result.put("suggested", applied.edits().suggested());
        return result;
    }
}
