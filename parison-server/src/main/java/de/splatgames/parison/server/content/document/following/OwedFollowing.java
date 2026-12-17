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
import de.splatgames.parison.server.common.actor.AgentRef;
import de.splatgames.parison.server.common.actor.Attribution;
import de.splatgames.parison.server.common.concurrent.GracefulStop;
import de.splatgames.parison.server.content.document.following.persistence.Cause;
import de.splatgames.parison.server.content.document.following.persistence.DebtStore;
import de.splatgames.parison.server.content.document.following.persistence.FollowingStore;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import jakarta.annotation.PreDestroy;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Settles in the background what a write could not follow before it committed.
 *
 * <p>One owner is settled per transaction. First the pass looks what that takes, without a lock and with patience
 * for slow followers; then it locks and writes the result within {@link #BUDGET}. So a person who saves an owner or a
 * following document never waits for a follower. A few threads share the work; a project never uses more than one of
 * them, so a follower that hangs in one project holds up no other.
 *
 * <p>Where somebody else was at work it tries again a little later, {@value #ATTEMPTS} times, twice as long apart each
 * time. A debt that is left then, or one a module's failure caused, is tried once every ten minutes
 * ({@link #SWEEP}), and whenever its owner is stored again. At the start every project whose modules changed since it
 * was last followed is followed as a whole. What is stored is recorded under the person whose change caused the debt.
 *
 * <p>The component is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class OwedFollowing {

    /**
     * How often an owner is tried while somebody else holds what it needs.
     */
    private static final int ATTEMPTS = 8;

    /**
     * How often an owner goes on at once because a transaction stored a part of what follows it.
     */
    private static final int ROUNDS = 100;

    /**
     * How many projects are settled at the same time.
     */
    private static final int THREADS = 3;

    /**
     * How long one transaction may hold its locks.
     */
    @NotNull
    private static final Duration BUDGET = Duration.ofMillis(250);

    /**
     * How often everything that is still owed is tried again.
     */
    @NotNull
    private static final Duration SWEEP = Duration.ofMinutes(10);

    /**
     * How long the first repetition waits; each further one waits twice as long.
     */
    @NotNull
    private static final Duration PAUSE = Duration.ofMillis(100);

    /**
     * Logs debts that stay.
     */
    private static final Logger LOG = LoggerFactory.getLogger(OwedFollowing.class);

    /**
     * Reads projects and documents.
     */
    @NotNull
    private final FollowingStore store;

    /**
     * Reads the debts.
     */
    @NotNull
    private final DebtStore debts;

    /**
     * Finds who caused a debt.
     */
    @NotNull
    private final UserRepository users;

    /**
     * Follows owners.
     */
    @NotNull
    private final FollowingPass pass;

    /**
     * Settles one owner at a time.
     */
    @NotNull
    private final TransactionTemplate transactions;

    /**
     * The threads that settle the debts.
     */
    @NotNull
    private final ScheduledThreadPoolExecutor worker;

    /**
     * The tasks that are due, by project; a project is in it while one of its tasks waits or runs.
     */
    @NotNull
    private final Map<UUID, Deque<Runnable>> due = new HashMap<>();

    /**
     * How many tasks wait or run.
     */
    private int pending;

    /**
     * Creates the component; it starts with the server.
     *
     * @param store        reads projects and documents
     * @param debts        reads the debts
     * @param pass         follows owners
     * @param users        finds who caused a debt
     * @param transactions settles one owner at a time
     * @throws NullPointerException if an argument is {@code null}
     */
    OwedFollowing(@NotNull final FollowingStore store, @NotNull final DebtStore debts,
                  @NotNull final FollowingPass pass, @NotNull final UserRepository users,
                  @NotNull final PlatformTransactionManager transactions) {
        this.store = Objects.requireNonNull(store, "store");
        this.debts = Objects.requireNonNull(debts, "debts");
        this.users = Objects.requireNonNull(users, "users");
        this.pass = Objects.requireNonNull(pass, "pass");
        this.transactions = new TransactionTemplate(Objects.requireNonNull(transactions, "transactions"));
        this.worker = new ScheduledThreadPoolExecutor(THREADS, Thread.ofPlatform().daemon()
                .name("owed-following-", 0).factory());
    }

    /**
     * Takes up what an earlier run of the server left, and follows projects whose modules changed.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        this.submit(null, Duration.ZERO, () -> {
            this.transactions.executeWithoutResult(status -> {
                this.store.forget(!this.pass.possible());
                this.debts.forget();
            });
            if (this.pass.possible()) {
                for (final UUID project : this.store.projects()) {
                    this.submit(project, Duration.ZERO, () -> this.project(project, true, 1));
                }
            }
        });
        final ScheduledFuture<?> _ = this.worker.scheduleWithFixedDelay(this::sweep, SWEEP.toMillis(),
                SWEEP.toMillis(), TimeUnit.MILLISECONDS);
    }

    /**
     * Tries everything that is still owed once, in the background.
     */
    void sweep() {
        if (!this.pass.possible()) {
            return;
        }
        this.submit(null, Duration.ZERO, () -> this.debts.projects().forEach(project -> this.submit(project,
                Duration.ZERO, () -> this.project(project, false, ATTEMPTS))));
    }

    /**
     * Follows everything a project is owed, soon and in the background.
     *
     * @param projectId the project
     * @throws NullPointerException if {@code projectId} is {@code null}
     */
    void project(@NotNull final UUID projectId) {
        Objects.requireNonNull(projectId, "projectId");
        this.submit(projectId, Duration.ZERO, () -> this.project(projectId, false, 1));
    }

    /**
     * Follows some owners, soon and in the background.
     *
     * @param projectId the project
     * @param owners    the owners
     */
    void owners(@NotNull final UUID projectId, @NotNull final Set<UUID> owners) {
        this.each(projectId, owners, Cause.SERVER, 1);
    }

    /**
     * Records what a transaction that committed could not record itself, and follows it.
     *
     * @param projectId the project
     * @param owners    the documents it wrote
     * @param all       whether the whole project is owed
     * @param userId    the person who caused it, or {@code null}
     */
    void unrecorded(@NotNull final UUID projectId, @NotNull final Set<UUID> owners, final boolean all,
                    @Nullable final UUID userId) {
        this.record(projectId, Set.copyOf(owners), all, Cause.acting(userId), 1);
    }

    /**
     * Follows owners again if a following document was added while they were followed, which neither of the two
     * transactions could see.
     *
     * @param projectId the project
     * @param owners    the owners
     * @param seen      the following documents they were followed in
     * @param cause     who caused it
     */
    void unseen(@NotNull final UUID projectId, @NotNull final Set<UUID> owners, @NotNull final Set<UUID> seen,
                @NotNull final Cause cause) {
        this.submit(projectId, Duration.ZERO, () -> {
            if (!seen.containsAll(this.pass.followers(projectId))) {
                this.each(projectId, owners, cause, 1);
            }
        });
    }

    /**
     * Waits until nothing is left to do, for tests.
     *
     * @param timeout how long to wait at most
     * @return whether the threads are idle
     * @throws InterruptedException if the waiting thread is interrupted
     */
    public boolean awaitIdle(@NotNull final Duration timeout) throws InterruptedException {
        final long end = System.nanoTime() + timeout.toNanos();
        synchronized (this) {
            while (this.pending > 0) {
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
     * Stops the threads; what is left stays owed for the next start.
     */
    @PreDestroy
    public void close() {
        GracefulStop.stop(this.worker, "following of owed documents");
    }

    /**
     * Turns the debt of a whole project into one per document, and settles every debt of the project.
     *
     * @param projectId the project
     * @param compare   whether the project is also followed as a whole if its modules changed
     * @param attempt   the number of the attempt each owner starts with, from 1
     */
    private void project(@NotNull final UUID projectId, final boolean compare, final int attempt) {
        this.each(projectId, Objects.requireNonNull(this.transactions.execute(status -> {
            final List<DebtStore.Debt> whole = this.debts.owedAll(projectId);
            final String modules = this.pass.modules(projectId);
            if (!whole.isEmpty() || (compare && this.store.followedWith(projectId).filter(modules::equals)
                    .isEmpty())) {
                this.debts.oweAgain(projectId, this.store.documents(projectId),
                        whole.isEmpty() ? Cause.SERVER : whole.getLast().cause());
                this.store.followedWith(projectId, modules);
                this.debts.settled(whole.stream().map(DebtStore.Debt::id).toList());
            }
            return this.debts.documents(projectId);
        }), "documents"), Cause.SERVER, attempt);
    }

    /**
     * Follows owners one by one.
     *
     * @param projectId the project
     * @param owners    the owners
     * @param cause     who caused it, for an owner that is owed nothing
     * @param attempt   the number of the attempt each starts with, from 1
     */
    private void each(@NotNull final UUID projectId, @NotNull final Collection<UUID> owners,
                      @NotNull final Cause cause, final int attempt) {
        owners.forEach(owner -> this.submit(projectId, Duration.ZERO, () -> this.settle(projectId, owner, cause,
                attempt, 1)));
    }

    /**
     * Records what is owed and follows it, trying again when that fails.
     *
     * @param projectId the project
     * @param owners    the documents that are owed
     * @param all       whether the whole project is owed
     * @param cause     who caused it
     * @param attempt   the number of this attempt, from 1
     */
    private void record(@NotNull final UUID projectId, @NotNull final Set<UUID> owners, final boolean all,
                        @NotNull final Cause cause, final int attempt) {
        this.submit(projectId, PAUSE.multipliedBy(1L << (attempt - 1)), () -> {
            try {
                this.transactions.executeWithoutResult(status -> {
                    this.debts.owe(projectId, owners, cause);
                    if (all) {
                        this.debts.oweAll(projectId, cause);
                    }
                });
            } catch (final RuntimeException failed) {
                if (attempt >= ATTEMPTS) {
                    throw failed;
                }
                LOG.debug("What project {} is owed could not be recorded, attempt {}", projectId, attempt, failed);
                this.record(projectId, owners, all, cause, attempt + 1);
                return;
            }
            this.project(projectId, false, 1);
        });
    }

    /**
     * Follows one owner, and again if it met somebody else at work or the time was up.
     *
     * @param projectId the project
     * @param owner     the owner
     * @param otherwise who caused it if the owner is owed nothing
     * @param attempt   how often it was tried in vain, with this time
     * @param round     how often it went on because a part was stored, from 1
     */
    private void settle(@NotNull final UUID projectId, @NotNull final UUID owner, @NotNull final Cause otherwise,
                        final int attempt, final int round) {
        boolean again;
        boolean further = false;
        try {
            final Cause cause = this.debts.cause(owner).orElse(otherwise);
            final UserEntity person = cause.userId() == null ? null
                    : this.users.findById(cause.userId()).orElse(null);
            final FollowingPass.Result result = person == null ? this.settle(projectId, owner, Cause.SERVER)
                    : ActingAs.call(new Actor(person, agent(cause.agent())), () -> this.settle(projectId, owner,
                            cause));
            again = !result.soon().isEmpty();
            further = !result.stored().isEmpty() && round < ROUNDS;
        } catch (final RuntimeException failed) {
            LOG.warn("Document {} of project {} could not be followed, attempt {}", owner, projectId, attempt, failed);
            again = true;
        }
        if (!again) {
            return;
        }
        if (further) {
            this.submit(projectId, Duration.ZERO, () -> this.settle(projectId, owner, otherwise, attempt, round + 1));
        } else if (attempt < ATTEMPTS) {
            this.submit(projectId, PAUSE.multipliedBy(1L << (attempt - 1)), () -> this.settle(projectId, owner,
                    otherwise, attempt + 1, round));
        } else {
            LOG.info("Document {} of project {} stays owed; it is tried again every {}", owner, projectId, SWEEP);
        }
    }

    /**
     * Follows one owner: looks first, then locks and writes.
     *
     * @param projectId the project
     * @param owner     the owner
     * @param cause     who caused it, acting on this thread
     * @return what became of it
     */
    @NotNull
    private FollowingPass.Result settle(@NotNull final UUID projectId, @NotNull final UUID owner,
                                        @NotNull final Cause cause) {
        final Map<UUID, FollowingPass.Owner> asked = Map.of(owner, FollowingPass.Owner.ASKED);
        final Terms looking = Terms.looking();
        this.pass.run(projectId, asked, cause, looking);
        return Objects.requireNonNull(this.transactions.execute(status -> this.store.impatiently(() -> {
            final FollowingPass.Result result = this.pass.run(projectId, asked, cause, looking.writing(BUDGET));
            this.pass.announce(result);
            return result;
        })), "result");
    }

    /**
     * Returns the agent a debt was caused by.
     *
     * @param agent the agent as the debt names it
     * @return the agent, or {@code null} if the person acted alone
     */
    @Nullable
    private static AgentRef agent(@NotNull final Attribution agent) {
        // Only the rows it writes name it; it is granted nothing.
        return agent.connectionId() == null ? null : new AgentRef(agent.connectionId(),
                Objects.requireNonNull(agent.name()), false, "", agent.callId(), true);
    }

    /**
     * Hands a task to the threads; those of one project run one after the other.
     *
     * @param projectId the project, or {@code null} for a task that stands alone
     * @param delay     how long it waits
     * @param task      the task
     */
    private void submit(@Nullable final UUID projectId, @NotNull final Duration delay, @NotNull final Runnable task) {
        synchronized (this) {
            this.pending++;
        }
        final Runnable counted = () -> {
            try {
                task.run();
            } catch (final RuntimeException failed) {
                LOG.warn("Documents that follow others could not be brought in step; they stay owed", failed);
            } finally {
                this.done();
            }
        };
        try {
            final ScheduledFuture<?> _ = this.worker.schedule(projectId == null ? counted
                    : () -> this.queue(projectId, counted), delay.toMillis(), TimeUnit.MILLISECONDS);
        } catch (final RejectedExecutionException stopping) {
            LOG.debug("The server is stopping; what is owed is followed at the next start", stopping);
            this.done();
        }
    }

    /**
     * Puts a task behind the others of its project.
     *
     * @param projectId the project
     * @param task      the task
     */
    private void queue(@NotNull final UUID projectId, @NotNull final Runnable task) {
        synchronized (this) {
            final Deque<Runnable> waiting = this.due.get(projectId);
            if (waiting != null) {
                waiting.add(task);
                return;
            }
            this.due.put(projectId, new ArrayDeque<>(List.of(task)));
        }
        this.next(projectId);
    }

    /**
     * Runs the next task of a project and lets other projects go first before the one after it.
     *
     * @param projectId the project
     */
    private void next(@NotNull final UUID projectId) {
        final Runnable task;
        synchronized (this) {
            task = this.due.get(projectId).poll();
            if (task == null) {
                this.due.remove(projectId);
                return;
            }
        }
        try {
            task.run();
        } finally {
            try {
                this.worker.execute(() -> this.next(projectId));
            } catch (final RejectedExecutionException stopping) {
                LOG.debug("The server is stopping; what is owed is followed at the next start", stopping);
            }
        }
    }

    /**
     * Notes that a task ended.
     */
    private synchronized void done() {
        this.pending--;
        this.notifyAll();
    }
}
