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

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.server.common.actor.AgentRef;
import de.splatgames.parison.server.content.live.service.access.LiveAccess;
import de.splatgames.parison.server.content.live.service.access.LiveDocumentAccess;
import de.splatgames.parison.server.content.live.service.access.LivePerson;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiConsumer;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The live channel of the server: the open connections, the documents they subscribed to, the sequence of operations
 * per document, presence, and the overview of who has which document of a project open.
 *
 * <h2>What a connection can do</h2>
 *
 * <p>After the welcome message, a client subscribes to documents it can read ({@code sub}), receives the operations
 * others send there in sequence order and the presence of the others, sends operations itself if it may change the
 * document ({@code op}, answered with {@code ack} or {@code nack}), publishes its own presence ({@code presence}), and
 * watches projects for the overview ({@code watch}). A document the person cannot read is refused exactly like one
 * that does not exist. A subscription that names the epoch and the last sequence number the client has receives the
 * operations it missed, or is told to reload when they are no longer kept.
 *
 * <h2>Bounds</h2>
 *
 * <p>Everything a connection can make the server hold is bounded by {@link LiveLimits}: message and payload sizes,
 * subscriptions and watches, the incoming rate, the outbound queue, the connections per person and per person on one
 * document, and the operations kept for catch-up, per document and for all documents together. A catch-up that would
 * fill more than half of the free part of a connection's queue is not sent; the client is told to reload instead, so a
 * catch-up never overflows the queue. Breaking a bound
 * closes the connection with a code of {@link LiveProtocol}; a refused subscription or operation is answered without
 * closing. A connection that sends nothing for the idle timeout is closed. Access, the session and the account are
 * checked again every {@link LiveLimits#accessRecheck()}, so losing access, signing out or being disabled ends what
 * the person receives within that interval. A connection that did more than ping since the last check keeps its
 * session alive, as a request would. A subscriber whose access to a document changed is told {@code access} with what
 * it may do now; when the rules change, {@link #accessChanged(UUID)} checks and tells every subscriber of the project
 * at once instead of at the next interval.
 *
 * <h2>Participants and agents</h2>
 *
 * <p>Everything that tells senders apart is keyed by {@link LivePerson#participant()}, not by the account: the
 * operation ids, the notices of a {@link LiveVerdict}, the connections per person, the members per document, and the
 * overview. A person's own tabs share the account id; an agent acting for the person has its connection id, so it is
 * never counted as one of the person's tabs, a notice for the person never goes to it, and the person is told of its
 * painting as of anyone else's. An agent takes part from inside the server: its connection is opened with
 * {@link #open}, joins documents with {@link #join} and sends operations with {@link #submit}, through the same
 * checks, sequence and broadcast as a browser's. Such a connection has no socket that falls silent and no session; it
 * is never closed for idleness, and its owner ends it.
 *
 * <h2>Presence and the overview</h2>
 *
 * <p>A presence message carries only what changed since the last one: the peers whose presence changed, with each
 * module's state, and the connections that left. A subscriber receives the full list once, with {@code subscribed}.
 * The overview of a project is computed once per person and sent to a watcher only when what it may see changed, so
 * activity in a document the watcher cannot see never causes a message.
 *
 * <h2>Thread safety</h2>
 *
 * <p>The hub is thread-safe. Each document's stream has its own monitor, held while an operation is sequenced and
 * sent, so every subscriber sees one order; connections guard their own queues. A handler runs outside that monitor,
 * under the stream's apply lock, which keeps the operations of one document in one order from validation to sequence
 * number without holding up presence, joins or the sweep while a handler waits for the database.
 * {@link LiveAccess} is never asked while a monitor is held, and the periodic database work (access checks,
 * overviews) runs through
 * {@link LiveScheduler#work(Runnable)}, apart from presence and backpressure. A connection that closes while it
 * subscribes or starts watching is removed again by whichever of the two comes last, so no closed connection stays a
 * member. Closing a connection from inside a send (a full queue) is handed to the scheduler, so no
 * thread ever waits for a second stream while holding one.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LiveProtocol
 * @see LiveOpHandler
 */
public final class LiveHub implements AutoCloseable {

    /**
     * Where the hub reports what it refused.
     */
    @NotNull
    private static final Logger LOG = LoggerFactory.getLogger(LiveHub.class);

    /**
     * The presence fields a client may publish; anything else in a state is dropped.
     */
    @NotNull
    private static final List<String> PRESENCE_FIELDS = List.of("selection", "cursor", "viewport");

    /**
     * The most part keys a {@code resync} names; a change of more parts asks for reading everything again.
     */
    private static final int STALE_KEYS = 256;

    /**
     * Answers who may do what.
     */
    @NotNull
    private final LiveAccess access;

    /**
     * The operation handlers by kind.
     */
    @NotNull
    private final Map<String, LiveOpHandler> handlers;

    /**
     * The clock and timer.
     */
    @NotNull
    private final LiveScheduler scheduler;

    /**
     * The bounds.
     */
    @NotNull
    private final LiveLimits limits;

    /**
     * The open connections by id.
     */
    @NotNull
    private final Map<String, LiveConnection> connections = new ConcurrentHashMap<>();

    /**
     * The number of open connections per person, counted when a connection opens, so the bound holds under parallel
     * handshakes.
     */
    @NotNull
    private final Map<UUID, Integer> perPerson = new ConcurrentHashMap<>();

    /**
     * The payload bytes all streams keep for catch-up together.
     */
    @NotNull
    private final AtomicLong retained = new AtomicLong();

    /**
     * Taken while the kept operations are trimmed to {@link LiveLimits#totalRetainedBytes()}; never while a stream's
     * monitor is held.
     */
    @NotNull
    private final Object trimming = new Object();

    /**
     * The streams of documents someone has open or had open recently, by document id.
     */
    @NotNull
    private final Map<UUID, DocumentStream> streams = new ConcurrentHashMap<>();

    /**
     * The connections watching each project.
     */
    @NotNull
    private final Map<UUID, Set<LiveConnection>> watchers = new ConcurrentHashMap<>();

    /**
     * Told the project and document of every operation applied, after it was sent; see {@link #onApplied}.
     */
    @NotNull
    private final List<BiConsumer<UUID, UUID>> applied = new CopyOnWriteArrayList<>();

    /**
     * The projects whose overview is scheduled to be sent; guarded by itself.
     */
    @NotNull
    private final Map<UUID, Instant> overviewsDue = new HashMap<>();

    /**
     * When each project's overview was last sent; guarded by {@link #overviewsDue}.
     */
    @NotNull
    private final Map<UUID, Instant> overviewsSent = new HashMap<>();

    /**
     * When access is checked next; touched by the sweep only.
     */
    @NotNull
    private volatile Instant nextAccessCheck;

    /**
     * Cancels the scheduled sweep.
     */
    @NotNull
    private volatile Runnable sweepCancel;

    /**
     * Whether the hub was closed.
     */
    private volatile boolean stopped;

    /**
     * Checks again what every connection may do.
     */
    @NotNull
    private final LiveAccessChecks checks = new LiveAccessChecks(this);

    /**
     * Creates a hub and schedules its first sweep.
     *
     * @param access    answers who may do what
     * @param handlers  the operation handlers, one per kind
     * @param scheduler the clock and timer
     * @param limits    the bounds
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if a handler names an invalid kind, or two handlers name the same kind
     */
    public LiveHub(@NotNull final LiveAccess access,
                   @NotNull final Collection<? extends LiveOpHandler> handlers,
                   @NotNull final LiveScheduler scheduler,
                   @NotNull final LiveLimits limits) {
        this.access = Objects.requireNonNull(access, "access");
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.limits = Objects.requireNonNull(limits, "limits");
        final Map<String, LiveOpHandler> byKind = new LinkedHashMap<>();
        for (final LiveOpHandler handler : Objects.requireNonNull(handlers, "handlers")) {
            final String kind = handler.kind();
            if (!LiveProtocol.KIND.matcher(kind).matches()) {
                throw new IllegalArgumentException("The live operation kind \"" + kind + "\" of " + handler
                        + " is not lower-case letters, digits, dots and hyphens starting with a letter");
            }
            if (byKind.putIfAbsent(kind, handler) != null) {
                throw new IllegalArgumentException("Two handlers take the live operation kind \"" + kind + "\": "
                        + byKind.get(kind) + " and " + handler);
            }
        }
        this.handlers = Map.copyOf(byKind);
        this.nextAccessCheck = scheduler.now().plus(limits.accessRecheck());
        this.sweepCancel = scheduler.schedule(this::sweep, limits.sweepInterval());
    }

    /**
     * Returns the bounds the hub runs with.
     *
     * @return the limits
     */
    @NotNull
    public LiveLimits limits() {
        return this.limits;
    }

    /**
     * Tells whether a person may open one more connection.
     *
     * @param userId the account id
     * @return {@code true} if the person holds fewer than {@link LiveLimits#connectionsPerPerson()} connections
     */
    public boolean admits(@NotNull final UUID userId) {
        return !this.stopped && this.perPerson.getOrDefault(userId, 0) < this.limits.connectionsPerPerson();
    }

    /**
     * Opens a connection and sends the welcome message.
     *
     * @param transport the socket
     * @param person    the person, taken from the session
     * @param sessionId the HTTP session the socket was opened with
     * @return the connection, or {@code null} if it was refused and closed: the hub is closed, or the person holds the
     *         most connections allowed
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    public LiveConnection open(@NotNull final LiveTransport transport,
                               @NotNull final LivePerson person,
                               @NotNull final String sessionId) {
        Objects.requireNonNull(transport, "transport");
        Objects.requireNonNull(person, "person");
        Objects.requireNonNull(sessionId, "sessionId");
        if (this.stopped) {
            transport.close(LiveProtocol.GOING_AWAY, "The server stops");
            return null;
        }
        if (!this.reserve(person.participant())) {
            transport.close(LiveProtocol.TOO_MANY, "Too many connections");
            return null;
        }
        final LiveConnection connection = new LiveConnection(UUID.randomUUID().toString(), person, sessionId,
                transport, this.limits, this.scheduler.now());
        this.connections.put(connection.id(), connection);
        final ObjectNode welcome = LiveProtocol.message("welcome");
        welcome.put("v", LiveProtocol.VERSION);
        welcome.put("connection", connection.id());
        welcome.put("heartbeatMs", this.limits.heartbeat().toMillis());
        final ObjectNode bounds = welcome.putObject("limits");
        bounds.put("messageBytes", this.limits.messageBytes());
        bounds.put("presenceBytes", this.limits.presenceBytes());
        bounds.put("opBytes", this.limits.opBytes());
        bounds.put("subscriptions", this.limits.subscriptions());
        this.send(connection, welcome);
        return connection;
    }

    /**
     * Handles one text message of a connection.
     *
     * @param connection the connection
     * @param text       the message
     * @throws NullPointerException if an argument is {@code null}
     */
    public void receive(@NotNull final LiveConnection connection, @NotNull final String text) {
        Objects.requireNonNull(connection, "connection");
        Objects.requireNonNull(text, "text");
        if (connection.isClosed()) {
            return;
        }
        if (LiveProtocol.size(text) > this.limits.messageBytes()) {
            this.close(connection, LiveProtocol.TOO_BIG, "Message too big");
            return;
        }
        if (!connection.received(this.scheduler.now())) {
            this.close(connection, LiveProtocol.TOO_MANY, "Too many messages");
            return;
        }
        final ObjectNode message = LiveProtocol.parse(text);
        if (message == null) {
            this.reject(connection, "not-json");
            return;
        }
        if (!"ping".equals(message.get("t").stringValue())) {
            connection.active(this.scheduler.now());
        }
        switch (Objects.requireNonNull(message.get("t").stringValue())) {
            case "ping" -> this.send(connection, LiveProtocol.message("pong"));
            case "sub" -> this.subscribe(connection, message);
            case "unsub" -> this.unsubscribe(connection, message);
            case "op" -> this.op(connection, message);
            case "presence" -> this.presence(connection, message);
            case "watch" -> this.watch(connection, message);
            case "unwatch" -> this.unwatch(connection, message);
            default -> this.reject(connection, "unknown-type");
        }
    }

    /**
     * Forgets a connection whose socket closed, and withdraws its presence.
     *
     * @param connection the connection
     * @throws NullPointerException if {@code connection} is {@code null}
     */
    public void closed(@NotNull final LiveConnection connection) {
        Objects.requireNonNull(connection, "connection");
        if (connection.markClosed()) {
            this.forget(connection);
        }
    }

    /**
     * Opens a document for a connection inside the server, as a {@code sub} from a browser would: an agent's
     * in-process connection joins the document's presence this way before it sends operations.
     *
     * <p>The participant's access to the document is asked; a document they cannot read is not joined. Joining a
     * document the connection has open already only checks the access again. Others see the participant in the
     * document's presence and in the project's overview.
     *
     * @param connection the connection, from {@link #open}
     * @param projectId  the project of the document
     * @param documentId the document
     * @return what the participant may do there now; {@link LiveDocumentAccess#NONE} if the document was not joined,
     *         because it is out of reach, the connection is closed, or it holds the most documents it may
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public LiveDocumentAccess join(@NotNull final LiveConnection connection,
                                   @NotNull final UUID projectId,
                                   @NotNull final UUID documentId) {
        Objects.requireNonNull(connection, "connection");
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(documentId, "documentId");
        if (connection.isClosed()) {
            return LiveDocumentAccess.NONE;
        }
        final ObjectNode message = LiveProtocol.message("sub");
        message.put("project", projectId.toString());
        message.put("doc", documentId.toString());
        this.subscribe(connection, message);
        final LiveConnection.Subscription subscription = connection.subscriptions().get(documentId);
        return subscription == null || connection.isClosed() ? LiveDocumentAccess.NONE : subscription.access();
    }

    /**
     * Closes a document for a connection inside the server, as an {@code unsub} would; the participant leaves the
     * document's presence. Leaving a document that is not open does nothing.
     *
     * @param connection the connection
     * @param documentId the document
     * @throws NullPointerException if an argument is {@code null}
     */
    public void part(@NotNull final LiveConnection connection, @NotNull final UUID documentId) {
        Objects.requireNonNull(connection, "connection");
        Objects.requireNonNull(documentId, "documentId");
        this.leave(connection, documentId);
    }

    /**
     * Ends a connection inside the server, as a closed socket would: it leaves every document and the overview.
     *
     * @param connection the connection
     * @throws NullPointerException if {@code connection} is {@code null}
     */
    public void end(@NotNull final LiveConnection connection) {
        this.close(Objects.requireNonNull(connection, "connection"), LiveProtocol.NORMAL, "Ended");
    }

    /**
     * Tells everyone who has a document open that it changed outside the live channel, so they read it again.
     *
     * <p>The message {@code resync} is sequenced like an operation and kept for catch-up, so a client that misses it
     * during a reconnect hears it from the catch-up, and one whose catch-up no longer reaches it reloads anyway.
     * It names the part keys that changed when they are few, so a client reads only those again. Does nothing while
     * nobody has the document open.
     *
     * @param documentId the document
     * @param keys       the part keys that changed, the head as {@code @head}, or {@code null} when anything may have
     * @throws NullPointerException if {@code documentId} is {@code null}
     */
    public void stale(@NotNull final UUID documentId, @Nullable final List<String> keys) {
        Objects.requireNonNull(documentId, "documentId");
        final DocumentStream stream = this.streams.get(documentId);
        if (stream == null) {
            return;
        }
        synchronized (stream) {
            if (stream.retired()) {
                return;
            }
            final ObjectNode message = LiveProtocol.message("resync");
            message.put("doc", documentId.toString());
            if (keys != null && keys.size() <= STALE_KEYS) {
                final ArrayNode named = message.putArray("keys");
                keys.forEach(named::add);
            }
            final long before = stream.logBytes();
            final String text = stream.append("stale:" + UUID.randomUUID(), message, null);
            this.retained.addAndGet(stream.logBytes() - before);
            for (final DocumentStream.Member member : stream.members()) {
                this.sendText(member.connection(), text);
            }
        }
        this.trimRetained();
    }

    /**
     * Tells the people who have a document open that its comments changed: a thread was started, replied to,
     * resolved, reopened, edited or deleted.
     *
     * <p>The message {@code comments} names the document, the thread, what happened and who did it, never what a
     * comment says: each subscriber reads the thread again through the REST API, which checks its access as every read
     * does. It is not sequenced or kept for catch-up; a client that subscribes again reads the comments anew. Does
     * nothing while nobody has the document open.
     *
     * @param documentId the document
     * @param threadId   the thread
     * @param change     what happened, such as {@code created}, {@code replied} or {@code resolved}
     * @param by         who did it
     * @throws NullPointerException if an argument is {@code null}
     */
    public void comments(@NotNull final UUID documentId,
                         @NotNull final UUID threadId,
                         @NotNull final String change,
                         @NotNull final LivePerson by) {
        Objects.requireNonNull(documentId, "documentId");
        Objects.requireNonNull(threadId, "threadId");
        Objects.requireNonNull(change, "change");
        Objects.requireNonNull(by, "by");
        final DocumentStream stream = this.streams.get(documentId);
        if (stream == null) {
            return;
        }
        final ObjectNode message = LiveProtocol.message("comments");
        message.put("doc", documentId.toString());
        message.put("thread", threadId.toString());
        message.put("change", change);
        message.set("by", LiveProtocol.person(by));
        final String text = LiveProtocol.write(message);
        synchronized (stream) {
            if (stream.retired()) {
                return;
            }
            for (final DocumentStream.Member member : stream.members()) {
                this.sendText(member.connection(), text);
            }
        }
    }

    /**
     * Tells the people who have a document open, and everyone who watches its project, that its suggestions changed:
     * an agent proposed a change, someone accepted, rejected or cleared one, or one turned stale.
     *
     * <p>The message {@code suggestions} names the project and the document, never what a suggestion says: each
     * receiver reads them again through the REST API, which checks its access as every read does. For a proposed
     * creation of a document it names the project alone and reaches the project's watchers. It is not sequenced or
     * kept for catch-up; a client that subscribes again reads the suggestions anew. Does nothing while nobody looks.
     *
     * @param projectId  the project
     * @param documentId the document, or {@code null} for a proposed creation
     * @throws NullPointerException if {@code projectId} is {@code null}
     */
    public void suggestions(@NotNull final UUID projectId, @Nullable final UUID documentId) {
        Objects.requireNonNull(projectId, "projectId");
        final ObjectNode message = LiveProtocol.message("suggestions");
        message.put("project", projectId.toString());
        if (documentId != null) {
            message.put("doc", documentId.toString());
        }
        final String text = LiveProtocol.write(message);
        final Set<LiveConnection> told = new java.util.HashSet<>();
        final DocumentStream stream = documentId == null ? null : this.streams.get(documentId);
        if (stream != null) {
            synchronized (stream) {
                if (!stream.retired()) {
                    for (final DocumentStream.Member member : stream.members()) {
                        if (told.add(member.connection())) {
                            this.sendText(member.connection(), text);
                        }
                    }
                }
            }
        }
        final Set<LiveConnection> watching = this.watchers.get(projectId);
        if (watching != null) {
            for (final LiveConnection connection : List.copyOf(watching)) {
                if (!connection.isClosed() && told.add(connection)) {
                    this.sendText(connection, text);
                }
            }
        }
    }

    /**
     * Registers a listener told the project and the document of every operation the hub applied, after the
     * operation was sent to the document's subscribers.
     *
     * <p>The listener runs on the thread that applied the operation, outside every lock of the hub; it must return
     * quickly and never throw. Whatever needs the database it hands to a thread of its own.
     *
     * @param listener the listener, given the project and the document
     * @return a function that removes the listener again
     * @throws NullPointerException if {@code listener} is {@code null}
     */
    @NotNull
    public Runnable onApplied(@NotNull final BiConsumer<UUID, UUID> listener) {
        Objects.requireNonNull(listener, "listener");
        this.applied.add(listener);
        return () -> this.applied.remove(listener);
    }

    /**
     * Closes a connection with a code and forgets it.
     *
     * @param connection the connection
     * @param code       the close code
     * @param reason     the reason
     */
    void close(@NotNull final LiveConnection connection, final int code, @NotNull final String reason) {
        if (connection.markClosed()) {
            this.forget(connection);
            connection.transport().close(code, reason);
        }
    }

    /**
     * Closes every connection with {@link LiveProtocol#GOING_AWAY} and stops the sweep; closing twice does nothing.
     */
    @Override
    public void close() {
        if (this.stopped) {
            return;
        }
        this.stopped = true;
        this.sweepCancel.run();
        for (final LiveConnection connection : List.copyOf(this.connections.values())) {
            this.close(connection, LiveProtocol.GOING_AWAY, "The server stops");
        }
    }

    /**
     * Returns the number of open connections.
     *
     * @return the count
     */
    int connectionCount() {
        return this.connections.size();
    }

    /**
     * Returns the connections that have a document open.
     *
     * @param documentId the document
     * @return the members' connections, empty without a stream
     */
    @NotNull
    @Unmodifiable
    List<LiveConnection> members(@NotNull final UUID documentId) {
        final DocumentStream stream = this.streams.get(documentId);
        if (stream == null) {
            return List.of();
        }
        synchronized (stream) {
            return stream.members().stream().map(DocumentStream.Member::connection).toList();
        }
    }

    /**
     * Returns the connections watching a project.
     *
     * @param projectId the project
     * @return the watchers
     */
    @NotNull
    @Unmodifiable
    Set<LiveConnection> watching(@NotNull final UUID projectId) {
        final Set<LiveConnection> watching = this.watchers.get(projectId);
        return watching == null ? Set.of() : Set.copyOf(watching);
    }

    /**
     * Returns the payload bytes all streams keep for catch-up together.
     *
     * @return the bytes
     */
    long retainedBytes() {
        return this.retained.get();
    }

    /**
     * Counts one more connection of a person, if the person holds fewer than allowed; check and count are one step.
     *
     * @param userId the account id
     * @return {@code true} if the connection was counted
     */
    private boolean reserve(@NotNull final UUID userId) {
        final boolean[] counted = {false};
        this.perPerson.compute(userId, (id, count) -> {
            final int current = count == null ? 0 : count;
            if (current >= this.limits.connectionsPerPerson()) {
                return count;
            }
            counted[0] = true;
            return current + 1;
        });
        return counted[0];
    }

    /**
     * Counts one connection of a person less.
     *
     * @param userId the account id
     */
    private void release(@NotNull final UUID userId) {
        this.perPerson.computeIfPresent(userId, (id, count) -> count <= 1 ? null : count - 1);
    }

    /**
     * Answers a message that is not a valid message of the protocol: an error message, then the close.
     *
     * @param connection the connection
     * @param reason     what was wrong
     */
    private void reject(@NotNull final LiveConnection connection, @NotNull final String reason) {
        final ObjectNode error = LiveProtocol.message("error");
        error.put("reason", reason);
        this.send(connection, error);
        this.close(connection, LiveProtocol.BAD_MESSAGE, "Invalid message: " + reason);
    }

    /**
     * Subscribes a connection to a document.
     *
     * @param connection the connection
     * @param message    the {@code sub} message
     */
    private void subscribe(@NotNull final LiveConnection connection, @NotNull final ObjectNode message) {
        final UUID projectId = LiveProtocol.uuid(message, "project");
        final UUID documentId = LiveProtocol.uuid(message, "doc");
        final JsonNode sinceNode = message.get("since");
        final JsonNode epochNode = message.get("epoch");
        if (projectId == null || documentId == null
                || (sinceNode != null && !sinceNode.isNull() && !sinceNode.canConvertToLong())
                || (epochNode != null && !epochNode.isNull() && !epochNode.isString())) {
            this.reject(connection, "invalid-sub");
            return;
        }
        final Long since = sinceNode == null || sinceNode.isNull() ? null : sinceNode.longValue();
        final String epoch = epochNode == null || epochNode.isNull() ? null : epochNode.stringValue();
        final LiveConnection.Subscription previous = connection.subscriptions().get(documentId);
        if (previous == null && connection.subscriptions().size() >= this.limits.subscriptions()) {
            this.refuse(connection, "doc", documentId, "limit");
            return;
        }
        final LiveDocumentAccess granted = this.access.document(projectId, documentId, connection.person());
        if (granted == LiveDocumentAccess.NONE) {
            if (previous != null) {
                this.leave(connection, documentId);
            }
            this.refuse(connection, "doc", documentId, "not-found");
            return;
        }
        if (previous != null && !previous.projectId().equals(projectId)) {
            this.leave(connection, documentId);
        }
        while (true) {
            final DocumentStream stream = this.streams.computeIfAbsent(documentId, id -> new DocumentStream(projectId,
                    id, UUID.randomUUID().toString(), this.limits, this.scheduler.now()));
            synchronized (stream) {
                if (stream.retired()) {
                    continue;
                }
                if (connection.isClosed()) {
                    return;
                }
                if (stream.member(connection) == null
                        && stream.membersOf(connection.person().participant()) >= this.limits.membersPerPerson()) {
                    this.refuse(connection, "doc", documentId, "limit");
                    return;
                }
                stream.join(connection);
                connection.subscriptions().put(documentId, new LiveConnection.Subscription(projectId, granted));
                List<String> missed = since == null ? List.of()
                        : stream.since(epoch, since, String.valueOf(connection.person().participant()), true);
                if (missed != null && !fits(connection, missed)) {
                    missed = stream.since(epoch, since, String.valueOf(connection.person().participant()), false);
                }
                if (missed != null && !fits(connection, missed)) {
                    // A catch-up that the queue cannot take whole would close the connection as too slow, and the
                    // client would reconnect and ask for the same again; reloading costs one read instead.
                    missed = null;
                }
                final ObjectNode subscribed = LiveProtocol.message("subscribed");
                subscribed.put("doc", documentId.toString());
                subscribed.put("epoch", stream.epoch());
                subscribed.put("seq", stream.seq());
                subscribed.put("resync", missed == null);
                subscribed.set("peers", this.peers(stream, connection, false));
                this.send(connection, subscribed);
                if (missed != null) {
                    for (final String op : missed) {
                        this.sendText(connection, op);
                    }
                }
                this.presenceChanged(stream);
            }
            break;
        }
        if (connection.isClosed()) {
            // The connection closed while it subscribed, after its close had collected the subscriptions to end.
            this.leave(connection, documentId);
            return;
        }
        this.overviewChanged(projectId);
    }

    /**
     * Ends a connection's subscription to a document.
     *
     * @param connection the connection
     * @param message    the {@code unsub} message
     */
    private void unsubscribe(@NotNull final LiveConnection connection, @NotNull final ObjectNode message) {
        final UUID documentId = LiveProtocol.uuid(message, "doc");
        if (documentId == null) {
            this.reject(connection, "invalid-unsub");
            return;
        }
        this.leave(connection, documentId);
    }

    /**
     * Removes a connection from a document, withdrawing its presence there.
     *
     * @param connection the connection
     * @param documentId the document
     */
    void leave(@NotNull final LiveConnection connection, @NotNull final UUID documentId) {
        final LiveConnection.Subscription subscription = connection.subscriptions().remove(documentId);
        final DocumentStream stream = this.streams.get(documentId);
        if (stream != null) {
            synchronized (stream) {
                if (stream.leave(connection, this.scheduler.now())) {
                    this.presenceChanged(stream);
                }
            }
        }
        if (subscription != null) {
            this.overviewChanged(subscription.projectId());
        }
    }

    /**
     * Reads one operation from a client and has it applied.
     *
     * <p>A client numbers the runs in which it sends the operations of a document ({@code run}). Once one was answered
     * {@code busy}, so is every later one of its run, and the client sends them all again in order under the next
     * number: no operation lands before an earlier one, also when the answers are lost. A message without a number, as
     * from a page loaded before there were runs, is taken on its own. One marked {@code late} waited out a lost
     * connection; the handler decides what that means ({@link LiveOp#late()}).
     *
     * @param connection the sending connection
     * @param message    the {@code op} message
     */
    private void op(@NotNull final LiveConnection connection, @NotNull final ObjectNode message) {
        final UUID documentId = LiveProtocol.uuid(message, "doc");
        final String id = LiveProtocol.text(message, "id", LiveProtocol.CLIENT_ID);
        if (documentId == null || id == null) {
            this.reject(connection, "invalid-op");
            return;
        }
        final String kind = LiveProtocol.text(message, "kind", LiveProtocol.KIND);
        final JsonNode data = message.get("data");
        if (kind == null || data == null) {
            this.nack(connection, documentId, id, "invalid");
            return;
        }
        final JsonNode run = message.get("run");
        this.apply(connection, documentId, id, kind, data, null,
                run != null && run.isIntegralNumber() && run.canConvertToLong() ? run.longValue() : null,
                message.path("late").asBoolean(false));
    }

    /**
     * Applies an operation of an agent's in-process connection, through the very path a browser's operation takes:
     * the same checks, handler, sequence, broadcast and notices, with the agent as the sender.
     *
     * <p>The connection must have the document open ({@link #join}). The answer the connection would receive as
     * {@code ack} or {@code nack} is also returned. Each operation gets a fresh id, so a repeat is a new operation.
     *
     * @param connection the agent's connection, from {@link #open} with a participant that is an agent
     * @param documentId the document
     * @param kind       the operation's kind
     * @param data       the operation's payload
     * @param agent      the agent with its tool call, written down with what the operation stores
     * @return what became of the operation
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the connection is not the agent's
     */
    @NotNull
    public LiveAnswer submit(@NotNull final LiveConnection connection,
                             @NotNull final UUID documentId,
                             @NotNull final String kind,
                             @NotNull final JsonNode data,
                             @NotNull final AgentRef agent) {
        Objects.requireNonNull(connection, "connection");
        Objects.requireNonNull(documentId, "documentId");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(data, "data");
        Objects.requireNonNull(agent, "agent");
        if (!agent.connectionId().equals(connection.person().participant())) {
            throw new IllegalArgumentException("The connection is not the agent's own");
        }
        if (connection.isClosed()) {
            return new LiveAnswer(false, "not-subscribed", null);
        }
        if (!LiveProtocol.KIND.matcher(kind).matches()) {
            return new LiveAnswer(false, "invalid", null);
        }
        connection.active(this.scheduler.now());
        return this.apply(connection, documentId, UUID.randomUUID().toString(), kind, data, agent, null, false);
    }

    /**
     * Runs an agent's call whose live operations are stored in the call's own transaction and broadcast only once it
     * committed; see {@link LiveBatch}.
     *
     * <p>The hub takes the apply locks of the call's documents, in the order of their ids so two calls never wait for
     * each other's, and holds them until the call's operations are published: a person's operation on one of the
     * documents waits meanwhile, and is sequenced after the call's, in the order the database stored them. The call
     * runs {@code work}, which opens the transaction, stores its operations through the batch and commits or rolls
     * back. If the batch's transaction committed, every stored operation is then published in the order stored:
     * the handler brings what it keeps in memory up to it, and the operation is sequenced and sent to every other
     * subscriber of its document with the notices it carries, exactly as an operation that came over the live channel.
     * The listeners of applied operations hear of each document once. If the transaction rolled back, or
     * {@code work} threw before it committed, nothing is published.
     *
     * <p>Call it outside any transaction: the locks must be taken before the transaction's row locks, the order every
     * person's operation takes them in.
     *
     * @param <T>         what the work returns
     * @param connection  the agent's own connection, joined to the documents it changes
     * @param agent       the agent with its tool call
     * @param documentIds the documents whose operations the call stores
     * @param work        the call, given the batch
     * @return what the work returned
     * @throws IllegalArgumentException if the connection is not the agent's own
     * @throws NullPointerException     if an argument is {@code null}
     */
    @Nullable
    public <T> T together(@NotNull final LiveConnection connection,
                          @NotNull final AgentRef agent,
                          @NotNull final Collection<UUID> documentIds,
                          @NotNull final Function<LiveBatch, T> work) {
        Objects.requireNonNull(connection, "connection");
        Objects.requireNonNull(agent, "agent");
        Objects.requireNonNull(work, "work");
        if (!agent.connectionId().equals(connection.person().participant())) {
            throw new IllegalArgumentException("The connection is not the agent's own");
        }
        final Map<UUID, DocumentStream> streams = new HashMap<>();
        final List<DocumentStream> held = new ArrayList<>();
        final Set<UUID> published = new LinkedHashSet<>();
        LiveBatch batch = null;
        try {
            for (final UUID documentId : new TreeSet<>(documentIds)) {
                final DocumentStream stream = this.streams.get(documentId);
                if (stream != null) {
                    stream.applying().lock();
                    held.add(stream);
                }
                streams.put(documentId, stream);
            }
            batch = new LiveBatch(this, connection, agent, streams);
            return work.apply(batch);
        } finally {
            try {
                if (batch != null) {
                    batch.close();
                    if (batch.committed()) {
                        this.publish(batch, published);
                    }
                }
            } finally {
                for (int index = held.size() - 1; index >= 0; index--) {
                    held.get(index).applying().unlock();
                }
            }
            this.trimRetained();
            for (final UUID documentId : published) {
                final UUID projectId = Objects.requireNonNull(streams.get(documentId)).projectId();
                for (final BiConsumer<UUID, UUID> listener : this.applied) {
                    try {
                        listener.accept(projectId, documentId);
                    } catch (final RuntimeException failure) {
                        LOG.warn("A listener of applied live operations failed on document {}", documentId,
                                failure);
                    }
                }
            }
        }
    }

    /**
     * Checks and stores one operation of a batch in the caller's transaction; see {@link LiveBatch#store}.
     *
     * @param connection the agent's connection
     * @param agent      the agent
     * @param documentId the document
     * @param stream     the document's stream whose apply lock is held, or {@code null} if it had none
     * @param kind       the operation's kind
     * @param data       the operation's payload
     * @param call       what the handlers keep for the call
     * @return the stored operation
     * @throws LiveRefused if the operation is refused
     */
    @NotNull
    LiveBatch.Pending stage(@NotNull final LiveConnection connection,
                            @NotNull final AgentRef agent,
                            @NotNull final UUID documentId,
                            @Nullable final DocumentStream stream,
                            @NotNull final String kind,
                            @NotNull final JsonNode data,
                            @NotNull final Map<Object, Object> call) {
        if (!LiveProtocol.KIND.matcher(kind).matches()) {
            throw new LiveRefused("invalid");
        }
        final LiveConnection.Subscription subscription = connection.subscriptions().get(documentId);
        if (connection.isClosed() || subscription == null || stream == null) {
            throw new LiveRefused("not-subscribed");
        }
        if (subscription.access() != LiveDocumentAccess.CHANGE) {
            throw new LiveRefused("read-only");
        }
        if (LiveProtocol.size(LiveProtocol.write(data)) > this.limits.opBytes()) {
            throw new LiveRefused("too-large");
        }
        final LiveOpHandler handler = this.handlers.get(kind);
        if (handler == null) {
            throw new LiveRefused("unknown-kind");
        }
        synchronized (stream) {
            if (stream.retired() || stream.member(connection) == null) {
                throw new LiveRefused("not-subscribed");
            }
        }
        connection.active(this.scheduler.now());
        final LiveOpHandler.Stored stored;
        try {
            stored = handler.store(new LiveOp(stream.projectId(), documentId, connection.person(), kind, data, agent),
                    call);
        } catch (final UnsupportedOperationException notStored) {
            throw new LiveRefused("unknown-kind", notStored.getMessage());
        }
        return new LiveBatch.Pending(documentId, stream, UUID.randomUUID().toString(), kind,
                Objects.requireNonNull(stored, "stored"));
    }

    /**
     * Publishes the operations of a committed batch in the order they were stored; see {@link #together}.
     *
     * @param batch     the batch, committed
     * @param published collects the documents an operation was published on
     */
    private void publish(@NotNull final LiveBatch batch, @NotNull final Set<UUID> published) {
        final LiveConnection connection = batch.connection();
        for (final LiveBatch.Pending pending : batch.pending()) {
            final UUID documentId = pending.documentId();
            final LiveVerdict verdict;
            try {
                verdict = pending.stored().committed();
            } catch (final RuntimeException failure) {
                // Stored, but not describable as an operation: the subscribers read the document again instead.
                LOG.warn("A stored live operation of the kind {} on document {} could not be published",
                        pending.kind(), documentId, failure);
                this.stale(documentId, null);
                continue;
            }
            final DocumentStream stream = pending.stream();
            final boolean sent;
            synchronized (stream) {
                sent = !stream.retired();
                if (sent) {
                    this.sequence(stream, connection, documentId, pending.id(),
                            connection.person().participant() + ":" + pending.id(), pending.kind(), verdict);
                }
            }
            if (!sent) {
                // Dropped while the call ran; whoever opened the document since reads it again.
                this.stale(documentId, null);
            }
            published.add(documentId);
        }
    }

    /**
     * Sequences, checks and sends one operation, and answers the sender with {@code ack} or {@code nack}.
     *
     * @param connection the sending connection
     * @param documentId the document
     * @param id         the sender's id of the operation
     * @param kind       the operation's kind
     * @param data       the operation's payload
     * @param agent      the agent with its tool call, or {@code null} for a person's browser
     * @param run        the run the client sent it in, or {@code null} if it names none
     * @param late       whether it waited out a lost connection
     * @return what became of the operation, as the sender was told
     */
    @NotNull
    private LiveAnswer apply(@NotNull final LiveConnection connection,
                             @NotNull final UUID documentId,
                             @NotNull final String id,
                             @NotNull final String kind,
                             @NotNull final JsonNode data,
                             @Nullable final AgentRef agent,
                             @Nullable final Long run,
                             final boolean late) {
        final LiveConnection.Subscription subscription = connection.subscriptions().get(documentId);
        final DocumentStream stream = this.streams.get(documentId);
        if (subscription == null || stream == null) {
            return this.refused(connection, documentId, id, "not-subscribed");
        }
        if (subscription.access() != LiveDocumentAccess.CHANGE) {
            return this.refused(connection, documentId, id, "read-only");
        }
        if (LiveProtocol.size(LiveProtocol.write(data)) > this.limits.opBytes()) {
            return this.refused(connection, documentId, id, "too-large");
        }
        // The participant, not the account, keys the operation: an agent's id never answers for its person's tab.
        final String key = connection.person().participant() + ":" + id;
        final LiveOpHandler handler = this.handlers.get(kind);
        final LiveOp op = new LiveOp(stream.projectId(), documentId, connection.person(), kind, data, agent,
                agent == null ? id : null, late);
        final LiveAnswer outcome;
        // The handler may wait for the database; it runs under the document's apply lock only, never under the
        // stream's monitor, so presence, joins, leaves and the sweep go on meanwhile. The apply lock keeps the
        // operations of one document in one order from validation to sequence number.
        stream.applying().lock();
        try {
            final Long known;
            final JsonNode kept;
            synchronized (stream) {
                if (stream.member(connection) == null) {
                    return this.refused(connection, documentId, id, "not-subscribed");
                }
                known = stream.sequenced(key);
                kept = known == null ? null : stream.echo(key);
                if (known == null && handler == null) {
                    return this.refused(connection, documentId, id, "unknown-kind");
                }
            }
            if (known != null) {
                // The handler tells what holds now; what the stream keeps is the first answer, if it is still there.
                final LiveVerdict again = handler == null ? null : landed(handler, op);
                if (again != null && !again.accepted()) {
                    subscription.refused(run);
                    return this.refused(connection, documentId, id, Objects.requireNonNull(again.reason()));
                }
                final JsonNode echo = again == null ? kept : again.echo();
                this.ack(connection, documentId, id, known, echo, true);
                return new LiveAnswer(true, null, echo);
            }
            if (subscription.refuses(run)) {
                return this.refused(connection, documentId, id, LiveProtocol.BUSY);
            }
            final LiveVerdict verdict = verdict(handler, op);
            if (verdict.unsure()) {
                stream.unheard(true);
            }
            if (!verdict.accepted()) {
                if (LiveProtocol.BUSY.equals(verdict.reason())) {
                    subscription.refused(run);
                }
                return this.refused(connection, documentId, id, Objects.requireNonNull(verdict.reason()));
            }
            // The database answers again: whatever landed unheard is stored by now, so everyone reads it.
            final boolean unheard = stream.unheard(false);
            outcome = new LiveAnswer(true, null, verdict.echo());
            synchronized (stream) {
                if (verdict.repeated()) {
                    this.ack(connection, documentId, id, stream.seq(), verdict.echo(), true);
                } else {
                    this.sequence(stream, connection, documentId, id, key, kind, verdict);
                }
            }
            if (unheard) {
                this.stale(documentId, null);
            } else if (verdict.repeated()) {
                return outcome;
            }
        } finally {
            stream.applying().unlock();
        }
        this.trimRetained();
        for (final BiConsumer<UUID, UUID> listener : this.applied) {
            try {
                listener.accept(stream.projectId(), documentId);
            } catch (final RuntimeException failure) {
                LOG.warn("A listener of applied live operations failed on document {}", documentId, failure);
            }
        }
        return outcome;
    }

    /**
     * Gives an accepted operation its sequence number, sends it to the document's other subscribers with the notices
     * it carries, and acknowledges it to its sender. The caller holds the stream's monitor and its apply lock.
     *
     * @param stream     the document's stream
     * @param connection the sender
     * @param documentId the document
     * @param id         the sender's id of the operation
     * @param key        the operation's key in the stream's log
     * @param kind       the operation's kind
     * @param verdict    the handler's accepting verdict
     */
    private void sequence(@NotNull final DocumentStream stream,
                          @NotNull final LiveConnection connection,
                          @NotNull final UUID documentId,
                          @NotNull final String id,
                          @NotNull final String key,
                          @NotNull final String kind,
                          @NotNull final LiveVerdict verdict) {
        final ObjectNode op = LiveProtocol.message("op");
        op.put("doc", documentId.toString());
        op.put("id", id);
        op.put("kind", kind);
        op.set("data", verdict.data());
        op.set("by", LiveProtocol.person(connection.person()));
        final long before = stream.logBytes();
        final String text = stream.append(key, op, verdict.echo());
        this.retained.addAndGet(stream.logBytes() - before);
        for (final DocumentStream.Member member : stream.members()) {
            if (member.connection() != connection) {
                this.sendText(member.connection(), text);
            }
            // Notices are keyed by participant, so a person hears of their agent's painting over their tiles,
            // and an agent's connection never takes the notice meant for its person.
            final JsonNode notice = verdict.notices().get(member.connection().person().participant());
            if (notice != null) {
                final ObjectNode noticeMessage = LiveProtocol.message("notice");
                noticeMessage.put("doc", documentId.toString());
                noticeMessage.put("kind", kind);
                noticeMessage.set("data", notice);
                noticeMessage.set("by", LiveProtocol.person(connection.person()));
                this.send(member.connection(), noticeMessage);
            }
        }
        this.ack(connection, documentId, id, stream.seq(), verdict.echo(), false);
    }

    /**
     * Answers the sender of a refused operation with {@code nack}.
     *
     * @param connection the sender
     * @param documentId the document
     * @param id         the sender's id of the operation
     * @param reason     the reason
     * @return the refused outcome
     */
    @NotNull
    private LiveAnswer refused(@NotNull final LiveConnection connection,
                               @NotNull final UUID documentId,
                               @NotNull final String id,
                               @NotNull final String reason) {
        this.nack(connection, documentId, id, reason);
        return new LiveAnswer(false, reason, null);
    }

    /**
     * Tells whether a connection's queue takes a catch-up whole, with the answer before it.
     *
     * @param connection the connection
     * @param missed     the operation messages
     * @return {@code true} if it does
     */
    private static boolean fits(@NotNull final LiveConnection connection, @NotNull final List<String> missed) {
        return connection.fits(missed.size() + 1, missed.stream().mapToLong(LiveProtocol::size).sum());
    }

    /**
     * Drops kept operations until all streams together keep at most {@link LiveLimits#totalRetainedBytes()}: first
     * those of streams nobody has open, then those of the largest windows, the oldest of each first.
     *
     * <p>Called without a stream's monitor; it takes one monitor at a time.
     */
    private void trimRetained() {
        if (this.retained.get() <= this.limits.totalRetainedBytes()) {
            return;
        }
        synchronized (this.trimming) {
            final List<DocumentStream> order = new ArrayList<>(this.streams.values());
            final Map<DocumentStream, Boolean> idle = new HashMap<>();
            final Map<DocumentStream, Long> sizes = new HashMap<>();
            for (final DocumentStream stream : order) {
                synchronized (stream) {
                    idle.put(stream, stream.idle());
                    sizes.put(stream, stream.logBytes());
                }
            }
            order.sort(Comparator.comparing((DocumentStream stream) -> !idle.get(stream))
                    .thenComparing(Comparator.comparingLong((DocumentStream stream) -> sizes.get(stream)).reversed()));
            for (final DocumentStream stream : order) {
                final long excess = this.retained.get() - this.limits.totalRetainedBytes();
                if (excess <= 0) {
                    return;
                }
                synchronized (stream) {
                    this.retained.addAndGet(-stream.trim(excess));
                }
            }
        }
    }

    /**
     * Asks a handler about an operation, turning a failure into a rejection.
     *
     * @param handler the handler of the operation's kind
     * @param op      the operation
     * @return the handler's verdict, or a rejection with the reason {@code failed} if it threw
     */
    @NotNull
    private static LiveVerdict verdict(@NotNull final LiveOpHandler handler, @NotNull final LiveOp op) {
        try {
            return Objects.requireNonNull(handler.handle(op), "verdict");
        } catch (final RuntimeException exception) {
            LOG.warn("The live operation handler of the kind {} failed on document {}", op.kind(), op.documentId(),
                    exception);
            return LiveVerdict.reject("failed");
        }
    }

    /**
     * Asks a handler about an operation that landed before and is sent again.
     *
     * @param handler the handler of the operation's kind
     * @param op      the operation
     * @return the handler's answer; one without content if it threw, as an old answer could pass for the current state
     */
    @Nullable
    private static LiveVerdict landed(@NotNull final LiveOpHandler handler, @NotNull final LiveOp op) {
        try {
            return handler.landed(op);
        } catch (final RuntimeException exception) {
            LOG.warn("The live operation handler of the kind {} could not repeat its answer on document {}",
                    op.kind(), op.documentId(), exception);
            return LiveVerdict.repeated(null);
        }
    }

    /**
     * Acknowledges an operation.
     *
     * @param connection the sender
     * @param documentId the document
     * @param id         the client's operation id
     * @param seq        the sequence number the operation got
     * @param echo       what only the sender learns, or {@code null}
     * @param repeated   whether the operation had landed before, so the sender does not take it for new
     */
    private void ack(@NotNull final LiveConnection connection,
                     @NotNull final UUID documentId,
                     @NotNull final String id,
                     final long seq,
                     @Nullable final JsonNode echo,
                     final boolean repeated) {
        final ObjectNode ack = LiveProtocol.message("ack");
        ack.put("doc", documentId.toString());
        ack.put("id", id);
        ack.put("seq", seq);
        if (echo != null) {
            ack.set("data", echo);
        }
        if (repeated) {
            ack.put("repeated", true);
        }
        this.send(connection, ack);
    }

    /**
     * Refuses an operation.
     *
     * @param connection the sender
     * @param documentId the document
     * @param id         the client's operation id
     * @param reason     why
     */
    private void nack(@NotNull final LiveConnection connection,
                      @NotNull final UUID documentId,
                      @NotNull final String id,
                      @NotNull final String reason) {
        final ObjectNode nack = LiveProtocol.message("nack");
        nack.put("doc", documentId.toString());
        nack.put("id", id);
        nack.put("reason", reason);
        this.send(connection, nack);
    }

    /**
     * Replaces a connection's presence on a document.
     *
     * @param connection the connection
     * @param message    the {@code presence} message
     */
    private void presence(@NotNull final LiveConnection connection, @NotNull final ObjectNode message) {
        final UUID documentId = LiveProtocol.uuid(message, "doc");
        final JsonNode moduleNode = message.get("module");
        final JsonNode stateNode = message.get("state");
        if (documentId == null || moduleNode == null
                || !(moduleNode.isString() && ModuleId.isValid(Objects.requireNonNull(moduleNode.stringValue())))
                || (stateNode != null && !stateNode.isNull() && !stateNode.isObject())) {
            this.reject(connection, "invalid-presence");
            return;
        }
        final String module = Objects.requireNonNull(moduleNode.stringValue());
        ObjectNode state = null;
        if (stateNode instanceof final ObjectNode given) {
            state = LiveProtocol.object();
            for (final String field : PRESENCE_FIELDS) {
                final JsonNode value = given.get(field);
                if (value != null && !value.isNull()) {
                    state.set(field, value);
                }
            }
            if (LiveProtocol.size(LiveProtocol.write(state)) > this.limits.presenceBytes()) {
                LOG.debug("Dropped a presence state of {} on document {} over {} bytes", connection, documentId,
                        this.limits.presenceBytes());
                return;
            }
        }
        final DocumentStream stream = this.streams.get(documentId);
        if (stream == null) {
            return;
        }
        synchronized (stream) {
            final DocumentStream.Member member = stream.member(connection);
            if (member == null) {
                return;
            }
            member.publish(module, state);
            this.presenceChanged(stream);
        }
    }

    /**
     * Starts sending a project's overview to a connection.
     *
     * @param connection the connection
     * @param message    the {@code watch} message
     */
    private void watch(@NotNull final LiveConnection connection, @NotNull final ObjectNode message) {
        final UUID projectId = LiveProtocol.uuid(message, "project");
        if (projectId == null) {
            this.reject(connection, "invalid-watch");
            return;
        }
        if (!connection.watches().contains(projectId) && connection.watches().size() >= this.limits.watches()) {
            this.refuse(connection, "project", projectId, "limit");
            return;
        }
        if (connection.isClosed()) {
            return;
        }
        if (!this.access.member(projectId, connection.person().id())) {
            this.refuse(connection, "project", projectId, "not-found");
            return;
        }
        connection.watches().add(projectId);
        this.watchers.computeIfAbsent(projectId, id -> ConcurrentHashMap.newKeySet()).add(connection);
        if (connection.isClosed()) {
            // The connection closed during the membership check, after its close had collected its watches.
            this.stopWatching(connection, projectId);
            return;
        }
        connection.forgetOverview(projectId);
        this.sendOverviews(projectId, List.of(connection));
    }

    /**
     * Stops sending a project's overview to a connection.
     *
     * @param connection the connection
     * @param message    the {@code unwatch} message
     */
    private void unwatch(@NotNull final LiveConnection connection, @NotNull final ObjectNode message) {
        final UUID projectId = LiveProtocol.uuid(message, "project");
        if (projectId == null) {
            this.reject(connection, "invalid-unwatch");
            return;
        }
        this.stopWatching(connection, projectId);
    }

    /**
     * Removes a connection from a project's watchers.
     *
     * @param connection the connection
     * @param projectId  the project
     */
    void stopWatching(@NotNull final LiveConnection connection, @NotNull final UUID projectId) {
        connection.watches().remove(projectId);
        connection.forgetOverview(projectId);
        final Set<LiveConnection> watching = this.watchers.get(projectId);
        if (watching != null) {
            watching.remove(connection);
            if (watching.isEmpty()) {
                this.watchers.remove(projectId, watching);
            }
        }
    }

    /**
     * Tells a connection that a document or project is refused.
     *
     * @param connection the connection
     * @param field      {@code doc} or {@code project}
     * @param id         the document or project
     * @param reason     {@code not-found} or {@code limit}
     */
    void refuse(@NotNull final LiveConnection connection,
                @NotNull final String field,
                @NotNull final UUID id,
                @NotNull final String reason) {
        final ObjectNode refused = LiveProtocol.message("refused");
        refused.put(field, id.toString());
        refused.put("reason", reason);
        this.send(connection, refused);
    }

    /**
     * Writes the other members of a document as peers, each with the state of every module that published one.
     *
     * @param stream      the stream, whose monitor the caller holds
     * @param viewer      the connection the list is for, left out of it
     * @param changedOnly whether to write only the members whose presence changed since the last presence message
     * @return the peers
     */
    @NotNull
    private ArrayNode peers(@NotNull final DocumentStream stream,
                            @NotNull final LiveConnection viewer,
                            final boolean changedOnly) {
        final ArrayNode peers = LiveProtocol.array();
        for (final DocumentStream.Member member : stream.members()) {
            if (member.connection() == viewer || (changedOnly && !member.changed())) {
                continue;
            }
            final ObjectNode peer = peers.addObject();
            peer.put("connection", member.connection().id());
            peer.set("person", LiveProtocol.person(member.connection().person()));
            final ObjectNode states = peer.putObject("states");
            member.states().forEach(states::set);
        }
        return peers;
    }

    /**
     * Schedules a presence message for a document unless one is scheduled already.
     *
     * @param stream the stream, whose monitor the caller holds
     */
    private void presenceChanged(@NotNull final DocumentStream stream) {
        if (!stream.presenceDue()) {
            return;
        }
        final Instant now = this.scheduler.now();
        this.scheduler.schedule(() -> this.flushPresence(stream), Duration.between(now, stream.nextPresence(now)));
    }

    /**
     * Sends every member of a document what changed among the others: the peers whose presence changed, and the
     * connections that left.
     *
     * @param stream the stream
     */
    private void flushPresence(@NotNull final DocumentStream stream) {
        synchronized (stream) {
            stream.presenceSent(this.scheduler.now());
            final List<String> left = stream.takeLeft();
            for (final DocumentStream.Member member : stream.members()) {
                final ArrayNode peers = this.peers(stream, member.connection(), true);
                if (peers.isEmpty() && left.isEmpty()) {
                    continue;
                }
                final ObjectNode presence = LiveProtocol.message("presence");
                presence.put("doc", stream.documentId().toString());
                presence.set("peers", peers);
                final ArrayNode gone = presence.putArray("left");
                left.forEach(gone::add);
                this.send(member.connection(), presence);
            }
            for (final DocumentStream.Member member : stream.members()) {
                member.takeChanged();
            }
        }
    }

    /**
     * Schedules the overview of a project for its watchers unless it is scheduled already.
     *
     * @param projectId the project
     */
    void overviewChanged(@NotNull final UUID projectId) {
        final Instant now = this.scheduler.now();
        final Instant at;
        synchronized (this.overviewsDue) {
            if (this.overviewsDue.containsKey(projectId)) {
                return;
            }
            final Instant last = this.overviewsSent.get(projectId);
            final Instant earliest = last == null ? now : last.plus(this.limits.overviewInterval());
            at = earliest.isAfter(now) ? earliest : now;
            this.overviewsDue.put(projectId, at);
        }
        this.scheduler.schedule(() -> this.flushOverview(projectId), Duration.between(now, at));
    }

    /**
     * Hands the overview of a project for its watchers to the database work.
     *
     * @param projectId the project
     */
    private void flushOverview(@NotNull final UUID projectId) {
        synchronized (this.overviewsDue) {
            this.overviewsDue.remove(projectId);
            this.overviewsSent.put(projectId, this.scheduler.now());
        }
        final Set<LiveConnection> watching = this.watchers.get(projectId);
        if (watching == null || watching.isEmpty()) {
            return;
        }
        final List<LiveConnection> targets = List.copyOf(watching);
        this.scheduler.work(() -> this.sendOverviews(projectId, targets));
    }

    /**
     * Sends watchers who else has which document of a project open, among the documents each can read, when that
     * changed since the last overview each received.
     *
     * <p>The overview is computed once per person, whatever the number of the person's connections; access is asked
     * once per person.
     *
     * @param projectId the project
     * @param targets   the watchers
     */
    private void sendOverviews(@NotNull final UUID projectId, @NotNull final List<LiveConnection> targets) {
        final Map<UUID, String> byPerson = new HashMap<>();
        for (final LiveConnection connection : targets) {
            if (connection.isClosed() || !connection.watches().contains(projectId)) {
                continue;
            }
            final String overview = byPerson.computeIfAbsent(connection.person().id(),
                    personId -> this.overview(projectId, personId));
            if (connection.overviewChanged(projectId, overview)) {
                this.sendText(connection, overview);
            }
        }
    }

    /**
     * Writes who else has which document of a project open, among the documents a person can read.
     *
     * @param projectId the project
     * @param personId  the person the overview is for, left out of it
     * @return the overview message as text
     */
    @NotNull
    private String overview(@NotNull final UUID projectId, @NotNull final UUID personId) {
        final Map<UUID, List<LivePerson>> open = this.openDocuments(projectId, personId);
        final Set<UUID> readable = open.isEmpty() ? Set.of() : this.access.visible(projectId, personId, open.keySet());
        final ObjectNode overview = LiveProtocol.message("overview");
        overview.put("project", projectId.toString());
        final ArrayNode documents = overview.putArray("documents");
        open.entrySet().stream().filter(entry -> readable.contains(entry.getKey()))
                .sorted(Comparator.comparing(entry -> entry.getKey().toString()))
                .forEach(entry -> {
                    final ObjectNode document = documents.addObject();
                    document.put("doc", entry.getKey().toString());
                    final ArrayNode people = document.putArray("people");
                    for (final LivePerson person : entry.getValue()) {
                        people.add(LiveProtocol.person(person));
                    }
                });
        return LiveProtocol.write(overview);
    }

    /**
     * Collects who has which document of a project open, each participant once per document in the order they joined:
     * a person once for all their tabs, each of their agents apart.
     *
     * @param projectId the project
     * @param exclude   the account left out, the viewer's own; the viewer's agents stay in
     * @return the people by document; documents only the viewer has open are left out
     */
    @NotNull
    @Unmodifiable
    private Map<UUID, List<LivePerson>> openDocuments(@NotNull final UUID projectId, @NotNull final UUID exclude) {
        final Map<UUID, List<LivePerson>> open = new HashMap<>();
        for (final DocumentStream stream : this.streams.values()) {
            if (!stream.projectId().equals(projectId)) {
                continue;
            }
            final List<LivePerson> people = new ArrayList<>();
            synchronized (stream) {
                for (final DocumentStream.Member member : stream.members()) {
                    final LivePerson person = member.connection().person();
                    // The viewer's own tabs are left out, the viewer's agents are not: an agent is never hidden.
                    if (!person.participant().equals(exclude) && people.stream()
                            .noneMatch(known -> known.participant().equals(person.participant()))) {
                        people.add(person);
                    }
                }
            }
            if (!people.isEmpty()) {
                open.put(stream.documentId(), List.copyOf(people));
            }
        }
        return Map.copyOf(open);
    }

    /**
     * Withdraws everything of a closed connection: its subscriptions, presence and watches.
     *
     * @param connection the connection, already marked closed
     */
    private void forget(@NotNull final LiveConnection connection) {
        if (this.connections.remove(connection.id()) != null) {
            this.release(connection.person().participant());
        }
        for (final UUID documentId : List.copyOf(connection.subscriptions().keySet())) {
            this.leave(connection, documentId);
        }
        for (final UUID projectId : List.copyOf(connection.watches())) {
            this.stopWatching(connection, projectId);
        }
    }

    /**
     * Queues a message for a connection.
     *
     * @param connection the connection
     * @param message    the message
     */
    void send(@NotNull final LiveConnection connection, @NotNull final ObjectNode message) {
        this.sendText(connection, LiveProtocol.write(message));
    }

    /**
     * Queues a message text for a connection, and has the connection closed if its queue is full.
     *
     * <p>The close runs on the scheduler, because the caller may hold a stream's monitor, and closing takes others.
     *
     * @param connection the connection
     * @param text       the message
     */
    private void sendText(@NotNull final LiveConnection connection, @NotNull final String text) {
        if (!connection.enqueue(text)) {
            this.scheduler.schedule(() -> this.close(connection, LiveProtocol.SLOW, "Too slow to receive"),
                    Duration.ZERO);
        }
    }

    /**
     * Closes silent connections, checks access when it is due, drops streams idle for the retention time, and
     * schedules the next sweep.
     */
    void sweep() {
        if (this.stopped) {
            return;
        }
        try {
            final Instant now = this.scheduler.now();
            for (final LiveConnection connection : List.copyOf(this.connections.values())) {
                // An agent's in-process connection has no socket to fall silent; its owner ends it after its own
                // quiet time, which is longer than a browser's.
                if (connection.person().agent() == null
                        && !now.isBefore(connection.lastReceived().plus(this.limits.idleTimeout()))) {
                    this.close(connection, LiveProtocol.IDLE, "No message for too long");
                }
            }
            if (!now.isBefore(this.nextAccessCheck)) {
                final Instant previous = this.nextAccessCheck.minus(this.limits.accessRecheck());
                this.nextAccessCheck = now.plus(this.limits.accessRecheck());
                this.scheduler.work(() -> this.checkAccess(previous));
            }
            final List<UUID> dropped = new ArrayList<>();
            for (final DocumentStream stream : List.copyOf(this.streams.values())) {
                synchronized (stream) {
                    if (!stream.retired() && stream.retireIfIdle(now)) {
                        this.retained.addAndGet(-stream.trim(stream.logBytes()));
                        this.streams.remove(stream.documentId(), stream);
                        dropped.add(stream.documentId());
                    }
                }
            }
            for (final UUID documentId : dropped) {
                for (final LiveOpHandler handler : this.handlers.values()) {
                    try {
                        handler.retired(documentId);
                    } catch (final RuntimeException exception) {
                        LOG.warn("The live operation handler of the kind {} failed to drop document {}",
                                handler.kind(), documentId, exception);
                    }
                }
            }
        } finally {
            if (!this.stopped) {
                this.sweepCancel = this.scheduler.schedule(this::sweep, this.limits.sweepInterval());
            }
        }
    }

    /**
     * Checks the session, the account and the access of every connection again; see
     * {@link LiveAccessChecks#checkAccess(Instant)}.
     *
     * @param since when the last check ran
     */
    void checkAccess(@NotNull final Instant since) {
        this.checks.checkAccess(since);
    }

    /**
     * Checks again, at once, what everyone with a document of a project open may do there, because the rules that
     * decide it changed: a role, a module or scope rule, a folder's access, an agent's grant or the project's agent
     * policy.
     *
     * <p>Every subscriber of the project's open documents, people and agents alike, is told {@code access} with
     * what they may do now ({@code read} or {@code change}), even when that stayed the same, so a client reads its
     * finer access again (which columns, layers or fields it may change); one that lost the document is refused it as
     * if it did not exist. Watchers of the project's overview are checked as well. The check runs on the scheduler's
     * worker, never on the caller's thread, so a caller inside a transaction does not wait for it; call it after the
     * change is committed.
     *
     * @param projectId the project whose rules changed
     * @throws NullPointerException if {@code projectId} is {@code null}
     */
    public void accessChanged(@NotNull final UUID projectId) {
        Objects.requireNonNull(projectId, "projectId");
        if (!this.stopped) {
            this.scheduler.work(() -> this.checks.recheck(projectId));
        }
    }

    /**
     * Checks again, at once, what everyone may do in every open document, as {@link #accessChanged(UUID)} does for
     * one project: for a change that reaches every project, such as agents being switched off for the installation.
     */
    public void accessChanged() {
        if (!this.stopped) {
            this.scheduler.work(() -> this.checks.recheck(null));
        }
    }

    /**
     * Checks again, at once, whether everyone connected may still use the server, because the legal documents people
     * agree to changed. A person who has to agree first is closed with {@link LiveProtocol#SESSION_ENDED}. The check
     * runs on the scheduler's worker; call it after the change is committed.
     */
    public void admissionChanged() {
        if (!this.stopped) {
            this.scheduler.work(this.checks::checkAdmission);
        }
    }

    /**
     * Returns the open connections.
     *
     * @return a copy of the connections
     */
    @NotNull
    @Unmodifiable
    List<LiveConnection> openConnections() {
        return List.copyOf(this.connections.values());
    }

    /**
     * Returns who the hub asks about access.
     *
     * @return the access answers
     */
    @NotNull
    LiveAccess access() {
        return this.access;
    }
}
