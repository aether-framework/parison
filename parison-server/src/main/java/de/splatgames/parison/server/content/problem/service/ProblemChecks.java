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

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.check.CheckContext;
import de.splatgames.parison.module.api.check.DocumentCheck;
import de.splatgames.parison.module.api.check.Fix;
import de.splatgames.parison.module.api.check.Problem;
import de.splatgames.parison.module.api.check.ProjectCheckDefinition;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.data.RecordCodecs;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.format.ProjectPaths;
import de.splatgames.parison.module.api.service.ServiceCaller;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.server.common.change.DocumentStored;
import de.splatgames.parison.server.common.concurrent.GracefulStop;
import de.splatgames.parison.server.common.json.JsonText;
import de.splatgames.parison.server.content.asset.persistence.AssetStore;
import de.splatgames.parison.server.content.problem.persistence.ProblemStore;
import de.splatgames.parison.server.content.problem.persistence.ProblemStore.Found;
import de.splatgames.parison.server.content.problem.persistence.ProblemStore.Listed;
import de.splatgames.parison.server.content.problem.persistence.ProblemStore.Run;
import de.splatgames.parison.server.content.problem.persistence.ProblemStore.RunKey;
import de.splatgames.parison.server.platform.modules.loading.InstalledModule;
import de.splatgames.parison.server.platform.modules.loading.ModuleRegistry;
import de.splatgames.parison.server.platform.modules.loading.ProjectServices;
import jakarta.annotation.PreDestroy;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.TimeUnit;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Runs the checks modules declare and stores what they find.
 *
 * <p>Checks run away from the request: a stored document marks its project, and a short while after the last mark the
 * project's checks run on one background thread, so a burst of saves costs one pass. A pass compares what each check
 * last checked - the version of its document, or the versions of the documents a project check watches - with what is
 * stored now, and runs only the checks whose input changed; a restored document, a module turned on and a document
 * deleted are caught the same way. A reader that finds such a difference asks for a pass and marks the answer as
 * still checking.
 *
 * <p>The checks never stand in the way of a person: a result that concerns a document someone else has locked, above
 * all to delete it, is dropped, and the project is marked for another pass.
 *
 * <p>Each run has a budget: once it is spent, the run's context refuses further reads and reports, the run counts as
 * failed and the problems of its previous run stay. A check that throws fails its run in the same way, and its module
 * is not trusted for that run alone; nothing a check does reaches the person who stored the document.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class ProblemChecks {

    /**
     * Begins the planned stamp of a document check whose last run kept no read types, as one stored before they were
     * kept; a run always stores a stamp that begins with a digit or {@link #INCOMPLETE}, so such a check runs once
     * more and keeps them.
     */
    @NotNull
    private static final String UNKNOWN = "?";

    /**
     * Begins the stamp a run stores when one of its reads of a type failed, such as one that ran out of time; no plan
     * makes such a stamp, so the run is stale until a run reads everything it asks for.
     */
    @NotNull
    private static final String INCOMPLETE = "!";

    /**
     * How long after the last stored document of a project its checks run.
     */
    @NotNull
    private static final Duration SETTLE = Duration.ofMillis(300);

    /**
     * How long one run may take before its context refuses further work.
     */
    @NotNull
    private static final Duration BUDGET = Duration.ofSeconds(5);

    /**
     * The most problems one run keeps; further reports are dropped.
     */
    private static final int MOST_PROBLEMS = 500;

    /**
     * The prefix of the source of a document type's checks.
     */
    private static final String DOCUMENT_SOURCE = "document:";

    /**
     * The prefix of the source of a project check.
     */
    private static final String PROJECT_SOURCE = "project:";

    /**
     * Where failed runs are reported.
     */
    @NotNull
    private static final Logger LOG = LoggerFactory.getLogger(ProblemChecks.class);

    /**
     * The stored problems and runs.
     */
    @NotNull
    private final ProblemStore store;

    /**
     * Reads documents as the project.
     */
    @NotNull
    private final ProjectContent content;

    /**
     * Finds and reads the files every member of a project may see.
     */
    @NotNull
    private final CheckFiles files;

    /**
     * The installed modules.
     */
    @NotNull
    private final ModuleRegistry registry;

    /**
     * Writes each run's result in a transaction of its own.
     */
    @NotNull
    private final TransactionTemplate transactions;

    /**
     * Tells the time of runs.
     */
    @NotNull
    private final Clock clock;

    /**
     * The thread the passes run on.
     */
    @NotNull
    private final ScheduledThreadPoolExecutor worker;

    /**
     * The projects marked for a pass, with the time each was last marked; guarded by {@code this}.
     */
    @NotNull
    private final Map<UUID, Instant> marked = new LinkedHashMap<>();

    /**
     * Whether a pass is running or about to run; guarded by {@code this}.
     */
    private boolean busy;

    /**
     * The next pass, once scheduled; kept so the scheduling is not discarded. Guarded by {@code this}.
     */
    @Nullable
    private ScheduledFuture<?> next;

    /**
     * How many documents the last pass still held read when it ended.
     */
    private volatile int held;

    /**
     * Creates the runner.
     *
     * @param store        the stored problems and runs
     * @param content      reads documents as the project
     * @param files        finds and reads the files every member of a project may see
     * @param registry     the installed modules
     * @param transactions the transaction manager
     * @throws NullPointerException if an argument is {@code null}
     */
    @Autowired
    public ProblemChecks(@NotNull final ProblemStore store,
                         @NotNull final ProjectContent content,
                         @NotNull final CheckFiles files,
                         @NotNull final ModuleRegistry registry,
                         @NotNull final PlatformTransactionManager transactions) {
        this(store, content, files, registry, transactions, Clock.systemUTC());
    }

    /**
     * Creates the runner with a clock of its own, for tests that move time on.
     *
     * @param store        the stored problems and runs
     * @param content      reads documents as the project
     * @param files        finds and reads the files every member of a project may see
     * @param registry     the installed modules
     * @param transactions the transaction manager
     * @param clock        tells the time of runs, reads and budgets
     * @throws NullPointerException if an argument is {@code null}
     */
    ProblemChecks(@NotNull final ProblemStore store,
                  @NotNull final ProjectContent content,
                  @NotNull final CheckFiles files,
                  @NotNull final ModuleRegistry registry,
                  @NotNull final PlatformTransactionManager transactions,
                  @NotNull final Clock clock) {
        this.store = Objects.requireNonNull(store, "store");
        this.content = Objects.requireNonNull(content, "content");
        this.files = Objects.requireNonNull(files, "files");
        this.registry = Objects.requireNonNull(registry, "registry");
        this.transactions = new TransactionTemplate(Objects.requireNonNull(transactions, "transactions"));
        this.clock = Objects.requireNonNull(clock, "clock");
        this.worker = new ScheduledThreadPoolExecutor(1, Thread.ofPlatform().daemon().name("problem-checks")
                .factory());
    }

    /**
     * Marks the project of a stored document for a pass.
     *
     * @param stored the stored document
     */
    @EventListener
    public void stored(@NotNull final DocumentStored stored) {
        this.request(stored.projectId());
    }

    /**
     * Marks a project for a pass; the pass runs once the project has been quiet for a short while.
     *
     * @param projectId the project
     */
    public void request(@NotNull final UUID projectId) {
        Objects.requireNonNull(projectId, "projectId");
        synchronized (this) {
            this.marked.put(projectId, this.clock.instant());
            if (!this.busy) {
                this.busy = true;
                this.next = this.worker.schedule(this::drain, SETTLE.toMillis(), TimeUnit.MILLISECONDS);
            }
        }
    }

    /**
     * Waits until no project is marked and no pass runs.
     *
     * @param timeout how long to wait at most
     * @return {@code true} if the runner became idle in time
     * @throws InterruptedException if the waiting thread is interrupted
     */
    public boolean awaitIdle(@NotNull final Duration timeout) throws InterruptedException {
        final long end = System.nanoTime() + timeout.toNanos();
        synchronized (this) {
            while (this.busy) {
                final long left = end - System.nanoTime();
                if (left <= 0) {
                    return false;
                }
                TimeUnit.NANOSECONDS.timedWait(this, left);
            }
            return true;
        }
    }

    /**
     * Stops the background thread.
     */
    @PreDestroy
    public void close() {
        synchronized (this) {
            if (this.next != null) {
                this.next.cancel(false);
            }
        }
        GracefulStop.stop(this.worker, "problem check");
    }

    /**
     * Runs the passes of the marked projects that have been quiet long enough, and schedules itself again while any
     * project is marked.
     */
    private void drain() {
        while (true) {
            final UUID next;
            synchronized (this) {
                if (this.marked.isEmpty()) {
                    this.busy = false;
                    this.notifyAll();
                    return;
                }
                final Instant settled = this.clock.instant().minus(SETTLE);
                final Optional<Map.Entry<UUID, Instant>> ready = this.marked.entrySet().stream()
                        .filter(entry -> !entry.getValue().isAfter(settled)).findFirst();
                if (ready.isEmpty()) {
                    this.next = this.worker.schedule(this::drain, SETTLE.toMillis(), TimeUnit.MILLISECONDS);
                    return;
                }
                next = ready.get().getKey();
                this.marked.remove(next);
            }
            try {
                this.pass(next);
            } catch (final RuntimeException failure) {
                LOG.warn("The checks of project {} could not run", next, failure);
            }
        }
    }

    /**
     * Tells which checks a project has now and whether any of them is behind what is stored.
     *
     * @param projectId the project
     * @return the sources of the project's checks and whether one of their runs is missing or stale
     */
    @NotNull
    public Status status(@NotNull final UUID projectId) {
        final Map<RunKey, Run> runs = this.store.runs(projectId);
        final Set<String> sources = new HashSet<>();
        boolean stale = false;
        for (final Planned planned : this.plan(projectId, runs).runs()) {
            sources.add(planned.key().source());
            final Run run = runs.get(planned.key());
            stale |= run == null || !run.stamp().equals(planned.stamp());
        }
        return new Status(sources, stale);
    }

    /**
     * Returns the module whose check a source names.
     *
     * @param source the source
     * @return the module id text
     */
    @NotNull
    public static String moduleOf(@NotNull final String source) {
        final String rest = source.startsWith(DOCUMENT_SOURCE) ? source.substring(DOCUMENT_SOURCE.length())
                : source.startsWith(PROJECT_SOURCE) ? source.substring(PROJECT_SOURCE.length()) : source;
        final int end = rest.indexOf(source.startsWith(DOCUMENT_SOURCE) ? '/' : '#');
        return end < 0 ? rest : rest.substring(0, end);
    }

    /**
     * Runs every stale check of a project now, on the calling thread. Marks the project again if a result could not be
     * stored because someone else has one of its documents locked.
     *
     * @param projectId the project
     */
    void pass(@NotNull final UUID projectId) {
        final Map<RunKey, Run> runs = this.store.runs(projectId);
        final Plan plan = this.plan(projectId, runs);
        final Set<String> sources = new HashSet<>();
        plan.runs().forEach(planned -> sources.add(planned.key().source()));
        boolean complete = Boolean.TRUE.equals(this.transactions.execute(status ->
                this.store.keepOnly(projectId, sources)));
        final Pass pass = new Pass(projectId, plan.listing(), this.content::read, listed -> this.store.holds(projectId,
                listed.id(), listed.version()), this.clock);
        final List<Planned> stale = plan.runs().stream().filter(planned -> runs.get(planned.key()) == null
                || !runs.get(planned.key()).stamp().equals(planned.stamp())).toList();
        stale.forEach(planned -> pass.expect(planned.module().id(), planned.key().source(), planned.reads()));
        for (final Planned planned : stale) {
            complete &= this.execute(projectId, planned, pass);
        }
        this.held = pass.held();
        if (!complete) {
            this.request(projectId);
        }
    }

    /**
     * Counts the documents the last pass still held read when it ended, for tests and diagnosis.
     *
     * @return the count
     */
    int heldAfterLastPass() {
        return this.held;
    }

    /**
     * Lists the runs a project needs now: one per document with checks, one per project check of an enabled module.
     *
     * <p>The stamp of a document check is the document's version and a digest of the documents of the types its last
     * run read, as that run stored them; so it is stale once one of them changes, also after a restart. A digest is
     * worked out once per set of types, so this costs about as much as listing the documents.
     *
     * @param projectId the project
     * @param runs      the project's stored runs
     * @return the runs with what each would check, and the documents they were planned from
     */
    @NotNull
    private Plan plan(@NotNull final UUID projectId, @NotNull final Map<RunKey, Run> runs) {
        final Set<String> enabled = this.store.modules(projectId);
        final List<ModuleDefinition> modules = new ArrayList<>();
        for (final InstalledModule module : this.registry.active()) {
            final ModuleDefinition definition = module.definition();
            if (definition != null && enabled.contains(definition.id().value())) {
                modules.add(definition);
            }
        }
        if (modules.isEmpty()) {
            return new Plan(List.of(), new Listing(List.of()));
        }
        final Listing listing = new Listing(this.store.documents(projectId));
        final List<Planned> plan = new ArrayList<>();
        // The runs stay grouped by module in this order: a pass shares reads per module and lets go of them once no run
        // still to come expects them, so it holds about one module's documents at a time.
        for (final ModuleDefinition module : modules) {
            for (final DocumentDefinition<?> type : module.documents()) {
                if (type.checks().isEmpty()) {
                    continue;
                }
                final String source = DOCUMENT_SOURCE + type.type().module().value() + "/" + type.type().name();
                for (final Listed document : listing.of(key(type.type()))) {
                    final RunKey key = new RunKey(source, document.id().toString());
                    final Run run = runs.get(key);
                    final Set<String> read = run == null ? null : run.reads();
                    plan.add(new Planned(key, module, type, null, document, read == null
                            ? UNKNOWN + document.version() : stamp(document.version(), listing, read), read));
                }
            }
            final List<ProjectCheckDefinition> checks = module.checks();
            for (int index = 0; index < checks.size(); index++) {
                final Set<String> watched = keys(checks.get(index).watched());
                plan.add(new Planned(new RunKey(PROJECT_SOURCE + module.id().value() + "#" + index,
                        ProblemStore.PROJECT), module, null, checks.get(index), null, listing.digest(watched),
                        watched));
            }
        }
        return new Plan(plan, listing);
    }

    /**
     * Returns the stamp of a document check run: the document's version and a digest of the documents of the types the
     * run read.
     *
     * @param version the document's version
     * @param listing the project's documents
     * @param read    the types the run read, as {@code module/name}
     * @return the stamp
     */
    @NotNull
    private static String stamp(final long version, @NotNull final Listing listing, @NotNull final Set<String> read) {
        return version + "|" + listing.digest(read);
    }

    /**
     * Names a document type as {@code module/name}.
     *
     * @param type the type
     * @return its name
     */
    @NotNull
    private static String key(@NotNull final DocumentType<?> type) {
        return type.module().value() + "/" + type.name();
    }

    /**
     * Names document types as {@code module/name}.
     *
     * @param types the types
     * @return their names
     */
    @NotNull
    private static Set<String> keys(@NotNull final Iterable<? extends DocumentType<?>> types) {
        final Set<String> keys = new HashSet<>();
        types.forEach(type -> keys.add(key(type)));
        return keys;
    }

    /**
     * Runs one check and stores what it found.
     *
     * <p>A document check run stores the types it read, also when it fails, and a stamp made of the version it saw and
     * the documents of those types as it read them; a project check run stores a stamp of the documents of the types it
     * watches, as it read them if it did. A document changed since, or one found again after a read missed it, makes
     * the next pass run it again. A run one of whose reads of a type failed counts that type as read, is stored as
     * failed with the problems of its last run kept, also if its check caught the failure and went on, and with a
     * stamp no plan makes, so the next pass runs it again.
     *
     * @param projectId the project
     * @param planned   the run
     * @param pass      the pass it belongs to
     * @return {@code false} if the result was dropped because someone else has a document it concerns locked, or
     *         because such a document is gone
     */
    private boolean execute(@NotNull final UUID projectId, @NotNull final Planned planned, @NotNull final Pass pass) {
        final Instant at = this.clock.instant();
        final Context context = new Context(projectId, planned.module(), at.plus(BUDGET), pass);
        long version = planned.subject() == null ? 0 : planned.subject().version();
        String failure = null;
        try {
            if (planned.type() != null) {
                final Listed listed = Objects.requireNonNull(planned.subject());
                final Optional<Long> read = this.checkDocument(projectId, listed, planned.type(), context);
                if (read.isEmpty()) {
                    failure = "The document could not be read";
                } else {
                    version = read.get();
                }
            } else {
                Objects.requireNonNull(planned.project()).check().check(context);
            }
        } catch (final RuntimeException | LinkageError thrown) {
            failure = thrown.getClass().getSimpleName() + ": " + Objects.requireNonNullElse(thrown.getMessage(), "");
            LOG.debug("A check of module {} in project {} failed", planned.module().id(), projectId, thrown);
        } finally {
            context.close();
            pass.done(planned.module().id(), planned.key().source(), planned.reads(), context.readTypes());
        }
        final Set<String> reads = planned.type() == null ? null : context.readTypes();
        final String digested = reads == null ? context.digest(keys(Objects.requireNonNull(planned.project())
                .watched())) : version + "|" + context.digest(reads);
        final String incomplete = context.incomplete();
        final String checked = incomplete == null ? digested : INCOMPLETE + digested;
        final String failed = failure != null ? failure : incomplete;
        final UUID subject = planned.subject() == null ? null : planned.subject().id();
        final long seen = version;
        final Map<UUID, Long> relisted = new HashMap<>();
        final AtomicBoolean relist = new AtomicBoolean(true);
        final Function<UUID, Long> versions = id -> {
            final Long known = id.equals(subject) ? Long.valueOf(seen) : context.versions.get(id);
            final Long listed = known != null ? known : pass.listing().versions().get(id);
            if (listed != null) {
                return listed;
            }
            if (relist.getAndSet(false)) {
                this.store.documents(projectId).forEach(document -> relisted.put(document.id(), document.version()));
            }
            return relisted.get(id);
        };
        try {
            return Boolean.TRUE.equals(this.transactions.execute(status -> {
                final List<Found> found = failed == null ? found(versions, context.problems()) : List.of();
                final Set<UUID> documents = new HashSet<>();
                found.forEach(problem -> documents.add(problem.documentId()));
                if (subject != null) {
                    documents.add(subject);
                }
                if (!this.store.hold(projectId, planned.key().source(), planned.key().subject(), documents)) {
                    return false;
                }
                if (failed == null) {
                    this.store.replace(projectId, planned.key(), subject, checked, reads, at, found);
                } else {
                    this.store.mark(projectId, planned.key(), subject, checked, reads, at, failed);
                }
                return true;
            }));
        } catch (final DataAccessException gone) {
            // A document the run names went away while it ran; the next pass sees the change.
            LOG.debug("The result of a check in project {} could not be stored", projectId, gone);
            return true;
        }
    }

    /**
     * Runs the checks of one document type on one document.
     *
     * @param <T>       the Java type of the content
     * @param projectId the project
     * @param listed    the document
     * @param type      the document type's definition
     * @param context   the run's context
     * @return the version of the document the checks saw, or empty if it could not be read
     */
    @NotNull
    private <T> Optional<Long> checkDocument(@NotNull final UUID projectId,
                                             @NotNull final Listed listed,
                                             @NotNull final DocumentDefinition<T> type,
                                             @NotNull final Context context) {
        final Optional<ProjectContent.Read<T>> read = this.content.read(projectId, listed.id(), type.type());
        if (read.isEmpty()) {
            return Optional.empty();
        }
        final ProjectDocument<T> document = new ProjectDocument<>(type.type(), listed.id().toString(),
                read.get().name(), read.get().content());
        for (final DocumentCheck<T> check : type.checks()) {
            check.check(document, context);
        }
        return Optional.of(read.get().version());
    }

    /**
     * Turns reported problems into rows, keeping those whose document is in the project; each carries the version of
     * its document the run read, or else the one listed. A document gone since makes storing the rows fail, and the
     * next pass sees the change.
     *
     * @param versions the version of a document by id, {@code null} for one not in the project
     * @param problems the problems as reported
     * @return the rows
     */
    @NotNull
    private static List<Found> found(@NotNull final Function<UUID, Long> versions,
                                     @NotNull final List<Problem> problems) {
        final List<Found> rows = new ArrayList<>();
        for (final Problem problem : problems) {
            final UUID document;
            try {
                document = UUID.fromString(problem.place().document().id());
            } catch (final IllegalArgumentException notOurs) {
                continue;
            }
            final Long version = versions.apply(document);
            if (version != null) {
                rows.add(new Found(document, problem.code(), problem.severity().name(), problem.message(),
                        problem.place().path().toString(), fixes(problem.fixes()),
                        ProblemMentions.write(problem.mentions()), ProblemTranslations.write(problem.translations()),
                        version));
            }
        }
        return rows;
    }

    /**
     * Writes the fixes of a problem as JSON text.
     *
     * @param fixes the fixes
     * @return the text, or {@code null} for none
     */
    @Nullable
    private static String fixes(@NotNull final List<Fix> fixes) {
        if (fixes.isEmpty()) {
            return null;
        }
        final ArrayNode array = JsonNodeFactory.instance.arrayNode();
        for (final Fix fix : fixes) {
            final ObjectNode node = array.addObject();
            node.put("title", fix.title());
            node.put("action", fix.action().id());
            node.set("input", input(fix.input()));
        }
        return JsonText.write(array);
    }

    /**
     * Encodes a fix's input.
     *
     * @param <R>   the input's type
     * @param input the input
     * @return the input as JSON, or a JSON null if it does not encode
     */
    @NotNull
    @SuppressWarnings("unchecked")
    private static <R extends Record> JsonNode input(@NotNull final R input) {
        try {
            final Codec<R> codec = RecordCodecs.derive((Class<R>) input.getClass());
            return codec.encodeStart(JsonNodeOps.INSTANCE, input).result()
                    .orElse(JsonNodeFactory.instance.nullNode());
        } catch (final RuntimeException unencodable) {
            return JsonNodeFactory.instance.nullNode();
        }
    }

    /**
     * The checks of a project at one moment.
     *
     * @param sources the sources of the checks the project has
     * @param stale   whether a run of one of them is missing or behind what is stored
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Status(@NotNull @Unmodifiable Set<String> sources, boolean stale) {

        /**
         * Copies the sources.
         *
         * @throws NullPointerException if {@code sources} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Status {
            sources = Set.copyOf(sources);
        }
    }

    /**
     * One run a project needs.
     *
     * @param key     its source and subject
     * @param module  the module whose check runs
     * @param type    the document type whose checks run, or {@code null} for a project check
     * @param project the project check, or {@code null} for document checks
     * @param subject the document checked, or {@code null} for a project check
     * @param stamp   what it would check
     * @param reads   the types it is expected to read, as {@code module/name}: those its last run read or the project
     *                check watches; {@code null} if not known
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Planned(@NotNull RunKey key,
                           @NotNull ModuleDefinition module,
                           @Nullable DocumentDefinition<?> type,
                           @Nullable ProjectCheckDefinition project,
                           @Nullable Listed subject,
                           @NotNull String stamp,
                           @Nullable Set<String> reads) {
    }

    /**
     * The runs a project needs at one moment and the documents they were planned from.
     *
     * @param runs    the runs
     * @param listing the project's documents
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Plan(@NotNull List<Planned> runs, @NotNull Listing listing) {
    }

    /**
     * The documents of a project as listed once for a plan, by type, with the digests of the sets of types worked out
     * so far. Used by one thread at a time.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Listing {

        /**
         * The documents by type as {@code module/name}, each list ordered by id.
         */
        @NotNull
        private final Map<String, List<Listed>> byType = new HashMap<>();

        /**
         * The version of each document by id.
         */
        @NotNull
        private final Map<UUID, Long> versions = new HashMap<>();

        /**
         * The digests worked out so far, by set of types.
         */
        @NotNull
        private final Map<Set<String>, String> digests = new HashMap<>();

        /**
         * Sorts the documents by type.
         *
         * @param documents the project's documents, ordered by id
         */
        Listing(@NotNull final List<Listed> documents) {
            for (final Listed document : documents) {
                this.byType.computeIfAbsent(document.moduleId() + "/" + document.typeName(), type -> new ArrayList<>())
                        .add(document);
                this.versions.put(document.id(), document.version());
            }
        }

        /**
         * Returns the documents of a type.
         *
         * @param type the type as {@code module/name}
         * @return the documents ordered by id, empty if there are none
         */
        @NotNull
        List<Listed> of(@NotNull final String type) {
            return this.byType.getOrDefault(type, List.of());
        }

        /**
         * Returns the version of each document.
         *
         * @return the versions by id, a live map not to be changed
         */
        @NotNull
        Map<UUID, Long> versions() {
            return this.versions;
        }

        /**
         * Digests the ids, versions and names of the documents of some types; worked out once per set of types.
         *
         * @param types the types, as {@code module/name}
         * @return the digest as hexadecimal text
         */
        @NotNull
        String digest(@NotNull final Set<String> types) {
            final String known = this.digests.get(types);
            if (known != null) {
                return known;
            }
            final String made = digest(types, this::of);
            this.digests.put(Set.copyOf(types), made);
            return made;
        }

        /**
         * Digests the ids, versions and names of the documents of some types.
         *
         * @param types     the types, as {@code module/name}
         * @param documents the documents of a type, ordered by id
         * @return the digest as hexadecimal text
         */
        @NotNull
        static String digest(@NotNull final Set<String> types,
                             @NotNull final Function<String, List<Listed>> documents) {
            try {
                final MessageDigest digest = MessageDigest.getInstance("SHA-256");
                for (final String type : new TreeSet<>(types)) {
                    digest.update((type + "\n").getBytes(StandardCharsets.UTF_8));
                    for (final Listed document : documents.apply(type)) {
                        digest.update((document.id() + ":" + document.version() + ":" + document.name().length() + ":"
                                + document.name() + ";").getBytes(StandardCharsets.UTF_8));
                    }
                }
                return HexFormat.of().formatHex(digest.digest());
            } catch (final NoSuchAlgorithmException impossible) {
                throw new IllegalStateException("SHA-256 is not available", impossible);
            }
        }
    }

    /**
     * Reads one document of a project as the project, as {@link ProjectContent#read} does.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    interface Reader {

        /**
         * Reads a document's content.
         *
         * @param <T>        the Java type of the content
         * @param projectId  the project
         * @param documentId the document
         * @param type       the document's type
         * @return the content and the version it was read at, or empty if the document is not there or cannot be read
         */
        @NotNull
        <T> Optional<ProjectContent.Read<T>> read(@NotNull final UUID projectId, @NotNull final UUID documentId,
                                                  @NotNull final DocumentType<T> type);
    }

    /**
     * The documents of a type a run got from its pass.
     *
     * @param <T>       the Java type of the content
     * @param documents the documents ordered by name and then id
     * @param seen      each document as it was read, with the version and name of that read, ordered by id
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Shared<T>(@NotNull List<ProjectDocument<T>> documents, @NotNull List<Listed> seen) {
    }

    /**
     * One pass over a project: the documents it was planned from and the documents of each type its runs listed, read
     * once for each module whose runs list the type and shared by those runs, so a pass reads each document of a type
     * at most once per module however many checks list the type, and what one module's check changes in what it got
     * no other module sees. It holds what it read only while a run still to come is expected to read it. Used by the
     * pass's thread alone.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Pass {

        /**
         * The project.
         */
        @NotNull
        private final UUID projectId;

        /**
         * The project's documents as the pass planned them.
         */
        @NotNull
        private final Listing listing;

        /**
         * Reads the documents.
         */
        @NotNull
        private final Reader reader;

        /**
         * Tells whether a listed document is still stored as listed.
         */
        @NotNull
        private final Predicate<Listed> stored;

        /**
         * Tells the time of reads.
         */
        @NotNull
        private final Clock clock;

        /**
         * The documents read and still held, by the module whose runs read them and their type, as
         * {@code module module/name}.
         */
        @NotNull
        private final Map<String, Shared<?>> read = new HashMap<>();

        /**
         * Why reading a type failed for a module's runs, as in {@link #read}; kept for the whole pass, so the module's
         * later runs fail at once instead of spending their budget on the same read again.
         */
        @NotNull
        private final Map<String, String> failed = new HashMap<>();

        /**
         * How many runs still to come are expected to read each type, as in {@link #read}.
         */
        @NotNull
        private final Map<String, Integer> expected = new HashMap<>();

        /**
         * How many runs still to come of each source have no known reads.
         */
        @NotNull
        private final Map<String, Integer> unknown = new HashMap<>();

        /**
         * What the first run with no known reads of each source that read anything read, expected of its other such
         * runs.
         */
        @NotNull
        private final Map<String, Set<String>> learned = new HashMap<>();

        /**
         * Creates the pass.
         *
         * @param projectId the project
         * @param listing   the project's documents as the pass planned them
         * @param reader    reads the documents
         * @param stored    tells whether a listed document is still stored as listed
         * @param clock     tells the time of reads
         */
        Pass(@NotNull final UUID projectId, @NotNull final Listing listing, @NotNull final Reader reader,
             @NotNull final Predicate<Listed> stored, @NotNull final Clock clock) {
            this.projectId = projectId;
            this.listing = listing;
            this.reader = reader;
            this.stored = stored;
            this.clock = clock;
        }

        /**
         * Returns the project's documents as the pass planned them.
         *
         * @return the documents
         */
        @NotNull
        Listing listing() {
            return this.listing;
        }

        /**
         * Returns the documents of a type for a run of a module, read as the project on the first call of the pass. A
         * document that cannot be read is left out; it counts as seen as listed while it is still stored so, and as not
         * seen if it went away, so a run that missed it runs again once it is back. A read that ran out of time
         * fails every later call for the same module and type in the pass at once.
         *
         * @param <T>    the Java type of the content
         * @param type   the document type
         * @param module the module whose check runs
         * @return the documents
         * @throws IllegalStateException if reading them took longer than the budget of a run, now or before in the
         *                               pass
         */
        @NotNull
        @SuppressWarnings("unchecked")
        <T> Shared<T> documents(@NotNull final DocumentType<T> type, @NotNull final ModuleId module) {
            final String held = module.value() + " " + key(type);
            final Shared<?> known = this.read.get(held);
            if (known != null) {
                return (Shared<T>) known;
            }
            final String refused = this.failed.get(held);
            if (refused != null) {
                throw new IllegalStateException(refused);
            }
            final List<ProjectDocument<T>> fresh = new ArrayList<>();
            final List<Listed> seen = new ArrayList<>();
            final Instant deadline = this.clock.instant().plus(BUDGET);
            for (final Listed listed : this.listing.of(key(type))) {
                if (this.clock.instant().isAfter(deadline)) {
                    final String failure = "Reading the documents of " + key(type) + " took longer than the budget of "
                            + "a check";
                    this.failed.put(held, failure);
                    throw new IllegalStateException(failure);
                }
                final Optional<ProjectContent.Read<T>> read = this.reader.read(this.projectId, listed.id(), type);
                if (read.isPresent()) {
                    fresh.add(new ProjectDocument<>(type, listed.id().toString(), read.get().name(),
                            read.get().content()));
                    seen.add(new Listed(listed.id(), listed.moduleId(), listed.typeName(), read.get().name(),
                            listed.folderId(), read.get().version()));
                } else if (this.stored.test(listed)) {
                    seen.add(listed);
                }
            }
            fresh.sort(Comparator.comparing((ProjectDocument<T> document) -> document.name())
                    .thenComparing(ProjectDocument::id));
            final Shared<T> shared = new Shared<>(List.copyOf(fresh), List.copyOf(seen));
            this.read.put(held, shared);
            return shared;
        }

        /**
         * Notes a run to come and the types it is expected to read; one with no known reads is expected to read what
         * the first such run of its source that reads anything reads.
         *
         * @param module the module whose check runs
         * @param source the run's source
         * @param reads  the types, as {@code module/name}; {@code null} if not known
         */
        void expect(@NotNull final ModuleId module, @NotNull final String source, @Nullable final Set<String> reads) {
            if (reads == null) {
                this.unknown.merge(source, 1, Integer::sum);
            } else {
                this.count(module, reads, 1);
            }
        }

        /**
         * Notes that a run noted by {@link #expect} ended, and lets go of what no run still to come is expected to
         * read. A run with no known reads that read nothing, such as one whose document could not be read, teaches
         * nothing, so the source's later such runs still share what the first of them that reads anything reads.
         *
         * @param module   the module whose check ran
         * @param source   the run's source
         * @param expected the types it was expected to read; {@code null} if not known
         * @param read     the types it read
         */
        void done(@NotNull final ModuleId module, @NotNull final String source, @Nullable final Set<String> expected,
                  @NotNull final Set<String> read) {
            if (expected != null) {
                this.count(module, expected, -1);
            } else {
                final int left = this.unknown.merge(source, -1, Integer::sum);
                final Set<String> learned = this.learned.get(source);
                if (learned != null) {
                    this.count(module, learned, -1);
                } else if (!read.isEmpty()) {
                    this.learned.put(source, read);
                    this.count(module, read, left);
                }
            }
            this.read.keySet().removeIf(held -> this.expected.getOrDefault(held, 0) <= 0);
        }

        /**
         * Changes how many runs still to come are expected to read some types.
         *
         * @param module the module whose runs read them
         * @param types  the types, as {@code module/name}
         * @param by     the change
         */
        private void count(@NotNull final ModuleId module, @NotNull final Set<String> types, final int by) {
            types.forEach(type -> this.expected.merge(module.value() + " " + type, by, Integer::sum));
        }

        /**
         * Counts the documents the pass holds read now.
         *
         * @return the count
         */
        int held() {
            return this.read.values().stream().mapToInt(shared -> shared.documents().size()).sum();
        }
    }
    /**
     * The context of one run: the project's documents of the module, its services and the reports, all refused once
     * the run ended or its budget is spent. It notes the documents read, also through services, with the version and
     * name each was read at, which the run depends on; files and contributions read are not noted.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class Context implements CheckContext, ProjectDocuments {

        /**
         * The project.
         */
        @NotNull
        private final UUID projectId;

        /**
         * The module whose check runs.
         */
        @NotNull
        private final ModuleDefinition module;

        /**
         * The pass the run belongs to.
         */
        @NotNull
        private final Pass pass;

        /**
         * When the budget is spent; moved on by the time reads shared with the pass's other runs took.
         */
        @NotNull
        private volatile Instant deadline;

        /**
         * The problems reported so far.
         */
        @NotNull
        private final List<Problem> reported = new ArrayList<>();

        /**
         * The documents listed so far, also through services, by type as {@code module/name}, as they were read.
         */
        @NotNull
        private final Map<String, List<Listed>> seen = new HashMap<>();

        /**
         * The types the run asked for, also through services, as {@code module/name}, noted before each read, so a
         * failed read counts as well.
         */
        @NotNull
        private final Set<String> asked = new HashSet<>();

        /**
         * Why one of the run's reads of a type failed; {@code null} while none did.
         */
        @Nullable
        private String incomplete;

        /**
         * The version each document in {@link #seen} was read at, by id.
         */
        @NotNull
        private final Map<UUID, Long> versions = new HashMap<>();

        /**
         * The services, made on first use.
         */
        @Nullable
        private Services services;

        /**
         * The modules enabled in the project, read on first use.
         */
        @Nullable
        private Set<ModuleId> enabled;

        /**
         * The contributions of the enabled modules, made on first use.
         */
        @Nullable
        private Extensions extensions;

        /**
         * The files every member of the project may see, by the key of their path; listed on the first read.
         */
        @Nullable
        private Map<String, AssetStore.Asset> projectFiles;

        /**
         * Set when the run ended.
         */
        private volatile boolean closed;

        /**
         * Creates the context.
         *
         * @param projectId the project
         * @param module    the module whose check runs
         * @param deadline  when the budget is spent
         * @param pass      the pass the run belongs to
         */
        Context(@NotNull final UUID projectId, @NotNull final ModuleDefinition module,
                @NotNull final Instant deadline, @NotNull final Pass pass) {
            this.projectId = projectId;
            this.module = module;
            this.deadline = deadline;
            this.pass = pass;
        }

        /**
         * Moves the end of the budget on.
         *
         * @param spent the time to add
         */
        void extend(@NotNull final Duration spent) {
            this.deadline = this.deadline.plus(spent);
        }

        /**
         * Refuses use after the run ended or once its budget is spent.
         *
         * @throws IllegalStateException if the context may no longer be used
         */
        private void requireOpen() {
            if (this.closed) {
                throw new IllegalStateException("The context of a check was used after the check ended");
            }
            if (ProblemChecks.this.clock.instant().isAfter(this.deadline)) {
                throw new IllegalStateException("The check ran longer than its budget of " + BUDGET.toSeconds()
                        + " seconds");
            }
        }

        /**
         * Returns the project's id as text.
         *
         * @return the project id
         */
        @NotNull
        @Override
        public String project() {
            return this.projectId.toString();
        }

        /**
         * Returns this context as the module's view of the project's documents.
         *
         * @return the documents
         */
        @NotNull
        @Override
        public ProjectDocuments documents() {
            this.requireOpen();
            return this;
        }

        /**
         * Returns the services of the modules enabled in the project, called as the project.
         *
         * @return the services
         */
        @NotNull
        @Override
        public Services services() {
            this.requireOpen();
            if (this.services == null) {
                this.services = new ProjectServices(ProblemChecks.this.registry, this.enabled(), this.project(),
                        new ServiceCaller(PROJECT_SOURCE + this.projectId, this.module.id()), owner -> new Owned(this,
                                owner), this.extensions(), failure -> LOG.debug(
                                "A service failed during a check in project {}", this.projectId, failure.cause()),
                        () -> !this.closed);
            }
            return this.services;
        }

        /**
         * Reads a file every member of the project may see, by its path from the top of the project.
         *
         * @param path the file's path, such as {@code ui/font_en.fnt}
         * @return its current bytes, a copy; empty if there is no such file, it lies in a folder whose view is
         *         restricted or below one, it is larger than {@link CheckContext#MAX_FILE_BYTES} or it cannot be read
         * @throws NullPointerException if {@code path} is {@code null}
         */
        @NotNull
        @Override
        public Optional<byte[]> file(@NotNull final String path) {
            Objects.requireNonNull(path, "path");
            this.requireOpen();
            final Optional<String> key = ProjectPaths.resolve("", path).map(ProjectPaths::key);
            if (key.isEmpty()) {
                return Optional.empty();
            }
            if (this.projectFiles == null) {
                this.projectFiles = ProblemChecks.this.files.open(this.projectId);
            }
            return Optional.ofNullable(this.projectFiles.get(key.get())).flatMap(ProblemChecks.this.files::read);
        }

        /**
         * Returns the contributions of the modules enabled in the project to any extension point, a failing
         * contribution reported against its module and skipped.
         *
         * @return the contributions
         */
        @NotNull
        @Override
        public Extensions extensions() {
            this.requireOpen();
            if (this.extensions == null) {
                this.extensions = ProblemChecks.this.registry.extensions(this.enabled(), failure ->
                        LOG.debug("A contribution failed during a check in project {}", this.projectId,
                                failure.cause()));
            }
            return this.extensions;
        }

        /**
         * Returns the modules enabled in the project, read once per run.
         *
         * @return the module ids
         */
        @NotNull
        private Set<ModuleId> enabled() {
            if (this.enabled == null) {
                final Set<ModuleId> ids = new HashSet<>();
                ProblemChecks.this.store.modules(this.projectId).forEach(id -> {
                    if (ModuleId.isValid(id)) {
                        ids.add(ModuleId.of(id));
                    }
                });
                this.enabled = ids;
            }
            return this.enabled;
        }

        /**
         * Keeps a problem for this run.
         *
         * @param problem the problem
         */
        @Override
        public void report(@NotNull final Problem problem) {
            Objects.requireNonNull(problem, "problem");
            this.requireOpen();
            if (this.reported.size() < MOST_PROBLEMS) {
                this.reported.add(problem);
            }
        }

        /**
         * Returns the stored documents of one of the module's own types, read as the project.
         *
         * @param <T>  the Java type of the content
         * @param type the document type
         * @return the documents ordered by name and then id; empty for a type of another module and leaving out a
         *         document that cannot be read
         */
        @NotNull
        @Override
        public <T> List<ProjectDocument<T>> documents(@NotNull final DocumentType<T> type) {
            Objects.requireNonNull(type, "type");
            this.requireOpen();
            return this.readAll(type, this.module.id());
        }

        /**
         * Returns the stored documents of a type if a module owns it, read as the project.
         *
         * @param <T>   the Java type of the content
         * @param type  the document type
         * @param owner the module whose documents may be read
         * @return the documents ordered by name and then id; empty for a type of another module and leaving out a
         *         document that cannot be read
         */
        @NotNull
        @SuppressWarnings("unchecked")
        <T> List<ProjectDocument<T>> readAll(@NotNull final DocumentType<T> type, @NotNull final ModuleId owner) {
            Objects.requireNonNull(type, "type");
            this.requireOpen();
            if (!type.module().equals(owner)) {
                return List.of();
            }
            this.asked.add(key(type));
            final Instant started = ProblemChecks.this.clock.instant();
            final Shared<T> shared;
            try {
                shared = this.pass.documents(type, this.module.id());
            } catch (final RuntimeException failed) {
                this.incomplete = "Reading the documents of " + key(type) + " failed: " + Objects.requireNonNullElse(
                        failed.getMessage(), failed.getClass().getSimpleName());
                throw failed;
            } finally {
                this.extend(Duration.between(started, ProblemChecks.this.clock.instant()));
            }
            if (this.seen.putIfAbsent(key(type), shared.seen()) == null) {
                shared.seen().forEach(listed -> this.versions.put(listed.id(), listed.version()));
            }
            this.requireOpen();
            return shared.documents();
        }

        /**
         * Returns the document types read in this run, also through services, as {@code module/name}; a type whose
         * read failed counts as read, so the run follows it.
         *
         * @return the types
         */
        @NotNull
        Set<String> readTypes() {
            return Set.copyOf(this.asked);
        }

        /**
         * Tells why one of the run's reads of a type failed, if one did.
         *
         * @return the reason, or {@code null} if every read succeeded
         */
        @Nullable
        String incomplete() {
            return this.incomplete;
        }

        /**
         * Digests the documents of some types as this run read them, and those of a type it did not read as the pass
         * planned them.
         *
         * @param types the types, as {@code module/name}
         * @return the digest as hexadecimal text
         */
        @NotNull
        String digest(@NotNull final Set<String> types) {
            return Listing.digest(types, type -> this.seen.getOrDefault(type, this.pass.listing().of(type)));
        }


        /**
         * Returns the problems reported in this run.
         *
         * @return the problems in order of report
         */
        @NotNull
        List<Problem> problems() {
            return List.copyOf(this.reported);
        }

        /**
         * Ends the run.
         */
        void close() {
            this.closed = true;
        }
    }

    /**
     * The documents a module providing a service during a run may read: its own, as the project.
     *
     * @param context the run's context
     * @param owner   the module
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Owned(@NotNull Context context, @NotNull ModuleId owner) implements ProjectDocuments {

        /**
         * Returns the module's documents of a type.
         *
         * @param <T>  the Java type of the content
         * @param type the document type
         * @return the documents; empty for a type of another module
         */
        @NotNull
        @Override
        public <T> List<ProjectDocument<T>> documents(@NotNull final DocumentType<T> type) {
            return this.context.readAll(type, this.owner);
        }
    }
}
