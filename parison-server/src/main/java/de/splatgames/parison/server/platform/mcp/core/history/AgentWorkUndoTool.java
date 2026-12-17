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

package de.splatgames.parison.server.platform.mcp.core.history;

import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.history.revert.AgentRevert;
import de.splatgames.parison.server.content.history.revert.AgentReverts;
import de.splatgames.parison.server.content.history.revert.DocumentRevert;
import de.splatgames.parison.server.content.history.revert.DocumentStep;
import de.splatgames.parison.server.content.history.revert.RevertPreview;
import de.splatgames.parison.server.content.history.revert.RevertResult;
import de.splatgames.parison.server.content.history.revert.RevertScope;
import de.splatgames.parison.server.content.history.revert.RevertWindow;
import de.splatgames.parison.server.content.history.revert.dto.RevertViews;
import de.splatgames.parison.server.platform.mcp.core.CoreContext;
import de.splatgames.parison.server.platform.mcp.core.Schemas;
import de.splatgames.parison.server.platform.mcp.tool.EditCount;
import de.splatgames.parison.server.platform.mcp.tool.ProjectReach;
import de.splatgames.parison.server.platform.mcp.tool.RegisteredTool;
import de.splatgames.parison.server.platform.mcp.tool.ToolOutcome;
import de.splatgames.parison.server.platform.mcp.tool.core.CoreTool;
import de.splatgames.parison.server.platform.mcp.tool.core.CoreToolCall;
import de.splatgames.parison.server.platform.mcp.tool.persistence.ToolQueries;
import de.splatgames.parison.server.workspace.project.permission.Action;
import de.splatgames.parison.server.workspace.project.permission.DocumentPlace;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.stereotype.Component;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The core tool {@code agent_work_undo}: takes back this agent's own writes, the way its person does on the account
 * page.
 *
 * <p>It runs the same undo as the page, in two steps: without a token it shows what an undo would do and returns the
 * token; with the token it runs exactly that, in one step across every document, or, when anything changed since,
 * stores nothing and returns the fresh preview. Only this agent's own work is undone; what anyone changed after it
 * stays. The undo is one change in each document's history, made by the person, as on the page, so an undo run twice
 * does nothing the second time.
 *
 * <p>The agent runs an undo only where it may still do every step of it directly, under its grant and its mode: values
 * and names going back need the right to change the document, a document it created going to the trash the right to
 * delete it, a document it deleted coming back from the trash the right to add or to delete documents where it lay,
 * and a move back the right to change it in both folders. A step its mode would turn into a suggestion is out of
 * reach too: an undo is never a suggestion. When anything is out of reach, nothing is undone, and the answer counts
 * those documents for one document at a time or for the person's account page. A document the agent may no longer
 * read, in the project or where it lay in the trash, is never named in an answer, only counted, so an undo shows no
 * name, folder or person the grant hides.
 *
 * <p>The agent's comments are not part of the undo; it deletes them with {@code comment_delete}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class AgentWorkUndoTool implements CoreTool {

    /**
     * The tool's name.
     */
    @NotNull
    public static final String NAME = "agent_work_undo";

    /**
     * The name of the argument with the preview's token.
     */
    @NotNull
    private static final String TOKEN = "token";

    /**
     * The tool as agents see it.
     */
    @NotNull
    private final RegisteredTool tool = new RegisteredTool(NAME, "Undo this agent's work",
            "Takes back this agent's own changes, the way its person does on the account page. First call it "
                    + "without a token: it shows per document what would go back, what stays because someone "
                    + "changed it since, and returns a token. Then call it again with the same window and document "
                    + "and that token to run it, in one step for every document. If anything changed in between, "
                    + "nothing is stored and the answer has ran=false and a fresh preview with a new token. Only "
                    + "this agent's work is undone, never that of other agents or people. The undo is the person's "
                    + "change in each document's history; open suggestions of this agent stay open "
                    + "(suggestions_withdraw takes them back), and its comments stay (comment_delete takes them "
                    + "back). Runs only where this agent may still do every step directly, not as a suggestion: "
                    + "values and names going back need the change right, a document it created going to the "
                    + "trash the delete right, one it deleted coming back the add or delete right, a move back the "
                    + "change right in both folders. Otherwise nothing is undone, outOfReach counts those "
                    + "documents and the agent may undo document by document where it may. Documents it may no "
                    + "longer read are never named, only counted as notShown.",
            Schemas.object()
                    .choice("window", "How far back: LAST_RUN (this agent's calls up to its last pause of ten "
                            + "minutes), TODAY or ALL.", true, List.of("LAST_RUN", "TODAY", "ALL"))
                    .string("document", "Only this document's id; leave it out for every document.", false, 64)
                    .string(TOKEN, "The token of the preview to run; leave it out for a preview.", false, 4096)
                    .build(), null, ToolIntent.CHANGE, true, null);

    /**
     * What every core tool needs.
     */
    @NotNull
    private final CoreContext context;

    /**
     * Undoes agents' work.
     */
    @NotNull
    private final AgentRevert reverts;

    /**
     * Finds the projects of documents.
     */
    @NotNull
    private final AgentReverts projects;

    /**
     * Finds where documents lie, in the project or in the trash.
     */
    @NotNull
    private final ToolQueries queries;

    /**
     * Creates the tool.
     *
     * @param context  what every core tool needs
     * @param reverts  undoes agents' work
     * @param projects finds the projects of documents
     * @param queries  finds where documents lie, in the project or in the trash
     * @throws NullPointerException if an argument is {@code null}
     */
    public AgentWorkUndoTool(@NotNull final CoreContext context,
                             @NotNull final AgentRevert reverts,
                             @NotNull final AgentReverts projects,
                             @NotNull final ToolQueries queries) {
        this.context = Objects.requireNonNull(context, "context");
        this.reverts = Objects.requireNonNull(reverts, "reverts");
        this.projects = Objects.requireNonNull(projects, "projects");
        this.queries = Objects.requireNonNull(queries, "queries");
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
     * Previews or runs the undo.
     *
     * <p>Documents this agent may not read are left out of every answer and only counted, so an undo never names a
     * document, a folder or a person the agent's grant no longer shows it.
     *
     * @param call the call
     * @return the preview, what the undo did, or a refusal
     */
    @NotNull
    @Override
    public ToolOutcome call(@NotNull final CoreToolCall call) {
        final String windowText = CoreContext.text(call, "window");
        final Optional<RevertWindow> window = parse(windowText);
        if (window.isEmpty()) {
            return CoreContext.refused("The window is LAST_RUN, TODAY or ALL, not " + windowText + ".");
        }
        final String documentText = CoreContext.text(call, "document");
        final Optional<UUID> document = CoreContext.id(call, "document");
        if (documentText != null && document.isEmpty()) {
            return CoreContext.noDocument(documentText);
        }
        final UUID connection = Objects.requireNonNull(call.actor().agent()).connectionId();
        final RevertScope scope = new RevertScope(connection, window.get(), document.orElse(null));
        final String token = CoreContext.text(call, TOKEN);
        try {
            final RevertPreview preview = this.reverts.preview(call.actor(), scope);
            final Map<UUID, UUID> where = this.projectsOf(preview.documents());
            final Map<UUID, Seen> seen = this.seen(call, preview.documents(), where);
            final List<DocumentRevert> shown = shown(preview.documents(), seen);
            final List<UUID> beyond = beyond(preview.documents(), seen);
            final List<UUID> namedBeyond = beyond.stream().filter(seen::containsKey).toList();
            if (token == null) {
                final ObjectNode result = this.context.json().valueToTree(RevertViews.PreviewView.of(
                        new RevertPreview(preview.token(), shown, preview.suggestionsToReject()), where));
                final int hidden = preview.documents().size() - shown.size();
                if (hidden > 0) {
                    result.put("notShown", hidden);
                }
                if (!beyond.isEmpty()) {
                    result.put("outOfReach", beyond.size());
                    final ArrayNode out = result.putArray("outOfReachDocuments");
                    namedBeyond.forEach(id -> out.add(id.toString()));
                    result.put("note", "This agent may no longer undo " + beyond.size() + " of these documents "
                            + "directly (" + (beyond.size() - namedBeyond.size()) + " of them it may not even read, "
                            + "so they are not shown), so it cannot run this undo; undo document by document where "
                            + "it may, or let the person undo it on the account page.");
                } else if (hidden > 0) {
                    result.put("note", hidden + " documents of this undo lie where this agent may not read, so "
                            + "they are not shown; the undo only leaves them alone or takes back nothing there.");
                }
                return this.context.answer(result);
            }
            if (!beyond.isEmpty()) {
                return CoreContext.refused("Nothing was undone: this agent may no longer undo " + beyond.size()
                        + " of the documents directly" + (namedBeyond.isEmpty() ? "" : " (" + namedBeyond + " and "
                        + (beyond.size() - namedBeyond.size()) + " it may not read)") + ". Undo document by "
                        + "document where it may, or let the person undo it on the account page.");
            }
            final int fits = (int) preview.documents().stream().filter(AgentWorkUndoTool::undoes).count();
            final Optional<ToolOutcome> budget = this.context.takeWrites(call, fits);
            if (budget.isPresent()) {
                return budget.get();
            }
            final RevertResult result = this.reverts.run(call.actor(), scope, token);
            final List<DocumentRevert> named = new ArrayList<>(result.documents());
            if (result.fresh() != null) {
                named.addAll(result.fresh().documents());
            }
            final Map<UUID, UUID> after = this.projectsOf(named);
            final Map<UUID, Seen> seenAfter = this.seen(call, named, after);
            final RevertPreview fresh = result.fresh() == null ? null : new RevertPreview(result.fresh().token(),
                    shown(result.fresh().documents(), seenAfter), result.fresh().suggestionsToReject());
            final RevertResult visible = new RevertResult(result.ran(), shown(result.documents(), seenAfter),
                    result.rejectedSuggestions(), fresh);
            final ObjectNode answer = this.context.json().valueToTree(RevertViews.ResultView.of(visible, after));
            final int hidden = named.size() - visible.documents().size()
                    - (fresh == null ? 0 : fresh.documents().size());
            if (hidden > 0) {
                answer.put("notShown", hidden);
            }
            final int undone = result.ran() ? (int) result.documents().stream()
                    .filter(AgentWorkUndoTool::undoes).count() : 0;
            return this.context.answer(answer, new EditCount(undone, 0, 0));
        } catch (final ApiException refused) {
            return CoreContext.refused(refused);
        }
    }

    /**
     * Finds, for each document of an undo, where it lies and whether this agent may read it there.
     *
     * <p>A document in the project lies where the project's tree has it; one in the trash where it lay when it was
     * deleted, as its newest deletion kept it. Only documents in a project of this call that the agent may read in a
     * module turned on there are seen.
     *
     * @param call      the call
     * @param documents the documents' parts of the undo
     * @param where     the project per document
     * @return what this agent sees of each document it may read, by id; the others are absent
     */
    @NotNull
    private Map<UUID, Seen> seen(@NotNull final CoreToolCall call,
                                 @NotNull final List<DocumentRevert> documents,
                                 @NotNull final Map<UUID, UUID> where) {
        final Map<UUID, ProjectReach> reach = new HashMap<>();
        this.context.reach(call.actor()).stream().filter(project -> call.projects().contains(project.projectId()))
                .forEach(project -> reach.put(project.projectId(), project));
        final Map<UUID, List<UUID>> byProject = new HashMap<>();
        for (final DocumentRevert revert : documents) {
            final UUID project = where.get(revert.documentId());
            if (project != null && reach.containsKey(project)) {
                byProject.computeIfAbsent(project, key -> new ArrayList<>()).add(revert.documentId());
            }
        }
        final Map<UUID, Seen> seen = new HashMap<>();
        byProject.forEach((project, ids) -> {
            final ProjectReach reached = reach.get(project);
            final Map<UUID, DocumentPlace> places = new HashMap<>(this.queries.places(project, ids));
            final List<UUID> trashed = ids.stream().filter(id -> !places.containsKey(id)).toList();
            if (!trashed.isEmpty()) {
                places.putAll(this.queries.trashedPlaces(project, trashed));
            }
            places.forEach((id, place) -> {
                if (reached.modules().contains(place.moduleId()) && reached.access().may(Action.READ, place)) {
                    seen.put(id, new Seen(reached, place));
                }
            });
        });
        return seen;
    }

    /**
     * Keeps the documents of an undo that this agent may read.
     *
     * @param documents the documents' parts of the undo
     * @param seen      what the agent sees, by document
     * @return the documents it may read, in the undo's order
     */
    @NotNull
    private static List<DocumentRevert> shown(@NotNull final List<DocumentRevert> documents,
                                              @NotNull final Map<UUID, Seen> seen) {
        return documents.stream().filter(revert -> seen.containsKey(revert.documentId())).toList();
    }

    /**
     * Lists the documents of an undo whose steps this agent may not take directly.
     *
     * <p>Each step needs what doing it would need of the agent, directly and not as a suggestion: taking back a
     * creation moves the document to the trash and needs the right to delete it; bringing a deleted document back
     * from the trash needs the right to add or to delete documents where it lay; giving a name back needs the right
     * to change it; putting it back into its old folder needs the right to change it both where it is and in that
     * folder; values, cells and objects going back need the right to change it. A document the agent may not read
     * is out of reach as a whole.
     *
     * @param documents the documents' parts of the undo
     * @param seen      what the agent sees, by document
     * @return the documents out of reach, in the undo's order
     */
    @NotNull
    private static List<UUID> beyond(@NotNull final List<DocumentRevert> documents,
                                     @NotNull final Map<UUID, Seen> seen) {
        final List<UUID> out = new ArrayList<>();
        for (final DocumentRevert revert : documents) {
            if (!undoes(revert)) {
                continue;
            }
            final Seen place = seen.get(revert.documentId());
            if (place == null || !place.mayUndo(revert)) {
                out.add(revert.documentId());
            }
        }
        return out;
    }

    /**
     * Tells whether an undo takes anything back in a document.
     *
     * @param revert the document's part of the undo
     * @return {@code true} if a value or a step of it goes back
     */
    private static boolean undoes(@NotNull final DocumentRevert revert) {
        return revert.undone() > 0 || revert.steps().stream().anyMatch(DocumentStep::undone);
    }

    /**
     * Finds the projects of documents.
     *
     * @param documents the documents' parts of an undo
     * @return the project per document; documents that are gone are missing
     */
    @NotNull
    private Map<UUID, UUID> projectsOf(@NotNull final List<DocumentRevert> documents) {
        return this.projects.projectsOf(documents.stream().map(DocumentRevert::documentId).toList());
    }

    /**
     * Reads a window.
     *
     * @param text the window as the agent named it, or {@code null}
     * @return the window, or empty if the text names none
     */
    @NotNull
    private static Optional<RevertWindow> parse(@Nullable final String text) {
        if (text == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(RevertWindow.valueOf(text.strip().toUpperCase(Locale.ROOT)));
        } catch (final IllegalArgumentException unknown) {
            return Optional.empty();
        }
    }

    /**
     * A document of an undo as this agent sees it.
     *
     * @param reach the agent's reach in the document's project
     * @param place where the document lies, in the project or, for one in the trash, where it lay
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Seen(@NotNull ProjectReach reach, @NotNull DocumentPlace place) {

        /**
         * Tells whether the agent may take back every step the undo takes in the document, directly.
         *
         * @param revert the document's part of the undo
         * @return {@code true} if it may
         */
        boolean mayUndo(@NotNull final DocumentRevert revert) {
            if (revert.undone() > 0 && !this.direct(Action.CHANGE, this.place)) {
                return false;
            }
            for (final DocumentStep step : revert.steps()) {
                if (!step.undone()) {
                    continue;
                }
                final boolean allowed = switch (step.kind()) {
                    case CREATED -> this.direct(Action.DELETE, this.place);
                    case DELETED -> this.direct(Action.ADD, this.place) || this.direct(Action.DELETE, this.place);
                    case RENAMED -> this.direct(Action.CHANGE, this.place);
                    case MOVED -> {
                        final DocumentPlace target = new DocumentPlace(this.place.projectId(),
                                this.place.documentId(), this.place.moduleId(), this.place.typeName(),
                                step.folderId());
                        yield this.direct(Action.CHANGE, this.place) && this.direct(Action.CHANGE, target)
                                && this.reach.access().folders().changes(this.place.folderId())
                                && this.reach.access().folders().changes(step.folderId());
                    }
                };
                if (!allowed) {
                    return false;
                }
            }
            return true;
        }

        /**
         * Tells whether the agent may do something to the document directly, not as a suggestion.
         *
         * @param action the action
         * @param where  where the document lies for it
         * @return {@code true} if it may and its edit is stored at once
         */
        private boolean direct(@NotNull final Action action, @NotNull final DocumentPlace where) {
            return this.reach.access().may(action, where) && !this.reach.access().mustSuggest(action, where);
        }
    }
}
