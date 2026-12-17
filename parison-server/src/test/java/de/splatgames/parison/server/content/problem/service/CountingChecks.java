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

package de.splatgames.parison.server.content.problem.service;

import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.server.content.document.persistence.DocumentRepository;
import de.splatgames.parison.server.content.document.service.DocumentMigrator;
import de.splatgames.parison.server.content.document.service.parts.PartedStorage;
import de.splatgames.parison.server.content.problem.persistence.ProblemStore;
import de.splatgames.parison.server.platform.modules.loading.ModuleRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * A second runner of the problem checks beside the server's own, on the same database, that counts what its passes
 * read: each document read and each listing of a project's documents. Being a fresh runner, it also stands for the
 * server after a restart. It is not told of stored documents; its passes run only when a test calls {@link #pass}.
 * A test may hide documents from its reads, as if they were in the trash while the pass reads, and change how its
 * listing shows a document, as if the document changed after the pass listed it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CountingChecks implements AutoCloseable {

    /**
     * How many documents were read.
     */
    @NotNull
    private final AtomicInteger reads = new AtomicInteger();

    /**
     * How many times the documents of a project were listed.
     */
    @NotNull
    private final AtomicInteger listings = new AtomicInteger();

    /**
     * The documents its reads do not find.
     */
    @NotNull
    private final Set<UUID> hidden = ConcurrentHashMap.newKeySet();

    /**
     * The hidden documents that count as in the trash: the store no longer holds them at their version.
     */
    private final Set<UUID> trashed = ConcurrentHashMap.newKeySet();

    /**
     * How its listing shows some documents, by id.
     */
    @NotNull
    private final Map<UUID, ProblemStore.Listed> shown = new ConcurrentHashMap<>();

    /**
     * How long its reads of some documents take, by id; each such read moves its clock on by that much.
     */
    @NotNull
    private final Map<UUID, Duration> slow = new ConcurrentHashMap<>();

    /**
     * The runner's clock: the system's, moved on by the slow reads so far.
     */
    @NotNull
    private final MovedClock clock = new MovedClock();

    /**
     * Runs the statements of {@link #stale}.
     */
    @NotNull
    private final NamedParameterJdbcTemplate jdbc;

    /**
     * The runner.
     */
    @NotNull
    private final ProblemChecks checks;

    /**
     * Creates the runner from the beans of a running server.
     *
     * @param context the server's application context
     */
    public CountingChecks(@NotNull final ApplicationContext context) {
        final ModuleRegistry registry = context.getBean(ModuleRegistry.class);
        final PlatformTransactionManager transactions = context.getBean(PlatformTransactionManager.class);
        this.jdbc = context.getBean(NamedParameterJdbcTemplate.class);
        this.checks = new ProblemChecks(new CountingStore(this.jdbc, this.listings, this.shown, this.trashed),
                new CountingContent(context, registry, transactions, this.reads, this.hidden, this.slow, this.clock),
                context.getBean(CheckFiles.class), registry, transactions, this.clock);
    }

    /**
     * Runs every stale check of a project now, on the calling thread.
     *
     * @param projectId the project
     */
    public void pass(@NotNull final UUID projectId) {
        this.checks.pass(projectId);
    }

    /**
     * Tells which checks a project has and whether any of them is stale, as this runner sees it.
     *
     * @param projectId the project
     * @return the status
     */
    @NotNull
    public ProblemChecks.Status status(@NotNull final UUID projectId) {
        return this.checks.status(projectId);
    }

    /**
     * Returns how many documents were read since the last {@link #reset}.
     *
     * @return the count
     */
    public int reads() {
        return this.reads.get();
    }

    /**
     * Returns how many times the documents of a project were listed since the last {@link #reset}.
     *
     * @return the count
     */
    public int listings() {
        return this.listings.get();
    }

    /**
     * Counts the documents its last pass still held read when it ended.
     *
     * @return the count
     */
    public int held() {
        return this.checks.heldAfterLastPass();
    }

    /**
     * Makes its reads find a document or not, as if it went into the trash and came back with the same version: while
     * hidden, the store no longer holds it either.
     *
     * @param documentId the document
     * @param hide       whether its reads miss the document
     */
    public void hide(@NotNull final UUID documentId, final boolean hide) {
        this.garble(documentId, hide);
        if (hide) {
            this.trashed.add(documentId);
        } else {
            this.trashed.remove(documentId);
        }
    }

    /**
     * Makes its reads find a document or not while the store still holds it, as if its content could not be decoded.
     *
     * @param documentId the document
     * @param garble     whether its reads miss the document
     */
    public void garble(@NotNull final UUID documentId, final boolean garble) {
        if (garble) {
            this.hidden.add(documentId);
        } else {
            this.hidden.remove(documentId);
        }
    }

    /**
     * Makes its listing show a document with another name and version than stored, as if the document changed after
     * the listing.
     *
     * @param documentId the document
     * @param name       the name to show
     * @param version    the version to show
     */
    public void show(@NotNull final UUID documentId, @NotNull final String name, final long version) {
        this.shown.put(documentId, new ProblemStore.Listed(documentId, "", "", name, null, version));
    }

    /**
     * Makes its reads of a document take a time, as its clock tells, or no time again.
     *
     * @param documentId the document
     * @param takes      how long each read takes; {@code null} or zero for no time
     */
    public void slow(@NotNull final UUID documentId, @Nullable final Duration takes) {
        if (takes == null || takes.isZero()) {
            this.slow.remove(documentId);
        } else {
            this.slow.put(documentId, takes);
        }
    }

    /**
     * Makes the stored runs of a source in a project stale, as if what they checked changed since; with
     * {@code forget}, also as stored before the types a run read were kept.
     *
     * @param projectId the project
     * @param source    the source of the runs
     * @param forget    whether to forget the types the runs read
     */
    public void stale(@NotNull final UUID projectId, @NotNull final String source, final boolean forget) {
        this.jdbc.update("update problem_run set stamp = 'stale'" + (forget ? ", read_types = null" : "")
                + " where project_id = :project and source = :source", new MapSqlParameterSource("project",
                projectId).addValue("source", source));
    }

    /**
     * Sets both counts back to zero.
     */
    public void reset() {
        this.reads.set(0);
        this.listings.set(0);
    }

    /**
     * Stops the runner's thread.
     */
    @Override
    public void close() {
        this.checks.close();
    }

    /**
     * The stored problems and runs, counting each listing of a project's documents.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CountingStore extends ProblemStore {

        /**
         * Counts the listings.
         */
        @NotNull
        private final AtomicInteger listings;

        /**
         * How the listing shows some documents, by id: their names and versions.
         */
        @NotNull
        private final Map<UUID, ProblemStore.Listed> shown;

        /**
         * The documents in the trash, which it no longer holds.
         */
        private final Set<UUID> trashed;

        /**
         * Creates the store.
         *
         * @param jdbc     runs the statements
         * @param listings counts the listings
         * @param shown    how the listing shows some documents
         * @param trashed  the documents it no longer holds
         */
        CountingStore(@NotNull final NamedParameterJdbcTemplate jdbc, @NotNull final AtomicInteger listings,
                      @NotNull final Map<UUID, ProblemStore.Listed> shown, @NotNull final Set<UUID> trashed) {
            super(jdbc);
            this.listings = listings;
            this.shown = shown;
            this.trashed = trashed;
        }

        /**
         * Tells whether it holds a document at a version; a document in the trash is not held.
         *
         * @param projectId  the project
         * @param documentId the document
         * @param version    the version
         * @return whether the document is held at that version
         */
        @Override
        public boolean holds(@NotNull final UUID projectId, @NotNull final UUID documentId, final long version) {
            return !this.trashed.contains(documentId) && super.holds(projectId, documentId, version);
        }

        /**
         * Lists the documents of a project and counts it.
         *
         * @param projectId the project
         * @return the documents ordered by id
         */
        @NotNull
        @Override
        public List<Listed> documents(@NotNull final UUID projectId) {
            this.listings.incrementAndGet();
            return super.documents(projectId).stream().map(listed -> {
                final Listed shows = this.shown.get(listed.id());
                return shows == null ? listed : new Listed(listed.id(), listed.moduleId(), listed.typeName(),
                        shows.name(), listed.folderId(), shows.version());
            }).toList();
        }
    }

    /**
     * Reads documents as the project, counting each read.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CountingContent extends ProjectContent {

        /**
         * Counts the reads.
         */
        @NotNull
        private final AtomicInteger reads;

        /**
         * The documents its reads do not find.
         */
        @NotNull
        private final Set<UUID> hidden;

        /**
         * How long its reads of some documents take, by id.
         */
        @NotNull
        private final Map<UUID, Duration> slow;

        /**
         * The clock a slow read moves on.
         */
        @NotNull
        private final MovedClock clock;

        /**
         * Creates the reader.
         *
         * @param context      the server's application context
         * @param registry     the installed modules
         * @param transactions the transaction manager
         * @param reads        counts the reads
         * @param hidden       the documents its reads do not find
         * @param slow         how long its reads of some documents take
         * @param clock        the clock a slow read moves on
         */
        CountingContent(@NotNull final ApplicationContext context, @NotNull final ModuleRegistry registry,
                        @NotNull final PlatformTransactionManager transactions, @NotNull final AtomicInteger reads,
                        @NotNull final Set<UUID> hidden, @NotNull final Map<UUID, Duration> slow,
                        @NotNull final MovedClock clock) {
            super(context.getBean(DocumentRepository.class), context.getBean(DocumentMigrator.class),
                    context.getBean(PartedStorage.class), registry, transactions);
            this.reads = reads;
            this.hidden = hidden;
            this.slow = slow;
            this.clock = clock;
        }

        /**
         * Reads a document's content and counts it, moving the clock on for a slow one; a hidden document is not
         * found.
         *
         * @param <T>        the Java type of the content
         * @param projectId  the project
         * @param documentId the document
         * @param type       the document's type
         * @return the content and the version it was read at, or empty if the document is not there or cannot be read
         */
        @NotNull
        @Override
        public <T> Optional<Read<T>> read(@NotNull final UUID projectId, @NotNull final UUID documentId,
                                          @NotNull final DocumentType<T> type) {
            this.reads.incrementAndGet();
            this.clock.move(this.slow.getOrDefault(documentId, Duration.ZERO));
            return this.hidden.contains(documentId) ? Optional.empty() : super.read(projectId, documentId, type);
        }
    }

    /**
     * The system's clock moved on by a growing amount.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class MovedClock extends Clock {

        /**
         * How far it is moved on.
         */
        @NotNull
        private final AtomicReference<Duration> moved = new AtomicReference<>(Duration.ZERO);

        /**
         * Creates the clock, not moved on.
         */
        MovedClock() {
        }

        /**
         * Moves it on.
         *
         * @param by how far
         */
        void move(@NotNull final Duration by) {
            this.moved.accumulateAndGet(by, Duration::plus);
        }

        /**
         * Returns the zone, UTC.
         *
         * @return the zone
         */
        @NotNull
        @Override
        public ZoneId getZone() {
            return ZoneId.of("UTC");
        }

        /**
         * Refuses another zone; the runner needs none.
         *
         * @param zone the zone
         * @return never
         * @throws UnsupportedOperationException always
         */
        @NotNull
        @Override
        public Clock withZone(@NotNull final ZoneId zone) {
            throw new UnsupportedOperationException("The moved clock keeps UTC");
        }

        /**
         * Returns the system's time moved on.
         *
         * @return the instant
         */
        @NotNull
        @Override
        public Instant instant() {
            return Instant.now().plus(this.moved.get());
        }
    }
}
