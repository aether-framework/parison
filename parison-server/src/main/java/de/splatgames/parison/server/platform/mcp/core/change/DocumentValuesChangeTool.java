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

package de.splatgames.parison.server.platform.mcp.core.change;

import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.module.api.tool.edit.Edit;
import de.splatgames.parison.server.common.actor.ActingAs;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.document.service.DocumentContent;
import de.splatgames.parison.server.content.document.service.DocumentService;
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
import de.splatgames.parison.server.workspace.project.permission.DocumentPlace;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * The core tool {@code document_values_change}: sets values of documents by path, each from the value the agent read
 * to a new one, for every module whose documents allow it.
 *
 * <h2>What it checks, in order, before anything is written</h2>
 * <ol>
 *   <li>Every document exists and the agent may read it; one it may not reads as one that does not exist.</li>
 *   <li>No document's type is one its module keeps to its own tools ({@code onlyThroughTools}); such a call is
 *       refused whole and names the module's tools the agent may use instead.</li>
 *   <li>The changes fit the type's data model ({@link ModelCheck}): the content still decodes, and every value set is
 *       kept as given.</li>
 * </ol>
 * Then the changes go to {@link ToolEditRouter} exactly as a module tool's do: each is classified as adding,
 * changing or removing a value and routed by the connection's mode and the project's policy, to be stored or to wait
 * as a suggestion, or refused; the stored ones apply all or nothing, each only where the document still holds the
 * value the change names as {@code from}, and a refusal names who changed the value since. History, attribution and
 * undo are the same as for every other agent write.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class DocumentValuesChangeTool implements CoreTool {

    /**
     * The tool's name.
     */
    @NotNull
    public static final String NAME = "document_values_change";

    /**
     * The most changes one call makes.
     */
    public static final int MAX_CHANGES = 200;

    /**
     * The most characters of the reason the schema admits; the suggestions keep a shorter line of it.
     */
    private static final int REASON_LENGTH = 2000;

    /**
     * The tool as agents see it.
     */
    @NotNull
    private final RegisteredTool tool = new RegisteredTool(NAME, "Change document values",
            "Sets values of documents by path, each from the value read with document_read to a new value: a value "
                    + "is added where from is absent and removed where to is absent. A change applies only where the "
                    + "document still holds the from value, all changes or none; depending on this connection's "
                    + "settings they are stored at once or wait as suggestions for review in Parison. Types a module "
                    + "keeps to its own tools are changed through those tools instead.",
            Schemas.object().project()
                    .objects("changes", "The changes, applied together.", true, MAX_CHANGES, Schemas.object()
                            .string("document", "The document's id.", true, 64)
                            .string("path", "The value's path, such as /entries/{id}/texts/ja/text.", true, 2000)
                            .any("from", "The value there now, exactly as read; absent where there is none.")
                            .any("to", "The new value; absent to remove the value."))
                    .flag("suggest", "Let every change wait for review as a suggestion, whatever this connection's "
                            + "settings allow.")
                    .string(HostToolRegistry.REASON, HostToolRegistry.REASON_DESCRIPTION, false, REASON_LENGTH)
                    .build(), null, ToolIntent.CHANGE, false, null);

    /**
     * What every core tool needs.
     */
    @NotNull
    private final CoreContext context;

    /**
     * Reads documents and knows their types.
     */
    @NotNull
    private final DocumentService documents;

    /**
     * Checks changes against data models.
     */
    @NotNull
    private final ModelCheck model;

    /**
     * Routes and applies the changes.
     */
    @NotNull
    private final ToolEditRouter router;

    /**
     * Lists the module tools the agent may use, for the refusal of a type kept to them.
     */
    @NotNull
    private final HostToolRegistry tools;

    /**
     * Creates the tool.
     *
     * @param context   what every core tool needs
     * @param documents reads documents and knows their types
     * @param model     checks changes against data models
     * @param router    routes and applies the changes
     * @param tools     lists the module tools the agent may use
     * @throws NullPointerException if an argument is {@code null}
     */
    public DocumentValuesChangeTool(@NotNull final CoreContext context,
                                    @NotNull final DocumentService documents,
                                    @NotNull final ModelCheck model,
                                    @NotNull final ToolEditRouter router,
                                    @NotNull final HostToolRegistry tools) {
        this.context = Objects.requireNonNull(context, "context");
        this.documents = Objects.requireNonNull(documents, "documents");
        this.model = Objects.requireNonNull(model, "model");
        this.router = Objects.requireNonNull(router, "router");
        this.tools = Objects.requireNonNull(tools, "tools");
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
     * Checks and applies the changes.
     *
     * @param call the call
     * @return what became of the changes, or a refusal
     */
    @NotNull
    @Override
    public ToolOutcome call(@NotNull final CoreToolCall call) {
        final Optional<ProjectReach> project = this.context.project(call);
        if (project.isEmpty()) {
            return this.context.noProject(call);
        }
        final Map<UUID, Target> targets = new LinkedHashMap<>();
        final List<Edit> edits = new ArrayList<>();
        for (final JsonNode change : call.arguments().path("changes")) {
            final String named = change.path("document").asString("");
            final Optional<UUID> id = uuid(named);
            final Optional<DocumentPlace> place = id.flatMap(found -> this.context.readable(project.get(), found));
            if (place.isEmpty()) {
                return CoreContext.noDocument(named);
            }
            final DocumentPath path;
            try {
                path = DocumentPath.parse(change.path("path").asString(""));
            } catch (final IllegalArgumentException malformed) {
                return CoreContext.refused("The path " + change.path("path") + " is malformed: "
                        + malformed.getMessage() + " Nothing was changed.");
            }
            final JsonNode from = change.get("from");
            final JsonNode to = change.get("to");
            if (path.isRoot()) {
                return CoreContext.refused("A change names a value inside a document, not the whole document. "
                        + "Nothing was changed.");
            }
            if (from == null && to == null) {
                return CoreContext.refused("The change at " + path + " names neither from nor to. Nothing was "
                        + "changed.");
            }
            targets.computeIfAbsent(id.get(), key -> new Target(place.get(), new ArrayList<>()))
                    .changes.add(new ModelCheck.Change(path, to));
            edits.add(new Edit.PathEdit(DocumentRef.of(id.get().toString()), path, from, to));
        }
        for (final Target target : targets.values()) {
            final Optional<ToolOutcome> refused = this.check(call, project.get(), target);
            if (refused.isPresent()) {
                return refused.get();
            }
        }
        final EditApplication applied = this.router.apply(call.actor(), project.get().projectId(),
                project.get().access(), null, edits, call.arguments().path("suggest").asBoolean(false),
                call.arguments().path(HostToolRegistry.REASON).isString()
                        ? call.arguments().path(HostToolRegistry.REASON).asString() : null, call.cancellation());
        if (!applied.complete()) {
            return new ToolOutcome(true, null, Objects.requireNonNull(applied.sentence()), applied.edits());
        }
        final ObjectNode result = JsonNodeFactory.instance.objectNode();
        result.put("stored", applied.edits().stored());
        result.put("suggested", applied.edits().suggested());
        return this.context.answer(result, applied.edits());
    }

    /**
     * Checks the changes of one document: its type is open to generic changes, and they fit its data model.
     *
     * @param call    the call
     * @param project the project
     * @param target  the document and its changes
     * @return the refusal, or empty if the changes may go on
     */
    @NotNull
    private Optional<ToolOutcome> check(@NotNull final CoreToolCall call,
                                        @NotNull final ProjectReach project,
                                        @NotNull final Target target) {
        final DocumentPlace place = target.place;
        final DocumentDefinition<?> definition;
        try {
            definition = this.documents.definition(place.moduleId(), place.typeName());
        } catch (final ApiException missing) {
            return Optional.of(CoreContext.refused("The module " + place.moduleId() + " of the document "
                    + place.documentId() + " is not installed, so its documents cannot be changed. Nothing was "
                    + "changed."));
        }
        if (definition.onlyThroughTools()) {
            final List<String> own = this.tools.visible(call.actor()).stream()
                    .filter(candidate -> place.moduleId().equals(candidate.moduleId())
                            && candidate.intent() != ToolIntent.READ)
                    .map(RegisteredTool::name).toList();
            return Optional.of(CoreContext.refused("Documents of the type " + place.typeName() + " of the module "
                    + place.moduleId() + " are changed only through that module's own tools"
                    + (own.isEmpty() ? ", and this agent may use none of them" : ": " + String.join(", ", own))
                    + ". Nothing was changed."));
        }
        final DocumentContent content;
        try {
            content = ActingAs.call(call.actor(), () -> this.documents.read(project.projectId(), place.documentId(),
                    call.actor().person(), true));
        } catch (final ApiException refused) {
            return Optional.of(refused.status().value() == 404 ? CoreContext.noDocument(place.documentId()
                    .toString()) : CoreContext.refused(refused));
        }
        return this.model.check(project.projectId(), definition, content.content(), target.changes)
                .map(CoreContext::refused);
    }

    /**
     * Reads an id.
     *
     * @param text the text
     * @return the id, or empty if the text is none
     */
    @NotNull
    private static Optional<UUID> uuid(@NotNull final String text) {
        try {
            return Optional.of(UUID.fromString(text));
        } catch (final IllegalArgumentException malformed) {
            return Optional.empty();
        }
    }

    /**
     * One document a call changes, with its changes.
     *
     * @param place   where it lies
     * @param changes its changes, in order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Target(@NotNull DocumentPlace place, @NotNull List<ModelCheck.Change> changes) {
    }
}
