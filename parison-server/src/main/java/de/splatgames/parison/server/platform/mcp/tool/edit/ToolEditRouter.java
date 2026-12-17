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

package de.splatgames.parison.server.platform.mcp.tool.edit;

import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.document.write.EditSource;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.module.api.tool.edit.Edit;
import de.splatgames.parison.server.common.actor.ActingAs;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.common.web.ProblemType;
import de.splatgames.parison.server.content.document.following.ContentFollowing;
import de.splatgames.parison.server.content.document.guard.EditSources;
import de.splatgames.parison.server.content.document.patch.DocumentPatches;
import de.splatgames.parison.server.content.document.patch.LeafKind;
import de.splatgames.parison.server.content.document.patch.LeafOutcome;
import de.splatgames.parison.server.content.document.patch.LeafRefusal;
import de.splatgames.parison.server.content.document.patch.PatchResult;
import de.splatgames.parison.server.content.document.patch.PathEdit;
import de.splatgames.parison.server.content.document.release.DeletedTogether;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.content.live.agent.AgentLive;
import de.splatgames.parison.server.content.live.service.LiveRefused;
import de.splatgames.parison.server.content.suggestion.service.SuggestionDraft;
import de.splatgames.parison.server.content.suggestion.service.Suggestions;
import de.splatgames.parison.server.identity.agent.policy.AgentModes;
import de.splatgames.parison.server.identity.agent.policy.Routing;
import de.splatgames.parison.server.platform.mcp.tool.Cancellation;
import de.splatgames.parison.server.platform.mcp.tool.EditCount;
import de.splatgames.parison.server.platform.mcp.tool.budget.CallBudgets;
import de.splatgames.parison.server.platform.mcp.tool.persistence.ToolQueries;
import de.splatgames.parison.server.workspace.project.permission.Action;
import de.splatgames.parison.server.workspace.project.permission.DocumentPlace;
import de.splatgames.parison.server.workspace.project.permission.EffectiveAccess;
import java.io.Serial;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.UnexpectedRollbackException;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

/**
 * Routes and applies the edits of one agent call: decides for every edit whether it is stored, suggested or refused,
 * and stores the call as one unit.
 *
 * <p>Module tools and core tools return edits; neither writes. This class is the one place an agent's edits reach
 * Parison's documents, so the connection's mode, its grant and the project's policy cannot be skipped by any tool.
 *
 * <h2>Steps</h2>
 * <ol>
 *   <li><b>Place.</b> Every edit's document is looked up in the project. A document that does not exist, lies in
 *       another project or that the caller may not read is reported as missing, without saying which.</li>
 *   <li><b>Lane.</b> A module tool's edits may touch only documents of its own module; one that reaches another
 *       module's document is a fault of the module and refuses the call.</li>
 *   <li><b>Route.</b> Each edit becomes an {@link Action} by its intent and is routed by {@link AgentModes} for the
 *       caller's {@link EffectiveAccess}: refused when the caller may not, suggested when the mode, the grant or the
 *       policy says it must wait or the tool asked to suggest, stored otherwise. One refused edit refuses the whole
 *       call.</li>
 *   <li><b>Check.</b> The paths every routed edit needs must exist on this server; the connection's hourly budget
 *       must hold all of the call's stored and suggested edits; the call must not be cancelled.</li>
 *   <li><b>Write.</b> The whole call is stored in one transaction, in a fixed order: all path edits as one
 *       base-checked patch across the call's documents; then each document's object and cell edits as live
 *       operations; then document creations, deletions, renamings and moves; then the suggestions. Every stage is
 *       checked against the current state as it is written, with the rules of its own write (the bases of values,
 *       objects and cells, the versions of documents, the shapes and scope rules of suggestions, the module's checks
 *       of every part); the first refusal rolls the whole transaction back. The call's live operations are held back
 *       and sent to the open browsers only once the transaction committed, in the order they were stored, as if each
 *       had come over the live channel at that moment.</li>
 * </ol>
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>A call is stored all or nothing. Every refusal, an exceeded budget, a cancellation and every stage that does
 *       not fit the current state end the call with one sentence naming what refused it; nothing of it is stored,
 *       proposed or sent to anyone.</li>
 *   <li>Once writing has begun the call is not stopped by a cancellation. A call that lost a race with another
 *       writer, such as a save that committed between the read of a document and its write, is stored again from
 *       the start, a few times at most, and then refused as one that kept meeting changes.</li>
 *   <li>While a call with object or cell edits is stored, people's live operations on its parted documents wait;
 *       they are applied after it, and everyone receives the call's operations before theirs.</li>
 *   <li>A refused path edit names who changed each value meanwhile; a value refused for another reason than a
 *       change, such as one that lies in a part of the document, says why instead and names nobody.</li>
 * </ul>
 *
 * <p>Thread-safe; every call runs on the thread of its request.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ToolEditRouter {

    /**
     * What an agent reads about values the rules refused when the refusal says nothing more in its terms: never the
     * sentence people read in the browser, which speaks of keeping their input.
     */
    @NotNull
    public static final String FORBIDDEN = "Neither this agent nor its person may change these values here. Leave "
            + "these values out and send the others again.";

    /**
     * The reason of a live operation refused because its sender's budget of operations is spent for the moment.
     */
    @NotNull
    private static final String BUSY = "busy";

    /**
     * The most refused values one answer names.
     */
    private static final int NAMED = 5;

    /**
     * The most characters of a value quoted in an answer.
     */
    private static final int QUOTED = 200;

    /**
     * How often a call that lost a race with another writer is stored at most.
     */
    private static final int ATTEMPTS = 5;

    /**
     * Logs failures of the write paths.
     */
    @NotNull
    private static final Logger LOG = LoggerFactory.getLogger(ToolEditRouter.class);

    /**
     * Finds where documents lie.
     */
    @NotNull
    private final ToolQueries queries;

    /**
     * Routes edits by mode, grant and policy; a built-in rule with the same meaning serves while none is installed.
     */
    @NotNull
    private final ObjectProvider<AgentModes> modes;

    /**
     * Applies base-checked path patches.
     */
    @NotNull
    private final ObjectProvider<DocumentPatches> patches;

    /**
     * Applies live operations as the agent.
     */
    @NotNull
    private final ObjectProvider<AgentLive> live;

    /**
     * Holds suggestions.
     */
    @NotNull
    private final ObjectProvider<Suggestions> suggestions;

    /**
     * Creates, deletes, renames and moves documents.
     */
    @NotNull
    private final DocumentService documents;

    /**
     * Keeps connections within their hourly budget of changes.
     */
    @NotNull
    private final CallBudgets budgets;

    /**
     * Brings what follows a document up to date.
     */
    @NotNull
    private final ObjectProvider<ContentFollowing> following;

    /**
     * Runs the transaction a call is stored in.
     */
    @NotNull
    private final TransactionTemplate transactions;

    /**
     * Creates the router.
     *
     * @param queries     finds where documents lie
     * @param modes       routes edits by mode, grant and policy
     * @param patches     applies base-checked path patches
     * @param live        applies live operations as the agent
     * @param suggestions holds suggestions
     * @param documents   creates, deletes, renames and moves documents
     * @param budgets      keeps connections within their budget
     * @param following    brings what follows a document up to date
     * @param transactions runs the transaction a call is stored in
     * @throws NullPointerException if an argument is {@code null}
     */
    public ToolEditRouter(@NotNull final ToolQueries queries,
                          @NotNull final ObjectProvider<AgentModes> modes,
                          @NotNull final ObjectProvider<DocumentPatches> patches,
                          @NotNull final ObjectProvider<AgentLive> live,
                          @NotNull final ObjectProvider<Suggestions> suggestions,
                          @NotNull final DocumentService documents,
                          @NotNull final CallBudgets budgets,
                          @NotNull final ObjectProvider<ContentFollowing> following,
                          @NotNull final PlatformTransactionManager transactions) {
        this.queries = Objects.requireNonNull(queries, "queries");
        this.modes = Objects.requireNonNull(modes, "modes");
        this.patches = Objects.requireNonNull(patches, "patches");
        this.live = Objects.requireNonNull(live, "live");
        this.suggestions = Objects.requireNonNull(suggestions, "suggestions");
        this.documents = Objects.requireNonNull(documents, "documents");
        this.budgets = Objects.requireNonNull(budgets, "budgets");
        this.following = Objects.requireNonNull(following, "following");
        this.transactions = new TransactionTemplate(Objects.requireNonNull(transactions, "transactions"));
    }

    /**
     * Routes and applies a call's edits without a reason, as the type describes.
     *
     * @param actor         the agent with the call's id, as the history records it
     * @param projectId     the project the call works in
     * @param access        the agent's access to that project, computed for this request
     * @param moduleId      the module whose tool made the edits, or {@code null} for a core tool
     * @param edits         the edits in order
     * @param asksToSuggest whether the tool asked that its edits wait for review
     * @param cancellation  tells whether the client went away
     * @return what became of the edits
     * @throws IllegalArgumentException if {@code actor} is not an agent
     * @throws NullPointerException     if an argument other than {@code moduleId} is {@code null}
     */
    @NotNull
    public EditApplication apply(@NotNull final Actor actor,
                                 @NotNull final UUID projectId,
                                 @NotNull final EffectiveAccess access,
                                 @Nullable final String moduleId,
                                 @NotNull final List<Edit> edits,
                                 final boolean asksToSuggest,
                                 @NotNull final Cancellation cancellation) {
        return this.apply(actor, projectId, access, moduleId, edits, asksToSuggest, null, cancellation);
    }

    /**
     * Routes and applies a call's edits, as the type describes.
     *
     * @param actor         the agent with the call's id, as the history records it
     * @param projectId     the project the call works in
     * @param access        the agent's access to that project, computed for this request
     * @param moduleId      the module whose tool made the edits, or {@code null} for a core tool
     * @param edits         the edits in order
     * @param asksToSuggest whether the tool asked that its edits wait for review
     * @param reason        the agent's one line on why, which every suggestion of the call carries, or {@code null}
     * @param cancellation  tells whether the client went away
     * @return what became of the edits
     * @throws IllegalArgumentException if {@code actor} is not an agent
     * @throws NullPointerException     if an argument other than {@code moduleId} and {@code reason} is {@code null}
     */
    @NotNull
    public EditApplication apply(@NotNull final Actor actor,
                                 @NotNull final UUID projectId,
                                 @NotNull final EffectiveAccess access,
                                 @Nullable final String moduleId,
                                 @NotNull final List<Edit> edits,
                                 final boolean asksToSuggest,
                                 @Nullable final String reason,
                                 @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(actor, "actor");
        if (!actor.isAgent()) {
            throw new IllegalArgumentException("Only an agent's call is routed here");
        }
        final List<Produced> produced = new ArrayList<>();
        for (final Edit edit : Objects.requireNonNull(edits, "edits")) {
            produced.add(new Produced(moduleId, edit));
        }
        return this.applyUnit(actor, projectId, access, produced, asksToSuggest, reason, cancellation);
    }

    /**
     * Routes and applies the edits of one unit of work that asks for no document to be followed, as
     * {@link #applyUnit(Actor, UUID, EffectiveAccess, List, Set, boolean, String, Cancellation)} does.
     *
     * @param actor         the agent with the call's id, or the person, as the history records it
     * @param projectId     the project the unit works in
     * @param access        the actor's access to that project, computed for this request
     * @param edits         the edits in order, each with the module that produced it
     * @param asksToSuggest whether the unit asked that its edits wait for review; only an agent's edits wait
     * @param reason        the one line on why, which every suggestion of the unit carries, or {@code null}
     * @param cancellation  tells whether the client went away
     * @return what became of the edits
     * @throws NullPointerException if an argument other than {@code reason} is {@code null}
     */
    @NotNull
    public EditApplication applyUnit(@NotNull final Actor actor,
                                     @NotNull final UUID projectId,
                                     @NotNull final EffectiveAccess access,
                                     @NotNull final List<Produced> edits,
                                     final boolean asksToSuggest,
                                     @Nullable final String reason,
                                     @NotNull final Cancellation cancellation) {
        return this.applyUnit(actor, projectId, access, edits, Set.of(), asksToSuggest, reason, cancellation);
    }

    /**
     * Routes and applies the edits of one unit of work, each checked against the module that produced it, as the type
     * describes: the edits of a module action and of the actions it ran inside itself, or of a tool call.
     *
     * <p>The documents that follow those in {@code followed} are brought up to date in the transaction the edits are
     * stored in, or in one of its own if the unit has no edits. Only a document the actor may change without a review
     * is followed, so a unit of somebody who may only read stores nothing. A unit that is refused, or whose edits all
     * wait for review, follows nothing; following never refuses a unit.
     *
     * <p>The actor may be an agent or a person. A person's edits are routed by the person's own access: an edit the
     * person may not make refuses the unit, every other edit is stored under the person, with no agent budget, mode or
     * suggestion in between. Object and cell edits reach documents over the live channel, which only an agent joins
     * from inside the server; a person's unit that holds one is refused with a sentence that says so.
     *
     * @param actor         the agent with the call's id, or the person, as the history records it
     * @param projectId     the project the unit works in
     * @param access        the actor's access to that project, computed for this request
     * @param edits         the edits in order, each with the module that produced it
     * @param followed      the documents whose followers are brought up to date; one the project does not have, or
     *                      the actor may not change, is passed over
     * @param asksToSuggest whether the unit asked that its edits wait for review; only an agent's edits wait
     * @param reason        the one line on why, which every suggestion of the unit carries, or {@code null}
     * @param cancellation  tells whether the client went away
     * @return what became of the edits
     * @throws NullPointerException if an argument other than {@code reason} is {@code null}
     */
    @NotNull
    public EditApplication applyUnit(@NotNull final Actor actor,
                                     @NotNull final UUID projectId,
                                     @NotNull final EffectiveAccess access,
                                     @NotNull final List<Produced> edits,
                                     @NotNull final Set<DocumentRef> followed,
                                     final boolean asksToSuggest,
                                     @Nullable final String reason,
                                     @NotNull final Cancellation cancellation) {
        return this.applyUnit(actor, projectId, access, edits, followed, asksToSuggest, reason, cancellation,
                Wholeness.SEPARATE);
    }

    /**
     * Routes and applies the edits of one unit of work as
     * {@link #applyUnit(Actor, UUID, EffectiveAccess, List, Set, boolean, String, Cancellation)} does, holding its
     * edits together as {@code wholeness} says.
     *
     * <p>With {@link Wholeness#TOGETHER} the unit is refused before anything is written when part of its edits would
     * be stored at once and part would wait for review, and when its edits would wait for review but a reviewer could
     * accept one without another it needs: a new document, or edits of documents of more than one module, such as a
     * text row and the link that points at it. Suggestions are accepted one by one, so only edits that each stand on
     * their own may wait.
     *
     * @param actor         the agent with the call's id, or the person, as the history records it
     * @param projectId     the project the unit works in
     * @param access        the actor's access to that project, computed for this request
     * @param edits         the edits in order, each with the module that produced it
     * @param followed      the documents whose followers are brought up to date; one the project does not have, or
     *                      the actor may not change, is passed over
     * @param asksToSuggest whether the unit asked that its edits wait for review; only an agent's edits wait
     * @param reason        the one line on why, which every suggestion of the unit carries, or {@code null}
     * @param cancellation  tells whether the client went away
     * @param wholeness     how far the unit's edits must hold together
     * @return what became of the edits
     * @throws NullPointerException if an argument other than {@code reason} is {@code null}
     */
    @NotNull
    public EditApplication applyUnit(@NotNull final Actor actor,
                                     @NotNull final UUID projectId,
                                     @NotNull final EffectiveAccess access,
                                     @NotNull final List<Produced> edits,
                                     @NotNull final Set<DocumentRef> followed,
                                     final boolean asksToSuggest,
                                     @Nullable final String reason,
                                     @NotNull final Cancellation cancellation,
                                     @NotNull final Wholeness wholeness) {
        Objects.requireNonNull(actor, "actor");
        Objects.requireNonNull(wholeness, "wholeness");
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(access, "access");
        Objects.requireNonNull(cancellation, "cancellation");
        final Set<UUID> owners = this.changeable(actor, projectId, access, followed);
        if (edits.isEmpty()) {
            if (!owners.isEmpty() && !cancellation.cancelled()) {
                this.transactions.executeWithoutResult(status -> this.follow(actor, projectId, owners));
            }
            return EditApplication.none();
        }
        final Plan plan = this.plan(actor, projectId, access, List.copyOf(edits), asksToSuggest);
        if (plan.refusal != null) {
            return EditApplication.refused(edits.size(), plan.refusal);
        }
        final String apart = wholeness == Wholeness.SEPARATE ? null : apart(plan, wholeness);
        if (apart != null) {
            return EditApplication.refused(edits.size(), apart);
        }
        if (!actor.isAgent() && plan.edits.stream().anyMatch(routed -> routed.edit() instanceof Edit.ObjectEdit
                || routed.edit() instanceof Edit.CellEdit)) {
            return EditApplication.refused(edits.size(), "Nothing was changed, because objects and cells of a "
                    + "document are changed in its editor, not by a module action.");
        }
        final Optional<String> missing = this.missingPath(plan);
        if (missing.isPresent()) {
            return EditApplication.refused(edits.size(), missing.get());
        }
        final Optional<String> budget = actor.isAgent()
                ? this.budgets.takeWrites(Objects.requireNonNull(actor.agent()).connectionId(), edits.size())
                : Optional.empty();
        if (budget.isPresent()) {
            return EditApplication.refused(edits.size(), budget.get());
        }
        if (cancellation.cancelled()) {
            return EditApplication.refused(edits.size(), "The call was cancelled before anything was written; "
                    + "nothing was changed.");
        }
        final EditSource source = source(edits);
        return EditSources.call(source, sources(edits), () -> this.write(actor, projectId, Staged.of(plan, reason,
                this.objectNames(plan)), owners, edits.size()));
    }

    /**
     * Returns those of some documents the actor may change without a review.
     *
     * @param actor     the agent or the person
     * @param projectId the project
     * @param access    the actor's access
     * @param followed  the documents
     * @return the ids of the documents that are in the project and may be changed
     */
    @NotNull
    private Set<UUID> changeable(@NotNull final Actor actor, @NotNull final UUID projectId,
                                 @NotNull final EffectiveAccess access, @NotNull final Set<DocumentRef> followed) {
        final Set<UUID> named = followed.stream().map(owner -> uuid(owner.id())).filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (named.isEmpty()) {
            return Set.of();
        }
        return this.queries.places(projectId, named).entrySet().stream()
                .filter(entry -> this.route(actor, access, Action.CHANGE, entry.getValue(), false) == Routing.STORE)
                .map(Map.Entry::getKey).collect(Collectors.toUnmodifiableSet());
    }

    /**
     * Brings what follows some documents up to date when the current transaction commits.
     *
     * @param actor     who asks for it
     * @param projectId the project
     * @param owners    the documents
     */
    private void follow(@NotNull final Actor actor, @NotNull final UUID projectId, @NotNull final Set<UUID> owners) {
        this.following.ifAvailable(content -> ActingAs.run(actor,
                () -> content.follow(projectId, owners, actor.person().id())));
    }

    /**
     * Returns who makes the edits of each document a unit changes: a document only one module's edits change is that
     * module's write, even when other modules write other documents of the same unit.
     *
     * @param edits the unit's edits with their producing modules
     * @return the source of each changed document, by document id; a created document is not named
     */
    @NotNull
    private static Map<String, EditSource> sources(@NotNull final List<Produced> edits) {
        final Map<String, List<Produced>> byDocument = new LinkedHashMap<>();
        for (final Produced produced : edits) {
            final DocumentRef document = switch (produced.edit()) {
                case Edit.PathEdit path -> path.document();
                case Edit.ObjectEdit object -> object.document();
                case Edit.CellEdit cell -> cell.document();
                case Edit.DocumentEdit whole -> whole.document();
            };
            if (document != null) {
                byDocument.computeIfAbsent(document.id(), key -> new ArrayList<>()).add(produced);
            }
        }
        final Map<String, EditSource> sources = new HashMap<>();
        byDocument.forEach((document, own) -> sources.put(document, source(own)));
        return sources;
    }

    /**
     * Returns who makes a unit's edits, for the guards of the documents they change.
     *
     * @param edits the unit's edits with their producing modules
     * @return the module that produced every edit, or a direct write if an edit has no module or two modules share
     *         the unit
     */
    @NotNull
    private static EditSource source(@NotNull final List<Produced> edits) {
        String module = null;
        for (final Produced produced : edits) {
            if (produced.moduleId() == null || (module != null && !module.equals(produced.moduleId()))) {
                return EditSource.direct();
            }
            module = produced.moduleId();
        }
        return EditSources.of(module);
    }

    /**
     * Looks up the names of the objects whose edits wait for review, so their suggestions name them for the people who
     * decide; a lookup that fails names nothing and never fails the call.
     *
     * @param plan the plan
     * @return the names by {@link SuggestionDrafts#objectKey(UUID, String, String, String)}
     */
    @NotNull
    private Map<String, String> objectNames(@NotNull final Plan plan) {
        final Map<String, Set<String>> wanted = new LinkedHashMap<>();
        for (final RoutedEdit routed : plan.edits) {
            if (routed.routing() == Routing.SUGGEST && routed.edit() instanceof final Edit.ObjectEdit object) {
                wanted.computeIfAbsent(routed.place().documentId() + "\n" + object.part() + "\n" + object.layer(),
                        key -> new LinkedHashSet<>()).add(object.id());
            }
        }
        final Map<String, String> names = new LinkedHashMap<>();
        for (final Map.Entry<String, Set<String>> layer : wanted.entrySet()) {
            final String[] key = layer.getKey().split("\n", 3);
            final UUID document = UUID.fromString(key[0]);
            try {
                this.queries.objectNames(document, key[1], key[2], layer.getValue()).forEach((id, name) ->
                        names.put(SuggestionDrafts.objectKey(document, key[1], key[2], id), name));
            } catch (final RuntimeException failed) {
                LOG.debug("The names of objects an agent suggested to change could not be read", failed);
            }
        }
        return names;
    }

    /**
     * Places, checks the lane of and routes every edit, writing nothing.
     *
     * @param actor         the agent
     * @param projectId     the project
     * @param access        the agent's access
     * @param edits         the edits, each with its producing module
     * @param asksToSuggest whether the tool asked to suggest
     * @return the plan, or a plan carrying the sentence of its refusal
     */
    @NotNull
    private Plan plan(@NotNull final Actor actor,
                      @NotNull final UUID projectId,
                      @NotNull final EffectiveAccess access,
                      @NotNull final List<Produced> edits,
                      final boolean asksToSuggest) {
        final Set<UUID> named = new LinkedHashSet<>();
        for (final Produced produced : edits) {
            final Edit edit = produced.edit();
            final String reference = reference(edit);
            if (reference != null) {
                final UUID id = uuid(reference);
                if (id == null) {
                    return Plan.refused(missing(reference));
                }
                named.add(id);
            }
        }
        final Map<UUID, DocumentPlace> places = this.queries.places(projectId, named);
        final List<RoutedEdit> routed = new ArrayList<>();
        for (final Produced produced : edits) {
            final Edit edit = produced.edit();
            final String moduleId = produced.moduleId();
            final String reference = reference(edit);
            final DocumentPlace place;
            if (reference == null) {
                final Edit.DocumentEdit creation = (Edit.DocumentEdit) edit;
                final String folder = creation.folder();
                if (folder != null && uuid(folder) == null) {
                    return Plan.refused("There is no folder " + folder + " in this project; nothing was changed.");
                }
                final DocumentType<?> type = Objects.requireNonNull(creation.type(), "type");
                final UUID chosen = creation.document() == null
                        ? UUID.fromString(StableIds.next()) : uuid(creation.document().id());
                if (chosen == null || !StableIds.isValid(chosen.toString())) {
                    return Plan.refused("A new document's id " + creation.document().id() + " is not a stable id "
                            + "(a version 7 UUID); nothing was changed.");
                }
                place = new DocumentPlace(projectId, chosen, type.module().value(), type.name(),
                        folder == null ? null : uuid(folder));
            } else {
                place = places.get(Objects.requireNonNull(uuid(reference)));
                if (place == null || !access.may(Action.READ, place)) {
                    return Plan.refused(missing(reference));
                }
            }
            if (moduleId != null && !moduleId.equals(place.moduleId()) && !actor.isAgent()) {
                return Plan.refused("The module " + moduleId + " tried to change a document of the module "
                        + place.moduleId() + ", which only that module may change. This is a fault of the module "
                        + moduleId + "; nothing was changed.");
            }
            if (moduleId != null && !moduleId.equals(place.moduleId())) {
                return Plan.refused("The tool of the module " + moduleId + " tried to change a document of the "
                        + "module " + place.moduleId() + ", which only that module's tools may change. This is a "
                        + "fault of the module " + moduleId + "; nothing was changed.");
            }
            if (edit instanceof final Edit.DocumentEdit move && move.action() == Edit.DocumentAction.MOVE
                    && move.folder() != null && uuid(move.folder()) == null) {
                return Plan.refused("There is no folder " + move.folder() + " in this project; nothing was "
                        + "changed.");
            }
            final Action action = action(edit.intent());
            final Routing routing = edit instanceof Edit.PathEdit && this.delegated(actor, access, action, place)
                    ? Routing.STORE : this.route(actor, access, action, place, asksToSuggest);
            if (routing == Routing.REFUSE && !actor.isAgent()) {
                return Plan.refused("You may not " + verb(action) + " documents of the type " + place.typeName()
                        + " of the module " + place.moduleId() + " here; nothing was changed.");
            }
            if (routing == Routing.REFUSE) {
                return Plan.refused("This agent may not " + verb(action) + " documents of the type "
                        + place.typeName() + " of the module " + place.moduleId() + " here. Its person can allow "
                        + "that on the Agents page in Parison, within what the person may do; nothing was changed.");
            }
            routed.add(new RoutedEdit(edit, place, action, routing));
        }
        return new Plan(routed, null);
    }

    /**
     * Tells whether a person's value edit of a document they may not change goes to the document service anyway,
     * because the document's type lets other documents govern some of its places.
     *
     * <p>The document service then stores the edit only if every value it changes lies in a place governed by a
     * document the person may change, and refuses it otherwise; an agent's edits are never delegated.
     *
     * @param actor  the actor
     * @param access the actor's access
     * @param action the edit's action
     * @param place  the edit's document
     * @return {@code true} if the edit is stored and judged by the document service
     */
    private boolean delegated(@NotNull final Actor actor,
                              @NotNull final EffectiveAccess access,
                              @NotNull final Action action,
                              @NotNull final DocumentPlace place) {
        if (actor.isAgent() || access.may(action, place) || !access.may(Action.READ, place)) {
            return false;
        }
        try {
            return this.documents.definition(place.moduleId(), place.typeName()).writeDelegate().isPresent();
        } catch (final ApiException missing) {
            return false;
        }
    }

    /**
     * Routes one edit.
     *
     * @param actor         the agent
     * @param access        the agent's access
     * @param action        the edit's action
     * @param place         the edit's document
     * @param asksToSuggest whether the tool asked to suggest
     * @return the routing
     */
    @NotNull
    private Routing route(@NotNull final Actor actor,
                          @NotNull final EffectiveAccess access,
                          @NotNull final Action action,
                          @NotNull final DocumentPlace place,
                          final boolean asksToSuggest) {
        if (!actor.isAgent()) {
            return access.may(action, place) ? Routing.STORE : Routing.REFUSE;
        }
        final AgentModes installed = this.modes.getIfAvailable();
        if (installed != null) {
            return installed.route(access, action, place, asksToSuggest);
        }
        if (!access.may(action, place)) {
            return Routing.REFUSE;
        }
        if (!actor.isAgent() || action == Action.READ || action == Action.COMMENT) {
            return Routing.STORE;
        }
        return asksToSuggest || access.mustSuggest(action, place) ? Routing.SUGGEST : Routing.STORE;
    }

    /**
     * Tells whether a path a plan needs is missing on this server.
     *
     * @param plan the plan
     * @return the sentence for the agent, or empty if every needed path is there
     */
    @NotNull
    private Optional<String> missingPath(@NotNull final Plan plan) {
        boolean paths = false;
        boolean parts = false;
        boolean suggested = false;
        for (final RoutedEdit edit : plan.edits) {
            if (edit.routing() == Routing.SUGGEST) {
                suggested = true;
            } else if (edit.edit() instanceof Edit.PathEdit) {
                paths = true;
            } else if (edit.edit() instanceof Edit.ObjectEdit || edit.edit() instanceof Edit.CellEdit) {
                parts = true;
            }
        }
        if (suggested && this.suggestions.getIfAvailable() == null) {
            return Optional.of("Some of these changes would wait for review as suggestions, and this server cannot "
                    + "hold suggestions yet; nothing was changed.");
        }
        if (paths && this.patches.getIfAvailable() == null) {
            return Optional.of("This server cannot apply changes to values of documents for agents yet; nothing was "
                    + "changed.");
        }
        if (parts && this.live.getIfAvailable() == null) {
            return Optional.of("This server cannot apply changes to objects and cells for agents yet; nothing was "
                    + "changed.");
        }
        return Optional.empty();
    }

    /**
     * Stores a call in one transaction; its live operations reach open browsers only once the transaction committed.
     *
     * <p>A call with object or cell edits runs inside {@link AgentLive#together}, which holds the live operations of
     * the call's parted documents back from before the transaction began until the call's own operations are
     * published, so no person's live operation is stored between the call's and none is broadcast out of the order
     * the database stored them in.
     *
     * @param actor     the agent
     * @param projectId the project
     * @param staged    the call's edits by stage
     * @param owners    the documents whose followers are brought up to date
     * @return how many edits were stored and proposed
     * @throws CallRefused if a stage refuses; the transaction rolled back
     * @throws Race        if a stage lost a race with another writer; the transaction rolled back
     */
    @NotNull
    private Counts run(@NotNull final Actor actor, @NotNull final UUID projectId, @NotNull final Staged staged,
                       @NotNull final Set<UUID> owners) {
        final Function<AgentLive.Staging, Counts> inTransaction = stage -> this.transactions.execute(status -> {
            final Counts counts = ActingAs.call(actor, () -> this.storeAll(actor, projectId, staged, stage));
            if (counts.stored() > 0 && !owners.isEmpty()) {
                this.follow(actor, projectId, owners);
            }
            return counts;
        });
        if (staged.parts().isEmpty()) {
            return Objects.requireNonNull(inTransaction.apply(NO_PARTS), "counts");
        }
        return Objects.requireNonNull(Objects.requireNonNull(this.live.getIfAvailable(), "live").together(actor,
                staged.parts().keySet(), inTransaction), "counts");
    }

    /**
     * Stores every stage of a call in the current transaction, in the order the type describes.
     *
     * @param actor     the agent
     * @param projectId the project
     * @param staged    the call's edits by stage
     * @param stage     stores the live operations of the call's documents
     * @return how many edits were stored and proposed
     * @throws CallRefused if a stage refuses
     * @throws Race        if a stage lost a race with another writer
     */
    @NotNull
    private Counts storeAll(@NotNull final Actor actor,
                            @NotNull final UUID projectId,
                            @NotNull final Staged staged,
                            @NotNull final AgentLive.Staging stage) {
        int stored = 0;
        if (!staged.paths().isEmpty()) {
            final PatchResult result;
            try {
                result = Objects.requireNonNull(this.patches.getIfAvailable(), "patches").apply(actor,
                        staged.paths());
            } catch (final ApiException refused) {
                if (refused.type() == ProblemType.VERSION_CONFLICT) {
                    throw new Race(refused);
                }
                throw new CallRefused(nothing("the values could not be changed ("
                        + Objects.requireNonNullElse(refused.getMessage(), "refused") + ")"));
            }
            if (!result.applied()) {
                throw new CallRefused(conflicts(result));
            }
            stored += staged.paths().size();
        }
        for (final Map.Entry<UUID, List<Edit>> document : staged.parts().entrySet()) {
            for (final LiveOps.Batch batch : LiveOps.of(document.getValue())) {
                final JsonNode echo;
                try {
                    echo = stage.store(document.getKey(), batch.op());
                } catch (final LiveRefused refused) {
                    throw new CallRefused(refused.reason().equals(BUSY) ? busy(document.getKey())
                            : nothing(refusedLive(document.getKey(), refused)));
                }
                final List<String> kept = kept(echo);
                if (!kept.isEmpty()) {
                    throw new CallRefused(nothing("the cells " + String.join("; ", kept.subList(0,
                            Math.min(kept.size(), NAMED))) + (kept.size() > NAMED ? " and " + (kept.size() - NAMED)
                            + " more" : "") + " of the document " + document.getKey() + " no longer held what the "
                            + "tool read; someone painted them since"));
                }
                stored += batch.edits();
            }
        }
        DeletedTogether.run(staged.wholes().stream().filter(whole -> whole.action() == Action.DELETE)
                .map(whole -> whole.place().documentId()).toList(), () -> {
            for (final RoutedEdit whole : staged.wholes()) {
                try {
                    this.document(actor, projectId, whole);
                } catch (final ConcurrencyFailureException race) {
                    throw race;
                } catch (final RuntimeException refused) {
                    throw new CallRefused(refusedWhole(whole.action(), refused.getMessage()));
                }
            }
        });
        stored += staged.wholes().size();
        int proposed = 0;
        if (!staged.suggested().isEmpty()) {
            final Suggestions store = Objects.requireNonNull(this.suggestions.getIfAvailable(), "suggestions");
            for (final SuggestionDraft draft : SuggestionDrafts.of(projectId, staged.suggested(), staged.reason(),
                    staged.names())) {
                try {
                    store.propose(actor, draft);
                } catch (final ConcurrencyFailureException race) {
                    throw race;
                } catch (final RuntimeException refused) {
                    throw new CallRefused(nothing("a suggestion could not be stored ("
                            + Objects.requireNonNullElse(refused.getMessage(), "refused") + ")"));
                }
            }
            proposed = staged.suggested().size();
        }
        return new Counts(stored, proposed);
    }

    /**
     * Describes a refused live operation for the agent.
     *
     * @param documentId the document
     * @param refused    the refusal
     * @return the clause
     */
    @NotNull
    private static String refusedLive(@NotNull final UUID documentId, @NotNull final LiveRefused refused) {
        if (refused.reason().equals("read-only")) {
            return "this agent may not change some of the values of the document " + documentId + " ("
                    + refused.getMessage() + ")";
        }
        return "the map refused an operation on the document " + documentId + " (" + refused.getMessage() + ")";
    }

    /**
     * Says that nothing of a call was written because the agent sent more live operations than its budget allows at
     * the moment; the call itself was fine, so it only has to wait.
     *
     * @param documentId the document
     * @return the sentence
     */
    @NotNull
    private static String busy(@NotNull final UUID documentId) {
        return "Nothing was changed, because this agent sent more changes to the document " + documentId
                + " in the last seconds than Parison takes at once. Wait a few seconds and send the same call again.";
    }

    /**
     * Says that nothing of a call was written, and why.
     *
     * @param why what refused the call
     * @return the sentence
     */
    @NotNull
    private static String nothing(@NotNull final String why) {
        return "Nothing was changed, because " + why + ". Read the documents again before writing.";
    }

    /**
     * Says that nothing of a call was written because the creation, change or deletion of a document was refused.
     * The refusal's own closing "Nothing was changed." is dropped, so the sentence says it once.
     *
     * @param action what the edit did to the document
     * @param reason the refusal's sentence, or {@code null} when it has none
     * @return the sentence
     */
    @NotNull
    static String refusedWhole(@NotNull final Action action, @Nullable final String reason) {
        String why = reason == null ? "" : reason.strip();
        if (why.endsWith("Nothing was changed.")) {
            why = why.substring(0, why.length() - "Nothing was changed.".length()).strip();
        }
        while (why.endsWith(".")) {
            why = why.substring(0, why.length() - 1);
        }
        return nothing("the " + noun(action) + " of a document was refused" + (why.isEmpty() ? "" : ": " + why));
    }

    /**
     * Names what an action does to a document as a noun, for "the ... of a document".
     *
     * @param action the action
     * @return the noun
     */
    @NotNull
    private static String noun(@NotNull final Action action) {
        return switch (action) {
            case READ -> "reading";
            case ADD -> "creation";
            case CHANGE -> "change";
            case DELETE -> "deletion";
            case COMMENT -> "comment";
        };
    }

    /**
     * Stores a planned call in one transaction, as the type's step 5 describes, trying it again when it lost a race.
     *
     * @param actor     the agent
     * @param projectId the project
     * @param staged    the call's edits by stage
     * @param owners    the documents whose followers are brought up to date
     * @param total     how many edits the call has
     * @return what became of the edits
     */
    @NotNull
    private EditApplication write(@NotNull final Actor actor,
                                  @NotNull final UUID projectId,
                                  @NotNull final Staged staged,
                                  @NotNull final Set<UUID> owners,
                                  final int total) {
        for (int attempt = 1; ; attempt++) {
            try {
                final Counts counts = this.run(actor, projectId, staged, owners);
                return new EditApplication(true, new EditCount(counts.stored(), counts.proposed(), 0),
                        summary(counts.stored(), counts.proposed()));
            } catch (final CallRefused refused) {
                return EditApplication.refused(total, refused.sentence());
            } catch (final Race | ConcurrencyFailureException | UnexpectedRollbackException race) {
                if (attempt >= ATTEMPTS) {
                    LOG.debug("An agent's call kept losing races with other writers", race);
                    return EditApplication.refused(total, "Nothing was changed, because the documents kept changing "
                            + "while this call was stored. Read them again before writing.");
                }
                LOG.debug("An agent's call lost a race with another writer, attempt {}", attempt, race);
            }
        }
    }

    /**
     * Applies one document edit as the agent.
     *
     * @param actor     the agent
     * @param projectId the project
     * @param routed    the edit
     */
    private void document(@NotNull final Actor actor, @NotNull final UUID projectId, @NotNull final RoutedEdit routed) {
        final Edit.DocumentEdit edit = (Edit.DocumentEdit) routed.edit();
        final DocumentPlace place = routed.place();
        ActingAs.run(actor, () -> {
            switch (edit.action()) {
                case CREATE -> this.documents.createWithContent(projectId, place.documentId(), place.folderId(),
                        place.moduleId(),
                        place.typeName(), Objects.requireNonNull(edit.name(), "name"),
                        this.documents.definition(place.moduleId(), place.typeName()).currentVersion().getVersion(),
                        this.documents.inProjectLanguages(projectId, place.moduleId(), place.typeName(),
                                Objects.requireNonNull(edit.content(), "content")), actor.person());
                case CREATE_ONCE -> this.documents.createOnce(projectId, place.documentId(), place.folderId(),
                        place.moduleId(), place.typeName(), Objects.requireNonNull(edit.name(), "name"),
                        Objects.requireNonNull(edit.content(), "content"), actor.person());
                case DELETE -> this.documents.delete(projectId, place.documentId(), edit.version(), actor.person());
                case RENAME -> this.documents.rename(projectId, place.documentId(), edit.name(), edit.version(),
                        actor.person());
                case MOVE -> this.documents.change(projectId, place.documentId(), null, true,
                        edit.folder() == null ? null : uuid(edit.folder()), edit.version(), actor.person());
            }
        });
    }

    /**
     * Describes a refused patch for the agent.
     *
     * @param result the patch's result
     * @return the sentence
     */
    @NotNull
    private static String conflicts(@NotNull final PatchResult result) {
        if (result.refusal() != null) {
            return outsideRights(result);
        }
        final StringBuilder sentence = new StringBuilder("Nothing was changed: ");
        int named = 0;
        for (final LeafOutcome leaf : result.leaves()) {
            if (leaf.kind() != LeafKind.REFUSED) {
                continue;
            }
            if (named == NAMED) {
                sentence.append("; and more");
                break;
            }
            sentence.append(named == 0 ? "" : "; ").append(leaf.path()).append(" of the document ")
                    .append(leaf.documentId());
            if (leaf.refusal() == LeafRefusal.NOT_WRITABLE_HERE) {
                sentence.append(" lies in a part of the document, which only that part's own operations change, "
                        + "not a value edit");
                named++;
                continue;
            }
            if (leaf.refusal() == LeafRefusal.MALFORMED) {
                sentence.append(" is an edit that neither reads nor writes a value");
                named++;
                continue;
            }
            if (leaf.by() != null) {
                sentence.append(" was changed meanwhile by ").append(leaf.by().displayName());
                if (leaf.by().agent() != null) {
                    sentence.append(" (through the agent ").append(leaf.by().agent().name()).append(')');
                }
            } else {
                sentence.append(" does not hold the value this call expected");
            }
            sentence.append(", and now holds ").append(quote(leaf.current()));
            named++;
        }
        if (named == 0) {
            sentence.append("the values of this call do not fit the documents");
        }
        return sentence.append(". Read these values again before writing.").toString();
    }

    /**
     * Describes a patch refused because the agent may not change some of its values.
     *
     * @param result the patch's result, with a refusal
     * @return the sentence
     */
    @NotNull
    private static String outsideRights(@NotNull final PatchResult result) {
        final StringBuilder sentence = new StringBuilder("Nothing was changed: this agent may not change ");
        int named = 0;
        for (final LeafOutcome leaf : result.leaves()) {
            if (leaf.kind() != LeafKind.REFUSED) {
                continue;
            }
            if (named == NAMED) {
                sentence.append("; and more");
                break;
            }
            sentence.append(named == 0 ? "" : "; ").append(leaf.path()).append(" of the document ")
                    .append(leaf.documentId());
            named++;
        }
        if (named == 0) {
            sentence.append("some of these values");
        }
        return sentence.append(". ").append(Objects.requireNonNullElse(result.forAgent(), FORBIDDEN)).toString();
    }

    /**
     * Lists the cells one live operation left because they no longer held their base.
     *
     * @param echo what the operation's acknowledgment carries, or {@code null} for nothing
     * @return the cells as {@code x,y}, in the order the live channel reports them
     */
    @NotNull
    private static List<String> kept(@Nullable final JsonNode echo) {
        final List<String> kept = new ArrayList<>();
        final JsonNode cells = echo == null ? null : echo.get("kept");
        if (cells != null && cells.isArray()) {
            for (int index = 0; index + 1 < cells.size(); index += 2) {
                kept.add(cells.get(index).asInt() + "," + cells.get(index + 1).asInt());
            }
        }
        return kept;
    }

    /**
     * Summarizes a call that landed.
     *
     * @param stored    how many edits were stored
     * @param suggested how many were proposed
     * @return the sentence
     */
    @NotNull
    private static String summary(final int stored, final int suggested) {
        if (suggested == 0) {
            return "Stored " + stored + (stored == 1 ? " change." : " changes.");
        }
        return (stored == 0 ? "" : "Stored " + stored + (stored == 1 ? " change; " : " changes; ")) + suggested
                + (suggested == 1 ? " change waits" : " changes wait") + " for review as suggestions in Parison.";
    }

    /**
     * Quotes a value for an answer, shortened.
     *
     * @param value the value, or {@code null} for none
     * @return the quote
     */
    @NotNull
    private static String quote(@Nullable final JsonNode value) {
        if (value == null) {
            return "nothing";
        }
        final String text = value.toString();
        return text.length() <= QUOTED ? text : text.substring(0, QUOTED) + "...";
    }

    /**
     * Returns the document an edit names.
     *
     * @param edit the edit
     * @return the document's id text, or {@code null} for a creation
     */
    @Nullable
    private static String reference(@NotNull final Edit edit) {
        return switch (edit) {
            case final Edit.PathEdit path -> path.document().id();
            case final Edit.ObjectEdit object -> object.document().id();
            case final Edit.CellEdit cell -> cell.document().id();
            case final Edit.DocumentEdit whole -> whole.action().creates()
                    || whole.document() == null ? null : whole.document().id();
        };
    }

    /**
     * Returns the action an intent is.
     *
     * @param intent the intent
     * @return the action
     */
    @NotNull
    public static Action action(@NotNull final ToolIntent intent) {
        return switch (Objects.requireNonNull(intent, "intent")) {
            case READ -> Action.READ;
            case ADD -> Action.ADD;
            case CHANGE -> Action.CHANGE;
            case DELETE -> Action.DELETE;
        };
    }

    /**
     * Names an action as a verb.
     *
     * @param action the action
     * @return the verb
     */
    @NotNull
    private static String verb(@NotNull final Action action) {
        return switch (action) {
            case READ -> "read";
            case ADD -> "add to";
            case CHANGE -> "change";
            case DELETE -> "delete from";
            case COMMENT -> "comment on";
        };
    }

    /**
     * Describes a document that is not there for the caller.
     *
     * @param reference the document's id text
     * @return the sentence
     */
    @NotNull
    private static String missing(@NotNull final String reference) {
        return "There is no document " + reference + " in this project that this agent can see; nothing was "
                + "changed.";
    }

    /**
     * Reads an id.
     *
     * @param text the text
     * @return the id, or {@code null} if the text is not one
     */
    @Nullable
    private static UUID uuid(@NotNull final String text) {
        try {
            final UUID id = UUID.fromString(text);
            return id.toString().equals(text.toLowerCase(Locale.ROOT)) ? id : null;
        } catch (final IllegalArgumentException notAnId) {
            return null;
        }
    }

    /**
     * Tells why the edits of a unit that must hold together could come apart, if they could.
     *
     * <p>They come apart when part of them would be stored at once and part would wait for review, or when they wait
     * for review but one of them makes a document or they change documents of more than one module: a reviewer
     * accepts suggestions one by one and could accept a link without its text, or two first rows that each make a
     * table.
     *
     * <p>With {@link Wholeness#ALIKE} only the first holds: edits that all wait for review may each be accepted alone.
     *
     * @param plan      the routed edits
     * @param wholeness how far the edits must hold together, {@link Wholeness#TOGETHER} or {@link Wholeness#ALIKE}
     * @return the refusal, or {@code null} if the edits hold together
     */
    @Nullable
    private static String apart(@NotNull final Plan plan, @NotNull final Wholeness wholeness) {
        final boolean stored = plan.edits.stream().anyMatch(routed -> routed.routing() == Routing.STORE);
        final boolean suggested = plan.edits.stream().anyMatch(routed -> routed.routing() == Routing.SUGGEST);
        if (stored && suggested) {
            final String direct = plan.edits.stream().filter(routed -> routed.routing() == Routing.STORE)
                    .map(routed -> routed.place().moduleId()).distinct().collect(Collectors.joining(", "));
            final String waiting = plan.edits.stream().filter(routed -> routed.routing() == Routing.SUGGEST)
                    .map(routed -> routed.place().moduleId()).distinct().collect(Collectors.joining(", "));
            return "Nothing was changed: this call belongs together, but this agent's changes to " + direct
                    + " would be written at once and those to " + waiting + " would wait for review, so half of it "
                    + "could stay. Ask with suggest so that all of it waits, or let the person set both modules "
                    + "alike on the Agents page in Parison.";
        }
        if (!suggested || wholeness == Wholeness.ALIKE) {
            return null;
        }
        final boolean creates = plan.edits.stream().anyMatch(routed -> routed.edit()
                instanceof final Edit.DocumentEdit document && document.action() == Edit.DocumentAction.CREATE);
        final long modules = plan.edits.stream().map(routed -> routed.place().moduleId()).distinct().count();
        if (creates || modules > 1) {
            return "Nothing was changed: these changes would wait for review as suggestions that are accepted one "
                    + "by one, but they only work together (" + (creates ? "one of them makes a new document, such "
                    + "as the first translation table of a module" : "a text and the link that points at it")
                    + "). Write them without suggest if this agent may, or ask a person to write the first text of "
                    + "this kind; after that, changes to it can wait for review.";
        }
        return null;
    }

    /**
     * One edit of a unit of work with the module that produced it, whose documents alone it may change.
     *
     * @param moduleId the module whose tool or action produced the edit, or {@code null} for a core tool
     * @param edit     the edit
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Produced(@Nullable String moduleId, @NotNull Edit edit) {

        /**
         * Checks the edit.
         *
         * @throws NullPointerException if {@code edit} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Produced {
            Objects.requireNonNull(edit, "edit");
        }
    }

    /**
     * How far the edits of one unit of work must hold together.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Wholeness {

        /**
         * Each edit stands on its own: edits may be stored and wait for review side by side, and every suggestion
         * may be accepted alone.
         */
        SEPARATE,

        /**
         * The edits belong together: all are stored at once or all wait for review, and they wait only if each
         * suggestion still makes sense when a reviewer accepts it alone.
         */
        TOGETHER,

        /**
         * The edits go the same way: all are stored at once or all wait for review, and each suggestion may be
         * accepted alone, as moves, renamings and deletions of whole documents may.
         */
        ALIKE
    }

    /**
     * The routed edits of a call, or the sentence that refuses it.
     *
     * @param edits   the routed edits, empty when refused
     * @param refusal why the call is refused, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Plan(@NotNull List<RoutedEdit> edits, @Nullable String refusal) {

        /**
         * Returns a refused plan.
         *
         * @param refusal why
         * @return the plan
         */
        @NotNull
        static Plan refused(@NotNull final String refusal) {
            return new Plan(List.of(), refusal);
        }
    }

    /**
     * Stands in for the live channel in a call without object or cell edits.
     */
    @NotNull
    private static final AgentLive.Staging NO_PARTS = (documentId, op) -> {
        throw new IllegalStateException("A call without object and cell edits stores no live operation");
    };

    /**
     * The edits of a call to store, by stage.
     *
     * @param paths     the path edits, as one patch
     * @param parts     the object and cell edits by document, in order
     * @param wholes    the document edits
     * @param suggested the edits to propose as suggestions
     * @param reason    the call's reason, which its suggestions carry, or {@code null}
     * @param names     the names of the objects of the suggested edits, by
     *                  {@link SuggestionDrafts#objectKey(UUID, String, String, String)}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Staged(@NotNull List<PathEdit> paths,
                          @NotNull Map<UUID, List<Edit>> parts,
                          @NotNull List<RoutedEdit> wholes,
                          @NotNull List<RoutedEdit> suggested,
                          @Nullable String reason,
                          @NotNull Map<String, String> names) {

        /**
         * Sorts a plan's edits into their stages.
         *
         * @param plan   the plan, refused nowhere
         * @param reason the call's reason, or {@code null}
         * @param names  the names of the objects of the suggested edits
         * @return the stages
         */
        @NotNull
        static Staged of(@NotNull final Plan plan,
                         @Nullable final String reason,
                         @NotNull final Map<String, String> names) {
            final List<PathEdit> paths = new ArrayList<>();
            final Map<UUID, List<Edit>> parts = new LinkedHashMap<>();
            final List<RoutedEdit> wholes = new ArrayList<>();
            final List<RoutedEdit> suggested = new ArrayList<>();
            for (final RoutedEdit routed : plan.edits()) {
                if (routed.routing() == Routing.SUGGEST) {
                    suggested.add(routed);
                    continue;
                }
                switch (routed.edit()) {
                    case final Edit.PathEdit path -> paths.add(new PathEdit(routed.place().documentId(),
                            path.path(), path.base(), path.value()));
                    case final Edit.ObjectEdit object -> parts.computeIfAbsent(routed.place().documentId(),
                            id -> new ArrayList<>()).add(object);
                    case final Edit.CellEdit cell -> parts.computeIfAbsent(routed.place().documentId(),
                            id -> new ArrayList<>()).add(cell);
                    case final Edit.DocumentEdit whole -> wholes.add(routed);
                }
            }
            return new Staged(List.copyOf(paths), parts, List.copyOf(wholes), List.copyOf(suggested), reason,
                    Map.copyOf(names));
        }
    }

    /**
     * How many edits of a call were stored and proposed.
     *
     * @param stored   the stored edits
     * @param proposed the edits proposed as suggestions
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Counts(int stored, int proposed) {
    }

    /**
     * Ends a call's transaction because a stage refused, carrying the sentence for the agent.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CallRefused extends RuntimeException {

        /**
         * The serial form's version.
         */
        @Serial
        private static final long serialVersionUID = 1L;

        /**
         * The sentence for the agent.
         */
        @NotNull
        private final String sentence;

        /**
         * Creates the refusal.
         *
         * @param sentence the sentence for the agent
         */
        CallRefused(@NotNull final String sentence) {
            super(sentence, null, false, false);
            this.sentence = sentence;
        }

        /**
         * Returns the sentence for the agent.
         *
         * @return the sentence
         */
        @NotNull
        String sentence() {
            return this.sentence;
        }
    }

    /**
     * Ends a call's transaction because a stage lost a race with another writer, so the call may be tried again.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Race extends RuntimeException {

        /**
         * The serial form's version.
         */
        @Serial
        private static final long serialVersionUID = 1L;

        /**
         * Creates the race.
         *
         * @param cause what lost it
         */
        Race(@NotNull final Throwable cause) {
            super(cause.getMessage(), cause, false, false);
        }
    }
}
