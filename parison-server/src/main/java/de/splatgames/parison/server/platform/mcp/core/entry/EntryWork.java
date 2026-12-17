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

import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.module.api.tool.edit.Edit;
import de.splatgames.parison.server.common.actor.ActingAs;
import de.splatgames.parison.server.common.names.EntryNames;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.asset.persistence.AssetStore;
import de.splatgames.parison.server.content.asset.service.AssetService;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.persistence.DocumentRepository;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.content.folder.dto.FolderViews;
import de.splatgames.parison.server.content.folder.persistence.FolderEntity;
import de.splatgames.parison.server.content.folder.persistence.FolderTrash;
import de.splatgames.parison.server.content.folder.service.FolderService;
import de.splatgames.parison.server.platform.mcp.core.CoreContext;
import de.splatgames.parison.server.platform.mcp.tool.EditCount;
import de.splatgames.parison.server.platform.mcp.tool.HostToolRegistry;
import de.splatgames.parison.server.platform.mcp.tool.ProjectReach;
import de.splatgames.parison.server.platform.mcp.tool.RegisteredTool;
import de.splatgames.parison.server.platform.mcp.tool.ToolOutcome;
import de.splatgames.parison.server.platform.mcp.tool.budget.CallBudgets;
import de.splatgames.parison.server.platform.mcp.tool.core.CoreToolCall;
import de.splatgames.parison.server.platform.mcp.tool.edit.EditApplication;
import de.splatgames.parison.server.platform.mcp.tool.edit.ToolEditRouter;
import de.splatgames.parison.server.workspace.project.permission.Action;
import de.splatgames.parison.server.workspace.project.permission.DocumentPlace;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * What the tools that move, rename, trash and restore folders, documents and files share: reading what the agent
 * names, the checks that refuse a call before anything runs, and the two ways a call is carried out.
 *
 * <p>A call that changes things at once runs the explorer's own services, {@link FolderService},
 * {@link DocumentService} and {@link de.splatgames.parison.server.content.entry.service.EntryMoves}, with the agent
 * bound as the actor, inside one transaction: every rule the explorer keeps holds for the agent too, with the agent's
 * narrower folders and module rights, the history names the agent, and the first refusal rolls the whole call back.
 * A call whose document changes wait for review goes through {@link ToolEditRouter} as suggestions instead, which
 * only documents can be; a call that also names folders or files is then refused, since those cannot wait.
 *
 * <p>The component is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class EntryWork {

    /**
     * The folder value that names the top level of the explorer.
     */
    @NotNull
    public static final String TOP = "top";

    /**
     * The most entries one call names.
     */
    public static final int MAX_ENTRIES = 200;

    /**
     * The longest id the schemas admit.
     */
    public static final int ID_LENGTH = 64;

    /**
     * The longest reason the schemas admit.
     */
    public static final int REASON_LENGTH = 2000;

    /**
     * The longest folder or document name the schemas admit.
     */
    public static final int NAME_LENGTH = 100;

    /**
     * The entry kind of a folder, as the explorer's services name it.
     */
    @NotNull
    static final String FOLDER = "folder";

    /**
     * The entry kind of a document.
     */
    @NotNull
    static final String DOCUMENT = "document";

    /**
     * The entry kind of a file.
     */
    @NotNull
    static final String FILE = "file";

    /**
     * The end of every refusal.
     */
    @NotNull
    private static final String NOTHING = " Nothing was changed.";

    /**
     * What every core tool needs.
     */
    @NotNull
    private final CoreContext context;

    /**
     * Knows the document types.
     */
    @NotNull
    private final DocumentService documents;

    /**
     * Reads a document's current version.
     */
    @NotNull
    private final DocumentRepository stored;

    /**
     * Checks names and trashes and restores entries.
     */
    @NotNull
    private final FolderService folders;

    /**
     * Lists the files the agent sees.
     */
    @NotNull
    private final AssetService files;

    /**
     * Finds the deletion that keeps an entry in the trash.
     */
    @NotNull
    private final FolderTrash trash;

    /**
     * Turns document changes into suggestions.
     */
    @NotNull
    private final ToolEditRouter router;

    /**
     * Lists the module tools the agent may use, for the refusal of a type kept to them.
     */
    @NotNull
    private final HostToolRegistry tools;

    /**
     * Counts the changes a connection makes.
     */
    @NotNull
    private final CallBudgets budgets;

    /**
     * Runs a call's changes in one transaction.
     */
    @NotNull
    private final TransactionTemplate transactions;

    /**
     * Creates the component.
     *
     * @param context      what every core tool needs
     * @param documents    knows the document types
     * @param stored       reads a document's current version
     * @param folders      checks names and trashes and restores entries
     * @param files        lists the files the agent sees
     * @param trash        finds the deletion that keeps an entry in the trash
     * @param router       turns document changes into suggestions
     * @param tools        lists the module tools the agent may use
     * @param budgets      counts the changes a connection makes
     * @param transactions runs a call's changes in one transaction
     * @throws NullPointerException if an argument is {@code null}
     */
    public EntryWork(@NotNull final CoreContext context,
                     @NotNull final DocumentService documents,
                     @NotNull final DocumentRepository stored,
                     @NotNull final FolderService folders,
                     @NotNull final AssetService files,
                     @NotNull final FolderTrash trash,
                     @NotNull final ToolEditRouter router,
                     @NotNull final HostToolRegistry tools,
                     @NotNull final CallBudgets budgets,
                     @NotNull final PlatformTransactionManager transactions) {
        this.context = Objects.requireNonNull(context, "context");
        this.documents = Objects.requireNonNull(documents, "documents");
        this.stored = Objects.requireNonNull(stored, "stored");
        this.folders = Objects.requireNonNull(folders, "folders");
        this.files = Objects.requireNonNull(files, "files");
        this.trash = Objects.requireNonNull(trash, "trash");
        this.router = Objects.requireNonNull(router, "router");
        this.tools = Objects.requireNonNull(tools, "tools");
        this.budgets = Objects.requireNonNull(budgets, "budgets");
        this.transactions = new TransactionTemplate(Objects.requireNonNull(transactions, "transactions"));
    }

    /**
     * Returns what every core tool needs.
     *
     * @return the context
     */
    @NotNull
    CoreContext context() {
        return this.context;
    }

    /**
     * Runs a tool's work and turns a refusal into the tool's answer.
     *
     * @param call the call
     * @param work the work, given the project the call names
     * @return the work's outcome, or the refusal
     */
    @NotNull
    ToolOutcome run(@NotNull final CoreToolCall call, @NotNull final Work work) {
        final Optional<ProjectReach> project = this.context.project(call);
        if (project.isEmpty()) {
            return this.context.noProject(call);
        }
        try {
            return work.run(project.get());
        } catch (final Refused refused) {
            return CoreContext.refused(refused.getMessage());
        }
    }

    /**
     * Reads the folder a call names as a target: {@code top} or absent for the top level, else a folder the agent sees
     * and may change.
     *
     * @param call     the call
     * @param project  the project
     * @param argument the argument's name
     * @return the folder, or {@code null} for the top level
     * @throws Refused if the folder is unknown or hidden, or the agent may not change what is in it
     */
    @Nullable
    UUID target(@NotNull final CoreToolCall call, @NotNull final ProjectReach project, @NotNull final String argument) {
        final String text = call.arguments().path(argument).asString(TOP).strip();
        final UUID folder;
        if (text.isEmpty() || TOP.equals(text)) {
            folder = null;
        } else {
            folder = CoreContext.id(call, argument).orElse(null);
            if (folder == null || !project.access().folders().sees(folder)) {
                throw new Refused("There is no folder " + text + " in this project that this agent sees; name a "
                        + "folder's id from folders_read, or top." + NOTHING);
            }
        }
        if (!project.access().folders().changes(folder)) {
            throw new Refused("This agent may not change what is in " + (folder == null ? "the top level"
                    : "the folder " + folder) + " of this project; only some people may, or the agent's grant "
                    + "leaves it out." + NOTHING);
        }
        return folder;
    }

    /**
     * Reads a list of ids a call names: at most {@value #MAX_ENTRIES}, none twice.
     *
     * @param call     the call
     * @param argument the argument's name
     * @return the ids in the call's order; empty if the argument is absent
     * @throws Refused if an id is not an id, one is named twice or there are too many
     */
    @NotNull
    @Unmodifiable
    static List<UUID> ids(@NotNull final CoreToolCall call, @NotNull final String argument) {
        final JsonNode listed = call.arguments().path(argument);
        if (listed.isMissingNode() || listed.isNull()) {
            return List.of();
        }
        if (!listed.isArray()) {
            throw new Refused("The " + argument + " are a list of ids." + NOTHING);
        }
        if (listed.size() > MAX_ENTRIES) {
            throw new Refused("One call names at most " + MAX_ENTRIES + " " + argument + "; split the work into "
                    + "several calls." + NOTHING);
        }
        final Set<UUID> ids = new LinkedHashSet<>();
        for (final JsonNode item : listed) {
            final String text = item.asString("").strip();
            final UUID id;
            try {
                id = UUID.fromString(text);
            } catch (final IllegalArgumentException notAnId) {
                throw new Refused(text + " is not an id of " + argument + " in this project." + NOTHING);
            }
            if (!ids.add(id)) {
                throw new Refused("The call names " + text + " twice; name each of the " + argument + " once."
                        + NOTHING);
            }
        }
        return List.copyOf(ids);
    }

    /**
     * Checks a name for a folder or a document and that it is free in a folder.
     *
     * @param project the project
     * @param folder  the folder, or {@code null} for the top level
     * @param kind    {@code folder name} or {@code document name}
     * @param name    the name
     * @param except  the entry that may hold the name already, or {@code null}
     * @return the name as it is stored
     * @throws Refused if the name is not a valid name or is taken
     */
    @NotNull
    String freeName(@NotNull final ProjectReach project,
                    @Nullable final UUID folder,
                    @NotNull final String kind,
                    @Nullable final String name,
                    @Nullable final UUID except) {
        final String checked;
        try {
            checked = EntryNames.require(kind, name);
        } catch (final ApiException refused) {
            throw new Refused(refused.getMessage() + "." + NOTHING);
        }
        try {
            this.folders.requireFree(project.access().folders(), folder, checked, except);
        } catch (final ApiException taken) {
            // The entry that holds the name may be one this agent does not see, so the answer names nothing of it.
            throw new Refused("The name " + checked + " is taken in this folder; choose another name." + NOTHING);
        }
        return checked;
    }

    /**
     * Reads a document the agent names: one it may read, outside the trash, of a type not kept to its module's tools.
     *
     * @param call     the call
     * @param project  the project
     * @param document the document
     * @return the document
     * @throws Refused if the agent may not read it, it is in the trash or its type is kept to its module's tools
     */
    @NotNull
    Named document(@NotNull final CoreToolCall call,
                   @NotNull final ProjectReach project,
                   @NotNull final UUID document) {
        final Optional<DocumentPlace> place = this.context.readable(project, document);
        final Optional<DocumentEntity> entity = this.stored.findByIdAndProjectId(document, project.projectId());
        if (place.isEmpty() || entity.isEmpty()) {
            throw new Refused(CoreContext.noDocument(document.toString()).text() + NOTHING);
        }
        return this.named(call, place.get(), entity.get());
    }

    /**
     * Reads the documents inside folders the agent works on, as {@link #document} does, with one query for the
     * rights of all of them. The agent named none of them, so a refusal names none it may not read.
     *
     * @param call      the call
     * @param project   the project
     * @param documents the documents inside, as the project holds them
     * @return the documents, in the given order
     * @throws Refused if one of them is hidden from the agent or of a type kept to its module's tools
     */
    @NotNull
    @Unmodifiable
    List<Named> inside(@NotNull final CoreToolCall call,
                       @NotNull final ProjectReach project,
                       @NotNull final List<DocumentEntity> documents) {
        final Map<UUID, DocumentPlace> readable = this.context.readable(project,
                documents.stream().map(DocumentEntity::id).toList());
        final List<Named> named = new ArrayList<>();
        for (final DocumentEntity document : documents) {
            final DocumentPlace place = readable.get(document.id());
            if (place == null) {
                throw new Refused("Something inside is hidden from this agent, so it cannot move it to the trash; "
                        + "a person who sees everything inside can do it in Parison's explorer." + NOTHING);
            }
            named.add(this.named(call, place, document));
        }
        return List.copyOf(named);
    }

    /**
     * Describes a document the agent may read, refusing a type kept to its module's own tools.
     *
     * @param call   the call
     * @param place  where the document lies
     * @param entity the document
     * @return the document
     * @throws Refused if its type is unknown or kept to its module's tools
     */
    @NotNull
    private Named named(@NotNull final CoreToolCall call,
                        @NotNull final DocumentPlace place,
                        @NotNull final DocumentEntity entity) {
        final DocumentDefinition<?> definition;
        try {
            definition = this.documents.definition(place.moduleId(), place.typeName());
        } catch (final ApiException unknown) {
            throw new Refused(unknown.getMessage() + "." + NOTHING);
        }
        if (definition.onlyThroughTools()) {
            final List<String> own = this.tools.visible(call.actor()).stream()
                    .filter(tool -> place.moduleId().equals(tool.moduleId()) && tool.intent() != ToolIntent.READ)
                    .map(RegisteredTool::name).toList();
            throw new Refused("The document " + entity.name() + " is of the type " + place.typeName() + " of the "
                    + "module " + place.moduleId() + ", which is changed only through that module's own tools"
                    + (own.isEmpty() ? ", and this agent may use none of them" : ": " + String.join(", ", own)) + "."
                    + NOTHING);
        }
        return new Named(DOCUMENT, entity.id(), entity.name(), place.folderId(), entity.version(), place);
    }

    /**
     * Reads the files of a project that the agent sees outside the trash, once for a whole call.
     *
     * @param project the project
     * @return the files, by id
     */
    @NotNull
    @Unmodifiable
    Map<UUID, AssetStore.Asset> files(@NotNull final ProjectReach project) {
        final Map<UUID, AssetStore.Asset> found = new LinkedHashMap<>();
        this.files.visible(project.access().folders()).forEach(file -> found.put(file.id(), file));
        return Collections.unmodifiableMap(found);
    }

    /**
     * Reads a file the agent names: one it sees, outside the trash.
     *
     * @param files the files the agent sees, from {@link #files(ProjectReach)}
     * @param file  the file
     * @return the file
     * @throws Refused if the agent does not see it or it is in the trash
     */
    @NotNull
    static Named file(@NotNull final Map<UUID, AssetStore.Asset> files, @NotNull final UUID file) {
        final AssetStore.Asset found = files.get(file);
        if (found == null) {
            throw new Refused("There is no file " + file + " in this project that this agent sees outside the trash."
                    + NOTHING);
        }
        return new Named(FILE, file, found.name(), found.folderId(), found.version(), null);
    }

    /**
     * Reads a folder the agent names: one it sees, outside the trash.
     *
     * @param project the project
     * @param folder  the folder
     * @return the folder
     * @throws Refused if the agent does not see it or it is in the trash
     */
    @NotNull
    Named folder(@NotNull final ProjectReach project, @NotNull final UUID folder) {
        final FolderEntity found;
        try {
            found = project.access().folders().requireVisible(folder);
        } catch (final ApiException hidden) {
            throw new Refused("There is no folder " + folder + " in this project that this agent sees outside the "
                    + "trash; folders_read lists them." + NOTHING);
        }
        return new Named(FOLDER, folder, found.name(), found.parentId(), found.version(), null);
    }

    /**
     * Tells whether a change of documents must wait for review: the agent asked for it, or the connection's settings
     * make one of the documents' changes wait.
     *
     * @param project   the project
     * @param action    the change
     * @param asked     whether the agent asked for a suggestion
     * @param documents the documents
     * @return {@code true} if the change goes as suggestions
     */
    static boolean waits(@NotNull final ProjectReach project,
                         @NotNull final Action action,
                         final boolean asked,
                         @NotNull final List<Named> documents) {
        return asked || documents.stream().anyMatch(document -> project.access().mustSuggest(action,
                Objects.requireNonNull(document.place())));
    }

    /**
     * Checks that the agent may change the project's structure, folders and files, which belong to no module: it must
     * be allowed the intent in some module of the project, and there the connection's settings must let the change
     * be stored at once, since folders and files cannot wait for review as suggestions.
     *
     * @param project the project
     * @param intent  what the agent needs, such as {@link ToolIntent#CHANGE}
     * @param action  the change
     * @param asked   whether the agent asked for a suggestion
     * @param what    what is changed, for the refusal, such as {@code Moving folders}
     * @throws Refused if the agent may not, or the change would have to wait
     */
    static void requireStructure(@NotNull final ProjectReach project,
                                 @NotNull final ToolIntent intent,
                                 @NotNull final Action action,
                                 final boolean asked,
                                 @NotNull final String what) {
        final List<String> allowed = project.modules().stream().filter(module -> project.allows(module, intent))
                .sorted().toList();
        if (allowed.isEmpty()) {
            throw new Refused(what + " needs the right to " + intent.name().toLowerCase(java.util.Locale.ROOT)
                    + " in some module of this project, which this agent lacks. Its person can allow that on the "
                    + "Agents page in Parison." + NOTHING);
        }
        final boolean direct = allowed.stream().anyMatch(module -> !project.access().mustSuggest(action,
                new DocumentPlace(project.projectId(), project.projectId(), module, FOLDER, null)));
        if (asked || !direct) {
            throw new Refused(what + " cannot wait for review as a suggestion, and "
                    + (asked ? "this call asked for one" : "this connection's settings make such changes wait")
                    + ". A person can do it in Parison's explorer." + NOTHING);
        }
    }

    /**
     * Refuses a suggestion of a document that was never changed since it was created: a suggestion names the
     * version it was made on, and such a document has none yet.
     *
     * @param documents the documents
     * @throws Refused if one of them is at its first version
     */
    static void requireSuggestible(@NotNull final List<Named> documents) {
        for (final Named document : documents) {
            if (document.version() < 1) {
                throw new Refused("The document " + document.name() + " was never changed since it was created, so "
                        + "a change of it cannot wait for review as a suggestion yet; change a value of it first, or "
                        + "let a person do it in Parison's explorer." + NOTHING);
            }
        }
    }

    /**
     * Changes things at once, through the explorer's services with the agent as the actor, in one transaction: all of
     * it is stored or none.
     *
     * @param call    the call
     * @param changes how many changes the call makes, for the connection's budget
     * @param work    the changes, answering the result
     * @return the result, or the first refusal
     */
    @NotNull
    ToolOutcome direct(@NotNull final CoreToolCall call,
                       final int changes,
                       @NotNull final Supplier<ObjectNode> work) {
        if (call.actor().agent() != null) {
            final Optional<String> spent = this.budgets.takeWrites(call.actor().agent().connectionId(), changes);
            if (spent.isPresent()) {
                return CoreContext.refused(spent.get());
            }
        }
        if (call.cancellation().cancelled()) {
            return CoreContext.refused("The call was cancelled before anything was written; nothing was changed.");
        }
        final ObjectNode result;
        try {
            result = Objects.requireNonNull(this.transactions.execute(status ->
                    ActingAs.call(call.actor(), work::get)), "result");
        } catch (final ApiException refused) {
            final String sentence = Objects.requireNonNullElse(refused.getMessage(), "Parison refused the change");
            return CoreContext.refused(sentence + (sentence.endsWith(".") ? "" : ".") + NOTHING);
        }
        result.put("stored", changes);
        result.put("suggested", 0);
        return this.context.answer(result, new EditCount(changes, 0, 0));
    }

    /**
     * Lets document changes wait for review as suggestions through {@link ToolEditRouter}: all of them wait, or the
     * call is refused before anything is written.
     *
     * @param call    the call
     * @param project the project
     * @param edits   the changes
     * @param result  the result to complete
     * @return the result, or the refusal
     */
    @NotNull
    ToolOutcome suggest(@NotNull final CoreToolCall call,
                        @NotNull final ProjectReach project,
                        @NotNull final List<Edit> edits,
                        @NotNull final ObjectNode result) {
        final JsonNode reasonNode = call.arguments().path(HostToolRegistry.REASON);
        final String reason = reasonNode.isString() ? reasonNode.asString() : null;
        final List<ToolEditRouter.Produced> produced = edits.stream()
                .map(edit -> new ToolEditRouter.Produced(null, edit)).toList();
        final EditApplication applied = this.router.applyUnit(call.actor(), project.projectId(), project.access(),
                produced, Set.of(), call.arguments().path("suggest").asBoolean(false), reason, call.cancellation(),
                ToolEditRouter.Wholeness.ALIKE);
        if (!applied.complete()) {
            return new ToolOutcome(true, null, Objects.requireNonNull(applied.sentence()), applied.edits());
        }
        result.put("stored", applied.edits().stored());
        result.put("suggested", applied.edits().suggested());
        return this.context.answer(result, applied.edits());
    }

    /**
     * Builds a document edit for a suggestion.
     *
     * @param action the change
     * @param named  the document
     * @param folder the folder it goes into, for a move
     * @param name   the new name, for a renaming
     * @return the edit
     */
    @NotNull
    static Edit edit(@NotNull final Edit.DocumentAction action,
                     @NotNull final Named named,
                     @Nullable final UUID folder,
                     @Nullable final String name) {
        return new Edit.DocumentEdit(action, DocumentRef.of(named.id().toString()), named.version(), null,
                action == Edit.DocumentAction.MOVE && folder != null ? folder.toString() : null, name, null);
    }

    /**
     * Brings entries back from the trash as the explorer's undo does: for each entry the newest deletion that keeps
     * it is undone whole, so what went with it in that deletion comes back too. Each deletion must be one the agent's
     * person made, or may undo as one who sees all folders, at most a day old, and every document it keeps must be of
     * a module where the agent may add documents and the connection stores that at once. A deletion that kept a
     * folder's documents, moving them out, moves them back into the folder: each of them must be one the agent reads
     * and may change directly. Folders and files that come back need the right to add in some module, stored at once.
     * Every folder, document and file the deletions hold counts against the hourly limit of changes.
     *
     * <p>A restore puts back what was there, so it also brings back documents of types that their module otherwise
     * changes only through its own tools; nothing about such a document changes but that it is back.
     *
     * <p>Runs in one transaction with the agent as the actor.
     *
     * @param call    the call
     * @param project the project
     * @param named   the entries, each with its kind
     * @return the result: the deletions undone and what came back
     */
    @NotNull
    ToolOutcome restore(@NotNull final CoreToolCall call,
                        @NotNull final ProjectReach project,
                        @NotNull final Map<UUID, String> named) {
        if (named.isEmpty()) {
            return CoreContext.refused("Name at least one entry to restore." + NOTHING);
        }
        final boolean asked = call.arguments().path("suggest").asBoolean(false);
        final Map<UUID, FolderTrash.Deletion> deletions = new LinkedHashMap<>();
        for (final Map.Entry<UUID, String> entry : named.entrySet()) {
            final Optional<FolderTrash.Deletion> deletion = this.trash.newestHolding(project.projectId(),
                    entry.getKey(), entry.getValue()).flatMap(id -> this.transactions.execute(status ->
                    this.trash.find(id, project.projectId())));
            if (deletion.isEmpty() || deletion.get().deletedAt().isBefore(Instant.now().minus(
                    FolderService.UNDO_WINDOW))) {
                return CoreContext.refused("There is no " + entry.getValue() + " " + entry.getKey() + " in this "
                        + "project's trash that can still be brought back; the trash keeps things for a day, then "
                        + "deletes them for good." + NOTHING);
            }
            deletions.putIfAbsent(deletion.get().id(), deletion.get());
        }
        final boolean exempt = project.access().folders().exempt();
        for (final FolderTrash.Deletion deletion : deletions.values()) {
            if (!exempt && !call.actor().person().id().equals(deletion.userId())) {
                return CoreContext.refused("What these entries came with went to the trash by another person's "
                        + "deletion, and this agent brings back only what its person deleted. That person, or one "
                        + "who sees all folders, can bring it back in Parison's explorer." + NOTHING);
            }
        }
        int changes = 0;
        boolean structure = false;
        for (final FolderTrash.Deletion deletion : deletions.values()) {
            for (final FolderTrash.Kept kept : this.trash.documentsKeptBy(deletion.id())) {
                if (!project.allows(kept.moduleId(), ToolIntent.ADD)) {
                    return CoreContext.refused("Bringing this back also brings back a document of the module "
                            + kept.moduleId() + ", and this agent may not add documents of that module. Its person "
                            + "can allow that on the Agents page in Parison." + NOTHING);
                }
                if (asked || project.access().mustSuggest(Action.ADD, new DocumentPlace(project.projectId(),
                        kept.id(), kept.moduleId(), kept.typeName(), kept.folderId()))) {
                    return CoreContext.refused("Bringing things back from the trash cannot wait for review as a "
                            + "suggestion, and " + (asked ? "this call asked for one" : "this connection's settings "
                            + "make adding documents of the module " + kept.moduleId() + " wait") + ". A person can "
                            + "do it in Parison's explorer." + NOTHING);
                }
            }
            final ToolOutcome refused = this.movedBack(project, deletion, asked);
            if (refused != null) {
                return refused;
            }
            final FolderTrash.Size size = this.trash.size(deletion.id());
            changes = (int) Math.min(Integer.MAX_VALUE, (long) changes + size.total());
            structure |= size.folders() > 0 || size.files() > 0 || !FolderService.ENTRIES.equals(deletion.mode());
        }
        if (structure) {
            requireStructure(project, ToolIntent.ADD, Action.ADD, asked, "Bringing folders and files back");
        }
        return this.direct(call, Math.max(1, changes), () -> {
            final ObjectNode result = JsonNodeFactory.instance.objectNode();
            final ArrayNode undone = result.putArray("deletions");
            int folderCount = 0;
            int documentCount = 0;
            int fileCount = 0;
            int renamed = 0;
            final ArrayNode kept = JsonNodeFactory.instance.arrayNode();
            int stayed = 0;
            int notListed = 0;
            for (final FolderTrash.Deletion deletion : deletions.values()) {
                undone.add(deletion.id().toString());
                if (FolderService.ENTRIES.equals(deletion.mode())) {
                    final FolderViews.EntriesRestored back = this.folders.undoEntries(project.projectId(),
                            deletion.id(), call.actor().person());
                    folderCount += back.folders();
                    documentCount += back.documents();
                    fileCount += back.files();
                    renamed += back.renamed();
                } else {
                    final FolderViews.Restored back = this.folders.undo(project.projectId(), deletion.id(),
                            call.actor().person(), project.access().folders());
                    folderCount += 1;
                    documentCount += back.documents();
                    renamed += back.renamed() ? 1 : 0;
                    // Only what this agent sees is in the list; what stayed elsewhere is counted, the rest too.
                    notListed += back.notListed();
                    for (final FolderViews.Kept left : back.kept()) {
                        if (left.why().equals("MOVED")) {
                            stayed++;
                        } else {
                            kept.addObject().put("id", left.id().toString()).put("entry", left.entry())
                                    .put("name", left.name());
                        }
                    }
                }
            }
            result.put("folders", folderCount);
            result.put("documents", documentCount);
            result.put("files", fileCount);
            result.put("renamed", renamed);
            if (!kept.isEmpty()) {
                result.set("kept", kept);
            }
            if (stayed > 0) {
                result.put("stayedElsewhere", stayed);
            }
            if (notListed > 0) {
                result.put("notListed", notListed);
            }
            return result;
        });
    }

    /**
     * Checks the documents that undoing a deletion moves back into its folder: a deletion that kept a folder's
     * contents moved them up to the folder's parent, and its undo moves those still there back in. Each must be one
     * the agent reads, of a module where it may change documents, and one it may change directly.
     *
     * @param project  the project
     * @param deletion the deletion
     * @param asked    whether the call asked for suggestions
     * @return the refusal, or {@code null} if every such document may move back
     */
    @Nullable
    private ToolOutcome movedBack(@NotNull final ProjectReach project,
                                  @NotNull final FolderTrash.Deletion deletion,
                                  final boolean asked) {
        final List<UUID> moved = this.trash.moves(deletion.id()).stream()
                .filter(move -> "DOCUMENT".equals(move.subject())).map(FolderTrash.Move::subjectId).toList();
        if (moved.isEmpty() || deletion.folderId() == null) {
            return null;
        }
        final UUID former = (UUID) this.trash.rootOf(deletion.id(), deletion.folderId()).get("parent_id");
        // The folder comes back where it was if that folder is still there, else at the top, as the undo does.
        final UUID parent = former != null && project.access().folders().folder(former) != null ? former : null;
        final Map<UUID, DocumentPlace> readable = this.context.readable(project, moved);
        for (final UUID id : moved) {
            final DocumentPlace place = readable.get(id);
            if (place == null) {
                // Undo moves back only what still lies where the deletion left it.
                if (this.stored.findByIdAndProjectId(id, project.projectId())
                        .filter(document -> Objects.equals(document.folderId(), parent)).isPresent()) {
                    return CoreContext.refused("Bringing this back also moves documents that this agent may not "
                            + "read back into the folder. A person can do it in Parison's explorer." + NOTHING);
                }
                continue;
            }
            if (!Objects.equals(place.folderId(), parent)) {
                continue;
            }
            if (!project.allows(place.moduleId(), ToolIntent.CHANGE)
                    || !project.access().may(Action.CHANGE, place)) {
                return CoreContext.refused("Bringing this back also moves the document " + id + " of the module "
                        + place.moduleId() + " back into the folder, and this agent may not change it. A person can "
                        + "do it in Parison's explorer, or its person can allow that on the Agents page." + NOTHING);
            }
            if (asked || project.access().mustSuggest(Action.CHANGE, place)) {
                return CoreContext.refused("Bringing this back also moves the document " + id + " back into the "
                        + "folder, which cannot wait for review as a suggestion, and " + (asked ? "this call asked "
                        + "for one" : "this connection's settings make changing it wait") + ". A person can do it in "
                        + "Parison's explorer." + NOTHING);
            }
        }
        return null;
    }

    /**
     * Lists what a call names as the entries the explorer's deletion takes.
     *
     * @param named the entries
     * @return the references with the versions read
     */
    @NotNull
    @Unmodifiable
    static List<FolderViews.EntryReference> references(@NotNull final List<Named> named) {
        final List<FolderViews.EntryReference> references = new ArrayList<>();
        for (final Named entry : named) {
            references.add(new FolderViews.EntryReference(entry.kind(), entry.id(), entry.version()));
        }
        return List.copyOf(references);
    }

    /**
     * Writes an entry for the agent.
     *
     * @param array  the list to add it to
     * @param entry  the entry
     * @param folder where it is now, or {@code null} for the top level
     * @param name   its name now
     */
    static void describe(@NotNull final ArrayNode array,
                         @NotNull final Named entry,
                         @Nullable final UUID folder,
                         @NotNull final String name) {
        final ObjectNode item = array.addObject();
        item.put("entry", entry.kind());
        item.put("id", entry.id().toString());
        item.put("name", name);
        item.put("folder", folder == null ? TOP : folder.toString());
    }

    /**
     * A tool's work in the project its call names.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    interface Work {

        /**
         * Does the work.
         *
         * @param project the project
         * @return the outcome
         * @throws Refused if the call is refused before anything runs
         */
        @NotNull
        ToolOutcome run(@NotNull final ProjectReach project);
    }

    /**
     * A folder, document or file a call names, as it is now.
     *
     * @param kind    {@code folder}, {@code document} or {@code file}
     * @param id      its id
     * @param name    its name
     * @param folder  the folder it is in, or {@code null} for the top level
     * @param version its current version
     * @param place   where a document sits, for its rights; {@code null} for a folder or a file
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Named(@NotNull String kind,
                 @NotNull UUID id,
                 @NotNull String name,
                 @Nullable UUID folder,
                 long version,
                 @Nullable DocumentPlace place) {
    }

    /**
     * A call refused before anything ran, with the sentence the agent reads.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Refused extends RuntimeException {

        /**
         * The serial version.
         */
        private static final long serialVersionUID = 1L;

        /**
         * Creates the refusal.
         *
         * @param sentence what the agent reads, ending with that nothing was changed
         */
        Refused(@NotNull final String sentence) {
            super(sentence, null, false, false);
        }
    }
}
