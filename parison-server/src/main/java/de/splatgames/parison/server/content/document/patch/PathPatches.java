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

package de.splatgames.parison.server.content.document.patch;

import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.parts.DocumentParts;
import de.splatgames.parison.server.common.actor.ActingAs;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.common.web.ProblemType;
import de.splatgames.parison.server.content.document.guard.DocumentChange;
import de.splatgames.parison.server.content.document.guard.WriteRefused;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.persistence.DocumentRepository;
import de.splatgames.parison.server.content.document.service.DocumentContent;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.content.document.service.parts.PartedDocument;
import de.splatgames.parison.server.content.history.service.ContentChangeKind;
import de.splatgames.parison.server.content.live.agent.AgentPresence;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.edit.Edit;
import de.splatgames.parison.module.api.tool.internal.EditApplier;
import de.splatgames.parison.module.api.tool.internal.JsonEditApplier;
import java.io.Serial;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

/**
 * The {@link DocumentPatches} of Parison: applies base-checked path patches through the documents' versioned save.
 *
 * <h2>How a patch is applied</h2>
 * In one transaction, every named document is read as its person may read it (a document stored in parts as its head
 * alone), and the edits are applied in order to a copy, each by the rules of {@link JsonPaths}: applied when the
 * value holds the edit's base, already done when it holds the new value, refused otherwise. When any edit is refused,
 * nothing is stored, and each refused edit names what the value holds now and who changed it last, from the content
 * history. Otherwise every document that changed is stored through {@link DocumentService#replace} (a document stored
 * in parts through {@link DocumentService#saveParts} with its head alone) with the version that was read, as the
 * actor: the history, the activity, the reference index and everyone who has the document open see it like any
 * other save, with the person, the agent and its tool call.
 *
 * <h2>Values the writer may not change</h2>
 * A save refuses values outside what the writer may change, such as a German text for someone who may change only
 * Japanese ({@link WriteRefused}). The patch then stores nothing, in no document, and answers instead of throwing:
 * every edit that writes such a value, or a value inside or around one, is refused and names what the value holds
 * now without a writer, and {@link PatchResult#refusal()} says why. The other edits keep the outcome they would have
 * had.
 *
 * <h2>Races</h2>
 * A save of someone else between the read and the write makes the write fail on its version; the whole patch is then
 * read and checked again, up to {@value #ATTEMPTS} times, so a base that no longer holds is refused rather than
 * written over. The rare patch that loses every attempt is answered with the version conflict.
 *
 * <p>The service is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class PathPatches implements DocumentPatches {

    /**
     * How often a patch is tried when concurrent saves keep winning.
     */
    public static final int ATTEMPTS = 5;

    /**
     * The longest patch, in edits.
     */
    public static final int MAX_EDITS = 1000;

    /**
     * Applies path edits exactly as the module test kit does.
     */
    private static final EditApplier APPLIER = new JsonEditApplier(JsonEditApplier.WHOLE);

    /**
     * Logs lost races.
     */
    private static final Logger LOG = LoggerFactory.getLogger(PathPatches.class);

    /**
     * Reads and stores the documents.
     */
    @NotNull
    private final DocumentService documents;

    /**
     * Finds the documents' projects.
     */
    @NotNull
    private final DocumentRepository rows;

    /**
     * Names who changed a refused value.
     */
    @NotNull
    private final ChangedByLookup writers;

    /**
     * Runs each attempt in one transaction.
     */
    @NotNull
    private final TransactionTemplate transactions;

    /**
     * Shows an agent in the documents it works on, if the live channel runs.
     */
    @NotNull
    private final ObjectProvider<AgentPresence> presence;

    /**
     * Creates the service.
     *
     * @param documents    reads and stores the documents
     * @param rows         finds the documents' projects
     * @param writers      names who changed a refused value
     * @param transactions runs each attempt in one transaction
     * @param presence     shows an agent in the documents it works on
     * @throws NullPointerException if an argument is {@code null}
     */
    public PathPatches(@NotNull final DocumentService documents,
                       @NotNull final DocumentRepository rows,
                       @NotNull final ChangedByLookup writers,
                       @NotNull final PlatformTransactionManager transactions,
                       @NotNull final ObjectProvider<AgentPresence> presence) {
        this.documents = Objects.requireNonNull(documents, "documents");
        this.rows = Objects.requireNonNull(rows, "rows");
        this.writers = Objects.requireNonNull(writers, "writers");
        this.transactions = new TransactionTemplate(Objects.requireNonNull(transactions, "transactions"));
        this.presence = Objects.requireNonNull(presence, "presence");
    }

    /**
     * Applies a patch; see the class comment.
     *
     * @param actor who changes the documents
     * @param edits the edits, in order; they may span several documents of one project
     * @return what became of every edit
     * @throws ApiException         with status 422 if there are no edits, more than {@value #MAX_EDITS}, or they span
     *                              projects; 404 if a document does not exist or the person may not see it; and
     *                              whatever a save of the documents refuses, as {@link DocumentService#replace} and
     *                              {@link DocumentService#saveParts} describe
     * @throws NullPointerException if an argument or an edit is {@code null}
     */
    @NotNull
    @Override
    public PatchResult apply(@NotNull final Actor actor, @NotNull final List<PathEdit> edits) {
        Objects.requireNonNull(actor, "actor");
        final List<PathEdit> given = List.copyOf(edits);
        if (given.isEmpty()) {
            throw ApiException.invalid("A patch has at least one edit");
        }
        if (given.size() > MAX_EDITS) {
            throw ApiException.invalid("A patch has at most " + MAX_EDITS + " edits; this one has " + given.size());
        }
        final Map<UUID, List<PathEdit>> byDocument = new LinkedHashMap<>();
        for (final PathEdit edit : given) {
            byDocument.computeIfAbsent(edit.documentId(), id -> new ArrayList<>()).add(edit);
        }
        final UUID projectId = this.projectOf(byDocument.keySet());
        if (actor.isAgent()) {
            final AgentPresence shown = this.presence.getIfAvailable();
            if (shown != null) {
                for (final UUID documentId : byDocument.keySet()) {
                    shown.working(actor, projectId, documentId);
                }
            }
        }
        for (int attempt = 1; ; attempt++) {
            try {
                return Objects.requireNonNull(this.transactions.execute(status -> ActingAs.call(actor,
                        () -> this.attempt(actor, projectId, given, byDocument))));
            } catch (final Refused refused) {
                return refused.result;
            } catch (final ApiException exception) {
                if (exception.type() != ProblemType.VERSION_CONFLICT || attempt >= ATTEMPTS) {
                    throw exception;
                }
                LOG.debug("A patch of {} documents lost a race with another save, attempt {}", byDocument.size(),
                        attempt);
            } catch (final ObjectOptimisticLockingFailureException exception) {
                if (attempt >= ATTEMPTS) {
                    throw ApiException.conflict(ProblemType.VERSION_CONFLICT, "The documents kept changing while the "
                            + "patch was applied; read them again and send the patch again");
                }
            }
        }
    }

    /**
     * Finds the one project of the patched documents.
     *
     * @param documentIds the documents
     * @return their project
     * @throws ApiException with status 404 if a document does not exist, 422 if they belong to several projects
     */
    @NotNull
    private UUID projectOf(@NotNull final Iterable<UUID> documentIds) {
        UUID project = null;
        for (final UUID documentId : documentIds) {
            final UUID found = this.rows.findById(documentId).map(DocumentEntity::projectId).orElseThrow(() ->
                    ApiException.notFound("The document " + documentId + " does not exist"));
            if (project != null && !project.equals(found)) {
                throw ApiException.invalid("A patch changes documents of one project; this one names documents of "
                        + "several");
            }
            project = found;
        }
        return Objects.requireNonNull(project, "project");
    }

    /**
     * Makes one attempt in the current transaction.
     *
     * @param actor      who changes the documents
     * @param projectId  the documents' project
     * @param edits      the edits in order
     * @param byDocument the edits per document, in the order the documents are first named
     * @return what became of every edit
     */
    @NotNull
    private PatchResult attempt(@NotNull final Actor actor,
                                @NotNull final UUID projectId,
                                @NotNull final List<PathEdit> edits,
                                @NotNull final Map<UUID, List<PathEdit>> byDocument) {
        final Map<UUID, Working> working = new LinkedHashMap<>();
        for (final UUID documentId : byDocument.keySet()) {
            final DocumentContent read = this.documents.read(projectId, documentId, actor.person(), true);
            working.put(documentId, new Working(read, read.content().deepCopy()));
        }
        final IdentityHashMap<PathEdit, LeafOutcome> decided = new IdentityHashMap<>();
        for (final Map.Entry<UUID, List<PathEdit>> entry : byDocument.entrySet()) {
            this.applyAll(Objects.requireNonNull(working.get(entry.getKey())), entry.getValue(), decided);
        }
        final List<LeafOutcome> outcomes = new ArrayList<>(edits.size());
        boolean refused = false;
        for (final PathEdit edit : edits) {
            final LeafOutcome outcome = Objects.requireNonNull(decided.get(edit));
            refused |= outcome.kind() == LeafKind.REFUSED;
            outcomes.add(outcome);
        }
        final Map<UUID, Long> read = new LinkedHashMap<>();
        working.forEach((id, document) -> read.put(id, document.read.document().version()));
        if (refused) {
            return new PatchResult(false, outcomes, read);
        }
        final Map<UUID, Long> versions = new LinkedHashMap<>();
        for (final Map.Entry<UUID, Working> entry : working.entrySet()) {
            final Working document = entry.getValue();
            final DocumentEntity row = document.read.document();
            if (!document.changed) {
                versions.put(entry.getKey(), row.version());
                continue;
            }
            try {
                versions.put(entry.getKey(), this.save(actor, projectId, entry.getKey(), document));
            } catch (final WriteRefused refusal) {
                throw new Refused(new PatchResult(false, this.refusedBy(refusal, entry.getKey(), document, edits,
                        outcomes), read, refusal.getMessage(), refusal.forAgent()));
            }
        }
        return new PatchResult(true, outcomes, versions);
    }

    /**
     * Stores one changed document as the actor.
     *
     * @param actor      who changes the document
     * @param projectId  its project
     * @param documentId the document
     * @param document   its working state
     * @return its version after the save
     * @throws WriteRefused if the actor may not change one of the values
     */
    private long save(@NotNull final Actor actor,
                      @NotNull final UUID projectId,
                      @NotNull final UUID documentId,
                      @NotNull final Working document) {
        final DocumentEntity row = document.read.document();
        if (document.read.headOnly()) {
            final PartedDocument.Saved saved = this.documents.saveParts(projectId, documentId,
                    new PartedDocument.Save(row.dataVersion(), new PartedDocument.HeadChange(
                            document.content.path(DocumentParts.HEAD), row.headRevision()), List.of(), null),
                    ContentChangeKind.EDIT, actor.agent() != null, actor.person());
            return saved.document().version();
        }
        final DocumentContent saved = this.documents.replace(projectId, documentId, document.content,
                row.dataVersion(), row.version(), ContentChangeKind.EDIT, false, null, null, actor.person());
        return saved.document().version();
    }

    /**
     * Turns a save's refusal into the outcomes of the patch's edits.
     *
     * <p>An edit of the refused document is refused when its path and a refused value's path lie one within the other:
     * the edit writes that value, a value inside it, or the object around it. When a refusal names no such value,
     * every edit of the document is refused. Edits of other documents keep their outcomes.
     *
     * @param refusal    the save's refusal
     * @param documentId the refused document
     * @param document   its working state
     * @param edits      the patch's edits, in order
     * @param outcomes   their outcomes, in the same order
     * @return the outcomes with the refused edits
     */
    @NotNull
    private List<LeafOutcome> refusedBy(@NotNull final WriteRefused refusal,
                                        @NotNull final UUID documentId,
                                        @NotNull final Working document,
                                        @NotNull final List<PathEdit> edits,
                                        @NotNull final List<LeafOutcome> outcomes) {
        final List<DocumentPath> paths = new ArrayList<>();
        for (final DocumentChange change : refusal.refused()) {
            if (change instanceof final DocumentChange.Leaf leaf) {
                paths.add(leaf.path());
            }
        }
        boolean named = false;
        for (final PathEdit edit : edits) {
            named |= edit.documentId().equals(documentId) && touches(edit.path(), paths);
        }
        final List<LeafOutcome> result = new ArrayList<>(outcomes.size());
        for (int index = 0; index < edits.size(); index++) {
            final PathEdit edit = edits.get(index);
            if (edit.documentId().equals(documentId) && (!named || touches(edit.path(), paths))) {
                final JsonNode current = JsonPaths.valueAt(document.read.content(), edit.path());
                result.add(new LeafOutcome(documentId, edit.path(), LeafKind.REFUSED, current == null ? null
                        : current.deepCopy(), null));
            } else {
                result.add(outcomes.get(index));
            }
        }
        return List.copyOf(result);
    }

    /**
     * Tells whether a path lies within one of some paths, or one of them within it.
     *
     * @param path  the path
     * @param paths the other paths
     * @return {@code true} if one lies within the other
     */
    private static boolean touches(@NotNull final DocumentPath path, @NotNull final List<DocumentPath> paths) {
        for (final DocumentPath other : paths) {
            if (path.isWithin(other) || other.isWithin(path)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Applies a document's edits to its working copy with the module test kit's applier, so a patch the host stores
     * and the result a module author sees in a test never disagree.
     *
     * <p>An edit of a document stored in parts that does not lie in its head, and an edit that neither reads nor
     * writes a value, are refused before the applier sees them.
     *
     * @param document the document
     * @param edits    its edits, in order
     * @param decided  collects the outcome of each edit
     */
    private void applyAll(@NotNull final Working document,
                          @NotNull final List<PathEdit> edits,
                          @NotNull final IdentityHashMap<PathEdit, LeafOutcome> decided) {
        final DocumentRef ref = DocumentRef.of(document.read.document().id().toString());
        final List<Edit> applied = new ArrayList<>();
        final List<PathEdit> sent = new ArrayList<>();
        for (final PathEdit edit : edits) {
            final DocumentPath path = edit.path();
            final boolean outsideHead = document.read.headOnly() && (path.segments().getFirst().element()
                    || !path.segments().getFirst().name().equals(DocumentParts.HEAD));
            if (outsideHead || (edit.base() == null && edit.value() == null)) {
                final JsonNode current = JsonPaths.valueAt(document.content, path);
                decided.put(edit, new LeafOutcome(edit.documentId(), path, LeafKind.REFUSED, current == null ? null
                        : current.deepCopy(), null, outsideHead ? LeafRefusal.NOT_WRITABLE_HERE
                        : LeafRefusal.MALFORMED));
                continue;
            }
            applied.add(new Edit.PathEdit(ref, path, edit.base(), edit.value()));
            sent.add(edit);
        }
        if (applied.isEmpty()) {
            return;
        }
        final EditApplier.Applied result = APPLIER.apply(Map.of(ref, document.content), applied);
        for (int index = 0; index < sent.size(); index++) {
            final PathEdit edit = sent.get(index);
            final EditApplier.Outcome outcome = result.outcomes().get(index);
            decided.put(edit, switch (outcome.kind()) {
                case APPLIED -> new LeafOutcome(edit.documentId(), edit.path(), LeafKind.APPLIED, null, null);
                case ALREADY -> new LeafOutcome(edit.documentId(), edit.path(), LeafKind.ALREADY, null, null);
                case REFUSED -> this.refused(edit, outcome.current());
            });
        }
        final JsonNode after = Objects.requireNonNull(result.documents().get(ref));
        document.changed = !after.equals(document.content);
        document.content = after;
    }

    /**
     * Builds the outcome of a refused edit, naming who changed the value last.
     *
     * @param edit    the edit
     * @param current what the value holds now, or {@code null}
     * @return the outcome
     */
    @NotNull
    private LeafOutcome refused(@NotNull final PathEdit edit, @Nullable final JsonNode current) {
        return new LeafOutcome(edit.documentId(), edit.path(), LeafKind.REFUSED, current == null ? null
                : current.deepCopy(), this.writers.newestNear(edit.documentId(), edit.path()));
    }

    /**
     * Ends an attempt whose save was refused, so its transaction rolls back and the patch answers the result.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Refused extends RuntimeException {

        /**
         * The serial form's version.
         */
        @Serial
        private static final long serialVersionUID = 1L;

        /**
         * What the patch answers.
         */
        @NotNull
        private final transient PatchResult result;

        /**
         * Creates the signal.
         *
         * @param result what the patch answers
         */
        Refused(@NotNull final PatchResult result) {
            super(Objects.requireNonNull(result.refusal(), "refusal"), null, false, false);
            this.result = result;
        }
    }

    /**
     * A document read for a patch and its working copy.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Working {

        /**
         * The document as read.
         */
        @NotNull
        private final DocumentContent read;

        /**
         * The working copy the edits change.
         */
        @NotNull
        private JsonNode content;

        /**
         * Whether an edit changed the working copy.
         */
        private boolean changed;

        /**
         * Creates the working state.
         *
         * @param read    the document as read
         * @param content the working copy
         */
        Working(@NotNull final DocumentContent read, @NotNull final JsonNode content) {
            this.read = read;
            this.content = content;
        }

        /**
         * Returns a description for logs.
         *
         * @return the document id and whether it changed
         */
        @NotNull
        @Override
        public String toString() {
            return this.read.document().id() + (this.changed ? " (changed)" : "");
        }
    }
}
