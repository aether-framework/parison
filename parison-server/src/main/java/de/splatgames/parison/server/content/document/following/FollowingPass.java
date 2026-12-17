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
package de.splatgames.parison.server.content.document.following;

import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.document.write.ContentFollower;
import de.splatgames.parison.server.common.change.DocumentsChanged;
import de.splatgames.parison.server.common.change.DocumentStored;
import de.splatgames.parison.server.common.json.JsonText;
import de.splatgames.parison.server.content.document.following.persistence.Cause;
import de.splatgames.parison.server.content.document.following.persistence.DebtStore;
import de.splatgames.parison.server.content.document.following.persistence.FollowedActivity;
import de.splatgames.parison.server.content.document.following.persistence.FollowingStore;
import de.splatgames.parison.server.content.document.following.persistence.TransactionLost;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.service.DocumentMigrator;
import de.splatgames.parison.server.content.document.service.DocumentProgress;
import de.splatgames.parison.server.content.document.service.DocumentRewriter;
import de.splatgames.parison.server.content.document.service.parts.PartedStorage;
import de.splatgames.parison.server.content.history.service.ContentChangeKind;
import de.splatgames.parison.server.content.history.service.ContentJournal;
import de.splatgames.parison.server.content.reference.service.ReferenceIndex;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.platform.modules.loading.InstalledModule;
import de.splatgames.parison.server.platform.modules.loading.ModuleRegistry;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * Brings the documents of every following type in a project in step with some owners, in the caller's transaction.
 *
 * <p>Each follower says what of an owner matters before and after the write. Where nothing it looks at changed and
 * the owner is owed nothing, no following document is read. Otherwise every document of the following type is locked
 * and followed, once for all owners of the pass.
 *
 * <p>A pass never waits: a document, a file or a held document that another transaction holds puts its owners off, and
 * so does a follower that takes longer than the {@link Terms} allow. Owed are also the owners of whatever fails:
 * content that cannot be read, a contribution or a follower that throws, a result that cannot be encoded or stored.
 * Each following document is stored on its own savepoint, so one that fails takes nothing else with it. A failure of
 * the database anywhere else, above all the loss of the transaction, is never taken for one of those; it ends the
 * pass.
 *
 * <p>The component is thread-safe; a pass is confined to its transaction.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
class FollowingPass {

    /**
     * Logs the failures of modules.
     */
    private static final Logger LOG = LoggerFactory.getLogger(FollowingPass.class);

    /**
     * Locks, reads and writes rows.
     */
    @NotNull
    private final FollowingStore store;

    /**
     * The installed modules.
     */
    @NotNull
    private final ModuleRegistry registry;

    /**
     * Reads and writes content of documents kept whole.
     */
    @NotNull
    private final DocumentRewriter rewriter;

    /**
     * Migrates the heads of documents stored in parts.
     */
    @NotNull
    private final DocumentMigrator migrator;

    /**
     * Assembles documents stored in parts.
     */
    @NotNull
    private final PartedStorage parted;

    /**
     * Runs the code of the modules.
     */
    @NotNull
    private final FollowerWork work;

    /**
     * Keeps what is owed.
     */
    @NotNull
    private final DebtStore debts;

    /**
     * Keeps the index of references in step.
     */
    @NotNull
    private final ReferenceIndex references;

    /**
     * Records the history of what is stored.
     */
    @NotNull
    private final ContentJournal journal;

    /**
     * Records who changed what.
     */
    @NotNull
    private final FollowedActivity activity;

    /**
     * The session of the transaction.
     */
    @NotNull
    private final EntityManager entities;

    /**
     * Tells open editors that documents changed.
     */
    @NotNull
    private final ApplicationEventPublisher events;

    /**
     * The source of timestamps.
     */
    @NotNull
    private final Clock clock;

    /**
     * The types that follow content, in the order of their modules.
     */
    @NotNull
    private final List<DocumentDefinition<?>> following;

    /**
     * Creates the component.
     *
     * @param store      locks, reads and writes rows
     * @param registry   the installed modules
     * @param rewriter   reads and writes content of documents kept whole
     * @param migrator   migrates the heads of documents stored in parts
     * @param parted     assembles documents stored in parts
     * @param work       runs the code of the modules
     * @param debts      keeps what is owed
     * @param references keeps the index of references in step
     * @param journal    records the history of what is stored
     * @param activity   records who changed what
     * @param entities   the session of the transaction
     * @param events     tells open editors that documents changed
     * @param clock      the source of timestamps
     */
    FollowingPass(@NotNull final FollowingStore store,
                  @NotNull final ModuleRegistry registry,
                  @NotNull final DocumentRewriter rewriter,
                  @NotNull final DocumentMigrator migrator,
                  @NotNull final PartedStorage parted,
                  @NotNull final FollowerWork work,
                  @NotNull final DebtStore debts,
                  @NotNull final ReferenceIndex references,
                  @NotNull final ContentJournal journal,
                  @NotNull final FollowedActivity activity,
                  @NotNull final EntityManager entities,
                  @NotNull final ApplicationEventPublisher events,
                  @NotNull final Clock clock) {
        this.store = store;
        this.registry = registry;
        this.rewriter = rewriter;
        this.migrator = migrator;
        this.parted = parted;
        this.work = work;
        this.debts = debts;
        this.references = references;
        this.journal = journal;
        this.activity = activity;
        this.entities = entities;
        this.events = events;
        this.clock = clock;
        this.following = registry.active().stream().map(InstalledModule::definition).filter(Objects::nonNull)
                .<DocumentDefinition<?>>flatMap(module -> module.documents().stream())
                .filter(type -> type.contentFollower().isPresent() && !type.storedInParts())
                .toList();
    }

    /**
     * Tells whether any installed module follows content.
     *
     * @return whether a pass can do anything
     */
    boolean possible() {
        return !this.following.isEmpty();
    }

    /**
     * Tells whether documents of a type follow content.
     *
     * @param moduleId the id of the module whose type it is
     * @param typeName the name of the type
     * @return whether the type has a follower
     */
    boolean follows(@NotNull final String moduleId, @NotNull final String typeName) {
        return this.following.stream().anyMatch(type -> type.type().module().value().equals(moduleId)
                && type.type().name().equals(typeName));
    }

    /**
     * Returns a digest of everything that decides how a project's documents are followed, apart from their content:
     * the following types and the modules the project uses, with their versions.
     *
     * @param projectId the project
     * @return the digest
     */
    @NotNull
    String modules(@NotNull final UUID projectId) {
        final List<String> names = new ArrayList<>();
        this.following.forEach(type -> names.add("follows " + this.versionOf(type.type().module()) + " "
                + type.type().name()));
        this.store.modules(projectId).forEach(module -> names.add("uses " + this.versionOf(module)));
        names.sort(null);
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(String.join("\n", names).getBytes(StandardCharsets.UTF_8)));
        } catch (final NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is not available", impossible);
        }
    }

    /**
     * Lists the documents of a project that follow content.
     *
     * @param projectId the project
     * @return the ids
     */
    @NotNull
    Set<UUID> followers(@NotNull final UUID projectId) {
        final Set<UUID> found = new HashSet<>();
        final Set<ModuleId> enabled = this.store.modules(projectId);
        this.following.stream().filter(type -> enabled.contains(type.type().module()))
                .forEach(type -> found.addAll(this.store.documents(projectId, type.type().module().value(),
                        type.type().name())));
        return found;
    }

    /**
     * Follows some owners and settles or records what is owed for each, or only works out what that takes.
     *
     * @param projectId the project
     * @param owners    what is known of each owner, by its id
     * @param cause     who caused it
     * @param terms     whether it writes, and how long it may take
     * @return what became of it; of a pass that only looks, nothing is stored or settled
     * @throws RuntimeException if the database fails; the caller undoes the pass
     */
    @NotNull
    Result run(@NotNull final UUID projectId, @NotNull final Map<UUID, Owner> owners, @NotNull final Cause cause,
               @NotNull final Terms terms) {
        // A module the project turned off stays out of it; turning it on again follows the whole project.
        final Set<ModuleId> enabled = this.store.modules(projectId);
        final List<Subject> subjects = new ArrayList<>();
        final Set<UUID> busy = new LinkedHashSet<>();
        final List<UUID> gone = new ArrayList<>();
        for (final Map.Entry<UUID, Owner> entry : owners.entrySet()) {
            final UUID id = entry.getKey();
            if (entry.getValue().written()) {
                subjects.add(this.subject(id, entry.getValue(), enabled));
                continue;
            }
            final Optional<FollowingStore.Row> row = terms.writes() ? this.store.lock(projectId, id)
                    : this.store.read(projectId, id);
            if (row.isPresent()) {
                subjects.add(this.subject(id, row.get(), enabled));
            } else if (terms.writes() && this.store.read(projectId, id).isPresent()) {
                busy.add(id);
            } else {
                gone.add(id);
            }
        }
        // Read only now that every owner is held, so no other transaction settles or adds a debt in between.
        final Map<UUID, List<UUID>> owed = this.debts.owed(owners.keySet());
        subjects.stream().filter(subject -> owed.containsKey(subject.id)).forEach(Subject::force);
        final Pass pass = new Pass(projectId, enabled, cause, terms);
        for (final DocumentDefinition<?> type : this.following) {
            if (enabled.contains(type.type().module())) {
                this.follow(pass, type, subjects);
            }
        }
        final Set<UUID> soon = new LinkedHashSet<>(busy);
        subjects.stream().filter(Subject::soon).forEach(subject -> soon.add(subject.id));
        if (terms.writes()) {
            final List<UUID> settled = new ArrayList<>();
            final List<UUID> owing = new ArrayList<>(busy);
            gone.forEach(id -> settled.addAll(owed.getOrDefault(id, List.of())));
            for (final Subject subject : subjects) {
                if (subject.owed()) {
                    owing.add(subject.id);
                } else {
                    settled.addAll(owed.getOrDefault(subject.id, List.of()));
                }
            }
            this.debts.settled(settled);
            this.debts.owe(projectId, owing, cause);
        }
        return new Result(Set.copyOf(soon), Set.copyOf(pass.cared), Set.copyOf(pass.seen), List.copyOf(pass.stored),
                cause);
    }

    /**
     * Tells open editors what a pass stored, once the pass can no longer be undone on its own.
     *
     * @param result what became of the pass
     */
    void announce(@NotNull final Result result) {
        if (result.stored().isEmpty()) {
            return;
        }
        for (final DocumentEntity document : result.stored()) {
            new DocumentStored(document.projectId(), document.id(), document.moduleId(), document.typeName(),
                    document.version()).publishAfterCommit(this.events);
        }
        this.events.publishEvent(new DocumentsChanged(result.stored().stream().map(DocumentEntity::id).toList(),
                null));
    }

    /**
     * Returns an owner this transaction wrote.
     *
     * @param id      the owner
     * @param owner   what is known of it
     * @param enabled the modules the project uses
     * @return the owner; its content is read when a module asks for it
     */
    @NotNull
    private Subject subject(@NotNull final UUID id, @NotNull final Owner owner, @NotNull final Set<ModuleId> enabled) {
        return new Subject(id, -1, this.definition(Objects.requireNonNull(owner.moduleId()),
                Objects.requireNonNull(owner.typeName()), enabled), owner.before(), this.rewriter);
    }

    /**
     * Returns an owner this transaction did not write.
     *
     * @param id      the owner
     * @param row     how it is stored
     * @param enabled the modules the project uses
     * @return the owner; its content is only known yet if it is stored whole
     */
    @NotNull
    private Subject subject(@NotNull final UUID id, @NotNull final FollowingStore.Row row,
                            @NotNull final Set<ModuleId> enabled) {
        final DocumentDefinition<?> definition = this.definition(row.moduleId(), row.typeName(), enabled);
        final Subject subject = new Subject(id, row.version(), definition, null, this.rewriter);
        if (definition != null && !definition.storedInParts()) {
            subject.read(() -> this.rewriter.current(definition, row.content(), row.dataVersion()));
        }
        return subject;
    }

    /**
     * Lets every document of one type follow the owners it cares about.
     *
     * @param <T>      the content type
     * @param pass     the pass
     * @param type     the type
     * @param subjects the owners
     */
    private <T> void follow(@NotNull final Pass pass, @NotNull final DocumentDefinition<T> type,
                            @NotNull final List<Subject> subjects) {
        final ContentFollower<T, ?> follower = type.contentFollower().orElseThrow();
        final Map<UUID, Subject> cared = new HashMap<>();
        final List<FollowerWork.Step<T, ?>> steps = new ArrayList<>();
        for (final Subject subject : subjects) {
            final FollowerWork.Step<T, ?> step = this.step(pass, type, follower, subject);
            if (step != null) {
                steps.add(step);
                cared.put(subject.id, subject);
                pass.cared.add(subject.id);
            }
        }
        if (steps.isEmpty()) {
            return;
        }
        for (final UUID id : this.store.documents(pass.projectId, type.type().module().value(), type.type().name())) {
            pass.seen.add(id);
            final List<FollowerWork.Step<T, ?>> others = steps.stream().filter(step -> !step.owner().equals(id))
                    .toList();
            if (others.isEmpty()) {
                continue;
            }
            final FollowerWork.Answer answer;
            final Set<UUID> failed = new HashSet<>();
            if (pass.terms.done()) {
                answer = FollowerWork.Answer.LATER;
            } else {
                final Optional<FollowingStore.Row> row = pass.terms.writes() ? this.store.lock(pass.projectId, id)
                        : this.store.read(pass.projectId, id);
                if (row.isPresent()) {
                    answer = this.follow(pass, type, id, row.get(), others, failed);
                } else {
                    answer = this.store.read(pass.projectId, id).isPresent() ? FollowerWork.Answer.LATER
                            : FollowerWork.Answer.PASSES;
                }
            }
            failed.forEach(owner -> cared.get(owner).owe(false));
            if (answer == FollowerWork.Answer.LATER || answer == FollowerWork.Answer.FAILED) {
                others.forEach(step -> cared.get(step.owner()).owe(answer == FollowerWork.Answer.LATER));
            }
        }
    }

    /**
     * Asks a follower what of an owner matters, and whether that changed.
     *
     * @param <T>      the content type of the following document
     * @param <P>      what matters
     * @param pass     the pass
     * @param type     the following type
     * @param follower its follower
     * @param subject  the owner
     * @return the step every document of the type has to take, or {@code null} if there is none
     */
    @Nullable
    private <T, P extends Record> FollowerWork.Step<T, P> step(@NotNull final Pass pass,
                                                               @NotNull final DocumentDefinition<T> type,
                                                               @NotNull final ContentFollower<T, P> follower,
                                                               @NotNull final Subject subject) {
        if (subject.definition == null) {
            return null;
        }
        FollowerWork.Look<P> look = this.work.look(pass.terms, pass.projectId, pass.enabled, type, follower, subject);
        if (look.answer() == FollowerWork.Answer.UNREAD) {
            if (!this.read(pass, subject, subject.definition)) {
                return null;
            }
            look = this.work.look(pass.terms, pass.projectId, pass.enabled, type, follower, subject);
        }
        return switch (look.answer()) {
            case CARES -> new FollowerWork.Step<>(subject.id, subject.version, follower,
                    Objects.requireNonNull(look.part(), "part"));
            case PASSES -> null;
            case UNREAD, FAILED -> {
                subject.owe(false);
                yield null;
            }
            case LATER -> {
                subject.owe(true);
                yield null;
            }
        };
    }

    /**
     * Reads the content of an owner.
     *
     * @param pass       the pass
     * @param subject    the owner
     * @param definition its type
     * @return whether it was read; otherwise it is owed, unless it is deleted
     */
    private boolean read(@NotNull final Pass pass, @NotNull final Subject subject,
                         @NotNull final DocumentDefinition<?> definition) {
        if (!definition.storedInParts()) {
            final FollowingStore.Row row = this.store.read(pass.projectId, subject.id).orElse(null);
            if (row == null) {
                return false;
            }
            subject.read(() -> this.rewriter.current(definition, row.content(), row.dataVersion()));
            return true;
        }
        if (pass.terms.writes()) {
            // Reading it whole takes too long for a transaction that holds locks.
            subject.owe(true);
            return false;
        }
        final DocumentEntity document = this.entities.find(DocumentEntity.class, subject.id);
        if (document == null) {
            return false;
        }
        try {
            final JsonNode whole = this.assembled(document, definition);
            subject.read(() -> whole);
            return true;
        } catch (final DataAccessException | PersistenceException database) {
            throw database;
        } catch (final RuntimeException | LinkageError | AssertionError | StackOverflowError failure) {
            LOG.warn("Document {} could not be read; its rows in other documents are owed", subject.id, failure);
            subject.owe(false);
            return false;
        }
    }

    /**
     * Lets one document follow and stores it if it changed.
     *
     * @param <T>    the content type
     * @param pass   the pass
     * @param type   its type
     * @param id     the document, held by this transaction if the pass writes
     * @param row    how it is stored
     * @param steps  the steps to take
     * @param failed receives the owners whose steps failed
     * @return how it went for the other owners
     */
    @NotNull
    private <T> FollowerWork.Answer follow(@NotNull final Pass pass, @NotNull final DocumentDefinition<T> type,
                                           @NotNull final UUID id, @NotNull final FollowingStore.Row row,
                                           @NotNull final List<FollowerWork.Step<T, ?>> steps,
                                           @NotNull final Set<UUID> failed) {
        final FollowerWork.Followed followed = this.work.follow(pass.terms, pass.projectId, pass.enabled, type, id,
                row, steps);
        failed.addAll(followed.failed());
        if (followed.answer() != FollowerWork.Answer.CARES || !pass.terms.writes()) {
            return followed.answer();
        }
        try {
            pass.stored.add(this.store.within(() -> this.store(pass, type, id, followed)));
            return FollowerWork.Answer.CARES;
        } catch (final TransactionLost lost) {
            throw lost;
        } catch (final RuntimeException | LinkageError | AssertionError | StackOverflowError failure) {
            LOG.warn("Document {} of {} could not be stored in step with its owners; its rows are owed", id,
                    type.type().id(), failure);
            this.entities.detach(this.entities.getReference(DocumentEntity.class, id));
            return FollowerWork.Answer.LATER;
        }
    }

    /**
     * Stores the new content of a following document like any change of content, without an edit's checks.
     *
     * @param pass     the pass
     * @param type     its type
     * @param id       the document, held by this transaction
     * @param followed what it becomes
     * @return the document as stored
     */
    @NotNull
    private DocumentEntity store(@NotNull final Pass pass, @NotNull final DocumentDefinition<?> type,
                                 @NotNull final UUID id, @NotNull final FollowerWork.Followed followed) {
        final JsonNode after = Objects.requireNonNull(followed.after(), "after");
        final DocumentProgress.Computed measured = Objects.requireNonNull(followed.measured(), "measured");
        final Instant now = this.clock.instant();
        final UUID userId = pass.cause.userId();
        this.store.store(id, type.currentVersion().getVersion(), JsonText.write(after), measured.progress(),
                measured.work(), now, userId);
        DocumentEntity saved = this.entities.find(DocumentEntity.class, id);
        if (saved.version() != this.store.read(pass.projectId, id).orElseThrow().version()) {
            // The write that is about to commit changed this document too; its own copy keeps the state it stored.
            this.entities.detach(saved);
            saved = this.entities.find(DocumentEntity.class, id);
        }
        this.references.indexWholeAtOnce(saved, type, after);
        this.journal.record(saved, followed.before(), after, ContentChangeKind.EDIT, userId == null ? null
                : this.entities.find(UserEntity.class, userId), now);
        this.activity.followed(saved, pass.cause, now);
        return saved;
    }

    /**
     * Finds the installed definition of a type.
     *
     * @param moduleId the id of its module
     * @param typeName its name
     * @param enabled  the modules the project uses
     * @return the definition, or {@code null} if no active module the project uses has it
     */
    @Nullable
    private DocumentDefinition<?> definition(@NotNull final String moduleId, @NotNull final String typeName,
                                             @NotNull final Set<ModuleId> enabled) {
        final ModuleId module = ModuleId.of(moduleId);
        return !enabled.contains(module) ? null : this.registry.find(module).map(InstalledModule::definition)
                .map(ModuleDefinition::documents).<DocumentDefinition<?>>flatMap(types -> types.stream()
                        .filter(type -> type.type().name().equals(typeName)).findFirst()).orElse(null);
    }

    /**
     * Puts the content of a document stored in parts together.
     *
     * @param document   the document
     * @param definition its type's definition
     * @return its content in the current data version
     * @throws RuntimeException if it cannot be read
     */
    @NotNull
    private JsonNode assembled(@NotNull final DocumentEntity document,
                               @NotNull final DocumentDefinition<?> definition) {
        final int current = definition.currentVersion().getVersion();
        if (document.dataVersion() > current) {
            throw new IllegalStateException("The content is stored by a newer version of its module");
        }
        final JsonNode head = JsonText.read(document.content());
        return this.parted.assemble(document, definition, document.dataVersion() < current
                ? this.migrator.migrateHead(definition, head, document.dataVersion()) : head);
    }

    /**
     * Names an installed module and its version.
     *
     * @param module the module
     * @return the id and the version, or a question mark if the module is not active
     */
    @NotNull
    private String versionOf(@NotNull final ModuleId module) {
        return module.value() + "@" + this.registry.find(module).map(InstalledModule::definition)
                .map(found -> found.version().toString()).orElse("?");
    }

    /**
     * What is known of an owner before the pass.
     *
     * @param moduleId the id of the module whose type it has, or {@code null} if it is not known yet
     * @param typeName the name of its type, or {@code null} if it is not known yet
     * @param before   its content before the write, in the current data version, or {@code null} to follow it whatever
     *                 it said before
     * @param written  whether this transaction wrote the document and so holds it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Owner(@Nullable String moduleId, @Nullable String typeName, @Nullable JsonNode before, boolean written) {

        /**
         * An owner this transaction did not write.
         */
        @NotNull
        static final Owner ASKED = new Owner(null, null, null, false);
    }

    /**
     * What became of a pass.
     *
     * @param soon   the owners that are owed only because somebody else was at work or because they are stored in
     *               parts, so trying again shortly is worth it
     * @param cared  the owners at least one type had to follow
     * @param seen   the following documents the pass looked at
     * @param stored the following documents the pass stored
     * @param cause  who caused it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Result(@NotNull Set<UUID> soon, @NotNull Set<UUID> cared, @NotNull Set<UUID> seen,
                  @NotNull List<DocumentEntity> stored, @NotNull Cause cause) {
    }

    /**
     * What one pass collects.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Pass {

        /**
         * The project.
         */
        @NotNull
        private final UUID projectId;

        /**
         * The modules the project uses.
         */
        @NotNull
        private final Set<ModuleId> enabled;

        /**
         * Who caused it.
         */
        @NotNull
        private final Cause cause;

        /**
         * Whether it writes, and how long it may take.
         */
        @NotNull
        private final Terms terms;

        /**
         * The owners at least one type had to follow.
         */
        @NotNull
        private final Set<UUID> cared = new HashSet<>();

        /**
         * The following documents it looked at.
         */
        @NotNull
        private final Set<UUID> seen = new HashSet<>();

        /**
         * The following documents it stored, each once since one document has one type.
         */
        @NotNull
        private final List<DocumentEntity> stored = new ArrayList<>();

        /**
         * Creates the pass.
         *
         * @param projectId the project
         * @param enabled   the modules the project uses
         * @param cause     who caused it
         * @param terms     whether it writes, and how long it may take
         */
        Pass(@NotNull final UUID projectId, @NotNull final Set<ModuleId> enabled, @NotNull final Cause cause,
             @NotNull final Terms terms) {
            this.projectId = projectId;
            this.enabled = enabled;
            this.cause = cause;
            this.terms = terms;
        }
    }
}
