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

package de.splatgames.parison.server.content.history.revert;

import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.parts.DocumentParts;
import de.splatgames.parison.module.api.parts.PartKey;
import de.splatgames.parison.module.api.parts.PartKind;
import de.splatgames.parison.module.api.parts.grid.GridChunk;
import de.splatgames.parison.module.api.parts.object.ObjectBucket;
import de.splatgames.parison.module.api.parts.object.ObjectSet;
import de.splatgames.parison.server.common.actor.ActingAs;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.actor.Attribution;
import de.splatgames.parison.server.common.change.DocumentsChanged;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.common.web.ProblemType;
import de.splatgames.parison.server.content.document.guard.DocumentChange;
import de.splatgames.parison.server.content.document.guard.WriteRefused;
import de.splatgames.parison.server.content.document.patch.ChangedBy;
import de.splatgames.parison.server.content.document.patch.ChangedByLookup;
import de.splatgames.parison.server.content.document.patch.JsonPaths;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.persistence.DocumentRepository;
import de.splatgames.parison.server.content.document.release.DeletedTogether;
import de.splatgames.parison.server.content.document.release.HeldDocuments;
import de.splatgames.parison.server.content.document.service.DocumentContent;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.content.document.service.parts.LivePartsEdit;
import de.splatgames.parison.server.content.document.service.parts.PartedDocument;
import de.splatgames.parison.server.content.history.service.ContentChangeKind;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * The {@link AgentRevert} of Parison: undoes an agent's work where nobody built on it, after a preview.
 *
 * <h2>Whose work</h2>
 * An undo covers the rows the connection wrote for the person who asks: the content history of whole documents and
 * heads, and the stored states of parts. Another person's request finds none of them, so an undo is bound to the
 * person behind the agent; an agent itself may ask only about its own connection, and its undo is still the
 * person's. Documents the person can no longer change are left out.
 *
 * <h2>The window</h2>
 * {@link RevertWindow#ALL} covers everything, {@link RevertWindow#TODAY} everything since midnight in the server
 * clock's zone, and {@link RevertWindow#LAST_RUN} the agent's newest writes back to the first quiet time longer than
 * {@link #RUN_GAP}, over all documents, also when the undo is asked for one document.
 *
 * <h2>Preview and run</h2>
 * Each unit is decided by {@link UnitDecision}. The preview carries a token bound to the person, the scope and every
 * decision. {@link #run} plans again in its own transaction and stores nothing when that plan's token differs; it then
 * returns the fresh preview. Otherwise it writes everything in that transaction, as the person: leaves of a whole
 * document through {@link DocumentService#replace} and those of a head through {@link DocumentService#saveParts}, both
 * as a {@link ContentChangeKind#RESTORE restore} that is never merged and can be undone like any other change, and
 * cells and objects through {@link DocumentService#applyLive} under the document's lock, where each unit must still
 * hold what the agent left. A save that wins a race in between turns the run into a fresh preview as well.
 *
 * <h2>Documents as a whole</h2>
 * What the agent did to documents as a whole is planned by {@link DocumentSteps}: a document it created goes to the
 * trash, or stays as a whole when someone built on it; its values are never undone one by one, which would leave an
 * empty shell the module may refuse. A document it deleted comes back from the trash, and names and folders go back.
 * Each is a {@link DocumentStep} of the document's {@link DocumentRevert}. In a run, documents come back from the
 * trash first, each with the values, cells and objects the agent changed in it before (planned once it is back, since
 * a document in the trash cannot be read, and so counted in the result only); then values, cells and objects are
 * undone, then names and folders go back, then created documents go to the trash.
 *
 * <h2>One document never stops the rest</h2>
 * Before anything is written, the content each whole document would be left with is checked by its module; a
 * document whose content the module refuses is {@linkplain DocumentRevert#refuse(String) left alone as a whole},
 * with the module's reason, in the preview already. So is a document stored in parts when the undo would take away a
 * layer or an object of the agent that another document still refers to, with the names of those documents; documents
 * the same undo moves to the trash do not count. Should a save still be refused while the run writes (other than
 * by a race, which gives a fresh preview), the run is rolled back and done again without that document, which the
 * result then lists as left alone with the reason; the rest of the undo still runs.
 *
 * <h2>Suggestions</h2>
 * The undo touches stored changes only. Open suggestions of the agent stay open: rejecting them is a separate
 * decision of the person ({@code Suggestions.rejectAll}), and a suggestion whose base the undo changes turns stale
 * through the suggestions' own base tracking. {@link RevertPreview#suggestionsToReject()} and
 * {@link RevertResult#rejectedSuggestions()} are therefore always {@code 0}.
 *
 * <p>Tokens are made with a key that lives as long as the server process. The service is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class AgentReverts implements AgentRevert {

    /**
     * The most refused values a refusal names in its sentence.
     */
    private static final int NAMED = 5;

    /**
     * Why a document is left alone that the undo would build on a deleted one again.
     */
    private static final String BUILT_ON_DELETED = "Undoing this would build it on a document that was deleted since. "
            + "Bring that document back first, then undo again";

    /**
     * The quiet time that separates two runs of an agent.
     */
    @NotNull
    public static final Duration RUN_GAP = Duration.ofMinutes(10);

    /**
     * The node factory.
     */
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    /**
     * Plans undos.
     */
    @NotNull
    private final RevertPlanner planner;

    /**
     * Plans and takes back what the agent did to documents as a whole.
     */
    @NotNull
    private final DocumentSteps steps;

    /**
     * Reads the agent's work.
     */
    @NotNull
    private final RevertSources sources;

    /**
     * Stores the undo.
     */
    @NotNull
    private final DocumentService documents;

    /**
     * Finds the documents' projects.
     */
    @NotNull
    private final DocumentRepository rows;

    /**
     * Names who built on the agent's work.
     */
    @NotNull
    private final ChangedByLookup writers;

    /**
     * Runs previews and runs in transactions.
     */
    @NotNull
    private final TransactionTemplate transactions;

    /**
     * Runs previews in read-only transactions.
     */
    @NotNull
    private final TransactionTemplate readOnly;

    /**
     * Tells what today is.
     */
    @NotNull
    private final Clock clock;

    /**
     * Tells the live channel which parts changed.
     */
    @NotNull
    private final ApplicationEventPublisher events;

    /**
     * The key of the tokens.
     */
    @NotNull
    private final byte[] key = new byte[32];

    /**
     * Creates the service.
     *
     * @param planner      plans undos
     * @param steps        plans and takes back what the agent did to documents as a whole
     * @param sources      reads the agent's work
     * @param documents    stores the undo
     * @param rows         finds the documents' projects
     * @param writers      names who built on the agent's work
     * @param transactions runs previews and runs in transactions
     * @param clock        tells what today is
     * @param events       tells the live channel which parts changed
     * @throws NullPointerException if an argument is {@code null}
     */
    AgentReverts(@NotNull final RevertPlanner planner,
                 @NotNull final DocumentSteps steps,
                 @NotNull final RevertSources sources,
                 @NotNull final DocumentService documents,
                 @NotNull final DocumentRepository rows,
                 @NotNull final ChangedByLookup writers,
                 @NotNull final PlatformTransactionManager transactions,
                 @NotNull final Clock clock,
                 @NotNull final ApplicationEventPublisher events) {
        this.planner = Objects.requireNonNull(planner, "planner");
        this.steps = Objects.requireNonNull(steps, "steps");
        this.sources = Objects.requireNonNull(sources, "sources");
        this.documents = Objects.requireNonNull(documents, "documents");
        this.rows = Objects.requireNonNull(rows, "rows");
        this.writers = Objects.requireNonNull(writers, "writers");
        this.transactions = new TransactionTemplate(Objects.requireNonNull(transactions, "transactions"));
        this.readOnly = new TransactionTemplate(transactions);
        this.readOnly.setReadOnly(true);
        this.clock = Objects.requireNonNull(clock, "clock");
        this.events = Objects.requireNonNull(events, "events");
        new SecureRandom().nextBytes(this.key);
    }

    /**
     * Computes what an undo would do; see the class comment.
     *
     * @param person the person who undoes; an agent only for its own connection
     * @param scope  what to undo
     * @return the preview
     * @throws ApiException         with status 403 if an agent asks about another connection
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Override
    public RevertPreview preview(@NotNull final Actor person, @NotNull final RevertScope scope) {
        requireAllowed(person, scope);
        return Objects.requireNonNull(this.readOnly.execute(status -> this.planned(person.person(), scope).preview()));
    }

    /**
     * Runs an undo shown in a preview; see the class comment.
     *
     * @param person the person who undoes; an agent only for its own connection
     * @param scope  what to undo, as previewed
     * @param token  the preview's token
     * @return what it did, or the fresh preview when the token no longer matches
     * @throws ApiException         with status 403 if an agent asks about another connection, and as the saves of the
     *                              documents refuse what the person may not do; when the person may no longer change
     *                              a value the undo would put back, with status 403 of type {@code write-refused},
     *                              a sentence naming the values and the list {@code refused}, and nothing stored
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Override
    public RevertResult run(@NotNull final Actor person,
                            @NotNull final RevertScope scope,
                            @NotNull final String token) {
        requireAllowed(person, scope);
        Objects.requireNonNull(token, "token");
        final UserEntity user = person.person();
        final Map<UUID, String> refused = new LinkedHashMap<>();
        while (true) {
            try {
                final RevertResult result = this.transactions.execute(status -> ActingAs.call(Actor.of(user), () -> {
                    final Planned planned = this.planned(user, scope);
                    if (!planned.token().equals(token)) {
                        throw new PlanChanged();
                    }
                    return this.apply(user, planned, refused);
                }));
                return Objects.requireNonNull(result);
            } catch (final DocumentRefused refusal) {
                // Rolled back; done again without the document, which is listed as left alone.
                if (refused.putIfAbsent(refusal.documentId(), refusal.reason()) != null) {
                    throw new IllegalStateException("A document left alone was written", refusal);
                }
            } catch (final PlanChanged | ObjectOptimisticLockingFailureException changed) {
                return this.stale(user, scope);
            } catch (final WriteRefused writeRefused) {
                throw refusal(writeRefused);
            } catch (final ApiException exception) {
                if (exception.type() != ProblemType.VERSION_CONFLICT) {
                    throw exception;
                }
                return this.stale(user, scope);
            }
        }
    }

    /**
     * Returns the project of each of some documents, for answers that name them.
     *
     * @param documentIds the documents
     * @return the project per document, also for documents in the trash; documents without a trace are missing
     * @throws NullPointerException if {@code documentIds} is {@code null}
     */
    @NotNull
    public Map<UUID, UUID> projectsOf(@NotNull final Collection<UUID> documentIds) {
        final Map<UUID, UUID> projects = new HashMap<>();
        for (final DocumentEntity document : this.rows.findAllById(List.copyOf(documentIds))) {
            projects.put(document.id(), document.projectId());
        }
        final List<UUID> gone = documentIds.stream().filter(id -> !projects.containsKey(id)).toList();
        this.steps.projects(gone).forEach(projects::putIfAbsent);
        return projects;
    }

    /**
     * Answers a run that did not happen with a fresh preview.
     *
     * @param user  the person
     * @param scope the scope
     * @return the answer
     */
    @NotNull
    private RevertResult stale(@NotNull final UserEntity user, @NotNull final RevertScope scope) {
        final RevertPreview fresh = Objects.requireNonNull(this.readOnly.execute(status ->
                this.planned(user, scope).preview()));
        return new RevertResult(false, List.of(), 0, fresh);
    }

    /**
     * Refuses an agent that asks about another connection's work.
     *
     * @param person the actor
     * @param scope  the scope
     * @throws ApiException with status 403 if the actor is another connection's agent
     */
    private static void requireAllowed(@NotNull final Actor person, @NotNull final RevertScope scope) {
        Objects.requireNonNull(person, "person");
        Objects.requireNonNull(scope, "scope");
        if (person.agent() != null && !person.agent().connectionId().equals(scope.connectionId())) {
            throw ApiException.forbidden("An agent may undo only its own work");
        }
    }

    /**
     * Plans an undo in the current transaction.
     *
     * @param user  the person
     * @param scope the scope
     * @return the plan with its token
     */
    @NotNull
    private Planned planned(@NotNull final UserEntity user, @NotNull final RevertScope scope) {
        final Instant since = this.since(user, scope);
        final ChangedByLookup.Names names = this.writers.names();
        final List<DocumentSteps.Planned> steps = since == null ? List.of()
                : this.steps.plan(user, scope.connectionId(), since, scope.documentId(), names);
        // A document the agent created is taken back as a whole or kept as a whole, never emptied value by value.
        final Set<UUID> created = new HashSet<>();
        steps.stream().filter(plan -> plan.steps().stream().anyMatch(step -> step.kind() == DocumentStep.Kind.CREATED))
                .forEach(plan -> created.add(plan.documentId()));
        final List<DocumentPlan> plans = since == null ? List.of()
                : this.planner.plan(user, scope.connectionId(), since, scope.documentId()).stream()
                .filter(plan -> !created.contains(plan.read().document().id())).toList();
        final StringBuilder text = new StringBuilder().append(user.id()).append('\n').append(scope).append('\n')
                .append(since).append('\n');
        final Set<UUID> coming = steps.stream().filter(plan -> plan.restore() != null)
                .map(DocumentSteps.Planned::documentId).collect(Collectors.toSet());
        final Map<UUID, String> refused = new LinkedHashMap<>();
        final Map<UUID, DocumentRevert> reverts = new LinkedHashMap<>();
        for (final DocumentPlan plan : plans) {
            final DocumentEntity document = plan.read().document();
            final String refusal = this.refusal(user, plan, leaving(steps), coming);
            plan.describe(text);
            if (refusal != null) {
                refused.put(document.id(), refusal);
                text.append("refused ").append(document.id()).append('\n');
            }
            reverts.put(document.id(), new DocumentRevert(document.id(), document.name(), plan.undone(),
                    left(plan, names)));
        }
        steps.forEach(plan -> plan.describe(text));
        for (final DocumentSteps.Planned plan : steps) {
            final DocumentRevert content = reverts.get(plan.documentId());
            reverts.put(plan.documentId(), new DocumentRevert(plan.documentId(), content == null ? plan.shownName()
                    : content.name(), content == null ? 0 : content.undone(), content == null ? List.of()
                    : content.left(), plan.steps(), null));
        }
        final List<DocumentRevert> shown = new ArrayList<>();
        reverts.forEach((id, revert) -> shown.add(refused.containsKey(id) ? revert.refuse(refused.get(id)) : revert));
        return new Planned(scope.connectionId(), since, plans, steps, Set.copyOf(refused.keySet()),
                new RevertPreview(this.token(text), shown, 0));
    }

    /**
     * Returns the documents an undo moves to the trash.
     *
     * @param steps what it does to documents as a whole
     * @return their ids
     */
    @NotNull
    private static Set<UUID> leaving(@NotNull final List<DocumentSteps.Planned> steps) {
        return steps.stream().filter(DocumentSteps.Planned::trash).map(DocumentSteps.Planned::documentId)
                .collect(Collectors.toSet());
    }

    /**
     * Checks what a document would be left with: with the module the content of a whole document, and for one stored
     * in parts whether others still refer to the layers and objects that would go. A value that would build the
     * document on one that was deleted is left alone in the plan, and the rest of the document is undone.
     *
     * @param user    the person
     * @param plan    the document's plan
     * @param leaving the documents the same undo moves to the trash
     * @param coming  the documents the same undo brings back from the trash later
     * @return the reason for leaving the document alone, or {@code null} if it can be undone
     */
    @Nullable
    private String refusal(@NotNull final UserEntity user,
                           @NotNull final DocumentPlan plan,
                           @NotNull final Set<UUID> leaving,
                           @NotNull final Set<UUID> coming) {
        final DocumentContent read = plan.read();
        final boolean spared = this.leaveDeleted(plan, coming);
        final JsonNode content = this.undone(plan);
        if (read.headOnly()) {
            final Map<String, Set<String>> going = new HashMap<>();
            plan.objects().forEach((layer, objects) -> objects.forEach((id, decision) -> {
                if (decision instanceof final UnitDecision.Undo undo && undo.target() == null) {
                    going.computeIfAbsent(layer.substring(0, layer.indexOf('/')), kind -> new HashSet<>()).add(id);
                }
            }));
            return this.documents.undoRefusal(read.document(), content == null ? null
                    : content.path(DocumentParts.HEAD), going, leaving, user);
        }
        if (content == null) {
            return null;
        }
        final String refusal = this.refusal(read.document(), content);
        return refusal != null && spared ? BUILT_ON_DELETED : refusal;
    }

    /**
     * Checks the content of a whole document with the module.
     *
     * @param document the document
     * @param content  the content
     * @return the module's reason for refusing it, or {@code null} if it accepts it
     */
    @Nullable
    private String refusal(@NotNull final DocumentEntity document, @NotNull final JsonNode content) {
        return this.documents.refusal(document.projectId(), this.documents.definition(document.moduleId(),
                document.typeName()), content);
    }

    /**
     * Leaves alone what would build a document on one that was deleted meanwhile: the reference, and the values of the
     * object it is in that say how it is used, such as the plan reused of a character. Undone without the reference,
     * they would be joined to another document they were never meant for.
     *
     * @param plan   the document's plan
     * @param coming the documents the same undo brings back from the trash later
     * @return whether something is left alone for this
     */
    private boolean leaveDeleted(@NotNull final DocumentPlan plan, @NotNull final Set<UUID> coming) {
        final JsonNode content = plan.read().headOnly() ? null : this.undone(plan);
        if (content == null) {
            return false;
        }
        final DocumentEntity document = plan.read().document();
        boolean spared = false;
        for (final UUID missing : this.documents.newlyMissing(document, plan.read().content(), content)) {
            if (coming.contains(missing)) {
                continue;
            }
            final UnitDecision stays = new UnitDecision.Leave(this.steps.deletion(missing).orElseGet(() ->
                    new UnitWrite(null, Attribution.NONE, document.updatedAt(), null, null, false)),
                    LeftAlone.Reason.DOCUMENT_DELETED);
            final Set<DocumentPath> references = new HashSet<>();
            plan.leaves().forEach((path, decision) -> {
                if (decision instanceof final UnitDecision.Undo undo && undo.target() != null
                        && undo.target().isString() && undo.target().stringValue().equals(missing.toString())) {
                    references.add(around(DocumentPlan.path(path)));
                }
            });
            for (final Map.Entry<String, UnitDecision> leaf : List.copyOf(plan.leaves().entrySet())) {
                final DocumentPath path = DocumentPlan.path(leaf.getKey());
                if (leaf.getValue() instanceof UnitDecision.Undo && references.stream().anyMatch(path::isWithin)) {
                    plan.leaf(leaf.getKey(), stays);
                    spared = true;
                }
            }
        }
        return spared;
    }

    /**
     * Returns the object that a reference to a document belongs to.
     *
     * @param path the path of the document's id
     * @return the object that holds the reference as a property; the reference itself where that is an element of a
     *         list or a property of the content as a whole, whose other values have nothing to do with it
     */
    @NotNull
    private static DocumentPath around(@NotNull final DocumentPath path) {
        final DocumentPath reference = path.segments().size() == 1 ? path : parent(path);
        return reference.segments().size() < 2 || reference.segments().getLast().element()
                || !path.segments().getLast().name().equals("document") ? reference : parent(reference);
    }

    /**
     * Returns the place that holds a place.
     *
     * @param path the path, not the root
     * @return the path without its last segment
     */
    @NotNull
    private static DocumentPath parent(@NotNull final DocumentPath path) {
        return new DocumentPath(path.segments().subList(0, path.segments().size() - 1));
    }

    /**
     * Computes the content an undo leaves a document with.
     *
     * <p>The history records values, not the objects around them, so nothing tells whether an object the undo empties
     * was there before the agent. It stays, unless the module refuses a whole document for it and accepts it without
     * the emptied objects.
     *
     * @param plan the document's plan
     * @return the content, or {@code null} if no leaf is undone
     * @throws PlanChanged if a value to put back has no place
     */
    @Nullable
    private JsonNode undone(@NotNull final DocumentPlan plan) {
        final JsonNode content = undoneLeaves(plan);
        if (content == null || plan.read().headOnly() || this.refusal(plan.read().document(), content) == null) {
            return content;
        }
        final JsonNode pruned = content.deepCopy();
        plan.leaves().forEach((path, decision) -> {
            if (decision instanceof final UnitDecision.Undo undo && undo.target() == null) {
                DocumentPath around = parent(DocumentPlan.path(path));
                while (!around.isRoot() && !around.segments().getLast().element()
                        && JsonPaths.valueAt(pruned, around) instanceof final ObjectNode object && object.isEmpty()) {
                    JsonPaths.write(pruned, around, null);
                    around = parent(around);
                }
            }
        });
        return this.refusal(plan.read().document(), pruned) == null ? pruned : content;
    }

    /**
     * Computes the content a document's undone leaves leave, with the objects they empty.
     *
     * @param plan the document's plan
     * @return the content, or {@code null} if no leaf is undone
     * @throws PlanChanged if a value to put back has no place
     */
    @Nullable
    private static JsonNode undoneLeaves(@NotNull final DocumentPlan plan) {
        final JsonNode content = plan.read().content().deepCopy();
        final Set<DocumentPath> emptied = new LinkedHashSet<>();
        boolean changed = false;
        for (final Map.Entry<String, UnitDecision> entry : plan.leaves().entrySet()) {
            if (!(entry.getValue() instanceof final UnitDecision.Undo undo)) {
                continue;
            }
            final DocumentPath path = DocumentPlan.path(entry.getKey());
            if (!JsonPaths.writeCreating(content, path, undo.target())) {
                throw new PlanChanged();
            }
            if (undo.target() == null && JsonPaths.isElementId(path)) {
                emptied.add(parent(path));
            }
            changed = true;
        }
        if (!changed) {
            return null;
        }
        // Inner elements first: an element that still lists others is not empty.
        emptied.stream().sorted(Comparator.comparingInt((DocumentPath path) -> path.segments().size()).reversed())
                .forEach(element -> JsonPaths.removeEmptyElement(content, element));
        return content;
    }

    /**
     * Returns the start of the window.
     *
     * @param user  the person
     * @param scope the scope
     * @return the start, or {@code null} if the agent never wrote anything for the person
     */
    @Nullable
    private Instant since(@NotNull final UserEntity user, @NotNull final RevertScope scope) {
        return switch (scope.window()) {
            case ALL -> Instant.EPOCH;
            case TODAY -> LocalDate.now(this.clock).atStartOfDay(this.clock.getZone()).toInstant();
            case LAST_RUN -> this.sources.lastRunStart(scope.connectionId(), user.id(), RUN_GAP);
        };
    }

    /**
     * Makes a token of a plan's text.
     *
     * @param text the text
     * @return the token
     */
    @NotNull
    private String token(@NotNull final CharSequence text) {
        try {
            final MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(this.key);
            return HexFormat.of().formatHex(digest.digest(text.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (final NoSuchAlgorithmException missing) {
            throw new IllegalStateException("Every Java runtime has SHA-256", missing);
        }
    }

    /**
     * Lists what a plan leaves alone.
     *
     * @param plan  the plan
     * @param names names the writers
     * @return one entry per leaf, cell and object left alone
     */
    @NotNull
    private static List<LeftAlone> left(@NotNull final DocumentPlan plan, @NotNull final ChangedByLookup.Names names) {
        final List<LeftAlone> left = new ArrayList<>();
        plan.leaves().forEach((path, decision) -> {
            if (decision instanceof final UnitDecision.Leave leave) {
                left.add(new LeftAlone(null, DocumentPlan.path(path), leave.reason(),
                        name(names, leave.by())));
            }
        });
        plan.cells().forEach((key, cells) -> cells.forEach((index, decision) -> {
            if (decision instanceof final UnitDecision.Leave leave) {
                left.add(new LeftAlone(PartKey.of(key), DocumentPath.ROOT.property("cells")
                        .property(cellName(key, index)), leave.reason(), name(names, leave.by())));
            }
        }));
        plan.objects().forEach((layer, objects) -> objects.forEach((id, decision) -> {
            if (decision instanceof final UnitDecision.Leave leave) {
                final String place = plan.placeOf(layer, id);
                left.add(new LeftAlone(place == null ? null : PartKey.of(place), DocumentPath.ROOT.property(id),
                        leave.reason(), name(names, leave.by())));
            }
        }));
        return left;
    }

    /**
     * Names the writer of a write.
     *
     * @param names names the writers
     * @param write the write
     * @return who made it
     */
    @NotNull
    private static ChangedBy name(@NotNull final ChangedByLookup.Names names, @NotNull final UnitWrite write) {
        return names.of(write.person(), write.attribution(), write.at());
    }

    /**
     * Names a cell by its place on the map, {@code x,y}.
     *
     * @param key   the chunk's key, {@code kind/layer/cx,cy}
     * @param index the cell's index in the chunk
     * @return the place
     */
    @NotNull
    static String cellName(@NotNull final String key, final int index) {
        final String[] chunk = key.substring(key.lastIndexOf('/') + 1).split(",", 2);
        final long x = Long.parseLong(chunk[0]) * GridChunk.SIZE + index % GridChunk.SIZE;
        final long y = Long.parseLong(chunk[1]) * GridChunk.SIZE + index / GridChunk.SIZE;
        return x + "," + y;
    }

    /**
     * Describes an undo the rules of who may change what refused: the person may no longer change some of the values
     * it would put back, such as a language taken from them since. Nothing of the undo was stored.
     *
     * @param refused the refusal of a save
     * @return the exception, with status 403, listing the refused values as {@code refused}
     */
    @NotNull
    static ApiException refusal(@NotNull final WriteRefused refused) {
        final List<String> named = new ArrayList<>();
        final List<Map<String, Object>> entries = new ArrayList<>();
        for (final DocumentChange change : refused.refused()) {
            final Map<String, Object> entry = new LinkedHashMap<>();
            final String name = switch (change) {
                case final DocumentChange.Leaf leaf -> {
                    entry.put("path", leaf.path().toString());
                    yield leaf.path().toString();
                }
                case final DocumentChange.Part part -> {
                    entry.put("part", part.key().value());
                    if (part.objectId() != null) {
                        entry.put("objectId", part.objectId());
                    }
                    yield "the part " + part.key().value();
                }
            };
            entries.add(entry);
            if (named.size() < NAMED) {
                named.add(name);
            }
        }
        final int more = refused.refused().size() - named.size();
        return ApiException.forbidden(ProblemType.WRITE_REFUSED, "Nothing was undone: you may no longer change "
                + String.join("; ", named) + (more > 0 ? " and " + more + " more" : "") + ", which this undo would "
                + "put back. Undo a single document you may still change, or ask a project owner for the rights.")
                .with("refused", List.copyOf(entries));
    }

    /**
     * Writes a planned undo in the current transaction, as the person.
     *
     * @param user    the person
     * @param planned the plan
     * @param refused the documents to leave alone, with why, found refused by earlier attempts of this run
     * @return what it did
     * @throws PlanChanged      if a part no longer holds what the plan expects
     * @throws DocumentRefused  if a save of a document is refused other than by a race
     */
    @NotNull
    private RevertResult apply(@NotNull final UserEntity user,
                               @NotNull final Planned planned,
                               @NotNull final Map<UUID, String> refused) {
        final Set<UUID> skipped = new HashSet<>(planned.refused());
        skipped.addAll(refused.keySet());
        final Set<UUID> restored = new HashSet<>();
        final Map<UUID, DocumentRevert> backAgain = new HashMap<>();
        // Every document first: what is undone in one may build it on another that comes back with it.
        for (final DocumentSteps.Planned plan : planned.steps()) {
            if (plan.restore() != null && !skipped.contains(plan.documentId()) && restored.add(plan.restore())) {
                inDocument(plan.documentId(), () -> this.steps.restore(user, plan));
            }
        }
        for (final DocumentSteps.Planned plan : planned.steps()) {
            if (plan.restore() != null && !skipped.contains(plan.documentId())) {
                inDocument(plan.documentId(), () -> this.undoRestored(user, planned, plan.documentId(), backAgain));
            }
        }
        for (final DocumentPlan plan : planned.plans()) {
            final UUID id = plan.read().document().id();
            if (!skipped.contains(id)) {
                inDocument(id, () -> {
                    if (!refused.isEmpty()) {
                        // A document this one would be built on again may be one that does not come back after all.
                        this.requireAccepted(user, plan, planned, backAgain);
                    }
                    this.applyLeaves(user, plan);
                    this.applyParts(user, plan);
                });
            }
        }
        for (final DocumentSteps.Planned plan : planned.steps()) {
            if (!skipped.contains(plan.documentId())) {
                inDocument(plan.documentId(), () -> this.steps.place(user, plan));
            }
        }
        final List<DocumentSteps.Planned> trashed = planned.steps().stream().filter(plan -> plan.trash()
                && !skipped.contains(plan.documentId())).toList();
        DeletedTogether.run(trashed.stream().map(DocumentSteps.Planned::documentId).toList(), () -> {
            for (final DocumentSteps.Planned plan : trashed) {
                inDocument(plan.documentId(), () -> this.steps.trash(user, plan));
            }
        });
        final List<DocumentRevert> documents = planned.preview().documents().stream().map(revert -> {
            if (refused.containsKey(revert.documentId())) {
                return revert.refuse(refused.get(revert.documentId()));
            }
            final DocumentRevert again = backAgain.get(revert.documentId());
            return again == null ? revert : new DocumentRevert(revert.documentId(), revert.name(), again.undone(),
                    again.left(), revert.steps(), null);
        }).toList();
        return new RevertResult(true, documents, 0, null);
    }

    /**
     * Undoes the values, cells and objects of a document that just came back from the trash, where nobody changed
     * them since the agent; the document's history came back with it.
     *
     * <p>The preview cannot plan them, because a document in the trash cannot be read; nobody can change it there
     * either, so what is planned now is what the agent left when the document went to the trash.
     *
     * @param user       the person
     * @param planned    the plan of the run
     * @param documentId the document
     * @param backAgain  collects what was undone in it
     * @throws DocumentRefused if the module refuses the content it would be left with, or others still refer to what
     *                         would go
     */
    private void undoRestored(@NotNull final UserEntity user,
                              @NotNull final Planned planned,
                              @NotNull final UUID documentId,
                              @NotNull final Map<UUID, DocumentRevert> backAgain) {
        if (planned.since() == null) {
            return;
        }
        for (final DocumentPlan plan : this.planner.plan(user, planned.connectionId(), planned.since(), documentId)) {
            this.requireAccepted(user, plan, planned, backAgain);
            this.applyLeaves(user, plan);
            this.applyParts(user, plan);
        }
    }

    /**
     * Checks the plan of a document against what is in the project now, and records what it undoes and leaves.
     *
     * @param user      the person
     * @param plan      the document's plan
     * @param planned   the plan of the run
     * @param backAgain collects what is undone in the document
     * @throws DocumentRefused if the module refuses the content it would be left with, or others still refer to what
     *                         would go
     */
    private void requireAccepted(@NotNull final UserEntity user,
                                 @NotNull final DocumentPlan plan,
                                 @NotNull final Planned planned,
                                 @NotNull final Map<UUID, DocumentRevert> backAgain) {
        final DocumentEntity document = plan.read().document();
        final String refusal = this.refusal(user, plan, leaving(planned.steps()), Set.of());
        if (refusal != null) {
            throw new DocumentRefused(document.id(), refusal);
        }
        backAgain.put(document.id(), new DocumentRevert(document.id(), document.name(), plan.undone(),
                left(plan, this.writers.names())));
    }

    /**
     * Runs the writes of one document, turning a refusal other than a race into a {@link DocumentRefused}.
     *
     * @param documentId the document
     * @param writes     its writes
     * @throws DocumentRefused if a save is refused other than by a race
     */
    private static void inDocument(@NotNull final UUID documentId, @NotNull final Runnable writes) {
        try {
            writes.run();
        } catch (final ApiException refused) {
            if (refused.type() == ProblemType.VERSION_CONFLICT) {
                throw refused;
            }
            throw new DocumentRefused(documentId, HeldDocuments.BUILT_ON_DELETED.equals(refused.properties()
                    .get("reason")) ? BUILT_ON_DELETED : Objects.requireNonNullElse(refused.getMessage(),
                    "The server refused the change"));
        }
    }

    /**
     * Writes the undone leaves of a whole document or a head.
     *
     * @param user the person
     * @param plan the document's plan
     */
    private void applyLeaves(@NotNull final UserEntity user, @NotNull final DocumentPlan plan) {
        final JsonNode content = this.undone(plan);
        if (content == null) {
            return;
        }
        final DocumentContent read = plan.read();
        final DocumentEntity document = read.document();
        if (read.headOnly()) {
            this.documents.saveParts(document.projectId(), document.id(), new PartedDocument.Save(
                    document.dataVersion(), new PartedDocument.HeadChange(content.path(DocumentParts.HEAD),
                    document.headRevision()), List.of(), null), ContentChangeKind.RESTORE, user);
        } else {
            this.documents.replace(document.projectId(), document.id(), content, document.dataVersion(),
                    document.version(), ContentChangeKind.RESTORE, false, null, null, user);
        }
    }

    /**
     * Writes the undone cells and objects of a document stored in parts, under its lock.
     *
     * @param user the person
     * @param plan the document's plan
     */
    private void applyParts(@NotNull final UserEntity user, @NotNull final DocumentPlan plan) {
        final Map<String, Map<Integer, UnitDecision.Undo>> cells = new TreeMap<>();
        plan.cells().forEach((key, decisions) -> decisions.forEach((index, decision) -> {
            if (decision instanceof final UnitDecision.Undo undo) {
                cells.computeIfAbsent(key, ignored -> new TreeMap<>()).put(index, undo);
            }
        }));
        final Map<String, Map<String, UnitDecision.Undo>> objects = new TreeMap<>();
        plan.objects().forEach((layer, decisions) -> decisions.forEach((id, decision) -> {
            if (decision instanceof final UnitDecision.Undo undo) {
                objects.computeIfAbsent(layer, ignored -> new TreeMap<>()).put(id, undo);
            }
        }));
        if (cells.isEmpty() && objects.isEmpty()) {
            return;
        }
        final DocumentEntity document = plan.read().document();
        final List<String> written = new ArrayList<>();
        this.documents.applyLive(document.projectId(), document.id(), user, context -> {
            final Map<String, JsonNode> changed = new LinkedHashMap<>();
            undoCells(context, cells, changed);
            undoObjects(context, objects, changed);
            written.addAll(changed.keySet());
            return changed;
        });
        this.events.publishEvent(new DocumentsChanged(List.of(document.id()), List.copyOf(written)));
    }

    /**
     * Undoes cells inside a live edit.
     *
     * @param context the live edit's context
     * @param cells   the undone cells by chunk key and index
     * @param changed collects the chunks' new content, {@code null} for a chunk left empty
     * @throws PlanChanged if a cell no longer holds what the agent left
     */
    private static void undoCells(@NotNull final LivePartsEdit.Context context,
                                  @NotNull final Map<String, Map<Integer, UnitDecision.Undo>> cells,
                                  @NotNull final Map<String, JsonNode> changed) {
        if (cells.isEmpty()) {
            return;
        }
        final Map<String, JsonNode> current = context.read(cells.keySet());
        for (final Map.Entry<String, Map<Integer, UnitDecision.Undo>> chunk : cells.entrySet()) {
            final int[] values = RevertPlanner.cellsOf(current.get(chunk.getKey()));
            for (final Map.Entry<Integer, UnitDecision.Undo> cell : chunk.getValue().entrySet()) {
                final int index = cell.getKey();
                if (!JsonPaths.same(RevertPlanner.cell(values[index]), cell.getValue().agents())) {
                    throw new PlanChanged();
                }
                final JsonNode target = cell.getValue().target();
                values[index] = target == null ? 0 : (int) target.longValue();
            }
            changed.put(chunk.getKey(), GridChunk.hasCells(values)
                    ? NODES.objectNode().put("cells", GridChunk.of(values).cells()) : null);
        }
    }

    /**
     * Undoes objects inside a live edit.
     *
     * @param context the live edit's context
     * @param objects the undone objects by layer prefix and id
     * @param changed collects the buckets' new content, {@code null} for a bucket left empty
     * @throws PlanChanged if an object no longer holds what the agent left, or the value to put back has no place
     */
    private static void undoObjects(@NotNull final LivePartsEdit.Context context,
                                    @NotNull final Map<String, Map<String, UnitDecision.Undo>> objects,
                                    @NotNull final Map<String, JsonNode> changed) {
        final DocumentParts<?, ?> parts = context.parts();
        for (final Map.Entry<String, Map<String, UnitDecision.Undo>> layer : objects.entrySet()) {
            final String prefix = layer.getKey();
            final List<String> keys = context.keys(prefix);
            final Map<String, ObjectNode> buckets = new HashMap<>();
            context.read(keys).forEach((key, bucket) -> {
                if (bucket instanceof final ObjectNode object) {
                    buckets.put(key, object.deepCopy());
                }
            });
            final Map<String, String> places = new HashMap<>();
            buckets.forEach((key, bucket) -> bucket.propertyNames().forEach(id -> places.put(id, key)));
            final String[] names = prefix.split("/", 3);
            @SuppressWarnings("unchecked")
            final PartKind<? extends ObjectBucket<?>> kind = (PartKind<? extends ObjectBucket<?>>) parts.kind(names[0])
                    .orElseThrow(PlanChanged::new);
            final Set<String> touched = new LinkedHashSet<>();
            for (final Map.Entry<String, UnitDecision.Undo> entry : layer.getValue().entrySet()) {
                final String id = entry.getKey();
                final String place = places.get(id);
                final JsonNode now = place == null ? null : buckets.get(place).get(id);
                if (!JsonPaths.same(now, entry.getValue().agents())) {
                    throw new PlanChanged();
                }
                if (place != null) {
                    buckets.get(place).remove(id);
                    touched.add(place);
                }
                final JsonNode target = entry.getValue().target();
                if (target == null) {
                    continue;
                }
                final var anchor = parts.anchorOf(names[0], id, target).orElseThrow(PlanChanged::new);
                final String to;
                try {
                    to = ObjectSet.key(kind, names[1], ObjectSet.bucketOf(anchor.x()), ObjectSet.bucketOf(anchor.y()))
                            .value();
                } catch (final IllegalArgumentException outside) {
                    throw new PlanChanged();
                }
                buckets.computeIfAbsent(to, ignored -> NODES.objectNode()).set(id, target.deepCopy());
                touched.add(to);
            }
            for (final String key : touched) {
                final ObjectNode bucket = buckets.get(key);
                if (bucket == null || bucket.isEmpty()) {
                    changed.put(key, null);
                    continue;
                }
                final ObjectNode sorted = NODES.objectNode();
                bucket.propertyNames().stream().sorted().forEach(id -> sorted.set(id, bucket.get(id)));
                changed.put(key, sorted);
            }
        }
    }

    /**
     * A plan with its preview.
     *
     * @param connectionId the agent's connection
     * @param since        the start of the window, or {@code null} if the agent never wrote anything for the person
     * @param plans        the plans of the documents' values, cells and objects
     * @param steps        the plans of what the agent did to documents as a whole
     * @param refused      the documents whose content the module refuses, left alone as a whole
     * @param preview      the preview
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Planned(@NotNull UUID connectionId,
                           @Nullable Instant since,
                           @NotNull List<DocumentPlan> plans,
                           @NotNull List<DocumentSteps.Planned> steps,
                           @NotNull Set<UUID> refused,
                           @NotNull RevertPreview preview) {

        /**
         * Returns the preview's token.
         *
         * @return the token
         */
        @NotNull
        String token() {
            return this.preview.token();
        }
    }

    /**
     * Thrown when a save of one document is refused during a run, other than by a race; the run is rolled back and
     * done again without the document.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class DocumentRefused extends RuntimeException {

        /**
         * The serial version.
         */
        private static final long serialVersionUID = 1L;

        /**
         * The document.
         */
        @NotNull
        private final UUID documentId;

        /**
         * Why it was refused.
         */
        @NotNull
        private final String reason;

        /**
         * Creates the signal.
         *
         * @param documentId the document
         * @param reason     why it was refused
         */
        DocumentRefused(@NotNull final UUID documentId, @NotNull final String reason) {
            super(reason, null, false, false);
            this.documentId = documentId;
            this.reason = reason;
        }

        /**
         * Returns the document.
         *
         * @return the document
         */
        @NotNull
        UUID documentId() {
            return this.documentId;
        }

        /**
         * Returns why it was refused.
         *
         * @return the reason
         */
        @NotNull
        String reason() {
            return this.reason;
        }
    }

    /**
     * Thrown when what a run finds differs from what its preview showed; the run then stores nothing.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class PlanChanged extends RuntimeException {

        /**
         * The serial version.
         */
        private static final long serialVersionUID = 1L;

        /**
         * Creates the signal.
         */
        PlanChanged() {
            super("The plan changed", null, false, false);
        }
    }
}
