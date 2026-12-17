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

import de.splatgames.parison.server.content.live.service.access.LiveAccess;
import de.splatgames.parison.server.content.live.service.access.LiveDocumentAccess;
import de.splatgames.parison.server.content.live.service.access.LivePerson;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Fakes for driving the live hub without a container, a database or real time.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LiveTestKit {

    /**
     * Reads the messages the hub sends.
     */
    @NotNull
    static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * Prevents instantiation.
     */
    private LiveTestKit() {
    }

    /**
     * Returns the default limits with a few bounds changed.
     *
     * @param queueMessages the outbound queue length
     * @param burst         the burst of the rate bucket
     * @param ratePerSecond the refill rate
     * @param retainedOps   the operations kept per document
     * @return the limits
     */
    @NotNull
    static LiveLimits limits(final int queueMessages,
                             final int burst,
                             final double ratePerSecond,
                             final int retainedOps) {
        final LiveLimits base = LiveLimits.defaults();
        return new LiveLimits(base.messageBytes(), base.presenceBytes(), base.opBytes(), base.subscriptions(),
                base.watches(), 3, queueMessages, base.queueBytes(), ratePerSecond, burst, base.heartbeat(),
                base.idleTimeout(), base.sweepInterval(), base.accessRecheck(), base.presenceInterval(),
                base.overviewInterval(), retainedOps, base.retainedBytes(), base.streamRetention(),
                base.totalRetainedBytes(), base.membersPerPerson());
    }

    /**
     * A clock and timer that only move when told to.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class ManualScheduler implements LiveScheduler {

        /**
         * The tasks waiting, the earliest first and in the order they were scheduled among equals.
         */
        @NotNull
        private final PriorityQueue<Task> tasks = new PriorityQueue<>();

        /**
         * The current instant.
         */
        @NotNull
        private Instant now = Instant.parse("2026-11-29T12:00:00Z");

        /**
         * Counts the tasks scheduled, to keep their order.
         */
        private long counter;

        /**
         * Returns the current instant.
         *
         * @return the instant
         */
        @NotNull
        @Override
        public Instant now() {
            return this.now;
        }

        /**
         * Queues a task.
         *
         * @param task  the task
         * @param delay the delay
         * @return a function that cancels the task
         */
        @NotNull
        @Override
        public Runnable schedule(@NotNull final Runnable task, @NotNull final Duration delay) {
            final Task entry = new Task(this.now.plus(delay.isNegative() ? Duration.ZERO : delay), this.counter++,
                    task);
            this.tasks.add(entry);
            return () -> this.tasks.remove(entry);
        }

        /**
         * Runs every task that is due now, including tasks those tasks schedule without delay.
         */
        void runDue() {
            this.advance(Duration.ZERO);
        }

        /**
         * Moves time forward, running every task that falls due on the way at its own instant.
         *
         * @param duration how far
         */
        void advance(@NotNull final Duration duration) {
            final Instant target = this.now.plus(duration);
            while (!this.tasks.isEmpty() && !this.tasks.peek().due().isAfter(target)) {
                final Task next = this.tasks.poll();
                if (next.due().isAfter(this.now)) {
                    this.now = next.due();
                }
                next.task().run();
            }
            this.now = target;
        }

        /**
         * One waiting task.
         *
         * @param due   when it runs
         * @param order its place among tasks due at the same instant
         * @param task  the task
         * @author Erik Pförtner
         * @since 0.1.0
         */
        private record Task(@NotNull Instant due, long order, @NotNull Runnable task) implements Comparable<Task> {

            /**
             * Orders by due instant, then by scheduling order.
             *
             * @param other the other task
             * @return the comparison
             */
            @Override
            public int compareTo(@NotNull final Task other) {
                final int byDue = this.due.compareTo(other.due);
                return byDue != 0 ? byDue : Long.compare(this.order, other.order);
            }
        }
    }

    /**
     * A socket that records what is sent to it and how it was closed.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class FakeTransport implements LiveTransport {

        /**
         * The messages sent, in order.
         */
        @NotNull
        private final List<String> sent = new ArrayList<>();

        /**
         * Sends whose callback was held back, while {@link #hold} is set.
         */
        @NotNull
        private final List<Callback> held = new ArrayList<>();

        /**
         * Whether sends stay outstanding, like a client that stopped reading.
         */
        private boolean hold;

        /**
         * The close code, or {@code -1} while open.
         */
        private int closeCode = -1;

        /**
         * Records a message and completes the send at once, unless sends are held.
         *
         * @param text     the message
         * @param callback told when the send ends
         */
        @Override
        public void send(@NotNull final String text, @NotNull final Callback callback) {
            this.sent.add(text);
            if (this.hold) {
                this.held.add(callback);
            } else {
                callback.done(true);
            }
        }

        /**
         * Records the close.
         *
         * @param code   the close code
         * @param reason the reason
         */
        @Override
        public void close(final int code, @NotNull final String reason) {
            if (this.closeCode == -1) {
                this.closeCode = code;
            }
        }

        /**
         * Holds back the completion of every later send.
         */
        void hold() {
            this.hold = true;
        }

        /**
         * Returns the close code.
         *
         * @return the code, or {@code -1} while open
         */
        int closeCode() {
            return this.closeCode;
        }

        /**
         * Returns and forgets the messages sent so far.
         *
         * @return the messages as trees
         */
        @NotNull
        @Unmodifiable
        List<JsonNode> drain() {
            final List<JsonNode> messages = this.sent.stream().map(MAPPER::readTree).toList();
            this.sent.clear();
            return messages;
        }

        /**
         * Returns and forgets the messages of one type sent so far, dropping the others too.
         *
         * @param type the message type
         * @return the messages of that type, in order
         */
        @NotNull
        @Unmodifiable
        List<JsonNode> drain(@NotNull final String type) {
            return this.drain().stream().filter(message -> type.equals(message.path("t").asString())).toList();
        }
    }

    /**
     * Access rules held in maps: who may read or change which document, who is a member of which project.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class FakeAccess implements LiveAccess {

        /**
         * The people with an active account.
         */
        @NotNull
        private final Map<UUID, LivePerson> people = new HashMap<>();

        /**
         * The documents of each project.
         */
        @NotNull
        private final Map<UUID, UUID> projectOf = new HashMap<>();

        /**
         * The access per person and document.
         */
        @NotNull
        private final Map<String, LiveDocumentAccess> grants = new HashMap<>();

        /**
         * The sessions that ended.
         */
        @NotNull
        private final Set<String> ended = new HashSet<>();

        /**
         * The people who have to agree to a legal document first.
         */
        @NotNull
        private final Set<UUID> waiting = new HashSet<>();

        /**
         * The agents' own access by connection and document.
         */
        @NotNull
        private final Map<String, LiveDocumentAccess> agentGrants = new HashMap<>();

        /**
         * How often an agent's access was asked.
         */
        private int agentQueries;

        /**
         * How often a document's access was asked.
         */
        private int queries;

        /**
         * Returns how often a document's access was asked.
         *
         * @return the count
         */
        int queries() {
            return this.queries;
        }

        /**
         * The sessions kept alive, in order.
         */
        @NotNull
        private final List<String> keptAlive = new ArrayList<>();

        /**
         * Adds an active person who is a member of every project the fake knows.
         *
         * @param name the login name, also the display name with a capital
         * @return the person
         */
        @NotNull
        LivePerson person(@NotNull final String name) {
            final LivePerson person = new LivePerson(UUID.randomUUID(), name,
                    Character.toUpperCase(name.charAt(0)) + name.substring(1));
            this.people.put(person.id(), person);
            return person;
        }

        /**
         * Adds a document to a project.
         *
         * @param projectId the project
         * @return the document id
         */
        @NotNull
        UUID document(@NotNull final UUID projectId) {
            final UUID documentId = UUID.randomUUID();
            this.projectOf.put(documentId, projectId);
            return documentId;
        }

        /**
         * Sets what a person may do with a document.
         *
         * @param person     the person
         * @param documentId the document
         * @param access     the access
         */
        void grant(@NotNull final LivePerson person,
                   @NotNull final UUID documentId,
                   @NotNull final LiveDocumentAccess access) {
            this.grants.put(person.id() + ":" + documentId, access);
        }

        /**
         * Adds a person made elsewhere, such as the person an agent acts for.
         *
         * @param person the person
         */
        void add(@NotNull final LivePerson person) {
            this.people.put(person.id(), person);
        }

        /**
         * Sets what an agent may do with a document, narrower than its person; without it the agent has its
         * person's access.
         *
         * @param connectionId the agent's connection
         * @param documentId   the document
         * @param access       the access
         */
        void grantAgent(@NotNull final UUID connectionId,
                        @NotNull final UUID documentId,
                        @NotNull final LiveDocumentAccess access) {
            this.agentGrants.put(connectionId + ":" + documentId, access);
        }

        /**
         * Returns how often an agent's access was asked.
         *
         * @return the number of questions about agents
         */
        int agentQueries() {
            return this.agentQueries;
        }

        /**
         * Disables a person's account.
         *
         * @param person the person
         */
        void disable(@NotNull final LivePerson person) {
            this.people.remove(person.id());
        }

        /**
         * Ends a session.
         *
         * @param sessionId the session
         */
        void endSession(@NotNull final String sessionId) {
            this.ended.add(sessionId);
        }

        /**
         * Sets whether a person has to agree to a legal document first.
         *
         * @param person the person
         * @param needed whether an agreement is missing
         */
        void needAgreement(@NotNull final LivePerson person, final boolean needed) {
            if (needed) {
                this.waiting.add(person.id());
            } else {
                this.waiting.remove(person.id());
            }
        }

        /**
         * Tells whether the person has nothing to agree to.
         *
         * @param person the person
         * @return {@code true} unless {@link #needAgreement(LivePerson, boolean)} named them
         */
        @Override
        public boolean admitted(@NotNull final LivePerson person) {
            return !this.waiting.contains(person.id());
        }

        /**
         * Returns an active person.
         *
         * @param userId the account id
         * @return the person, or {@code null}
         */
        @Nullable
        @Override
        public LivePerson person(@NotNull final UUID userId) {
            return this.people.get(userId);
        }

        /**
         * Returns the access granted, or none for a document of another project or one never granted.
         *
         * @param projectId  the project
         * @param documentId the document
         * @param userId     the account id
         * @return the access
         */
        @NotNull
        @Override
        public LiveDocumentAccess document(@NotNull final UUID projectId,
                                           @NotNull final UUID documentId,
                                           @NotNull final UUID userId) {
            this.queries++;
            if (!projectId.equals(this.projectOf.get(documentId)) || !this.people.containsKey(userId)) {
                return LiveDocumentAccess.NONE;
            }
            return this.grants.getOrDefault(userId + ":" + documentId, LiveDocumentAccess.NONE);
        }

        /**
         * Answers an agent's own access where one was set, and the person's otherwise.
         *
         * @param projectId   the project
         * @param documentId  the document
         * @param participant the participant
         * @return the access
         */
        @NotNull
        @Override
        public LiveDocumentAccess document(@NotNull final UUID projectId,
                                           @NotNull final UUID documentId,
                                           @NotNull final LivePerson participant) {
            final LiveDocumentAccess person = this.document(projectId, documentId, participant.id());
            if (participant.agent() == null) {
                return person;
            }
            this.agentQueries++;
            final LiveDocumentAccess own = this.agentGrants.get(participant.participant() + ":" + documentId);
            return own == null || person == LiveDocumentAccess.NONE ? person : own;
        }

        /**
         * Tells whether the person is active and the project has a document.
         *
         * @param projectId the project
         * @param userId    the account id
         * @return {@code true} for an active person and a known project
         */
        @Override
        public boolean member(@NotNull final UUID projectId, @NotNull final UUID userId) {
            return this.people.containsKey(userId) && this.projectOf.containsValue(projectId);
        }

        /**
         * Returns the documents the person may read.
         *
         * @param projectId   the project
         * @param userId      the account id
         * @param documentIds the documents
         * @return the readable ones
         */
        @NotNull
        @Unmodifiable
        @Override
        public Set<UUID> visible(@NotNull final UUID projectId,
                                 @NotNull final UUID userId,
                                 @NotNull final Collection<UUID> documentIds) {
            final Set<UUID> visible = new HashSet<>();
            for (final UUID documentId : documentIds) {
                if (this.document(projectId, documentId, userId) != LiveDocumentAccess.NONE) {
                    visible.add(documentId);
                }
            }
            return Set.copyOf(visible);
        }

        /**
         * Tells whether the session was not ended.
         *
         * @param sessionId the session
         * @return {@code true} unless {@link #endSession(String)} named it
         */
        @Override
        public boolean sessionAlive(@NotNull final String sessionId) {
            return !this.ended.contains(sessionId);
        }

        /**
         * Records that a session was kept alive.
         *
         * @param sessionId the session
         */
        @Override
        public void keepAlive(@NotNull final String sessionId) {
            this.keptAlive.add(sessionId);
        }

        /**
         * Returns the sessions kept alive, in order, repeats included.
         *
         * @return the session ids
         */
        @NotNull
        List<String> keptAlive() {
            return List.copyOf(this.keptAlive);
        }
    }
}
