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

package de.splatgames.parison.server.content.reference.service;

import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.parts.PartKey;
import de.splatgames.parison.module.api.parts.PartKind;
import de.splatgames.parison.server.common.json.JsonText;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.persistence.PartRow;
import de.splatgames.parison.server.content.document.service.DocumentMigrator;
import de.splatgames.parison.server.content.document.service.parts.PartedStorage;
import de.splatgames.parison.server.content.reference.persistence.ReferenceStore;
import de.splatgames.parison.server.content.reference.persistence.TrashedReferences;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

/**
 * Indexes the references of every document the index does not describe as its installed module would, when the
 * server starts, in the background.
 *
 * <p>Such documents were stored before the index existed, by a server that did not index them, or by another version
 * of their module, whose codecs may mark other values. Before the server takes requests the job finds them, with one
 * read of the documents' ids and marks, and notes their projects as {@linkplain #pending(UUID) pending}; then a
 * background thread indexes them one by one, project after project, each in a transaction of its own that holds the
 * document's row lock, from its stored content brought forward to the current data version in memory (nothing is
 * written back), and marks it. A document stored in parts is read {@value #PAGE} parts at a time. A project stops being
 * pending once all its documents are done.
 *
 * <p>The trash keeps a copy of each deleted document's rows, which count as uses while the document can be restored.
 * The job indexes those copies the same way, from the content the trash keeps, under the lock of their deletion, so a
 * document deleted before its module found what it finds now still keeps its targets.
 *
 * <h2>Requests meanwhile</h2>
 * Saves index what they write as always. Deletions of files in a pending project are answered with 503 until the job
 * has reached it, since its index may still miss a use; reads of "used in" answer from the index as it is.
 *
 * <p>Running the job again changes nothing. A document that fails (its module's fixes fail, or its module is not
 * installed) keeps its rows and is tried again at the next start, and so is one whose reference finder fails. The
 * component is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ReferenceIndex
 */
@Component
public class ReferenceRebuild implements SmartInitializingSingleton, DisposableBean {

    /**
     * How many parts are read at a time.
     */
    static final int PAGE = 256;

    /**
     * How long closing waits for the background thread to stop after the document it is on.
     */
    static final Duration STOP_WAIT = Duration.ofSeconds(30);

    /**
     * Logs what was indexed and what failed.
     */
    private static final Logger LOG = LoggerFactory.getLogger(ReferenceRebuild.class);

    /**
     * Lists the documents with their marks.
     */
    @NotNull
    private final ReferenceStore store;

    /**
     * Lists and rewrites the copies of documents in the trash.
     */
    @NotNull
    private final TrashedReferences trashed;

    /**
     * Writes the rows.
     */
    @NotNull
    private final ReferenceIndex index;

    /**
     * Migrates content of an older data version.
     */
    @NotNull
    private final DocumentMigrator migrator;

    /**
     * Reads the parts of documents stored in parts.
     */
    @NotNull
    private final PartedStorage parted;

    /**
     * Loads and locks documents.
     */
    @NotNull
    private final EntityManager entities;

    /**
     * Runs each document in a transaction of its own.
     */
    @NotNull
    private final TransactionTemplate transactions;

    /**
     * The projects whose documents the start-up job has not finished yet.
     */
    @NotNull
    private final Set<UUID> pending = ConcurrentHashMap.newKeySet();

    /**
     * The background thread of the start-up job, or {@code null} before it starts or when there was nothing to do.
     */
    @Nullable
    private volatile Thread worker;

    /**
     * Set when the server closes, so the background thread stops after its current document.
     */
    private volatile boolean stopping;

    /**
     * Creates the job.
     *
     * @param store        lists the documents with their marks
     * @param trashed      lists and rewrites the copies of documents in the trash
     * @param index        writes the rows
     * @param migrator     migrates content of an older data version
     * @param parted       reads the parts of documents stored in parts
     * @param entities     loads and locks documents
     * @param transactions the transaction manager
     * @throws NullPointerException if an argument is {@code null}
     */
    public ReferenceRebuild(@NotNull final ReferenceStore store,
                            @NotNull final TrashedReferences trashed,
                            @NotNull final ReferenceIndex index,
                            @NotNull final DocumentMigrator migrator,
                            @NotNull final PartedStorage parted,
                            @NotNull final EntityManager entities,
                            @NotNull final PlatformTransactionManager transactions) {
        this.store = Objects.requireNonNull(store, "store");
        this.trashed = Objects.requireNonNull(trashed, "trashed");
        this.index = Objects.requireNonNull(index, "index");
        this.migrator = Objects.requireNonNull(migrator, "migrator");
        this.parted = Objects.requireNonNull(parted, "parted");
        this.entities = Objects.requireNonNull(entities, "entities");
        this.transactions = new TransactionTemplate(Objects.requireNonNull(transactions, "transactions"));
    }

    /**
     * Finds the documents to index before the server takes requests, notes their projects as pending, and starts the
     * background thread that indexes them.
     */
    @Override
    public void afterSingletonsInstantiated() {
        final List<Work> plan = this.plan();
        if (plan.isEmpty()) {
            return;
        }
        plan.forEach(work -> this.pending.add(work.projectId()));
        final Thread thread = Thread.ofPlatform().daemon().name("parison-reference-rebuild").unstarted(() -> {
            final int indexed = this.run(plan);
            LOG.info("Indexed the references of {} documents", indexed);
        });
        this.worker = thread;
        thread.start();
    }

    /**
     * Stops the background thread after the document it is on.
     *
     * @throws InterruptedException if waiting for the thread is interrupted
     */
    @Override
    public void destroy() throws InterruptedException {
        this.stopping = true;
        final Thread thread = this.worker;
        if (thread != null) {
            thread.join(STOP_WAIT);
        }
    }

    /**
     * Tells whether the start-up job has not finished a project yet.
     *
     * @param projectId the project
     * @return {@code true} while some of its documents may still miss their references in the index
     */
    public boolean pending(@NotNull final UUID projectId) {
        return this.pending.contains(projectId);
    }

    /**
     * Waits until the start-up job is done.
     *
     * @param timeout how long to wait at most
     * @return {@code true} if it is done, {@code false} if it still runs after {@code timeout}
     * @throws InterruptedException if the wait is interrupted
     */
    public boolean awaitIdle(@NotNull final Duration timeout) throws InterruptedException {
        final Thread thread = this.worker;
        return thread == null || thread.join(timeout);
    }

    /**
     * Indexes every document, in the project or in the trash, whose mark differs from what its installed module gives
     * now, on the calling thread.
     *
     * @return how many documents were indexed
     */
    public synchronized int rebuild() {
        return this.run(this.plan());
    }

    /**
     * Finds the documents, in the project or in the trash, whose mark differs from what their installed module gives
     * now.
     *
     * @return the work, ordered by project
     */
    @NotNull
    private List<Work> plan() {
        final Map<UUID, List<Work>> byProject = new LinkedHashMap<>();
        for (final ReferenceStore.Indexed document : this.store.indexed()) {
            final DocumentDefinition<?> definition = this.index.definition(document.moduleId(), document.typeName())
                    .orElse(null);
            if (definition != null && !this.index.markOf(definition).equals(document.mark())) {
                byProject.computeIfAbsent(document.projectId(), key -> new ArrayList<>())
                        .add(new Work(document.projectId(), document.documentId(), definition, null));
            }
        }
        for (final TrashedReferences.Kept document : this.trashed.indexed()) {
            final DocumentDefinition<?> definition = this.index.definition(document.moduleId(), document.typeName())
                    .orElse(null);
            if (definition != null && !this.index.markOf(definition).equals(document.mark())) {
                byProject.computeIfAbsent(document.projectId(), key -> new ArrayList<>())
                        .add(new Work(document.projectId(), document.documentId(), definition, document));
            }
        }
        final List<Work> plan = new ArrayList<>();
        byProject.values().forEach(plan::addAll);
        return plan;
    }

    /**
     * Indexes the documents of a plan, each in a transaction of its own, and clears each project's pending note once
     * its documents are done.
     *
     * @param plan the work, ordered by project
     * @return how many documents were indexed
     */
    private int run(@NotNull final List<Work> plan) {
        int indexed = 0;
        for (int at = 0; at < plan.size() && !this.stopping; at++) {
            final Work work = plan.get(at);
            try {
                if (Boolean.TRUE.equals(this.transactions.execute(status -> work.kept() == null
                        ? this.indexOne(work.documentId(), work.definition())
                        : this.indexKept(work.kept(), work.definition())))) {
                    indexed++;
                }
            } catch (final RuntimeException exception) {
                LOG.warn("The references of document {} cannot be indexed; it is tried again at the next start",
                        work.documentId(), exception);
            }
            if (at + 1 == plan.size() || !plan.get(at + 1).projectId().equals(work.projectId())) {
                this.pending.remove(work.projectId());
            }
        }
        return indexed;
    }

    /**
     * Indexes one document under its row lock.
     *
     * @param documentId the document
     * @param definition its type's definition
     * @return {@code true} if it was indexed, {@code false} if it is gone or newer than its module
     */
    private boolean indexOne(@NotNull final UUID documentId, @NotNull final DocumentDefinition<?> definition) {
        final DocumentEntity document = this.entities.find(DocumentEntity.class, documentId,
                LockModeType.PESSIMISTIC_WRITE);
        if (document == null) {
            return false;
        }
        final int current = definition.currentVersion().getVersion();
        if (document.dataVersion() > current) {
            return false;
        }
        final JsonNode stored = JsonText.read(document.content());
        if (!definition.storedInParts()) {
            final JsonNode content = document.dataVersion() < current
                    ? this.migrator.migrate(definition, stored, document.dataVersion()) : stored;
            this.index.indexWhole(document, definition, content);
            return true;
        }
        final JsonNode head = document.dataVersion() < current
                ? this.migrator.migrateHead(definition, stored, document.dataVersion()) : stored;
        final ContributedReferences contributed = this.index.contributed(definition);
        final Map<String, List<ReferenceStore.Row>> known = this.index.known(document);
        // Nothing is written page by page: each write locks the files it points at, and only one write of them all
        // locks them in the order a save does.
        final List<ReferenceStore.Row> rows = new ArrayList<>(this.index.read(document, definition, head, Map.of(),
                contributed, known));
        String after = "";
        while (true) {
            final List<PartRow> page = this.parted.page(document.id(), after, PAGE);
            if (page.isEmpty()) {
                break;
            }
            final Map<String, JsonNode> parts = new LinkedHashMap<>();
            for (final PartRow row : this.parted.read(document, definition, page.stream().map(PartRow::key)
                    .toList(), false)) {
                parts.put(row.key(), PartedStorage.parse(Objects.requireNonNull(row.content())));
            }
            rows.addAll(this.index.read(document, definition, null, parts, contributed, known));
            after = page.getLast().key();
            if (page.size() < PAGE) {
                break;
            }
        }
        this.index.rewrite(document, definition, rows, contributed, known);
        return true;
    }

    /**
     * Indexes the copy of one document in the trash, under the lock of its deletion, which an undo of the deletion
     * takes as well.
     *
     * @param kept       the document
     * @param definition its type's definition
     * @return {@code true} if it was indexed, {@code false} if its deletion is gone or it is newer than its module
     */
    private boolean indexKept(@NotNull final TrashedReferences.Kept kept,
                              @NotNull final DocumentDefinition<?> definition) {
        final TrashedReferences.Stored stored = this.trashed.lock(kept.deletionId(), kept.documentId()).orElse(null);
        final int current = definition.currentVersion().getVersion();
        if (stored == null || stored.dataVersion() > current) {
            return false;
        }
        final JsonNode read = JsonText.read(stored.content());
        final boolean older = stored.dataVersion() < current;
        final ContributedReferences contributed = this.index.contributed(definition);
        final Map<String, JsonNode> parts = new LinkedHashMap<>();
        final JsonNode content;
        if (!definition.storedInParts()) {
            content = older ? this.migrator.migrate(definition, read, stored.dataVersion()) : read;
        } else {
            content = older ? this.migrator.migrateHead(definition, read, stored.dataVersion()) : read;
            String after = "";
            while (true) {
                final List<TrashedReferences.Stored> page = this.trashed.parts(kept.deletionId(), kept.documentId(),
                        after, PAGE);
                for (final TrashedReferences.Stored part : page) {
                    if (part.dataVersion() > current) {
                        return false;
                    }
                    parts.put(part.partKey(), this.partNow(definition, part, current));
                }
                if (page.size() < PAGE) {
                    break;
                }
                after = page.getLast().partKey();
            }
        }
        this.trashed.replace(kept, this.index.readKept(kept.documentId(), definition, content, parts, contributed,
                this.trashed.ofContent(kept.deletionId(), kept.documentId())), this.index.markAfter(definition,
                contributed));
        return true;
    }

    /**
     * Brings one kept part to the current data version in memory; a part of a kind its module does not declare stays
     * as it is, and the index passes it over.
     *
     * @param definition the type's definition, stored in parts
     * @param part       the part as stored
     * @param current    the type's current data version
     * @return the part's content
     */
    @NotNull
    private JsonNode partNow(@NotNull final DocumentDefinition<?> definition,
                             @NotNull final TrashedReferences.Stored part,
                             final int current) {
        final JsonNode read = JsonText.read(part.content());
        final PartKind<?> kind = PartKey.isValid(part.partKey())
                ? definition.requireParts().kind(PartKey.of(part.partKey()).kind()).orElse(null) : null;
        return kind == null || part.dataVersion() == current ? read
                : this.migrator.migratePart(definition, kind, read, part.dataVersion());
    }

    /**
     * One document to index.
     *
     * @param projectId  its project
     * @param documentId the document
     * @param definition its type's definition
     * @param kept       the copy the trash keeps, or {@code null} for a document of the project
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Work(@NotNull UUID projectId,
                        @NotNull UUID documentId,
                        @NotNull DocumentDefinition<?> definition,
                        @Nullable TrashedReferences.Kept kept) {
    }
}
