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
package de.splatgames.parison.server.platform.mcp.core.text;

import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.action.ActionDefinition;
import de.splatgames.parison.module.api.action.ActionFailure;
import de.splatgames.parison.module.api.action.DocumentText;
import de.splatgames.parison.module.api.action.TextWriter;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.module.api.tool.edit.Edit;
import de.splatgames.parison.server.common.actor.ActingAs;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.document.service.DocumentService;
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
import de.splatgames.parison.server.platform.modules.loading.ModuleRegistry;
import de.splatgames.parison.server.workspace.project.permission.DocumentPlace;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * The core tool {@code document_texts_change}: writes the source-language text of slots of documents, such as a
 * character's name or a dialog's line, all or nothing.
 *
 * <p>These texts live in translation tables, in rows the document owns, so a translator sees them and the document
 * shows them in every language. The tool writes them through the action the owning module declares with
 * {@link de.splatgames.parison.module.api.action.ActionSpec#writesTexts}, exactly as the module's editor does: the
 * action creates a missing row and keeps its key and its link to the document. Before any action runs, the tool
 * refuses the whole call if a change names a slot the document does not have, as the module's declared slot check
 * answers, or names a slot of a document twice.
 *
 * <p>The changes of one call run as one unit and are applied through {@link ToolEditRouter} with
 * {@link ToolEditRouter.Wholeness#TOGETHER}: the connection's mode decides between writing and suggesting, but all
 * changes go the same way, and a call whose rows and links would be split between written and suggested is refused.
 * Suggestions are accepted one by one, so changes wait for review only when each stands alone; a module's first text,
 * which makes its table, and a first text that needs a new link in the document are refused as suggestions.
 *
 * <p>Each change names the text the agent read as {@code from}; the module refuses the change if the text moved on
 * since, so nobody's words are overwritten unseen. A slot without a row in the translation table has no text, so its
 * {@code from} must be empty.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class DocumentTextsChangeTool implements CoreTool {

    /**
     * The tool's name.
     */
    @NotNull
    public static final String NAME = "document_texts_change";

    /**
     * The most changes one call takes.
     */
    private static final int MOST_CHANGES = 200;

    /**
     * The most characters of a text the schema admits.
     */
    private static final int TEXT_LENGTH = 20_000;

    /**
     * Logs contributions that fail while text slots are checked.
     */
    @NotNull
    private static final Logger LOG = LoggerFactory.getLogger(DocumentTextsChangeTool.class);

    /**
     * The most characters of the reason the schema admits.
     */
    private static final int REASON_LENGTH = 2000;

    /**
     * How many locks the projects share for calls that make a translation table.
     */
    private static final int LOCKS = 64;

    /**
     * The locks of calls that make a translation table, a project's always the same one: such a call runs its
     * actions again and is stored while it holds its project's lock, so a second call waiting for it finds the table
     * the first one made and adds its rows there instead of making another table.
     */
    @NotNull
    private final ReentrantLock[] creating = new ReentrantLock[LOCKS];

    /**
     * The tool as agents see it.
     */
    @NotNull
    private final RegisteredTool tool = new RegisteredTool(NAME, "Change a document's texts",
            "Writes the texts people read that a document keeps in translation tables, in the table's source "
                    + "language: a character's name and description (slots name and description), a dialog's line "
                    + "(slot n.<node id>), an answer of a choice (slot n.<node id>.a.<answer id>) and the texts "
                    + "of another module's node (slot n.<node id>.x.<name>), a scene's texts (slot "
                    + "step.<step id>.<name>). The slot must exist in the document's content; add a dialog's node "
                    + "or answer first with dialog__nodes_add, which names its slots. Give from, the text you "
                    + "read for the slot (empty if it has none yet, see translation__document_texts_read); a "
                    + "change whose text moved on since is refused; a slot without a row in the translation "
                    + "table needs an empty from. Each slot of a document at most once per call. Other languages "
                    + "are translations: write them with translation__translations_add or "
                    + "translation__translations_change on the row's table and entry, which "
                    + "translation__document_texts_read lists. All changes are applied together or none. The very "
                    + "first text of a module in a project makes the module's translation table, so while a module has "
                    + "no texts yet write one text alone first. Needs the right to change the "
                    + "document's module and Translation; depending on this connection's settings the changes are "
                    + "written at once or wait as suggestions for review, but always all the same way: a call "
                    + "whose changes would be split between both is refused. Suggestions are accepted one by one, "
                    + "so only changes that each stand alone may wait: a module's first text and a slot's first "
                    + "text in a document that has none linked yet (a row plus its link) are refused as "
                    + "suggestions. Needs the Translation module in the project.",
            Schemas.object().project()
                    .objects("changes", "The texts to write, one per slot.", true, MOST_CHANGES, Schemas.object()
                            .string("document", "The document's id, as documents_read lists it.", true, 64)
                            .string("slot", "The slot, such as name or n.hello.", true, 200)
                            .string("from", "The source text you read for the slot; empty if it has none yet.",
                                    true, TEXT_LENGTH)
                            .string("text", "The new source text.", true, TEXT_LENGTH))
                    .flag("suggest", "Let the changes wait for review as suggestions, whatever this connection's "
                            + "settings allow.")
                    .string(HostToolRegistry.REASON, HostToolRegistry.REASON_DESCRIPTION, false, REASON_LENGTH)
                    .build(), null, ToolIntent.CHANGE, false, null);

    /**
     * What every core tool needs.
     */
    @NotNull
    private final CoreContext context;

    /**
     * Knows the types.
     */
    @NotNull
    private final DocumentService documents;

    /**
     * Routes and applies the changes.
     */
    @NotNull
    private final ToolEditRouter router;

    /**
     * Finds the modules' declarations, for their text actions.
     */
    @NotNull
    private final ActiveDefinitions definitions;

    /**
     * Runs the text actions.
     */
    @NotNull
    private final CoreActions actions;

    /**
     * Knows what the modules contribute, for the slots of parts other modules describe.
     */
    @NotNull
    private final ModuleRegistry registry;

    /**
     * Creates the tool.
     *
     * @param context     what every core tool needs
     * @param documents   knows the types
     * @param router      routes and applies the changes
     * @param definitions finds the modules' declarations
     * @param actions     runs the text actions
     * @param registry    knows what the modules contribute
     * @throws NullPointerException if an argument is {@code null}
     */
    public DocumentTextsChangeTool(@NotNull final CoreContext context,
                                   @NotNull final DocumentService documents,
                                   @NotNull final ToolEditRouter router,
                                   @NotNull final ActiveDefinitions definitions,
                                   @NotNull final CoreActions actions,
                                   @NotNull final ModuleRegistry registry) {
        this.context = Objects.requireNonNull(context, "context");
        this.documents = Objects.requireNonNull(documents, "documents");
        this.router = Objects.requireNonNull(router, "router");
        this.definitions = Objects.requireNonNull(definitions, "definitions");
        this.actions = Objects.requireNonNull(actions, "actions");
        this.registry = Objects.requireNonNull(registry, "registry");
        for (int index = 0; index < LOCKS; index++) {
            this.creating[index] = new ReentrantLock();
        }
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
     * Checks and writes the texts.
     *
     * @param call the call
     * @return what was written, or a refusal
     */
    @NotNull
    @Override
    public ToolOutcome call(@NotNull final CoreToolCall call) {
        final Optional<ProjectReach> project = this.context.project(call);
        if (project.isEmpty()) {
            return this.context.noProject(call);
        }
        final JsonNode changes = call.arguments().path("changes");
        if (!changes.isArray() || changes.isEmpty()) {
            return CoreContext.refused("Name at least one change; nothing was changed.");
        }
        final Map<String, List<Writing<?>>> byModule = new LinkedHashMap<>();
        final Set<String> seen = new HashSet<>();
        final Map<UUID, Object> contents = new HashMap<>();
        final Extensions extensions = this.registry.extensions(project.get().modules().stream().map(ModuleId::of)
                .toList(), failure -> LOG.debug("A contribution failed while text slots were checked: {}", failure));
        for (final JsonNode change : changes) {
            final String named = change.path("document").asString("").strip();
            final String slot = change.path("slot").asString("").strip();
            final UUID id;
            try {
                id = UUID.fromString(named);
            } catch (final IllegalArgumentException malformed) {
                return CoreContext.noDocument(named);
            }
            final Optional<DocumentPlace> place = this.context.readable(project.get(), id);
            if (place.isEmpty()) {
                return CoreContext.noDocument(named);
            }
            if (slot.isEmpty()) {
                return CoreContext.refused("Every change names a slot; nothing was changed.");
            }
            final String module = place.get().moduleId();
            if (!project.get().allows(module, ToolIntent.CHANGE)) {
                return CoreContext.refused("This agent may not change documents of the module " + module + " in "
                        + "this project. Its person can allow that on the Agents page in Parison; nothing was "
                        + "changed.");
            }
            final DocumentDefinition<?> definition;
            try {
                definition = this.documents.definition(module, place.get().typeName());
            } catch (final ApiException refused) {
                return CoreContext.refused(refused.getMessage() + ". Nothing was changed.");
            }
            final Optional<ActionDefinition<?, ?>> writer = this.definitions.find(module).stream()
                    .map(ModuleDefinition::actions).flatMap(List::stream)
                    .filter(action -> action.texts().containsKey(definition.type())).findFirst();
            if (writer.isEmpty()) {
                return CoreContext.refused("Documents of the type " + place.get().typeName() + " of the module "
                        + module + " keep no texts in translation tables that agents may write; change their "
                        + "values with document_values_change. Nothing was changed.");
            }
            if (!seen.add(id + "\u0000" + slot)) {
                return CoreContext.refused("The slot " + slot + " of document " + id + " is named twice in this "
                        + "call; name each slot once. Nothing was changed.");
            }
            final TextWriter<?> texts = Objects.requireNonNull(writer.get().texts().get(definition.type()));
            final Object content;
            if (contents.containsKey(id)) {
                content = contents.get(id);
            } else {
                final Optional<Object> read = this.content(call, project.get(), id, definition);
                if (read.isEmpty()) {
                    return CoreContext.noDocument(named);
                }
                content = read.get();
                contents.put(id, content);
            }
            if (!texts.has(content, extensions, slot)) {
                return CoreContext.refused("Document " + id + " has no text slot " + slot + "; read its slots with "
                        + "translation__document_texts_read, and add a node or answer first with "
                        + "document_values_change. Nothing was changed.");
            }
            byModule.computeIfAbsent(module, key -> new ArrayList<>()).add(new Writing<>(writer.get(),
                    definition.type(), new DocumentText(id.toString(), slot, change.path("text").asString(""),
                    change.path("from").asString(""))));
        }
        final ToolOutcome unlocked = this.write(call, project.get(), changes.size(), byModule, false);
        if (unlocked != null) {
            return unlocked;
        }
        final ReentrantLock lock = this.creating[Math.floorMod(project.get().projectId().hashCode(), LOCKS)];
        lock.lock();
        try {
            return Objects.requireNonNull(this.write(call, project.get(), changes.size(), byModule, true), "outcome");
        } finally {
            lock.unlock();
        }
    }

    /**
     * Runs the text actions of a call and stores what they made.
     *
     * <p>A call that makes a translation table is stored only while it holds its project's lock: without it, the
     * actions' edits are dropped and nothing is stored, and the caller runs the call again under the lock, where the
     * actions read the tables anew.
     *
     * @param call     the call
     * @param project  the project
     * @param count    how many changes the call names
     * @param byModule the texts to write, by module
     * @param locked   whether the call holds its project's lock
     * @return what was written or a refusal, or {@code null} if the call makes a table and must run again under the
     *         lock
     */
    @Nullable
    private ToolOutcome write(@NotNull final CoreToolCall call,
                              @NotNull final ProjectReach project,
                              final int count,
                              @NotNull final Map<String, List<Writing<?>>> byModule,
                              final boolean locked) {
        final List<ToolEditRouter.Produced> produced = new ArrayList<>();
        final Set<DocumentRef> followed = new LinkedHashSet<>();
        for (final Map.Entry<String, List<Writing<?>>> module : byModule.entrySet()) {
            final List<CoreActions.Step> steps = module.getValue().stream()
                    .<CoreActions.Step>map(writing -> writing::run).toList();
            final CoreActions.Ran ran = this.actions.run(call, project, ModuleId.of(module.getKey()), steps);
            if (ran.failure() != null) {
                return CoreContext.refused(ran.failure());
            }
            if (creations(ran.produced()) > 1) {
                final DocumentText first = module.getValue().getFirst().text();
                return CoreContext.refused("The texts of the module " + module.getKey() + " have no translation "
                        + "table yet, and the first text written makes it, so this call would make several. Write "
                        + "one text first, such as slot " + first.slot() + " of document " + first.document()
                        + ", then the others in a second call. Nothing was changed.");
            }
            produced.addAll(ran.produced());
            followed.addAll(ran.followed());
        }
        if (!locked && creations(produced) > 0) {
            return null;
        }
        final boolean suggest = call.arguments().path("suggest").asBoolean(false);
        final String reason = call.arguments().path(HostToolRegistry.REASON).isString()
                ? call.arguments().path(HostToolRegistry.REASON).asString() : null;
        final EditApplication applied = this.router.applyUnit(call.actor(), project.projectId(),
                project.access(), produced, followed, suggest, reason, call.cancellation(),
                ToolEditRouter.Wholeness.TOGETHER);
        if (!applied.complete()) {
            return new ToolOutcome(true, null, Objects.requireNonNull(applied.sentence()), applied.edits());
        }
        final ObjectNode result = JsonNodeFactory.instance.objectNode();
        result.put("changes", count);
        result.put("stored", applied.edits().stored());
        result.put("suggested", applied.edits().suggested());
        return this.context.answer(result, applied.edits());
    }

    /**
     * Reads a document's content as its module knows it, for the check of its text slots.
     *
     * @param call       the call
     * @param project    the project
     * @param id         the document
     * @param definition the document's type
     * @return the decoded content, or empty if the agent may not read the document or it does not decode
     */
    @NotNull
    private Optional<Object> content(@NotNull final CoreToolCall call,
                                     @NotNull final ProjectReach project,
                                     @NotNull final UUID id,
                                     @NotNull final DocumentDefinition<?> definition) {
        final JsonNode stored;
        try {
            stored = ActingAs.call(call.actor(), () -> this.documents.read(project.projectId(), id,
                    call.actor().person())).content();
        } catch (final ApiException refused) {
            return Optional.empty();
        }
        return definition.codec().parse(JsonNodeOps.INSTANCE, stored).result().map(Object.class::cast);
    }

    /**
     * Counts the documents the actions of one module create.
     *
     * <p>Each text runs the module's action on its own, and an action makes the table for its module's texts when
     * none exists yet. Two such tables would break the rule that a module's texts stay in one table, so a call that
     * makes more than one is refused before anything is written.
     *
     * @param produced the edits the actions produced
     * @return the number of created documents
     */
    private static long creations(@NotNull final List<ToolEditRouter.Produced> produced) {
        return produced.stream().filter(edit -> edit.edit() instanceof final Edit.DocumentEdit document
                && document.action() == Edit.DocumentAction.CREATE).count();
    }

    /**
     * One text to write, with the action that writes it.
     *
     * @param <I>    the action's input
     * @param action the module's text action
     * @param type   the document's type
     * @param text   the text
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Writing<I extends Record>(@NotNull ActionDefinition<I, ?> action,
                                             @NotNull DocumentType<?> type,
                                             @NotNull DocumentText text) {

        /**
         * Runs the action for the text.
         *
         * @param nested runs actions inside the unit
         * @throws ActionFailure if the module refuses the text
         */
        void run(@NotNull final ActionRunner.ToolActions nested) throws ActionFailure {
            final TextWriter<? extends I> writer = Objects.requireNonNull(this.action.texts().get(this.type));
            nested.run(this.action.ref(), writer.inputFor(this.text));
        }
    }
}
