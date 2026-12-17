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

package de.splatgames.parison.server.content.suggestion.service;

import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.scope.ScopeTarget;
import de.splatgames.parison.server.common.actor.AcceptedSuggestion;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.actor.AgentRef;
import de.splatgames.parison.server.common.ids.OrderedIds;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.persistence.DocumentRepository;
import de.splatgames.parison.server.content.document.release.DeletedTogether;
import de.splatgames.parison.server.content.suggestion.kind.Fit;
import de.splatgames.parison.server.content.suggestion.kind.SuggestionFits;
import de.splatgames.parison.server.content.suggestion.kind.SuggestionShapes;
import de.splatgames.parison.server.content.suggestion.kind.SuggestionWriter;
import de.splatgames.parison.server.content.suggestion.persistence.SuggestionRows;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.identity.agent.policy.AgentPolicyService;
import de.splatgames.parison.server.identity.agent.service.AgentConnection;
import de.splatgames.parison.server.identity.agent.service.AgentConnections;
import de.splatgames.parison.server.platform.modules.agent.scope.ModuleScopes;
import de.splatgames.parison.server.workspace.project.permission.Action;
import de.splatgames.parison.server.workspace.project.permission.DocumentPlace;
import de.splatgames.parison.server.workspace.project.permission.EffectiveAccess;
import de.splatgames.parison.server.workspace.project.permission.Permissions;
import de.splatgames.parison.server.workspace.project.permission.ScopeTouch;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Predicate;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

/**
 * The {@link Suggestions} of Parison, under the rules of the package comment.
 *
 * <h2>Who sees and decides</h2>
 * A person sees the suggestions of every document they may read; an agent sees only the suggestions of its own
 * connection, so no agent reads another's pending work, and no tool reads them as content. A suggestion on a document
 * that is gone is seen only by the person behind the agent. Accepting needs a person who may make the change at that
 * place (action, folder, module and scope rules), and in a project whose agent policy asks for it someone other than
 * the person behind the agent; an agent never accepts. Rejecting needs a person who may make the change, or the person
 * behind the agent who may read the document; an agent may withdraw only its own connection's suggestions.
 *
 * <h2>Accepting</h2>
 * Accepting writes, through {@link SuggestionWriter}, as the agent for its person with the suggestion's tool call:
 * the history names the agent and its person, and the suggestion keeps who accepted and the document version that
 * resulted. When the agent can no longer make the change (its connection revoked or gone, its person gone, or it was
 * narrowed since), the accepting person takes the suggestion over and the change is written in their own name; the
 * suggestion still names the agent and its person as who suggested it, and the accepting person as who accepted it.
 * The base is checked by the write itself, under the document's lock or version, so a suggestion whose base no longer
 * holds turns stale and nothing is written. Accepts of one suggestion are serialized in this process, and its status
 * changes only from the status it was read in.
 *
 * <p>An accept claims the suggestion before it writes ({@link SuggestionRows#claim(UUID)}), in a transaction of its
 * own, and settles it once the write is done. The agent's own steps on the same suggestion, which run under another
 * lock, find it claimed: a withdrawal or a replacement then leaves it alone and stands as a suggestion of its own, so
 * a change that was written is always recorded as accepted, and a suggestion its agent took back first is never
 * written. Every row of the history the accept writes names the suggestion ({@link AcceptedSuggestion}), so the
 * history tells who suggested the change and who accepted it, also when the accepting person took it over.
 *
 * <h2>Withdrawing</h2>
 * An agent that rejects its own suggestion, or deletes the object it proposed, withdraws it: the suggestion is
 * rejected with no person as who decided it, and marked {@link Suggestion#withdrawn() withdrawn}.
 *
 * <h2>Stale tracking</h2>
 * Every read of a document's suggestions checks the open ones against the document as the reader sees it
 * ({@link SuggestionFits}) and marks those whose base no longer holds as stale; {@link #refresh(UUID)} does the same
 * after a change of the document, for the live channel. A stale suggestion never becomes open again, can be read,
 * rejected and cleared, and is never accepted.
 *
 * <p>The service is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class SuggestionService implements Suggestions {

    /**
     * The most suggestions one list returns.
     */
    public static final int MAX_LIST = 500;

    /**
     * Logs suggestions whose fit cannot be told.
     */
    private static final Logger LOG = LoggerFactory.getLogger(SuggestionService.class);

    /**
     * The statuses waiting for a decision.
     */
    private static final Set<SuggestionStatus> PENDING = EnumSet.of(SuggestionStatus.OPEN, SuggestionStatus.STALE);

    /**
     * The status of a suggestion that can be accepted.
     */
    private static final Set<SuggestionStatus> OPEN = EnumSet.of(SuggestionStatus.OPEN);

    /**
     * The number of locks suggestions and their targets are spread over.
     */
    private static final int LOCKS = 64;

    /**
     * Stores the suggestions.
     */
    @NotNull
    private final SuggestionRows rows;

    /**
     * Tells how documents fit suggestions.
     */
    @NotNull
    private final SuggestionFits fits;

    /**
     * Applies accepted suggestions.
     */
    @NotNull
    private final SuggestionWriter writer;

    /**
     * Finds documents.
     */
    @NotNull
    private final DocumentRepository documents;

    /**
     * Finds people.
     */
    @NotNull
    private final UserRepository users;

    /**
     * Answers what people and agents may do.
     */
    @NotNull
    private final Permissions permissions;

    /**
     * Finds agent connections.
     */
    @NotNull
    private final AgentConnections connections;

    /**
     * Reads projects' agent policies.
     */
    @NotNull
    private final AgentPolicyService policies;

    /**
     * Tells which scope values a change touches.
     */
    @NotNull
    private final ModuleScopes scopes;

    /**
     * Tells the live channel what changed.
     */
    @NotNull
    private final ApplicationEventPublisher events;

    /**
     * Runs the writes of one decision in one transaction.
     */
    @NotNull
    private final TransactionTemplate transactions;

    /**
     * Reads documents for a fit in a transaction of its own, so a refused read never spoils the caller's.
     */
    @NotNull
    private final TransactionTemplate reads;

    /**
     * Claims, settles and releases a suggestion being accepted in a transaction of its own, so the claim holds for
     * every other request before the write begins.
     */
    @NotNull
    private final TransactionTemplate claims;

    /**
     * Tells the time and makes ids.
     */
    @NotNull
    private final Clock clock;

    /**
     * Serializes the decisions of one suggestion and the proposals of one connection on one document.
     */
    @NotNull
    private final ReentrantLock[] locks = new ReentrantLock[LOCKS];

    /**
     * Creates the service.
     *
     * @param rows         stores the suggestions
     * @param fits         tells how documents fit suggestions
     * @param writer       applies accepted suggestions
     * @param documents    finds documents
     * @param users        finds people
     * @param permissions  answers what people and agents may do
     * @param connections  finds agent connections
     * @param policies     reads projects' agent policies
     * @param scopes       tells which scope values a change touches
     * @param events       tells the live channel what changed
     * @param transactions runs the writes of one decision in one transaction
     * @param clock        tells the time and makes ids
     * @throws NullPointerException if an argument is {@code null}
     */
    public SuggestionService(@NotNull final SuggestionRows rows,
                             @NotNull final SuggestionFits fits,
                             @NotNull final SuggestionWriter writer,
                             @NotNull final DocumentRepository documents,
                             @NotNull final UserRepository users,
                             @NotNull final Permissions permissions,
                             @NotNull final AgentConnections connections,
                             @NotNull final AgentPolicyService policies,
                             @NotNull final ModuleScopes scopes,
                             @NotNull final ApplicationEventPublisher events,
                             @NotNull final PlatformTransactionManager transactions,
                             @NotNull final Clock clock) {
        this.rows = Objects.requireNonNull(rows, "rows");
        this.fits = Objects.requireNonNull(fits, "fits");
        this.writer = Objects.requireNonNull(writer, "writer");
        this.documents = Objects.requireNonNull(documents, "documents");
        this.users = Objects.requireNonNull(users, "users");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.connections = Objects.requireNonNull(connections, "connections");
        this.policies = Objects.requireNonNull(policies, "policies");
        this.scopes = Objects.requireNonNull(scopes, "scopes");
        this.events = Objects.requireNonNull(events, "events");
        this.transactions = new TransactionTemplate(Objects.requireNonNull(transactions, "transactions"));
        this.reads = new TransactionTemplate(transactions);
        this.reads.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.reads.setReadOnly(true);
        this.claims = new TransactionTemplate(transactions);
        this.claims.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.clock = Objects.requireNonNull(clock, "clock");
        for (int index = 0; index < LOCKS; index++) {
            this.locks[index] = new ReentrantLock();
        }
    }

    /**
     * Makes a suggestion: checks its shape, marks the same connection's open suggestions on the document that went
     * stale, meets its open one on the same target (see {@link SuggestionShapes#meet}), and stores it, stale at once
     * when its base no longer holds.
     *
     * <p>An open suggestion whose base no longer holds is marked stale before the new one meets it, so the new one
     * never folds into an outdated one, whether or not the stale tracking has marked it yet.
     *
     * <p>The module's scope rules apply to a suggestion as to a stored change: an agent whose grant (or whose person)
     * may change only some values of a scope, such as only the Japanese texts of a table, cannot suggest a change of
     * others either, so nobody's review queue fills with suggestions the agent was never allowed to make.
     *
     * @param agent the agent that suggests, with its person
     * @param draft the suggestion
     * @return the stored suggestion; for a deletion that withdraws the agent's own proposed object, that proposal,
     *         now rejected
     * @throws IllegalArgumentException if {@code agent} has no agent, or the draft does not have its kind's shape
     * @throws ApiException             with status 404 if the document does not exist in the project, 403 if the
     *                                  agent may not change what the suggestion touches by the module's scopes
     * @throws NullPointerException     if an argument is {@code null}
     */
    @NotNull
    @Override
    public Suggestion propose(@NotNull final Actor agent, @NotNull final SuggestionDraft draft) {
        Objects.requireNonNull(agent, "agent");
        final AgentRef ref = agent.agent();
        if (ref == null) {
            throw new IllegalArgumentException("Only an agent makes suggestions");
        }
        final SuggestionDraft canonical = SuggestionShapes.canonical(draft);
        if (canonical.documentId() != null) {
            final DocumentEntity document = this.documents.findById(canonical.documentId()).orElse(null);
            if (document == null || !document.projectId().equals(canonical.projectId())) {
                throw ApiException.notFound("The document " + canonical.documentId() + " does not exist in this "
                        + "project");
            }
        }
        final UUID callId = ref.callId() == null ? UUID.randomUUID() : ref.callId();
        this.requireInScope(agent, ref, callId, canonical);
        // Outside the connection's lock: marking takes each suggestion's own lock, and locks are never nested.
        this.markStale(this.rows.openOf(ref.connectionId(), canonical.projectId(), canonical.documentId(),
                canonical.kind()), agent.person());
        final Suggestion stored = this.locked(this.lockOf(ref.connectionId(), canonical.documentId()), () ->
                Objects.requireNonNull(this.transactions.execute(status -> this.store(agent, ref, callId,
                        canonical))));
        this.changed(stored.projectId(), stored.documentId());
        return stored;
    }

    /**
     * Refuses a suggestion that touches scope values the agent may not change.
     *
     * @param agent     the agent with its person
     * @param ref       the agent
     * @param callId    the call
     * @param canonical the suggestion in canonical form
     * @throws ApiException with status 403 if the agent may not change what the suggestion touches
     */
    private void requireInScope(@NotNull final Actor agent,
                                @NotNull final AgentRef ref,
                                @NotNull final UUID callId,
                                @NotNull final SuggestionDraft canonical) {
        final Suggestion probe = new Suggestion(UUID.randomUUID(), canonical.projectId(), canonical.documentId(),
                ref.connectionId(), agent.person().id(), ref.name(), callId, canonical.kind(), canonical.target(),
                canonical.base(), canonical.proposed(), canonical.reason(), SuggestionStatus.OPEN, this.clock.instant(),
                null, null, null);
        final DocumentPlace place = this.placeOf(probe);
        final ScopeTarget target = place == null ? null : scopeTarget(probe);
        if (place == null || target == null) {
            return;
        }
        final de.splatgames.parison.module.api.scope.ScopeTouch touch = this.scopes.touched(place, target);
        if (touch.values().isEmpty() && touch.whole().isEmpty()) {
            return;
        }
        if (!this.permissions.of(canonical.projectId(), agent).mayTouch(place, new ScopeTouch(place.moduleId(),
                touch.values(), touch.whole()))) {
            final List<String> touched = touch.values().entrySet().stream()
                    .map(entry -> entry.getKey() + " " + String.join("/", new TreeSet<>(entry.getValue()))).toList();
            throw ApiException.forbidden("This agent may not change what this suggestion touches here"
                    + (touched.isEmpty() ? "" : " (" + String.join(", ", touched) + ")") + "; its person decides on "
                    + "the Agents page in Parison which values the agent may change");
        }
    }

    /**
     * Accepts a suggestion; see the class comment.
     *
     * @param by who accepts
     * @param id the suggestion
     * @return what accepting did
     * @throws ApiException         with status 403 if an agent tries to accept, 404 if the suggestion does not exist or
     *                              {@code by} may not see it
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Override
    public AcceptResult accept(@NotNull final Actor by, @NotNull final UUID id) {
        return this.named(by, this.acceptOne(by, id));
    }

    /**
     * Accepts a suggestion, with a refused deletion not yet naming what is built on the document.
     *
     * @param by who accepts
     * @param id the suggestion
     * @return what accepting did
     * @throws ApiException with status 403 if an agent tries to accept, 404 if the suggestion does not exist or
     *                      {@code by} may not see it
     */
    @NotNull
    private AcceptResult acceptOne(@NotNull final Actor by, @NotNull final UUID id) {
        Objects.requireNonNull(by, "by");
        Objects.requireNonNull(id, "id");
        if (by.isAgent()) {
            throw ApiException.forbidden("An agent never accepts suggestions; a person decides them");
        }
        final Suggestion seen = this.find(by, id).orElseThrow(() -> missing(id));
        final AcceptResult result = this.locked(this.lockOf(id, null), () -> this.acceptLocked(by, id));
        if (result.outcome() != AcceptOutcome.REFUSED) {
            if (seen.documentId() != null) {
                this.refresh(seen.documentId());
            }
            this.changed(seen.projectId(), result.suggestion().documentId());
        }
        return result;
    }

    /**
     * Accepts every open suggestion of a call, each on its own.
     *
     * @param by     who accepts
     * @param callId the call
     * @return one result per open suggestion of the call that {@code by} sees
     * @throws ApiException         with status 403 if an agent tries to accept
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<AcceptResult> acceptAll(@NotNull final Actor by, @NotNull final UUID callId) {
        return this.acceptAll(by, callId, null);
    }

    /**
     * Accepts every pending suggestion of a call, each on its own, in one document or everywhere.
     *
     * <p>Stale suggestions of the call are answered as {@link AcceptOutcome#STALE} and change nothing, so the answer
     * is the same whether or not the stale tracking had marked a suggestion before the accept.
     *
     * @param by         who accepts
     * @param callId     the call
     * @param documentId one document, or {@code null}
     * @return one result per open or stale suggestion of the call that {@code by} sees
     * @throws ApiException         with status 403 if an agent tries to accept
     * @throws NullPointerException if {@code by} or {@code callId} is {@code null}
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<AcceptResult> acceptAll(@NotNull final Actor by,
                                        @NotNull final UUID callId,
                                        @Nullable final UUID documentId) {
        return this.accepting(by, null, callId, documentId);
    }

    /**
     * Accepts every pending suggestion of a call in one project, each on its own, in one document or in the whole
     * project; the call's suggestions in other projects stay as they are.
     *
     * @param by         who accepts
     * @param projectId  the project
     * @param callId     the call
     * @param documentId one document, or {@code null}
     * @return one result per open or stale suggestion of the call in the project that {@code by} sees
     * @throws ApiException         with status 403 if an agent tries to accept
     * @throws NullPointerException if {@code by}, {@code projectId} or {@code callId} is {@code null}
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<AcceptResult> acceptCall(@NotNull final Actor by,
                                         @NotNull final UUID projectId,
                                         @NotNull final UUID callId,
                                         @Nullable final UUID documentId) {
        return this.accepting(by, Objects.requireNonNull(projectId, "projectId"), callId, documentId);
    }

    /**
     * Accepts the pending suggestions of a call that match, each on its own.
     *
     * @param by         who accepts
     * @param projectId  the project, or {@code null} for every project
     * @param callId     the call
     * @param documentId one document, or {@code null}
     * @return one result per matching open or stale suggestion that {@code by} sees
     */
    @NotNull
    @Unmodifiable
    private List<AcceptResult> accepting(@NotNull final Actor by,
                                         @Nullable final UUID projectId,
                                         @NotNull final UUID callId,
                                         @Nullable final UUID documentId) {
        Objects.requireNonNull(by, "by");
        Objects.requireNonNull(callId, "callId");
        if (by.isAgent()) {
            throw ApiException.forbidden("An agent never accepts suggestions; a person decides them");
        }
        final List<AcceptResult> results = new ArrayList<>();
        for (final Suggestion suggestion : this.rows.ofCall(callId, PENDING)) {
            if ((projectId == null || projectId.equals(suggestion.projectId()))
                    && (documentId == null || documentId.equals(suggestion.documentId()))
                    && this.visible(by, suggestion, new HashMap<>(), new HashMap<>())) {
                results.add(this.acceptOne(by, suggestion.id()));
            }
        }
        this.retryDeletions(by, results);
        // Only now: what the same call deleted or changed later is no longer built on the document.
        results.replaceAll(result -> this.named(by, result));
        return List.copyOf(results);
    }

    /**
     * Names in a deletion refused for what is built on the document what that is now, as far as the person sees it.
     *
     * @param by     who accepts
     * @param result what accepting did
     * @return the result with the names, or as it is if it was not refused for this
     */
    @NotNull
    private AcceptResult named(@NotNull final Actor by, @NotNull final AcceptResult result) {
        final UUID documentId = result.suggestion().documentId();
        return documentId == null || !SuggestionWriter.IN_USE.equals(result.message()) ? result
                : new AcceptResult(result.suggestion(), result.outcome(), this.writer.inUse(documentId, by.person()));
    }

    /**
     * Accepts the refused deletions of documents of a call again, all in one transaction: a document others are built
     * on can only go once those are gone or changed, which the call may have suggested later, and documents built on
     * each other only go together. One that is refused even so is left out, and the rest is tried again.
     *
     * @param by      who accepts
     * @param results the results of the call's suggestions, whose refused deletions are replaced where they now went
     *                through
     */
    private void retryDeletions(@NotNull final Actor by, @NotNull final List<AcceptResult> results) {
        final Map<UUID, Suggestion> left = new TreeMap<>();
        for (final AcceptResult result : results) {
            final Suggestion suggestion = result.suggestion();
            if (result.outcome() == AcceptOutcome.REFUSED && suggestion.kind() == SuggestionKind.DOCUMENT
                    && suggestion.documentId() != null
                    && suggestion.target().path("action").asString("").equals("delete")) {
                left.put(suggestion.id(), suggestion);
            }
        }
        while (!left.isEmpty()) {
            final List<Suggestion> together = List.copyOf(left.values());
            final List<ReentrantLock> held = together.stream().map(suggestion -> lockIndex(suggestion.id(), null))
                    .distinct().sorted().map(index -> this.locks[index]).toList();
            final UUID refused = this.lockedAll(held, () -> this.deleteLocked(by, together)).orElse(null);
            if (refused != null) {
                left.remove(refused);
                continue;
            }
            results.replaceAll(result -> left.containsKey(result.suggestion().id())
                    ? new AcceptResult(this.rows.find(result.suggestion().id()).orElseThrow(() -> missing(
                    result.suggestion().id())), AcceptOutcome.ACCEPTED, null) : result);
            for (final Suggestion suggestion : together) {
                this.refresh(Objects.requireNonNull(suggestion.documentId()));
                this.changed(suggestion.projectId(), suggestion.documentId());
            }
            return;
        }
    }

    /**
     * Accepts deletions of documents in one transaction, under the locks of their suggestions: all of them, or none.
     *
     * @param by          who accepts
     * @param suggestions the suggestions
     * @return the suggestion that was refused, with nothing written then; empty if all were accepted
     */
    @NotNull
    private Optional<UUID> deleteLocked(@NotNull final Actor by, @NotNull final List<Suggestion> suggestions) {
        final List<UUID> claimed = new ArrayList<>();
        boolean settled = false;
        try {
            for (final Suggestion suggestion : suggestions) {
                final UUID id = suggestion.id();
                if (this.refusal(by, suggestion) != null
                        || !Boolean.TRUE.equals(this.claims.execute(status -> this.rows.claim(id)))) {
                    return Optional.of(id);
                }
                claimed.add(id);
            }
            final Map<UUID, SuggestionWriter.Written> written = new LinkedHashMap<>();
            final Optional<UUID> refused = Objects.requireNonNull(this.transactions.execute(status -> {
                final Optional<UUID> stopped = this.deleteAll(by, suggestions, written);
                if (stopped.isPresent()) {
                    status.setRollbackOnly();
                }
                return stopped;
            }));
            if (refused.isPresent()) {
                return refused;
            }
            settled = true;
            final Instant now = this.clock.instant();
            this.claims.executeWithoutResult(status -> written.forEach((id, done) -> {
                if (!this.rows.settle(id, SuggestionStatus.ACCEPTED, by.person().id(), now, done.version(), null)) {
                    throw new IllegalStateException("The suggestion " + id + " lost its claim while it was accepted");
                }
            }));
            return refused;
        } finally {
            if (!settled) {
                this.claims.executeWithoutResult(status -> claimed.forEach(this.rows::release));
            }
        }
    }

    /**
     * Deletes the documents of some suggestions as one action, in the current transaction, up to the first refusal.
     *
     * @param by          who accepts
     * @param suggestions the suggestions
     * @param written     receives what each deletion did
     * @return the suggestion that was refused; empty if every document was deleted
     */
    @NotNull
    private Optional<UUID> deleteAll(@NotNull final Actor by,
                                     @NotNull final List<Suggestion> suggestions,
                                     @NotNull final Map<UUID, SuggestionWriter.Written> written) {
        final List<UUID> refused = new ArrayList<>();
        DeletedTogether.run(suggestions.stream().map(Suggestion::documentId).toList(), () -> {
            for (final Suggestion suggestion : suggestions) {
                final Actor writer = this.writerOf(by, suggestion);
                final SuggestionWriter.Written done = AcceptedSuggestion.call(suggestion.id(),
                        () -> this.writer.write(suggestion, writer));
                if (done.outcome() != AcceptOutcome.ACCEPTED) {
                    refused.add(suggestion.id());
                    return;
                }
                written.put(suggestion.id(), done);
            }
        });
        return refused.stream().findFirst();
    }

    /**
     * Rejects a suggestion, open or stale; see the class comment for who may.
     *
     * @param by who rejects
     * @param id the suggestion
     * @return the rejected suggestion
     * @throws ApiException         with status 403 if {@code by} may not reject it, 404 if it does not exist or
     *                              {@code by} may not see it, 409 if it was accepted or is being accepted
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Override
    public Suggestion reject(@NotNull final Actor by, @NotNull final UUID id) {
        Objects.requireNonNull(by, "by");
        Objects.requireNonNull(id, "id");
        final Suggestion seen = this.find(by, id).orElseThrow(() -> missing(id));
        if (!this.mayReject(by, seen, new HashMap<>())) {
            throw ApiException.forbidden("Only someone who may make this change, or the person behind the agent, "
                    + "rejects this suggestion");
        }
        final Suggestion rejected = this.locked(this.lockOf(id, null), () -> {
            final Suggestion now = this.rows.find(id).orElseThrow(() -> missing(id));
            if (now.status() == SuggestionStatus.ACCEPTED) {
                throw ApiException.conflict("The suggestion was accepted already");
            }
            if (now.status() == SuggestionStatus.REJECTED) {
                return now;
            }
            if (!this.decideRejected(by, id)) {
                final Suggestion after = this.rows.find(id).orElseThrow(() -> missing(id));
                if (after.status() == SuggestionStatus.ACCEPTED || after.status() == SuggestionStatus.OPEN) {
                    throw ApiException.conflict(after.status() == SuggestionStatus.ACCEPTED
                            ? "The suggestion was accepted already" : "The suggestion is being accepted right now");
                }
                return after;
            }
            return this.rows.find(id).orElseThrow(() -> missing(id));
        });
        this.changed(rejected.projectId(), rejected.documentId());
        return rejected;
    }

    /**
     * Rejects every open and stale suggestion of a connection, as revoking it may ask.
     *
     * @param by           the connection's person or an administrator
     * @param connectionId the connection
     * @return how many were rejected
     * @throws ApiException         with status 403 if {@code by} is neither
     * @throws NullPointerException if an argument is {@code null}
     */
    @Override
    public int rejectAll(@NotNull final Actor by, @NotNull final UUID connectionId) {
        Objects.requireNonNull(by, "by");
        Objects.requireNonNull(connectionId, "connectionId");
        final Optional<AgentConnection> connection = this.connections.find(connectionId);
        final boolean own = connection.map(found -> found.personId().equals(by.person().id())).orElse(false);
        final boolean agentItself = by.isAgent() && Objects.requireNonNull(by.agent()).connectionId()
                .equals(connectionId);
        final boolean person = !by.isAgent() && (own || by.person().administrator());
        if (!person && !agentItself) {
            throw ApiException.forbidden("Only the agent's person or an administrator rejects all its suggestions");
        }
        int rejected = 0;
        final Set<Map.Entry<UUID, UUID>> touched = new LinkedHashSet<>();
        for (final Suggestion suggestion : this.rows.ofConnection(connectionId, PENDING)) {
            final boolean done = this.locked(this.lockOf(suggestion.id(), null), () -> this.decideRejected(by,
                    suggestion.id()));
            if (done) {
                rejected++;
                touched.add(new java.util.AbstractMap.SimpleImmutableEntry<>(suggestion.projectId(),
                        suggestion.documentId()));
            }
        }
        touched.forEach(entry -> this.changed(entry.getKey(), entry.getValue()));
        return rejected;
    }

    /**
     * Rejects every open and stale suggestion of a call that {@code by} may reject.
     *
     * @param by         who rejects
     * @param projectId  the project
     * @param callId     the call
     * @param documentId one document, or {@code null}
     * @return how many were rejected
     * @throws NullPointerException if an argument other than {@code documentId} is {@code null}
     */
    @Override
    public int rejectCall(@NotNull final Actor by,
                          @NotNull final UUID projectId,
                          @NotNull final UUID callId,
                          @Nullable final UUID documentId) {
        Objects.requireNonNull(by, "by");
        Objects.requireNonNull(projectId, "projectId");
        int rejected = 0;
        final Map<UUID, EffectiveAccess> access = new HashMap<>();
        final Map<UUID, Predicate<Suggestion>> hidden = new HashMap<>();
        for (final Suggestion suggestion : this.rows.ofCall(callId, PENDING)) {
            if (suggestion.projectId().equals(projectId)
                    && (documentId == null || documentId.equals(suggestion.documentId()))
                    && this.visible(by, suggestion, access, hidden) && this.mayReject(by, suggestion, access)) {
                this.reject(by, suggestion.id());
                rejected++;
            }
        }
        return rejected;
    }

    /**
     * Finds one suggestion that {@code viewer} sees.
     *
     * @param viewer who looks
     * @param id     the suggestion
     * @return the suggestion, or empty
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Override
    public Optional<Suggestion> find(@NotNull final Actor viewer, @NotNull final UUID id) {
        Objects.requireNonNull(viewer, "viewer");
        return this.rows.find(id).filter(suggestion -> this.visible(viewer, suggestion, new HashMap<>(),
                new HashMap<>()));
    }

    /**
     * Lists the open and stale suggestions {@code viewer} sees, first marking those of the document that turned stale.
     *
     * @param viewer     who looks
     * @param projectId  the project
     * @param documentId one document, or {@code null} for the whole project
     * @return the suggestions, oldest first, at most {@value #MAX_LIST}
     * @throws NullPointerException if {@code viewer} or {@code projectId} is {@code null}
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<Suggestion> open(@NotNull final Actor viewer,
                                 @NotNull final UUID projectId,
                                 @Nullable final UUID documentId) {
        Objects.requireNonNull(viewer, "viewer");
        Objects.requireNonNull(projectId, "projectId");
        List<Suggestion> listed = this.rows.of(projectId, documentId, PENDING, MAX_LIST);
        if (this.markStale(listed, viewer.person())) {
            listed = this.rows.of(projectId, documentId, PENDING, MAX_LIST);
        }
        final Map<UUID, EffectiveAccess> access = new HashMap<>();
        final Map<UUID, Predicate<Suggestion>> hidden = new HashMap<>();
        return listed.stream().filter(suggestion -> this.visible(viewer, suggestion, access, hidden)).toList();
    }

    /**
     * Clears the stale suggestions of a project.
     *
     * @param by        who clears them
     * @param projectId the project
     * @return how many were cleared
     * @throws NullPointerException if an argument is {@code null}
     */
    @Override
    public int clearStale(@NotNull final Actor by, @NotNull final UUID projectId) {
        return this.clearStale(by, projectId, null);
    }

    /**
     * Clears, by rejecting them, the stale suggestions of a document or a project that {@code by} may reject.
     *
     * @param by         who clears them
     * @param projectId  the project
     * @param documentId one document, or {@code null}
     * @return how many were cleared
     * @throws NullPointerException if {@code by} or {@code projectId} is {@code null}
     */
    @Override
    public int clearStale(@NotNull final Actor by, @NotNull final UUID projectId, @Nullable final UUID documentId) {
        int cleared = 0;
        final Map<UUID, EffectiveAccess> access = new HashMap<>();
        for (final Suggestion suggestion : this.open(by, projectId, documentId)) {
            if (suggestion.status() == SuggestionStatus.STALE && this.mayReject(by, suggestion, access)) {
                this.reject(by, suggestion.id());
                cleared++;
            }
        }
        return cleared;
    }

    /**
     * Checks a document's open suggestions against what it holds now and marks those whose base no longer holds as
     * stale, reading the document as each suggestion's person; tells the live channel when any turned stale.
     *
     * @param documentId the document
     * @return whether any of its open suggestions is stale now
     * @throws NullPointerException if {@code documentId} is {@code null}
     */
    public boolean refresh(@NotNull final UUID documentId) {
        Objects.requireNonNull(documentId, "documentId");
        final List<Suggestion> open = this.rows.openOf(documentId);
        final Map<UUID, List<Suggestion>> byPerson = new LinkedHashMap<>();
        for (final Suggestion suggestion : open) {
            if (suggestion.personId() != null) {
                byPerson.computeIfAbsent(suggestion.personId(), ignored -> new ArrayList<>()).add(suggestion);
            }
        }
        boolean changed = false;
        for (final Map.Entry<UUID, List<Suggestion>> entry : byPerson.entrySet()) {
            final Optional<UserEntity> person = this.users.findById(entry.getKey());
            if (person.isPresent()) {
                changed |= this.markStale(entry.getValue(), person.get());
            }
        }
        return changed;
    }

    /**
     * Tells whether a document has open suggestions.
     *
     * @param documentId the document
     * @return {@code true} if it has
     * @throws NullPointerException if {@code documentId} is {@code null}
     */
    public boolean hasOpen(@NotNull final UUID documentId) {
        return !this.rows.openOf(documentId).isEmpty();
    }

    /**
     * Lists the documents that have open suggestions, for the stale tracking after a restart.
     *
     * @return the documents
     */
    @NotNull
    @Unmodifiable
    public List<UUID> documentsWithOpen() {
        return this.rows.documentsWithOpen();
    }

    /**
     * Stores a canonical draft, meeting the connection's open suggestions on the same target.
     *
     * @param agent     the agent
     * @param ref       its reference
     * @param callId    the call
     * @param canonical the canonical draft
     * @return the stored suggestion
     */
    @NotNull
    private Suggestion store(@NotNull final Actor agent,
                             @NotNull final AgentRef ref,
                             @NotNull final UUID callId,
                             @NotNull final SuggestionDraft canonical) {
        SuggestionDraft stored = canonical;
        for (final Suggestion open : this.rows.openOf(ref.connectionId(), canonical.projectId(),
                canonical.documentId(), canonical.kind())) {
            final SuggestionShapes.Meeting meeting = SuggestionShapes.meet(open, stored);
            switch (meeting.kind()) {
                case APART -> {
                    continue;
                }
                case WITHDRAW -> {
                    if (!this.rows.withdraw(open.id(), OPEN, this.clock.instant())) {
                        // Being accepted, decided or marked stale a moment ago: the deletion stands on its own.
                        continue;
                    }
                    return this.rows.find(open.id()).orElseThrow(() -> missing(open.id()));
                }
                case REPLACE -> {
                    if (!this.rows.deleteOpen(open.id())) {
                        // Being accepted, decided or marked stale a moment ago: the new suggestion stands on its own.
                        continue;
                    }
                    stored = Objects.requireNonNull(meeting.stored(), "stored");
                }
            }
        }
        final Instant now = this.clock.instant();
        final Suggestion suggestion = new Suggestion(UUID.fromString(OrderedIds.next(this.clock)),
                stored.projectId(), stored.documentId(), ref.connectionId(), agent.person().id(), ref.name(), callId,
                stored.kind(), stored.target(), stored.base(), stored.proposed(), stored.reason(),
                SuggestionStatus.OPEN, now, null, null, null);
        final Fit fit = suggestion.documentId() == null ? Fit.BASE : this.fitOf(suggestion, agent.person());
        final Suggestion kept = fit.stale() ? new Suggestion(suggestion.id(), suggestion.projectId(),
                suggestion.documentId(), suggestion.connectionId(), suggestion.personId(), suggestion.agentName(),
                suggestion.callId(), suggestion.kind(), suggestion.target(), suggestion.base(), suggestion.proposed(),
                suggestion.reason(), SuggestionStatus.STALE, now, null, null, null) : suggestion;
        this.rows.insert(kept);
        return kept;
    }

    /**
     * Accepts a suggestion under its lock.
     *
     * @param by who accepts
     * @param id the suggestion
     * @return what accepting did
     */
    @NotNull
    private AcceptResult acceptLocked(@NotNull final Actor by, @NotNull final UUID id) {
        final Suggestion suggestion = this.rows.find(id).orElseThrow(() -> missing(id));
        final AcceptResult decided = decided(suggestion);
        if (decided != null) {
            return decided;
        }
        final String refusal = this.refusal(by, suggestion);
        if (refusal != null) {
            return new AcceptResult(suggestion, AcceptOutcome.REFUSED, refusal);
        }
        if (!Boolean.TRUE.equals(this.claims.execute(status -> this.rows.claim(id)))) {
            // Withdrawn, replaced or marked stale since it was read; or claimed by an accept that never ended.
            final Suggestion now = this.rows.find(id).orElseThrow(() -> missing(id));
            return Objects.requireNonNullElseGet(decided(now), () -> new AcceptResult(now, AcceptOutcome.REFUSED,
                    "This suggestion is being accepted right now."));
        }
        final Actor writer = this.writerOf(by, suggestion);
        final SuggestionWriter.Written written;
        try {
            written = AcceptedSuggestion.call(id, () -> this.writer.write(suggestion, writer));
        } catch (final RuntimeException | Error failed) {
            this.claims.execute(status -> this.rows.release(id));
            throw failed;
        }
        final Instant now = this.clock.instant();
        final boolean settled = Boolean.TRUE.equals(this.claims.execute(status -> switch (written.outcome()) {
            case ACCEPTED -> this.rows.settle(id, SuggestionStatus.ACCEPTED, by.person().id(), now,
                    written.version(), written.createdDocument());
            case STALE -> this.rows.settle(id, SuggestionStatus.STALE, null, null, null, null);
            case REFUSED -> this.rows.release(id);
        }));
        if (!settled) {
            throw new IllegalStateException("The suggestion " + id + " lost its claim while it was accepted");
        }
        return new AcceptResult(this.rows.find(id).orElseThrow(() -> missing(id)), written.outcome(),
                written.message());
    }

    /**
     * Answers an accept of a suggestion that is decided already.
     *
     * @param suggestion the suggestion as read
     * @return the answer, or {@code null} if it is open
     */
    @Nullable
    private static AcceptResult decided(@NotNull final Suggestion suggestion) {
        return switch (suggestion.status()) {
            case ACCEPTED -> new AcceptResult(suggestion, AcceptOutcome.ACCEPTED, null);
            case STALE -> new AcceptResult(suggestion, AcceptOutcome.STALE, "What the agent read has changed since, "
                    + "so this suggestion can only be rejected.");
            case REJECTED -> new AcceptResult(suggestion, AcceptOutcome.REFUSED, suggestion.withdrawn()
                    ? "The agent withdrew this suggestion." : "This suggestion was rejected.");
            case OPEN -> null;
        };
    }

    /**
     * Rejects a pending suggestion: as withdrawn by its own agent when an agent rejects it, else as the person's
     * rejection.
     *
     * @param by who rejects; an agent only ever rejects its own connection's suggestions
     * @param id the suggestion
     * @return whether it was pending and is rejected now
     */
    private boolean decideRejected(@NotNull final Actor by, @NotNull final UUID id) {
        if (by.isAgent()) {
            return this.rows.withdraw(id, PENDING, this.clock.instant());
        }
        return this.rows.decide(id, PENDING, SuggestionStatus.REJECTED, by.person().id(), this.clock.instant(), null,
                null);
    }

    /**
     * Gives back as open every suggestion an accept claimed and never settled, because the server stopped during the
     * write; called once at start, before anything else accepts. The stale tracking then finds those whose write
     * landed, since their base no longer holds.
     *
     * @return how many were given back
     */
    public int releaseInterrupted() {
        return this.rows.releaseAll();
    }

    /**
     * Tells why a person may not accept a suggestion.
     *
     * @param by         who accepts
     * @param suggestion the suggestion
     * @return the reason, or {@code null} if they may
     */
    @Nullable
    private String refusal(@NotNull final Actor by, @NotNull final Suggestion suggestion) {
        if (by.person().id().equals(suggestion.personId())
                && this.policies.of(suggestion.projectId()).acceptByOther()) {
            return "In this project, someone other than the person behind the agent has to accept its suggestions.";
        }
        final DocumentPlace place = this.placeOf(suggestion);
        if (place == null) {
            return "The document no longer exists.";
        }
        if (!this.mayMake(this.permissions.of(suggestion.projectId(), Actor.of(by.person())), suggestion, place)) {
            return "You may not make this change here.";
        }
        return null;
    }

    /**
     * Returns who writes an accepted suggestion: the agent for its person, with the suggestion's tool call, while the
     * agent may still make the change; otherwise, when its connection was revoked or is gone, its person is gone, or
     * it was narrowed so that it may no longer make the change, the accepting person, who takes the suggestion over in
     * their own name. The suggestion keeps naming the agent and its person, and records who accepted it.
     *
     * @param by         who accepts, already found allowed to make the change
     * @param suggestion the suggestion
     * @return the writer
     */
    @NotNull
    private Actor writerOf(@NotNull final Actor by, @NotNull final Suggestion suggestion) {
        final Actor accepter = Actor.of(by.person());
        final AgentConnection connection = this.connections.find(suggestion.connectionId()).orElse(null);
        final UserEntity person = suggestion.personId() == null ? null
                : this.users.findById(suggestion.personId()).orElse(null);
        final DocumentPlace place = this.placeOf(suggestion);
        if (connection == null || connection.revoked() != null || person == null || place == null) {
            return accepter;
        }
        final Actor agent = new Actor(person, new AgentRef(connection.id(), suggestion.agentName(),
                connection.ownParticipant(), connection.clientId(), suggestion.callId()));
        return this.mayMake(this.permissions.of(suggestion.projectId(), agent), suggestion, place) ? agent : accepter;
    }

    /**
     * Tells whether an access allows every action a suggestion needs at its place, scopes included.
     *
     * @param access     the access of whoever would write
     * @param suggestion the suggestion
     * @param place      where it changes
     * @return {@code true} if it does
     */
    private boolean mayMake(@NotNull final EffectiveAccess access,
                            @NotNull final Suggestion suggestion,
                            @NotNull final DocumentPlace place) {
        for (final Action action : actions(suggestion)) {
            if (!access.may(action, place)) {
                return false;
            }
        }
        final ScopeTarget target = scopeTarget(suggestion);
        if (target == null) {
            return true;
        }
        final de.splatgames.parison.module.api.scope.ScopeTouch touch = this.scopes.touched(place, target);
        return access.mayTouch(place, new ScopeTouch(place.moduleId(), touch.values(), touch.whole()));
    }

    /**
     * Tells whether a person, or an agent, may reject a suggestion.
     *
     * @param by         who rejects
     * @param suggestion the suggestion
     * @param access     the access per project, filled as needed
     * @return {@code true} if they may
     */
    private boolean mayReject(@NotNull final Actor by,
                              @NotNull final Suggestion suggestion,
                              @NotNull final Map<UUID, EffectiveAccess> access) {
        if (by.isAgent()) {
            return Objects.requireNonNull(by.agent()).connectionId().equals(suggestion.connectionId());
        }
        if (by.person().id().equals(suggestion.personId())) {
            return true;
        }
        final DocumentPlace place = this.placeOf(suggestion);
        if (place == null) {
            return false;
        }
        final EffectiveAccess projectAccess = access.computeIfAbsent(suggestion.projectId(), project ->
                this.permissions.of(project, Actor.of(by.person())));
        for (final Action action : actions(suggestion)) {
            if (!projectAccess.may(action, place)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Tells whether someone sees a suggestion.
     *
     * <p>Besides the document, the viewer must see the rows the suggestion changes: a value suggestion on a row of a
     * document they may not read, or one that would make such a row, stays hidden from them.
     *
     * @param viewer     who looks
     * @param suggestion the suggestion
     * @param access     the access per project, filled as needed
     * @param hidden     per document, which of its suggestions change rows the viewer does not see, filled as needed
     * @return {@code true} if they see it
     */
    private boolean visible(@NotNull final Actor viewer,
                            @NotNull final Suggestion suggestion,
                            @NotNull final Map<UUID, EffectiveAccess> access,
                            @NotNull final Map<UUID, Predicate<Suggestion>> hidden) {
        if (viewer.isAgent() && !Objects.requireNonNull(viewer.agent()).connectionId()
                .equals(suggestion.connectionId())) {
            return false;
        }
        final EffectiveAccess projectAccess = access.computeIfAbsent(suggestion.projectId(), project ->
                this.permissions.of(project, viewer));
        if (projectAccess.role().isEmpty()) {
            return false;
        }
        if (suggestion.documentId() == null) {
            final DocumentPlace place = this.placeOf(suggestion);
            return place == null || projectAccess.may(Action.READ, place);
        }
        final DocumentPlace place = this.placeOf(suggestion);
        if (place == null) {
            return viewer.person().id().equals(suggestion.personId());
        }
        return projectAccess.may(Action.READ, place) && !hidden.computeIfAbsent(suggestion.documentId(),
                document -> this.hiddenRows(suggestion.projectId(), document, viewer.person())).test(suggestion);
    }

    /**
     * Returns which suggestions on a document change rows a reader does not see.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param reader     who reads the document
     * @return whether a suggestion on the document is hidden from the reader; nothing is when the document cannot be
     *         read as a whole, whose access the caller checks itself
     */
    @NotNull
    private Predicate<Suggestion> hiddenRows(@NotNull final UUID projectId,
                                             @NotNull final UUID documentId,
                                             @NotNull final UserEntity reader) {
        try {
            return Objects.requireNonNull(this.reads.execute(status -> this.fits.hiddenRows(projectId, documentId,
                    reader)));
        } catch (final ApiException unreadable) {
            LOG.debug("The rows of document {} could not be checked", documentId, unreadable);
            return suggestion -> false;
        }
    }

    /**
     * Marks the suggestions among some that turned stale, reading their documents as one person.
     *
     * @param suggestions the suggestions; only open ones on documents are checked
     * @param reader      who reads the documents
     * @return whether any of them is stale now, marked by this call or a moment earlier by another
     */
    private boolean markStale(@NotNull final List<Suggestion> suggestions, @NotNull final UserEntity reader) {
        final Map<UUID, List<Suggestion>> byDocument = new LinkedHashMap<>();
        for (final Suggestion suggestion : suggestions) {
            if (suggestion.status() == SuggestionStatus.OPEN && suggestion.documentId() != null) {
                byDocument.computeIfAbsent(suggestion.documentId(), ignored -> new ArrayList<>()).add(suggestion);
            }
        }
        final Set<UUID> changedDocuments = new HashSet<>();
        UUID project = null;
        boolean foundStale = false;
        for (final Map.Entry<UUID, List<Suggestion>> entry : byDocument.entrySet()) {
            final Map<UUID, Fit> found = this.readFits(entry.getKey(), entry.getValue(), reader);
            for (final Suggestion suggestion : entry.getValue()) {
                if (!found.getOrDefault(suggestion.id(), Fit.UNKNOWN).stale()) {
                    continue;
                }
                // Stale even when the stale watch marked it a moment earlier: the caller's list is outdated either way.
                foundStale = true;
                if (this.locked(this.lockOf(suggestion.id(), null), () -> this.rows.decide(suggestion.id(), OPEN,
                        SuggestionStatus.STALE, null, null, null, null))) {
                    changedDocuments.add(entry.getKey());
                    project = suggestion.projectId();
                }
            }
        }
        for (final UUID documentId : changedDocuments) {
            this.changed(Objects.requireNonNull(project, "project"), documentId);
        }
        return foundStale;
    }

    /**
     * Tells how one suggestion fits its document.
     *
     * @param suggestion the suggestion, on a document
     * @param reader     who reads the document
     * @return the fit
     */
    @NotNull
    private Fit fitOf(@NotNull final Suggestion suggestion, @NotNull final UserEntity reader) {
        return this.readFits(Objects.requireNonNull(suggestion.documentId(), "documentId"), List.of(suggestion),
                reader).getOrDefault(suggestion.id(), Fit.UNKNOWN);
    }

    /**
     * Reads the fits of a document's suggestions in a read-only transaction of its own.
     *
     * @param documentId  the document
     * @param suggestions its suggestions
     * @param reader      who reads it
     * @return the fits by id
     */
    @NotNull
    private Map<UUID, Fit> readFits(@NotNull final UUID documentId,
                                    @NotNull final List<Suggestion> suggestions,
                                    @NotNull final UserEntity reader) {
        try {
            return Objects.requireNonNull(this.reads.execute(status -> this.fits.fits(documentId, suggestions,
                    reader)));
        } catch (final RuntimeException unreadable) {
            LOG.debug("The suggestions of document {} could not be checked", documentId, unreadable);
            return Map.of();
        }
    }

    /**
     * Returns where a suggestion's document sits; for a proposed creation, where it would sit.
     *
     * @param suggestion the suggestion
     * @return the place, or {@code null} if the document is gone
     */
    @Nullable
    private DocumentPlace placeOf(@NotNull final Suggestion suggestion) {
        if (suggestion.documentId() == null) {
            final String type = suggestion.proposed().path("type").asString();
            final JsonNode folder = suggestion.proposed().get("folder");
            return new DocumentPlace(suggestion.projectId(), suggestion.id(), type.substring(0, type.indexOf(':')),
                    type.substring(type.indexOf(':') + 1), folder == null || folder.isNull() ? null
                    : UUID.fromString(folder.asString()));
        }
        return this.documents.findById(suggestion.documentId())
                .filter(document -> document.projectId().equals(suggestion.projectId()))
                .map(document -> new DocumentPlace(document.projectId(), document.id(), document.moduleId(),
                        document.typeName(), document.folderId())).orElse(null);
    }

    /**
     * Lists what accepting a suggestion does, as permission actions.
     *
     * @param suggestion the suggestion
     * @return the actions
     */
    @NotNull
    private static Set<Action> actions(@NotNull final Suggestion suggestion) {
        return switch (suggestion.kind()) {
            case PATH -> Set.of(suggestion.base() == null ? Action.ADD : suggestion.proposed().isMissingNode()
                    ? Action.DELETE : Action.CHANGE);
            case OBJECT -> Set.of(switch (SuggestionShapes.objectAction(suggestion.proposed())) {
                case "create" -> Action.ADD;
                case "delete" -> Action.DELETE;
                default -> Action.CHANGE;
            });
            case CELLS -> {
                final Set<Action> actions = EnumSet.noneOf(Action.class);
                final long[][] base = SuggestionShapes.triples(Objects.requireNonNull(suggestion.base(), "base"));
                final long[][] proposed = SuggestionShapes.triples(suggestion.proposed());
                for (int index = 0; index < base.length; index++) {
                    actions.add(base[index][2] == 0 ? Action.ADD : proposed[index][2] == 0 ? Action.DELETE
                            : Action.CHANGE);
                }
                yield actions;
            }
            case DOCUMENT -> Set.of(switch (suggestion.target().path("action").asString()) {
                case "create" -> Action.ADD;
                case "delete" -> Action.DELETE;
                default -> Action.CHANGE;
            });
        };
    }

    /**
     * Returns the place a suggestion changes inside its document, for the scope rules.
     *
     * @param suggestion the suggestion
     * @return the scope target, or {@code null} for a document as a whole
     */
    @Nullable
    private static ScopeTarget scopeTarget(@NotNull final Suggestion suggestion) {
        final JsonNode target = suggestion.target();
        return switch (suggestion.kind()) {
            case PATH -> new ScopeTarget.Leaf(DocumentPath.parse(target.path("path").asString()));
            case OBJECT -> {
                final JsonNode data = suggestion.proposed().path("data");
                final JsonNode fields = data.has("changes") ? data.get("changes") : data.has("object")
                        ? data.get("object") : suggestion.base();
                final Set<String> names = new LinkedHashSet<>();
                if (fields != null) {
                    names.addAll(fields.propertyNames());
                }
                if (data.has("x")) {
                    names.add("x");
                    names.add("y");
                }
                yield new ScopeTarget.ObjectFields(target.path("part").asString(), target.path("layer").asString(),
                        target.path("id").asString(), names);
            }
            case CELLS -> {
                final List<int[]> cells = SuggestionShapes.gridCells(suggestion);
                int minX = Integer.MAX_VALUE;
                int minY = Integer.MAX_VALUE;
                int maxX = Integer.MIN_VALUE;
                int maxY = Integer.MIN_VALUE;
                for (final int[] cell : cells) {
                    minX = Math.min(minX, cell[0]);
                    minY = Math.min(minY, cell[1]);
                    maxX = Math.max(maxX, cell[0]);
                    maxY = Math.max(maxY, cell[1]);
                }
                yield new ScopeTarget.Cells(target.path("part").asString(), target.path("layer").asString(), minX,
                        minY, maxX - minX + 1, maxY - minY + 1);
            }
            case DOCUMENT -> null;
        };
    }

    /**
     * Tells the live channel, once the current transaction committed, that suggestions changed.
     *
     * @param projectId  the project
     * @param documentId the document, or {@code null}
     */
    private void changed(@NotNull final UUID projectId, @Nullable final UUID documentId) {
        this.events.publishEvent(new SuggestionsChanged(projectId, documentId));
    }

    /**
     * Returns the lock of a suggestion, or of a connection's proposals on a document.
     *
     * @param first  the suggestion or connection
     * @param second the document, or {@code null}
     * @return the lock
     */
    @NotNull
    private ReentrantLock lockOf(@NotNull final UUID first, @Nullable final UUID second) {
        return this.locks[lockIndex(first, second)];
    }

    /**
     * Returns the index of a lock; whoever takes several takes them by ascending index.
     *
     * @param first  the suggestion or connection
     * @param second the document, or {@code null}
     * @return the index
     */
    private static int lockIndex(@NotNull final UUID first, @Nullable final UUID second) {
        return Math.floorMod(Objects.hash(first, second), LOCKS);
    }

    /**
     * Runs work under several locks.
     *
     * @param held the locks, by ascending index
     * @param work the work
     * @param <T>  the result's type
     * @return the work's result
     */
    @NotNull
    private <T> T lockedAll(@NotNull final List<ReentrantLock> held, @NotNull final Supplier<T> work) {
        return held.isEmpty() ? work.get()
                : this.locked(held.getFirst(), () -> this.lockedAll(held.subList(1, held.size()), work));
    }

    /**
     * Runs work under a lock.
     *
     * @param lock the lock
     * @param work the work
     * @param <T>  the result's type
     * @return the work's result
     */
    @NotNull
    private <T> T locked(@NotNull final ReentrantLock lock, @NotNull final Supplier<T> work) {
        lock.lock();
        try {
            return work.get();
        } finally {
            lock.unlock();
        }
    }

    /**
     * Builds the answer for a suggestion that does not exist or is not seen.
     *
     * @param id the suggestion
     * @return the exception
     */
    @NotNull
    private static ApiException missing(@NotNull final UUID id) {
        return ApiException.notFound("The suggestion " + id + " does not exist");
    }
}
