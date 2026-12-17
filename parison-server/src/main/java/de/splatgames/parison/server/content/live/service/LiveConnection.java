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

package de.splatgames.parison.server.content.live.service;

import de.splatgames.parison.server.content.live.service.access.LiveDocumentAccess;
import de.splatgames.parison.server.content.live.service.access.LivePerson;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * One open live connection: who it belongs to, what it subscribed to, and the messages waiting to be sent to it.
 *
 * <p>The outbound queue is bounded by {@link LiveLimits#queueMessages()} and {@link LiveLimits#queueBytes()}, and at
 * most one send is outstanding on the transport at a time; the next message goes out when the previous one was
 * written. A client that reads too slowly fills the queue, and {@link #enqueue(String)} then refuses, which the hub
 * answers by closing the connection: the client reconnects and catches up, instead of the server holding an unbounded
 * backlog for it.
 *
 * <p>The incoming rate is a token bucket: {@link LiveLimits#burst()} messages at once, refilled at
 * {@link LiveLimits#ratePerSecond()}.
 *
 * <p>The class is thread-safe: the container delivers messages on one thread at a time, while the hub's scheduler
 * sends presence and overviews from others.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LiveConnection {

    /**
     * The connection's id, which other clients see in presence.
     */
    @NotNull
    private final String id;

    /**
     * The person the connection belongs to.
     */
    @NotNull
    private final LivePerson person;

    /**
     * The HTTP session the connection was opened with.
     */
    @NotNull
    private final String sessionId;

    /**
     * The socket below.
     */
    @NotNull
    private final LiveTransport transport;

    /**
     * The bounds.
     */
    @NotNull
    private final LiveLimits limits;

    /**
     * The messages waiting to be sent; guarded by {@code this}.
     */
    @NotNull
    private final ArrayDeque<String> queue = new ArrayDeque<>();

    /**
     * The subscribed documents with what the person may do there.
     */
    @NotNull
    private final Map<UUID, Subscription> subscriptions = new ConcurrentHashMap<>();

    /**
     * The watched projects.
     */
    @NotNull
    private final Set<UUID> watches = ConcurrentHashMap.newKeySet();

    /**
     * The overview last sent per watched project, so an unchanged one is not sent again.
     */
    @NotNull
    private final Map<UUID, String> overviews = new ConcurrentHashMap<>();

    /**
     * The UTF-8 bytes of the messages waiting; guarded by {@code this}.
     */
    private long queuedBytes;

    /**
     * Whether a send is outstanding; guarded by {@code this}.
     */
    private boolean sending;

    /**
     * Whether the queue overflowed or a send failed, after which nothing more is queued; guarded by {@code this}.
     */
    private boolean failed;

    /**
     * Whether the connection is closed; guarded by {@code this}.
     */
    private boolean closed;

    /**
     * The tokens left in the rate bucket; guarded by {@code this}.
     */
    private double tokens;

    /**
     * When the bucket was last refilled; guarded by {@code this}.
     */
    @NotNull
    private Instant refilled;

    /**
     * When the client last sent a message.
     */
    @NotNull
    private volatile Instant lastReceived;

    /**
     * When the client last did something other than a ping: subscribed, sent an operation or presence, watched.
     */
    @NotNull
    private volatile Instant lastActivity;

    /**
     * Creates a connection.
     *
     * @param id        the connection's id
     * @param person    the person
     * @param sessionId the HTTP session
     * @param transport the socket
     * @param limits    the bounds
     * @param now       the instant it opened
     */
    LiveConnection(@NotNull final String id,
                   @NotNull final LivePerson person,
                   @NotNull final String sessionId,
                   @NotNull final LiveTransport transport,
                   @NotNull final LiveLimits limits,
                   @NotNull final Instant now) {
        this.id = Objects.requireNonNull(id, "id");
        this.person = Objects.requireNonNull(person, "person");
        this.sessionId = Objects.requireNonNull(sessionId, "sessionId");
        this.transport = Objects.requireNonNull(transport, "transport");
        this.limits = Objects.requireNonNull(limits, "limits");
        this.tokens = limits.burst();
        this.refilled = Objects.requireNonNull(now, "now");
        this.lastReceived = now;
        this.lastActivity = now;
    }

    /**
     * Returns the connection's id.
     *
     * @return the id
     */
    @NotNull
    public String id() {
        return this.id;
    }

    /**
     * Returns the person the connection belongs to.
     *
     * @return the person
     */
    @NotNull
    public LivePerson person() {
        return this.person;
    }

    /**
     * Returns the HTTP session the connection was opened with.
     *
     * @return the session id
     */
    @NotNull
    String sessionId() {
        return this.sessionId;
    }

    /**
     * Returns the socket below.
     *
     * @return the transport
     */
    @NotNull
    LiveTransport transport() {
        return this.transport;
    }

    /**
     * Returns the subscribed documents; the map is live and thread-safe.
     *
     * @return the subscriptions by document id
     */
    @NotNull
    Map<UUID, Subscription> subscriptions() {
        return this.subscriptions;
    }

    /**
     * Returns the watched projects; the set is live and thread-safe.
     *
     * @return the project ids
     */
    @NotNull
    Set<UUID> watches() {
        return this.watches;
    }

    /**
     * Returns when the client last sent a message.
     *
     * @return the instant
     */
    @NotNull
    Instant lastReceived() {
        return this.lastReceived;
    }

    /**
     * Returns when the client last did something other than a ping.
     *
     * @return the instant
     */
    @NotNull
    Instant lastActivity() {
        return this.lastActivity;
    }

    /**
     * Notes that the client did something other than a ping.
     *
     * @param now the current instant
     */
    void active(@NotNull final Instant now) {
        this.lastActivity = now;
    }

    /**
     * Remembers the overview of a project about to be sent, and tells whether it differs from the last one.
     *
     * @param projectId the project
     * @param overview  the overview message
     * @return {@code true} if it is the first or differs from the last one sent
     */
    boolean overviewChanged(@NotNull final UUID projectId, @NotNull final String overview) {
        return !overview.equals(this.overviews.put(projectId, overview));
    }

    /**
     * Forgets the last overview of a project, when the connection stops watching it.
     *
     * @param projectId the project
     */
    void forgetOverview(@NotNull final UUID projectId) {
        this.overviews.remove(projectId);
    }

    /**
     * Notes that a message arrived and takes a token from the rate bucket.
     *
     * @param now the current instant
     * @return {@code true} if the message is within the rate, {@code false} if the bucket is empty
     */
    synchronized boolean received(@NotNull final Instant now) {
        this.lastReceived = now;
        final double elapsed = Math.max(0L, Duration.between(this.refilled, now).toNanos()) / 1e9;
        this.tokens = Math.min(this.limits.burst(), this.tokens + elapsed * this.limits.ratePerSecond());
        this.refilled = now;
        if (this.tokens < 1.0) {
            return false;
        }
        this.tokens -= 1.0;
        return true;
    }

    /**
     * Queues a message and starts sending it if nothing is outstanding.
     *
     * @param text the message
     * @return {@code true} if it was queued or the connection is closed anyway; {@code false} if the queue is full or a
     *         send failed, so the connection has to be closed
     */
    boolean enqueue(@NotNull final String text) {
        synchronized (this) {
            if (this.closed) {
                return true;
            }
            if (this.failed) {
                return false;
            }
            final int bytes = LiveProtocol.size(text);
            if (this.queue.size() >= this.limits.queueMessages()
                    || this.queuedBytes + bytes > this.limits.queueBytes()) {
                this.failed = true;
                this.queue.clear();
                this.queuedBytes = 0;
                return false;
            }
            this.queue.add(text);
            this.queuedBytes += bytes;
        }
        this.pump();
        return true;
    }

    /**
     * Sends the next waiting message unless a send is outstanding.
     */
    private void pump() {
        final String next;
        synchronized (this) {
            if (this.sending || this.closed || this.failed || this.queue.isEmpty()) {
                return;
            }
            next = this.queue.poll();
            this.queuedBytes -= LiveProtocol.size(next);
            this.sending = true;
        }
        this.transport.send(next, this::sent);
    }

    /**
     * Hears that the outstanding send ended and sends the next message.
     *
     * @param sent whether the message was written
     */
    private void sent(final boolean sent) {
        synchronized (this) {
            this.sending = false;
            if (!sent) {
                this.failed = true;
                this.queue.clear();
                this.queuedBytes = 0;
                return;
            }
        }
        this.pump();
    }

    /**
     * Tells how many messages wait to be sent, the outstanding one not included.
     *
     * @return the number of messages
     */
    synchronized int queued() {
        return this.queue.size();
    }

    /**
     * Tells whether a number of messages fits into half of the free part of the queue, which leaves room for what
     * arrives while they drain.
     *
     * @param count the number of messages
     * @param bytes their UTF-8 bytes
     * @return {@code true} if they fit
     */
    synchronized boolean fits(final int count, final long bytes) {
        return !this.failed && count <= (this.limits.queueMessages() - this.queue.size()) / 2
                && bytes <= (this.limits.queueBytes() - this.queuedBytes) / 2;
    }

    /**
     * Marks the connection closed and drops what waits to be sent.
     *
     * @return {@code true} if it was open until now, {@code false} if it was already closed
     */
    synchronized boolean markClosed() {
        if (this.closed) {
            return false;
        }
        this.closed = true;
        this.queue.clear();
        this.queuedBytes = 0;
        return true;
    }

    /**
     * Tells whether the connection is closed.
     *
     * @return {@code true} once the connection was closed, by its socket, the hub, or its owner inside the server
     */
    public synchronized boolean isClosed() {
        return this.closed;
    }

    /**
     * Describes the connection for logs: its id and the person's login name, never a message.
     *
     * @return the description
     */
    @NotNull
    @Override
    public String toString() {
        return "LiveConnection[" + this.id + ", " + this.person.username() + "]";
    }

    /**
     * One subscribed document of a connection.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Subscription {

        /**
         * The project of the document.
         */
        @NotNull
        private final UUID projectId;

        /**
         * What the person may do there, as of the last check.
         */
        @NotNull
        private volatile LiveDocumentAccess access;

        /**
         * The run of the last operation answered {@code busy}, or {@code null} for none. Only read and written under
         * the apply lock of the document's stream.
         */
        @Nullable
        private Long refusedRun;

        /**
         * Creates a subscription.
         *
         * @param projectId the project of the document
         * @param access    what the person may do there
         */
        Subscription(@NotNull final UUID projectId, @NotNull final LiveDocumentAccess access) {
            this.projectId = Objects.requireNonNull(projectId, "projectId");
            this.access = Objects.requireNonNull(access, "access");
        }

        /**
         * Returns the project of the document.
         *
         * @return the project id
         */
        @NotNull
        UUID projectId() {
            return this.projectId;
        }

        /**
         * Returns what the person may do there.
         *
         * @return the access as of the last check
         */
        @NotNull
        LiveDocumentAccess access() {
            return this.access;
        }

        /**
         * Records the result of a new check.
         *
         * @param access the access now
         */
        void access(@NotNull final LiveDocumentAccess access) {
            this.access = Objects.requireNonNull(access, "access");
        }

        /**
         * Tells whether an operation follows one of the same run that was answered {@code busy}. It must not land
         * before that one, which its client sends again, so it is refused as well. The caller holds the apply lock of
         * the document's stream.
         *
         * @param run the run the client sent the operation in, or {@code null} if it names none
         * @return {@code true} if an earlier operation of the run was answered {@code busy}
         */
        boolean refuses(@Nullable final Long run) {
            return run != null && run.equals(this.refusedRun);
        }

        /**
         * Records that an operation was answered {@code busy}. The caller holds the apply lock of the document's
         * stream.
         *
         * @param run the run the client sent the operation in, or {@code null} if it names none
         */
        void refused(@Nullable final Long run) {
            if (run != null) {
                this.refusedRun = run;
            }
        }
    }
}
