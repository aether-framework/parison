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

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The live state of one document: its sequence of operations, the recent operations kept for catch-up, and who has
 * it open with which presence.
 *
 * <p>Sequence numbers count from 1 within an epoch, a random id made with the stream. The stream lives while someone
 * subscribes and for {@link LiveLimits#streamRetention()} after; a stream made later has another epoch, so a client
 * that names the old one learns that it must reload instead of receiving numbers that mean something else.
 *
 * <p>Every method must be called with the stream's monitor held ({@code synchronized (stream)}); the hub holds it
 * while it sequences an operation and sends it, so every subscriber receives the operations of a document in sequence
 * order.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DocumentStream {

    /**
     * What joins an echo to its operation in a catch-up, before the operation's closing brace.
     */
    private static final String ECHO_FIELD = ",\"echo\":";

    /**
     * What ends an operation in a catch-up whose echo is no longer at hand: its sender asks for it by sending again.
     */
    private static final String AGAIN = ",\"again\":true}";

    /**
     * The project of the document.
     */
    @NotNull
    private final UUID projectId;

    /**
     * The document.
     */
    @NotNull
    private final UUID documentId;

    /**
     * The epoch the sequence numbers count in.
     */
    @NotNull
    private final String epoch;

    /**
     * The bounds of what is kept.
     */
    @NotNull
    private final LiveLimits limits;

    /**
     * The recent operations, oldest first.
     */
    @NotNull
    private final ArrayDeque<Entry> log = new ArrayDeque<>();

    /**
     * The sequence numbers of the kept operations by the sender's account and the client's operation id.
     */
    @NotNull
    private final Map<String, Long> ids = new HashMap<>();

    /**
     * What only the senders of kept operations learn, as text by the operation's key, oldest first.
     */
    @NotNull
    private final LinkedHashMap<String, String> echoes = new LinkedHashMap<>();

    /**
     * The connections that have the document open, in the order they subscribed.
     */
    @NotNull
    private final Map<String, Member> members = new LinkedHashMap<>();

    /**
     * The connections that left since the last presence message, which the next one names.
     */
    @NotNull
    private final Set<String> left = new LinkedHashSet<>();

    /**
     * The last sequence number given out; zero before the first operation.
     */
    private long seq;

    /**
     * The payload bytes of the kept operations and of what their senders learn.
     */
    private long logBytes;

    /**
     * Whether an operation may have landed that nobody heard of; guarded by the apply lock.
     */
    private boolean unheard;

    /**
     * Whether a presence message is scheduled.
     */
    private boolean presenceScheduled;

    /**
     * When the last presence message was sent, or {@code null} before the first.
     */
    @Nullable
    private Instant lastPresence;

    /**
     * Since when nobody has the document open, or {@code null} while someone has.
     */
    @Nullable
    private Instant idleSince;

    /**
     * Whether the hub dropped the stream; a dropped stream takes no members.
     */
    private boolean retired;

    /**
     * Serializes the operations of the document from validation to sequencing, without the stream's monitor, so that
     * database work never holds up presence, joins or the sweep, while the operations are still applied and sequenced
     * in one order.
     */
    @NotNull
    private final ReentrantLock applying = new ReentrantLock(true);

    /**
     * Creates a stream with nobody subscribed.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param epoch      the epoch
     * @param limits     the bounds
     * @param now        the current instant
     */
    DocumentStream(@NotNull final UUID projectId,
                   @NotNull final UUID documentId,
                   @NotNull final String epoch,
                   @NotNull final LiveLimits limits,
                   @NotNull final Instant now) {
        this.projectId = Objects.requireNonNull(projectId, "projectId");
        this.documentId = Objects.requireNonNull(documentId, "documentId");
        this.epoch = Objects.requireNonNull(epoch, "epoch");
        this.limits = Objects.requireNonNull(limits, "limits");
        this.idleSince = now;
    }

    /**
     * Returns the lock that serializes the document's operations.
     *
     * @return the lock, held while an operation is applied and sequenced
     */
    @NotNull
    ReentrantLock applying() {
        return this.applying;
    }

    /**
     * Notes whether an operation may have landed that nobody heard of. The caller holds the apply lock.
     *
     * @param unheard whether one may have
     * @return whether one might have before
     */
    boolean unheard(final boolean unheard) {
        final boolean before = this.unheard;
        this.unheard = unheard;
        return before;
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
     * Returns the document.
     *
     * @return the document id
     */
    @NotNull
    UUID documentId() {
        return this.documentId;
    }

    /**
     * Returns the epoch.
     *
     * @return the epoch
     */
    @NotNull
    String epoch() {
        return this.epoch;
    }

    /**
     * Returns the last sequence number given out.
     *
     * @return the number, zero before the first operation
     */
    long seq() {
        return this.seq;
    }

    /**
     * Tells whether the hub dropped the stream.
     *
     * @return {@code true} once retired
     */
    boolean retired() {
        return this.retired;
    }

    /**
     * Drops the stream if nobody had it open for the retention time.
     *
     * @param now the current instant
     * @return {@code true} if the stream is retired now
     */
    boolean retireIfIdle(@NotNull final Instant now) {
        if (!this.retired && this.idleSince != null
                && !now.isBefore(this.idleSince.plus(this.limits.streamRetention()))) {
            this.retired = true;
        }
        return this.retired;
    }

    /**
     * Adds a connection, or keeps it if it is a member already.
     *
     * @param connection the connection
     */
    void join(@NotNull final LiveConnection connection) {
        this.members.putIfAbsent(connection.id(), new Member(connection));
        this.left.remove(connection.id());
        this.idleSince = null;
    }

    /**
     * Counts the members of one participant: a person's own tabs, or one agent's connection, never the two together,
     * so an agent never takes up a place of its person's tabs.
     *
     * @param participant the participant key, the account id of a person or the connection id of an agent
     * @return the number of the participant's connections that have the document open
     */
    int membersOf(@NotNull final UUID participant) {
        int count = 0;
        for (final Member member : this.members.values()) {
            if (member.connection().person().participant().equals(participant)) {
                count++;
            }
        }
        return count;
    }

    /**
     * Removes a connection and its presence.
     *
     * @param connection the connection
     * @param now        the current instant
     * @return {@code true} if it was a member
     */
    boolean leave(@NotNull final LiveConnection connection, @NotNull final Instant now) {
        final boolean removed = this.members.remove(connection.id()) != null;
        if (removed) {
            this.left.add(connection.id());
        }
        if (this.members.isEmpty() && this.idleSince == null) {
            this.idleSince = now;
        }
        return removed;
    }

    /**
     * Returns a member.
     *
     * @param connection the connection
     * @return the member, or {@code null} if the connection does not have the document open
     */
    @Nullable
    Member member(@NotNull final LiveConnection connection) {
        return this.members.get(connection.id());
    }

    /**
     * Returns the members in the order they subscribed.
     *
     * @return a copy of the members
     */
    @NotNull
    @Unmodifiable
    List<Member> members() {
        return List.copyOf(this.members.values());
    }

    /**
     * Returns the sequence number a sender's operation got, if it is still kept.
     *
     * @param key the sender's account id and the client's operation id
     * @return the number, or {@code null} if no kept operation has this key
     */
    @Nullable
    Long sequenced(@NotNull final String key) {
        return this.ids.get(key);
    }

    /**
     * Returns what the sender of a kept operation learned in its acknowledgment, for one whose answer was lost.
     *
     * @param key the sender's account id and the client's operation id
     * @return the payload, or {@code null} if there was none or it is no longer kept
     */
    @Nullable
    JsonNode echo(@NotNull final String key) {
        final String text = this.echoes.get(key);
        return text == null ? null : LiveProtocol.read(text);
    }

    /**
     * Gives the next sequence number to an operation and keeps it for catch-up. Over the byte bound, what only the
     * senders learn goes before any operation, the oldest first.
     *
     * @param key     the sender's account id and the client's operation id
     * @param message the operation message others receive, without its {@code seq}, which is added here
     * @param echo    what only the sender learns, or {@code null}
     * @return the message as text
     */
    @NotNull
    String append(@NotNull final String key, @NotNull final ObjectNode message,
                  @Nullable final JsonNode echo) {
        this.seq++;
        message.put("seq", this.seq);
        final String text = LiveProtocol.write(message);
        final Entry entry = new Entry(this.seq, key, text, LiveProtocol.size(text), echo != null);
        this.log.addLast(entry);
        this.ids.put(key, this.seq);
        this.logBytes += entry.bytes();
        if (echo != null) {
            final String learned = LiveProtocol.write(echo);
            this.echoes.put(key, learned);
            this.logBytes += echoBytes(learned);
        }
        while (this.logBytes > this.limits.retainedBytes() && this.dropEcho() > 0) {
            // Every round frees the oldest one.
        }
        while (this.log.size() > this.limits.retainedOps()
                || (this.logBytes > this.limits.retainedBytes() && this.log.size() > 1)) {
            this.dropOldest();
        }
        return text;
    }

    /**
     * Drops the oldest kept operation, with what its sender learned.
     *
     * @return the bytes freed
     */
    private long dropOldest() {
        final Entry dropped = this.log.removeFirst();
        this.ids.remove(dropped.key());
        final String echo = this.echoes.remove(dropped.key());
        final long freed = dropped.bytes() + (echo == null ? 0 : echoBytes(echo));
        this.logBytes -= freed;
        return freed;
    }

    /**
     * Drops the oldest of what only the senders learn; its operation stays.
     *
     * @return the bytes freed, zero if nothing is kept
     */
    private long dropEcho() {
        final Map.Entry<String, String> oldest = this.echoes.pollFirstEntry();
        if (oldest == null) {
            return 0;
        }
        final long freed = echoBytes(oldest.getValue());
        this.logBytes -= freed;
        return freed;
    }

    /**
     * Returns the bytes an echo adds to its operation in a catch-up.
     *
     * @param echo the echo as text
     * @return its UTF-8 bytes with those of the field's name
     */
    private static long echoBytes(@NotNull final String echo) {
        return (long) LiveProtocol.size(echo) + LiveProtocol.size(ECHO_FIELD);
    }

    /**
     * Returns the payload bytes of the kept operations and of what their senders learn.
     *
     * @return the bytes
     */
    long logBytes() {
        return this.logBytes;
    }

    /**
     * Tells whether nobody has the document open.
     *
     * @return {@code true} without members
     */
    boolean idle() {
        return this.members.isEmpty();
    }

    /**
     * Drops what only the senders learn and then the oldest kept operations, until a number of bytes is freed or
     * nothing is kept; a client that missed a dropped operation reloads instead of catching up.
     *
     * @param bytes the bytes to free
     * @return the bytes freed
     */
    long trim(final long bytes) {
        long freed = 0;
        while (freed < bytes && !this.echoes.isEmpty()) {
            freed += this.dropEcho();
        }
        while (freed < bytes && !this.log.isEmpty()) {
            freed += this.dropOldest();
        }
        return freed;
    }

    /**
     * Returns and forgets the connections that left since the last presence message.
     *
     * @return their ids, in the order they left
     */
    @NotNull
    @Unmodifiable
    List<String> takeLeft() {
        final List<String> taken = List.copyOf(this.left);
        this.left.clear();
        return taken;
    }

    /**
     * Returns the kept operations after a sequence number, if the stream still keeps all of them.
     *
     * @param epoch  the epoch the client counted in, or {@code null} if it named none
     * @param since  the last sequence number the client has
     * @param learns the participant whose own operations carry what their acknowledgment said, as {@code echo}, since
     *               it may have been lost; {@code null} for nobody
     * @param echoes whether to add what is kept of it; without, and where it is no longer kept, the operation says
     *               {@code again}, and its sender asks for the answer by sending it again
     * @return the operation messages after {@code since} in order, or {@code null} if the client must reload: another
     *         epoch, a number from the future, or operations no longer kept
     */
    @Nullable
    @Unmodifiable
    List<String> since(@Nullable final String epoch, final long since,
                       @Nullable final String learns,
                       final boolean echoes) {
        if (!this.epoch.equals(epoch) || since < 0 || since > this.seq) {
            return null;
        }
        if (since == this.seq) {
            return List.of();
        }
        final Entry oldest = this.log.peekFirst();
        if (oldest == null || oldest.seq() > since + 1) {
            return null;
        }
        final List<String> missed = new ArrayList<>();
        for (final Entry entry : this.log) {
            if (entry.seq() > since) {
                if (learns == null || !entry.learned() || !entry.key().startsWith(learns + ":")) {
                    missed.add(entry.text());
                    continue;
                }
                final String echo = echoes ? this.echoes.get(entry.key()) : null;
                missed.add(entry.text().substring(0, entry.text().length() - 1)
                        + (echo == null ? AGAIN : ECHO_FIELD + echo + "}"));
            }
        }
        return List.copyOf(missed);
    }

    /**
     * Marks that a presence message is due and tells whether one has to be scheduled.
     *
     * @return {@code true} if none was scheduled yet
     */
    boolean presenceDue() {
        if (this.presenceScheduled) {
            return false;
        }
        this.presenceScheduled = true;
        return true;
    }

    /**
     * Returns when the next presence message may be sent.
     *
     * @param now the current instant
     * @return {@code now}, or the instant one presence interval after the last message
     */
    @NotNull
    Instant nextPresence(@NotNull final Instant now) {
        if (this.lastPresence == null) {
            return now;
        }
        final Instant next = this.lastPresence.plus(this.limits.presenceInterval());
        return next.isAfter(now) ? next : now;
    }

    /**
     * Notes that the presence message was sent.
     *
     * @param now the current instant
     */
    void presenceSent(@NotNull final Instant now) {
        this.presenceScheduled = false;
        this.lastPresence = now;
    }

    /**
     * One kept operation.
     *
     * @param seq   its sequence number
     * @param key   the sender's account id and the client's operation id
     * @param text  the operation message
     * @param bytes the size of the message in UTF-8 bytes
     * @param learned whether its sender learned something only for it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Entry(long seq, @NotNull String key, @NotNull String text, int bytes, boolean learned) {

        /**
         * Checks that no part is missing.
         *
         * @throws NullPointerException if a part is {@code null}
         */
        private Entry {
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(text, "text");
        }
    }

    /**
     * A connection that has the document open, with its presence.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Member {

        /**
         * The most modules whose presence one connection keeps on a document at once.
         */
        static final int MODULES_PER_MEMBER = 4;

        /**
         * The connection.
         */
        @NotNull
        private final LiveConnection connection;

        /**
         * The presence state of each module that published one, oldest first.
         */
        @NotNull
        private final Map<String, ObjectNode> states = new LinkedHashMap<>();

        /**
         * Whether the presence changed since the last presence message.
         */
        private boolean changed = true;

        /**
         * Creates a member without presence.
         *
         * @param connection the connection
         */
        Member(@NotNull final LiveConnection connection) {
            this.connection = Objects.requireNonNull(connection, "connection");
        }

        /**
         * Returns the connection.
         *
         * @return the connection
         */
        @NotNull
        LiveConnection connection() {
            return this.connection;
        }

        /**
         * Returns the presence state of each module that published one.
         *
         * @return a copy, by module id, oldest first
         */
        @NotNull
        @Unmodifiable
        Map<String, ObjectNode> states() {
            return Collections.unmodifiableMap(new LinkedHashMap<>(this.states));
        }

        /**
         * Replaces a module's presence; a fifth module's state displaces the oldest.
         *
         * @param module the module that publishes it
         * @param state  the state, or {@code null} to withdraw it
         */
        void publish(@NotNull final String module, @Nullable final ObjectNode state) {
            if (state == null) {
                this.states.remove(module);
            } else {
                this.states.remove(module);
                while (this.states.size() >= MODULES_PER_MEMBER) {
                    this.states.remove(this.states.keySet().iterator().next());
                }
                this.states.put(module, state);
            }
            this.changed = true;
        }

        /**
         * Tells whether the presence changed since the last presence message, and forgets it.
         *
         * @return {@code true} if it changed or the member is new
         */
        boolean takeChanged() {
            final boolean was = this.changed;
            this.changed = false;
            return was;
        }

        /**
         * Tells whether the presence changed since the last presence message.
         *
         * @return {@code true} if it changed or the member is new
         */
        boolean changed() {
            return this.changed;
        }
    }
}
