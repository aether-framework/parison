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

import de.splatgames.parison.server.common.actor.ActingAs;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.change.DocumentWritten;
import de.splatgames.parison.server.content.document.following.persistence.Cause;
import de.splatgames.parison.server.content.document.following.persistence.DebtStore;
import de.splatgames.parison.server.content.document.following.persistence.FollowingStore;
import de.splatgames.parison.server.content.document.following.persistence.TransactionLost;
import de.splatgames.parison.server.content.document.persistence.DocumentRepository;
import java.time.Duration;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Follows the content every transaction writes, once, right before it commits.
 *
 * <p>The writes are only noted while the transaction runs, so an import of a thousand documents or an agent's call on
 * ten is followed once for all of them, and nothing is locked longer than the commit takes. What cannot be followed
 * is recorded as owed in the same transaction and handed to {@link OwedFollowing} after it: the owners of a document
 * somebody else is storing, everything in a project whose modules changed, and everything when a document of a
 * following type arrives.
 *
 * <p>Following never costs the write more than a moment. It takes no lock it would have to wait for, and all of a
 * transaction's projects together get a budget of time, 250 milliseconds unless {@code parison.following.budget} says
 * otherwise; what is left then is owed too. Whatever fails leaves the write as it is, with one exception: when the
 * database ended the transaction itself, as it may for a deadlock, nothing is stored, and the write fails with
 * {@link TransactionLost} so that its caller hears of it.
 *
 * <p>A server without a module that follows content does nothing here. The component is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class ContentFollowing {

    /**
     * Logs what could not be followed.
     */
    private static final Logger LOG = LoggerFactory.getLogger(ContentFollowing.class);

    /**
     * Keeps failures and locks away from the transaction.
     */
    @NotNull
    private final FollowingStore store;

    /**
     * Follows owners.
     */
    @NotNull
    private final FollowingPass pass;

    /**
     * Settles in the background what is owed.
     */
    @NotNull
    private final OwedFollowing owed;

    /**
     * Writes out what the transaction changed so far.
     */
    @NotNull
    private final DocumentRepository documents;

    /**
     * Writes the debts.
     */
    @NotNull
    private final DebtStore debts;

    /**
     * How long following may hold up one transaction.
     */
    @NotNull
    private final Duration budget;

    /**
     * Creates the component.
     *
     * @param store     keeps failures and locks away from the transaction
     * @param pass      follows owners
     * @param owed      settles in the background what is owed
     * @param documents writes out what the transaction changed so far
     * @param debts     writes the debts
     * @param budget    how long following may hold up one transaction
     * @throws NullPointerException if an argument is {@code null}
     */
    ContentFollowing(@NotNull final FollowingStore store, @NotNull final FollowingPass pass,
                     @NotNull final OwedFollowing owed, @NotNull final DocumentRepository documents,
                     @NotNull final DebtStore debts,
                     @Value("${parison.following.budget:250ms}") @NotNull final Duration budget) {
        this.store = Objects.requireNonNull(store, "store");
        this.pass = Objects.requireNonNull(pass, "pass");
        this.owed = Objects.requireNonNull(owed, "owed");
        this.documents = Objects.requireNonNull(documents, "documents");
        this.debts = Objects.requireNonNull(debts, "debts");
        this.budget = Objects.requireNonNull(budget, "budget");
    }

    /**
     * Notes a write of the current transaction.
     *
     * @param written the write
     */
    @EventListener
    public void written(@NotNull final DocumentWritten written) {
        if (!this.pass.possible()) {
            return;
        }
        final Noted noted = this.noted();
        final Project project = noted.project(written.projectId(), written.userId());
        final FollowingPass.Owner known = project.owners.get(written.documentId());
        if (known == null || !known.written()) {
            // The first state is the one the following documents know; later writes only change what it became.
            project.owners.put(written.documentId(), new FollowingPass.Owner(written.moduleId(), written.typeName(),
                    written.before(), true));
        }
        project.arrived |= written.before() == null && this.pass.follows(written.moduleId(), written.typeName());
    }

    /**
     * Follows owners together with what the current transaction writes, whether or not it writes them.
     *
     * @param projectId the project
     * @param owners    the owners; one the project does not have is passed over
     * @param userId    the person whose action asks for it, or {@code null}
     * @throws IllegalStateException if no transaction is active
     * @throws NullPointerException  if {@code projectId} or {@code owners} is {@code null}
     */
    public void follow(@NotNull final UUID projectId, @NotNull final Collection<UUID> owners,
                       @Nullable final UUID userId) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(owners, "owners");
        if (owners.isEmpty() || !this.pass.possible()) {
            return;
        }
        final Project project = this.noted().project(projectId, userId);
        for (final UUID owner : owners) {
            final FollowingPass.Owner known = project.owners.get(owner);
            // Asked for by name, it is followed whatever it said before.
            project.owners.put(owner, known == null || !known.written() ? FollowingPass.Owner.ASKED
                    : new FollowingPass.Owner(known.moduleId(), known.typeName(), null, true));
        }
    }

    /**
     * Returns what the current transaction wrote so far.
     *
     * @return the notes, followed when it commits
     * @throws IllegalStateException if no transaction is active
     */
    @NotNull
    private Noted noted() {
        final Noted known = (Noted) TransactionSynchronizationManager.getResource(this);
        if (known != null) {
            return known;
        }
        final Noted noted = new Noted(ActingAs.bound().orElse(null));
        TransactionSynchronizationManager.registerSynchronization(noted);
        TransactionSynchronizationManager.bindResource(this, noted);
        return noted;
    }

    /**
     * Follows what one transaction wrote in a project.
     *
     * @param projectId the project
     * @param project   what was written
     * @param terms     how long it may take
     * @throws TransactionLost if the database ended the transaction; nothing else that goes wrong reaches the caller
     */
    private void follow(@NotNull final UUID projectId, @NotNull final Project project, @NotNull final Terms terms) {
        final Cause cause = Cause.acting(project.userId);
        try {
            project.result = this.store.within(() -> {
                if (project.arrived || this.store.followedWith(projectId).filter(this.pass.modules(projectId)::equals)
                        .isEmpty()) {
                    this.debts.oweAll(projectId, cause);
                    project.whole = true;
                }
                return this.pass.run(projectId, project.owners, cause, terms);
            });
        } catch (final TransactionLost lost) {
            throw lost;
        } catch (final RuntimeException | LinkageError | AssertionError | StackOverflowError failed) {
            LOG.warn("The documents that follow {} in project {} could not be brought in step; they are owed",
                    project.owners.keySet(), projectId, failed);
            this.owe(projectId, project, cause);
            return;
        }
        try {
            this.pass.announce(project.result);
        } catch (final RuntimeException failed) {
            LOG.warn("That documents of project {} followed others could not be announced", projectId, failed);
        }
    }

    /**
     * Records that everything a transaction wrote in a project is owed, after following it failed as a whole.
     *
     * @param projectId the project
     * @param project   what was written
     * @param cause     who wrote it
     * @throws TransactionLost if the database ended the transaction
     */
    private void owe(@NotNull final UUID projectId, @NotNull final Project project, @NotNull final Cause cause) {
        try {
            project.whole = this.store.within(() -> {
                this.debts.owe(projectId, project.owners.keySet(), cause);
                if (project.arrived) {
                    this.debts.oweAll(projectId, cause);
                }
                return true;
            });
        } catch (final TransactionLost lost) {
            throw lost;
        } catch (final RuntimeException failed) {
            project.unrecorded = true;
            LOG.error("What documents of project {} are owed could not be recorded; they are followed after the "
                    + "commit, or when they are stored again", projectId, failed);
        }
    }

    /**
     * What one transaction wrote in a project.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Project {

        /**
         * What is known of each document, by its id, in the order they were written first.
         */
        @NotNull
        private final Map<UUID, FollowingPass.Owner> owners = new LinkedHashMap<>();

        /**
         * The person whose action caused the writes, or {@code null}.
         */
        @Nullable
        private UUID userId;

        /**
         * Whether a document of a following type arrived.
         */
        private boolean arrived;

        /**
         * Whether the project owes more than what the result names.
         */
        private boolean whole;

        /**
         * Whether what is owed could not be recorded, so only this server knows it.
         */
        private boolean unrecorded;

        /**
         * What became of it, or {@code null} if it was not followed.
         */
        @Nullable
        private FollowingPass.Result result;

        /**
         * Creates the notes.
         */
        Project() {
            // Filled as the transaction writes.
        }
    }

    /**
     * What one transaction wrote, followed before it commits.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class Noted implements TransactionSynchronization {

        /**
         * Who acts in the transaction, or {@code null} for the signed-in person.
         */
        @Nullable
        private final Actor actor;

        /**
         * What was written, by project.
         */
        @NotNull
        private final Map<UUID, Project> projects = new LinkedHashMap<>();

        /**
         * Whether the notes were bound to the thread when another transaction took it. Work after the commit suspends
         * and resumes too; bound again then, the notes of a finished transaction would swallow those of the next.
         */
        private boolean suspended;

        /**
         * Creates the notes.
         *
         * @param actor who acts in the transaction, or {@code null} for the signed-in person
         */
        Noted(@Nullable final Actor actor) {
            this.actor = actor;
        }

        /**
         * Returns the notes of a project.
         *
         * @param projectId the project
         * @param userId    the person whose action writes there, or {@code null}
         * @return the notes, to add to
         */
        @NotNull
        Project project(@NotNull final UUID projectId, @Nullable final UUID userId) {
            final Project project = this.projects.computeIfAbsent(projectId, id -> new Project());
            if (project.userId == null) {
                project.userId = userId;
            }
            return project;
        }

        /**
         * Makes way for another transaction on the thread.
         */
        @Override
        public void suspend() {
            this.suspended = TransactionSynchronizationManager.unbindResourceIfPossible(ContentFollowing.this) != null;
        }

        /**
         * Takes the thread back.
         */
        @Override
        public void resume() {
            if (this.suspended) {
                this.suspended = false;
                TransactionSynchronizationManager.bindResource(ContentFollowing.this, this);
            }
        }

        /**
         * Follows what was written.
         *
         * @param readOnly whether the transaction only reads
         * @throws TransactionLost  if the database ended the transaction meanwhile
         * @throws RuntimeException if what the transaction itself wrote cannot be stored, as at any commit
         */
        @Override
        public void beforeCommit(final boolean readOnly) {
            if (readOnly) {
                return;
            }
            ContentFollowing.this.documents.flush();
            final Runnable follow = () -> ContentFollowing.this.store.impatiently(() -> {
                final Terms terms = Terms.within(ContentFollowing.this.budget);
                this.projects.forEach((projectId, project) -> ContentFollowing.this.follow(projectId, project, terms));
                return true;
            });
            if (this.actor == null) {
                follow.run();
            } else {
                ActingAs.run(this.actor, follow);
            }
        }

        /**
         * Leaves the thread.
         */
        @Override
        public void beforeCompletion() {
            TransactionSynchronizationManager.unbindResourceIfPossible(ContentFollowing.this);
        }

        /**
         * Hands on what is still owed.
         */
        @Override
        public void afterCommit() {
            this.projects.forEach((projectId, project) -> {
                if (project.whole) {
                    ContentFollowing.this.owed.project(projectId);
                }
                if (project.unrecorded) {
                    ContentFollowing.this.owed.unrecorded(projectId, project.owners.keySet(), project.arrived,
                            project.userId);
                }
                final FollowingPass.Result result = project.result;
                if (result == null) {
                    return;
                }
                if (!result.soon().isEmpty()) {
                    ContentFollowing.this.owed.owners(projectId, result.soon());
                }
                if (!result.cared().isEmpty()) {
                    ContentFollowing.this.owed.unseen(projectId, result.cared(), result.seen(), result.cause());
                }
            });
        }
    }
}
