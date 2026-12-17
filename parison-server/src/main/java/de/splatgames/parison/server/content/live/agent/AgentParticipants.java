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

package de.splatgames.parison.server.content.live.agent;

import de.splatgames.parison.server.common.actor.ActingAs;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.actor.AgentRef;
import de.splatgames.parison.server.content.live.service.LiveAnswer;
import de.splatgames.parison.server.content.live.service.LiveConnection;
import de.splatgames.parison.server.content.live.service.LiveHub;
import de.splatgames.parison.server.content.live.service.LiveRefused;
import de.splatgames.parison.server.content.live.service.LiveScheduler;
import de.splatgames.parison.server.content.live.service.LiveTransport;
import de.splatgames.parison.server.content.live.service.access.LiveAgent;
import de.splatgames.parison.server.content.live.service.access.LiveDocumentAccess;
import de.splatgames.parison.server.content.live.service.access.LivePerson;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The agents working in documents right now, each as one in-process participant of the live channel.
 *
 * <p>Each agent connection that works gets one {@link LiveConnection} of its own, opened on the {@link LiveHub} with
 * a transport that receives nothing (the agent reads documents through its tools, not through the channel). The
 * participant is the person with the agent attached ({@link LivePerson#agent()}), and its participant key is the
 * agent's connection id, so the hub keeps it apart from the person's own tabs everywhere: presence, notices,
 * operation ids, budgets and per-person limits.
 *
 * <h2>Presence</h2>
 *
 * <p>Every {@link #working} and {@link #submit} joins the document if needed and starts the document's quiet time
 * again; a document the agent has not worked on for {@link #PRESENCE} is left, and when the agent has no document
 * left its connection ends. One timer per agent fires at the earliest end. An agent holds at most as many documents
 * as a connection may subscribe to; working on one more leaves the one worked on longest ago. A connection the hub
 * closed (its person was disabled, the server stops) is opened again on the agent's next call.
 *
 * <h2>Attribution</h2>
 *
 * <p>Each submitted operation is applied on the caller's thread with the agent bound as the acting
 * {@link Actor} ({@link ActingAs}), so what it stores is written down with the person, the agent's connection, its name
 * and the tool call.
 *
 * <h2>Thread safety</h2>
 *
 * <p>Thread-safe. Each agent's bookkeeping has its own monitor, held while its connection joins or leaves documents,
 * never while an operation is applied, so one agent's calls on two documents run side by side. The hub never calls
 * back into this class.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class AgentParticipants implements AgentLive, AgentPresence, AutoCloseable {

    /**
     * How long an agent stays in a document's presence after its last call there.
     */
    @NotNull
    public static final Duration PRESENCE = Duration.ofMinutes(2);

    /**
     * How often a call's documents are joined at most while the agent's session keeps being replaced.
     */
    private static final int JOIN_PASSES = 3;

    /**
     * The hub the agents join.
     */
    @NotNull
    private final LiveHub hub;

    /**
     * The clock and timer of the live channel.
     */
    @NotNull
    private final LiveScheduler scheduler;

    /**
     * Finds the project of a document.
     */
    @NotNull
    private final DocumentProjects projects;

    /**
     * How long an agent stays after its last call.
     */
    @NotNull
    private final Duration window;

    /**
     * The working agents by connection id.
     */
    @NotNull
    private final Map<UUID, Session> sessions = new ConcurrentHashMap<>();

    /**
     * Creates the participants with the quiet time of {@link #PRESENCE}.
     *
     * @param hub       the hub the agents join
     * @param scheduler the live channel's clock and timer
     * @param projects  finds the project of a document
     * @throws NullPointerException if an argument is {@code null}
     */
    public AgentParticipants(@NotNull final LiveHub hub,
                             @NotNull final LiveScheduler scheduler,
                             @NotNull final DocumentProjects projects) {
        this(hub, scheduler, projects, PRESENCE);
    }

    /**
     * Creates the participants.
     *
     * @param hub       the hub the agents join
     * @param scheduler the live channel's clock and timer
     * @param projects  finds the project of a document
     * @param window    how long an agent stays in a document's presence after its last call there
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if {@code window} is not positive
     */
    public AgentParticipants(@NotNull final LiveHub hub,
                             @NotNull final LiveScheduler scheduler,
                             @NotNull final DocumentProjects projects,
                             @NotNull final Duration window) {
        this.hub = Objects.requireNonNull(hub, "hub");
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.projects = Objects.requireNonNull(projects, "projects");
        this.window = Objects.requireNonNull(window, "window");
        if (window.isNegative() || window.isZero()) {
            throw new IllegalArgumentException("An agent's quiet time must be positive: " + window);
        }
    }

    /**
     * Submits operations on a document, each through the live channel's own path, in order, stopping at the first
     * refusal.
     *
     * @param actor      the agent and its person
     * @param documentId the document
     * @param ops        the operations, applied in order
     * @return what became of each operation, in the order given
     * @throws IllegalArgumentException if {@code actor} has no agent
     * @throws NullPointerException     if an argument or an operation is {@code null}
     */
    @NotNull
    @Override
    public LiveSubmitResult submit(@NotNull final Actor actor,
                                   @NotNull final UUID documentId,
                                   @NotNull final List<SubmittedOp> ops) {
        final AgentRef agent = agentOf(actor);
        Objects.requireNonNull(documentId, "documentId");
        final List<SubmittedOp> given = List.copyOf(ops);
        final UUID projectId = this.projects.projectOf(documentId);
        final LiveConnection connection = projectId == null ? null : this.join(actor, projectId, documentId);
        final List<LiveSubmitResult.Outcome> outcomes = new ArrayList<>(given.size());
        String stop = connection == null ? "not-found" : null;
        for (final SubmittedOp op : given) {
            if (stop != null) {
                outcomes.add(new LiveSubmitResult.Outcome(false, stop, null));
                continue;
            }
            final LiveConnection joined = Objects.requireNonNull(connection);
            // The op is applied on this thread; binding the actor makes everything it stores (parts, revisions,
            // strokes) carry the agent, its connection and the tool call, whatever the caller's sign-in is.
            final LiveAnswer answer = ActingAs.call(actor, () -> this.hub.submit(joined, documentId, op.kind(),
                    op.data(), agent));
            outcomes.add(new LiveSubmitResult.Outcome(answer.applied(), answer.reason(), answer.echo()));
            if (!answer.applied()) {
                stop = "skipped";
            }
        }
        if (connection != null && !given.isEmpty()) {
            // The quiet time counts from the last operation, not from the join before the first.
            this.touch(agent.connectionId(), documentId);
        }
        return new LiveSubmitResult(outcomes);
    }

    /**
     * Runs a call whose operations are stored in its own transaction and broadcast after the commit; see
     * {@link AgentLive#together}.
     *
     * <p>The agent joins each document as {@link #submit} does; a document it cannot reach refuses its operations as
     * {@code not-found}. The hub then holds the documents' live operations back while the call runs.
     *
     * @param <T>         what the work returns
     * @param actor       the agent and its person
     * @param documentIds the documents whose operations the call stores
     * @param work        the call
     * @return what the work returned
     * @throws IllegalArgumentException if {@code actor} has no agent
     */
    @Nullable
    @Override
    public <T> T together(@NotNull final Actor actor,
                          @NotNull final Collection<UUID> documentIds,
                          @NotNull final Function<Staging, T> work) {
        final AgentRef agent = agentOf(actor);
        Objects.requireNonNull(work, "work");
        final Set<UUID> documents = new TreeSet<>(documentIds);
        final Set<UUID> joined = new TreeSet<>();
        LiveConnection connection = null;
        for (int pass = 0; pass < JOIN_PASSES; pass++) {
            joined.clear();
            connection = null;
            boolean replaced = false;
            for (final UUID documentId : documents) {
                final UUID projectId = this.projects.projectOf(documentId);
                final LiveConnection now = projectId == null ? null : this.join(actor, projectId, documentId);
                if (now == null) {
                    continue;
                }
                replaced |= connection != null && connection != now;
                connection = now;
                joined.add(documentId);
            }
            if (!replaced) {
                break;
            }
            // The session was replaced while joining, as for a renamed agent: the documents joined before belong to
            // the connection the hub ended, so they are joined again on the new one.
        }
        if (connection == null) {
            return work.apply((documentId, op) -> {
                throw new LiveRefused("not-found");
            });
        }
        try {
            return this.hub.together(connection, agent, joined, batch -> work.apply((documentId, op) -> {
                if (!joined.contains(Objects.requireNonNull(documentId, "documentId"))) {
                    throw new LiveRefused(documents.contains(documentId) ? "not-found" : "not-subscribed");
                }
                // Binding the actor makes everything the operation stores carry the agent, its connection and the
                // tool call, whatever the caller's sign-in is.
                return ActingAs.call(actor, () -> batch.store(documentId, op.kind(), op.data()));
            }));
        } finally {
            for (final UUID documentId : joined) {
                this.touch(agent.connectionId(), documentId);
            }
        }
    }

    /**
     * Shows the agent in a document's presence and starts its quiet time again.
     *
     * @param actor      the agent and its person
     * @param projectId  the project of the document
     * @param documentId the document
     * @return {@code true} if the agent shows there now
     * @throws IllegalArgumentException if {@code actor} has no agent
     * @throws NullPointerException     if an argument is {@code null}
     */
    @Override
    public boolean working(@NotNull final Actor actor, @NotNull final UUID projectId, @NotNull final UUID documentId) {
        return this.join(actor, projectId, documentId) != null;
    }

    /**
     * Takes an agent out of every document at once and ends its connection.
     *
     * @param connectionId the agent's connection
     * @throws NullPointerException if {@code connectionId} is {@code null}
     */
    @Override
    public void gone(@NotNull final UUID connectionId) {
        final Session session = this.sessions.remove(Objects.requireNonNull(connectionId, "connectionId"));
        if (session != null) {
            synchronized (session) {
                session.retire(this.hub);
            }
        }
    }

    /**
     * Takes every agent out of every document, as when the server stops.
     */
    @Override
    public void close() {
        for (final UUID connectionId : List.copyOf(this.sessions.keySet())) {
            this.gone(connectionId);
        }
    }

    /**
     * Joins a document for an agent, opening its connection if needed, and starts the document's quiet time.
     *
     * @param actor      the agent and its person
     * @param projectId  the project
     * @param documentId the document
     * @return the agent's connection, or {@code null} if the document was not joined
     */
    @Nullable
    private LiveConnection join(@NotNull final Actor actor,
                                @NotNull final UUID projectId,
                                @NotNull final UUID documentId) {
        final AgentRef agent = agentOf(actor);
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(documentId, "documentId");
        final LivePerson participant = participantOf(actor.person(), agent);
        while (true) {
            final Session session = this.sessions.computeIfAbsent(agent.connectionId(), id -> new Session());
            synchronized (session) {
                if (session.retired) {
                    // Taken out by gone() or its last quiet time between the lookup and the monitor; start afresh.
                    continue;
                }
                LiveConnection connection = session.connection;
                if (connection == null || connection.isClosed() || !participant.equals(session.participant)) {
                    if (connection != null) {
                        // A renamed agent, or a connection the hub ended: the others see the new one only.
                        this.hub.end(connection);
                    }
                    session.documents.clear();
                    session.participant = participant;
                    connection = this.hub.open(new Nowhere(), participant, "agent:" + agent.connectionId());
                    session.connection = connection;
                    if (connection == null) {
                        this.forget(agent.connectionId(), session);
                        return null;
                    }
                }
                if (!session.documents.containsKey(documentId)
                        && session.documents.size() >= this.hub.limits().subscriptions()) {
                    final Iterator<UUID> eldest = session.documents.keySet().iterator();
                    final UUID left = eldest.next();
                    eldest.remove();
                    this.hub.part(connection, left);
                }
                final LiveDocumentAccess access = this.hub.join(connection, projectId, documentId);
                if (access == LiveDocumentAccess.NONE) {
                    session.documents.remove(documentId);
                    if (session.documents.isEmpty()) {
                        this.forget(agent.connectionId(), session);
                    }
                    return null;
                }
                session.documents.remove(documentId);
                session.documents.put(documentId, this.scheduler.now());
                this.plan(agent.connectionId(), session);
                return connection;
            }
        }
    }

    /**
     * Starts a document's quiet time again, if the agent still shows there.
     *
     * @param connectionId the agent's connection
     * @param documentId   the document
     */
    private void touch(@NotNull final UUID connectionId, @NotNull final UUID documentId) {
        final Session session = this.sessions.get(connectionId);
        if (session == null) {
            return;
        }
        synchronized (session) {
            if (!session.retired && session.documents.remove(documentId) != null) {
                session.documents.put(documentId, this.scheduler.now());
            }
        }
    }

    /**
     * Sets the agent's timer to the end of its oldest document's quiet time, unless it is set already.
     *
     * <p>Called with the session's monitor held.
     *
     * @param connectionId the agent's connection
     * @param session      the agent's bookkeeping
     */
    private void plan(@NotNull final UUID connectionId, @NotNull final Session session) {
        if (session.timer != null || session.documents.isEmpty()) {
            return;
        }
        final Instant first = session.documents.values().iterator().next();
        final Duration delay = Duration.between(this.scheduler.now(), first.plus(this.window));
        session.timer = this.scheduler.schedule(() -> this.expire(connectionId, session),
                delay.isNegative() ? Duration.ZERO : delay);
    }

    /**
     * Leaves the documents whose quiet time is over, ends the connection when none is left, and sets the timer for
     * the next one.
     *
     * @param connectionId the agent's connection
     * @param session      the agent's bookkeeping, as it was when the timer was set
     */
    private void expire(@NotNull final UUID connectionId, @NotNull final Session session) {
        synchronized (session) {
            session.timer = null;
            if (session.retired) {
                return;
            }
            final Instant now = this.scheduler.now();
            final Iterator<Map.Entry<UUID, Instant>> documents = session.documents.entrySet().iterator();
            while (documents.hasNext()) {
                final Map.Entry<UUID, Instant> entry = documents.next();
                if (now.isBefore(entry.getValue().plus(this.window))) {
                    // Kept in order of the last call, so every later document is younger still.
                    break;
                }
                documents.remove();
                final LiveConnection connection = session.connection;
                if (connection != null) {
                    this.hub.part(connection, entry.getKey());
                }
            }
            if (session.documents.isEmpty()) {
                this.forget(connectionId, session);
            } else {
                this.plan(connectionId, session);
            }
        }
    }

    /**
     * Ends an agent's connection and drops its bookkeeping. Called with the session's monitor held.
     *
     * @param connectionId the agent's connection
     * @param session      the agent's bookkeeping
     */
    private void forget(@NotNull final UUID connectionId, @NotNull final Session session) {
        session.retire(this.hub);
        this.sessions.remove(connectionId, session);
    }

    /**
     * Returns the agent of an actor.
     *
     * @param actor the actor
     * @return the agent
     * @throws NullPointerException     if {@code actor} is {@code null}
     * @throws IllegalArgumentException if no agent acts
     */
    @NotNull
    private static AgentRef agentOf(@NotNull final Actor actor) {
        final AgentRef agent = Objects.requireNonNull(actor, "actor").agent();
        if (agent == null) {
            throw new IllegalArgumentException("Only an agent joins a document from inside the server");
        }
        return agent;
    }

    /**
     * Returns the participant an agent is on the live channel: its person, with the agent and its connection as the
     * participant key.
     *
     * @param person the person the agent acts for
     * @param agent  the agent
     * @return the participant
     */
    @NotNull
    static LivePerson participantOf(@NotNull final UserEntity person, @NotNull final AgentRef agent) {
        return new LivePerson(person.id(), person.username(), person.displayName(), agent.connectionId(),
                new LiveAgent(agent.connectionId(), agent.name(), agent.ownParticipant()));
    }

    /**
     * Finds the project a document belongs to.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    public interface DocumentProjects {

        /**
         * Returns the project of a document.
         *
         * @param documentId the document
         * @return the project, or {@code null} if the document does not exist
         */
        @Nullable
        UUID projectOf(@NotNull final UUID documentId);
    }

    /**
     * One working agent: its connection and the documents it shows in, oldest call first.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Session {

        /**
         * The documents the agent shows in, by the instant of its last call there, oldest first.
         */
        @NotNull
        private final LinkedHashMap<UUID, Instant> documents = new LinkedHashMap<>();

        /**
         * The participant the connection was opened as; {@code null} before the first.
         */
        @Nullable
        private LivePerson participant;

        /**
         * The agent's connection; {@code null} before the first or after the hub refused one.
         */
        @Nullable
        private LiveConnection connection;

        /**
         * Cancels the pending timer; {@code null} when none is set.
         */
        @Nullable
        private Runnable timer;

        /**
         * Whether the session was dropped; a dropped session is never used again.
         */
        private boolean retired;

        /**
         * Creates the bookkeeping of an agent that works nowhere yet.
         */
        Session() {
            // Nothing joined yet.
        }

        /**
         * Ends the connection, cancels the timer and marks the session dropped. Called with its monitor held.
         *
         * @param hub the hub the connection belongs to
         */
        void retire(@NotNull final LiveHub hub) {
            this.retired = true;
            if (this.timer != null) {
                this.timer.run();
                this.timer = null;
            }
            if (this.connection != null) {
                hub.end(this.connection);
                this.connection = null;
            }
            this.documents.clear();
        }
    }

    /**
     * The transport of an agent's connection: the agent receives nothing over it, so every message is dropped as
     * sent and the queue never fills.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Nowhere implements LiveTransport {

        /**
         * Creates the transport.
         */
        Nowhere() {
            // No state.
        }

        /**
         * Drops a message and reports it sent.
         *
         * @param text     the message
         * @param callback told that it was sent
         */
        @Override
        public void send(@NotNull final String text, @NotNull final Callback callback) {
            callback.done(true);
        }

        /**
         * Does nothing; there is no socket to close.
         *
         * @param code   the close code
         * @param reason the reason
         */
        @Override
        public void close(final int code, @NotNull final String reason) {
            // Nothing to close.
        }
    }
}
