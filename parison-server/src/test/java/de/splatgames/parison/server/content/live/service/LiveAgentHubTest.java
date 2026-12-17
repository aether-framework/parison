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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.actor.AgentRef;
import de.splatgames.parison.server.content.live.agent.AgentParticipants;
import de.splatgames.parison.server.content.live.agent.LiveSubmitResult;
import de.splatgames.parison.server.content.live.agent.SubmittedOp;
import de.splatgames.parison.server.content.live.service.LiveTestKit.FakeAccess;
import de.splatgames.parison.server.content.live.service.LiveTestKit.FakeTransport;
import de.splatgames.parison.server.content.live.service.LiveTestKit.ManualScheduler;
import de.splatgames.parison.server.content.live.service.access.LiveDocumentAccess;
import de.splatgames.parison.server.content.live.service.access.LivePerson;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.testing.AgentFixtures;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Checks the hub with an agent as a participant of its own: it is never its person's second tab, never takes or hides
 * a notice meant for its person, shows in presence while it works and leaves after its quiet time, and loses or keeps
 * its access with the rules, told at once when they change.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LiveAgentHubTest {

    /**
     * The project of the documents.
     */
    @NotNull
    private final UUID project = UUID.randomUUID();

    /**
     * Answers who may do what.
     */
    @NotNull
    private final FakeAccess access = new FakeAccess();

    /**
     * The hub's clock and timer.
     */
    @NotNull
    private final ManualScheduler scheduler = new ManualScheduler();

    /**
     * The project of each document, for the agents' lookup.
     */
    @NotNull
    private final Map<UUID, UUID> projects = new HashMap<>();

    /**
     * The operations the handlers saw, in order.
     */
    @NotNull
    private final List<LiveOp> seen = new ArrayList<>();

    /**
     * The person the agent acts for.
     */
    private UserEntity olgaAccount;

    /**
     * Olga as the live channel shows her.
     */
    private LivePerson olga;

    /**
     * Another person.
     */
    private LivePerson mira;

    /**
     * Olga's agent.
     */
    private AgentRef gardener;

    /**
     * The document everyone works on.
     */
    private UUID doc;

    /**
     * The hub under test.
     */
    private LiveHub hub;

    /**
     * The agents' participation under test.
     */
    private AgentParticipants agents;

    /**
     * Counts the sessions of opened browser connections.
     */
    private int sessions;

    @BeforeEach
    void setUp() {
        this.olgaAccount = AgentFixtures.person("olga");
        this.olga = new LivePerson(this.olgaAccount.id(), this.olgaAccount.username(),
                this.olgaAccount.displayName());
        this.access.add(this.olga);
        this.mira = this.access.person("mira");
        this.gardener = AgentFixtures.agent("Gardener").withCall(UUID.randomUUID());
        this.doc = this.document();
        this.hub = new LiveHub(this.access, List.of(this.handler("test.echo", op -> LiveVerdict.accept(op.data())),
                this.handler("test.refuse", op -> LiveVerdict.reject("conflict")),
                this.handler("test.notice", op -> {
                    final ObjectNode shared = (ObjectNode) op.data().deepCopy();
                    shared.remove("to");
                    return LiveVerdict.accept(shared, null, Map.of(UUID.fromString(op.data().path("to").asString()),
                            LiveTestKit.MAPPER.readTree("{\"over\":1}")));
                })), this.scheduler, LiveTestKit.limits(512, 240, 60.0, 1024));
        this.agents = new AgentParticipants(this.hub, this.scheduler, this.projects::get);
    }

    @Test
    @DisplayName("an agent's operation reaches its person's tab and everyone else, naming the agent beside the person")
    void agentOperationsNameTheAgent() {
        final Client olgas = this.open(this.olga);
        final Client miras = this.open(this.mira);
        olgas.subscribe(this.doc);
        miras.subscribe(this.doc);
        olgas.transport.drain();
        miras.transport.drain();

        final LiveSubmitResult result = this.agents.submit(this.actor(), this.doc, List.of(echo("{\"n\":1}")));

        assertThat(result.applied()).isTrue();
        for (final Client viewer : List.of(olgas, miras)) {
            final List<JsonNode> ops = viewer.transport.drain("op");
            assertThat(ops).as("the agent's operation is never taken for the person's own").hasSize(1);
            final JsonNode by = ops.getFirst().path("by");
            assertThat(by.path("id").asString()).isEqualTo(this.olga.id().toString());
            assertThat(by.path("participant").asString()).isEqualTo(this.gardener.connectionId().toString());
            assertThat(by.path("agent").path("name").asString()).isEqualTo("Gardener");
            assertThat(by.path("agent").path("ownParticipant").asBoolean()).isFalse();
            assertThat(by.path("agent").path("personName").asString()).isEqualTo("Olga");
            assertThat(by.path("agent").path("connectionId").asString())
                    .isEqualTo(this.gardener.connectionId().toString());
        }
        assertThat(this.seen).singleElement().satisfies(op -> {
            assertThat(op.agent()).isEqualTo(this.gardener);
            assertThat(op.participant()).isEqualTo(this.gardener.connectionId());
            assertThat(op.by().id()).isEqualTo(this.olga.id());
        });
    }

    @Test
    @DisplayName("a person's own operation names no agent and carries no participant of its own")
    void personOperationsStayAsTheyWere() {
        final Client olgas = this.open(this.olga);
        final Client miras = this.open(this.mira);
        olgas.subscribe(this.doc);
        miras.subscribe(this.doc);
        miras.transport.drain();
        olgas.send(op(this.doc, "o1", "test.echo", "{}"));
        final JsonNode by = miras.transport.drain("op").getFirst().path("by");
        assertThat(by.has("participant")).isFalse();
        assertThat(by.has("agent")).isFalse();
        assertThat(this.seen.getFirst().agent()).isNull();
    }

    @Test
    @DisplayName("a notice for the person reaches the person's tab, never the agent, and one for the agent only it")
    void noticesAreKeyedByParticipant() {
        final Client olgas = this.open(this.olga);
        final Client miras = this.open(this.mira);
        olgas.subscribe(this.doc);
        miras.subscribe(this.doc);
        assertThat(this.agents.working(this.actor(), this.project, this.doc)).isTrue();
        olgas.transport.drain();
        miras.transport.drain();

        final LiveSubmitResult toOlga = this.agents.submit(this.actor(), this.doc, List.of(new SubmittedOp(
                "test.notice", LiveTestKit.MAPPER.readTree("{\"to\":\"" + this.olga.id() + "\"}"))));
        assertThat(toOlga.applied()).isTrue();
        final List<JsonNode> notices = olgas.transport.drain("notice");
        assertThat(notices).as("the agent painted over its own person: she is told, naming the agent").hasSize(1);
        assertThat(notices.getFirst().path("by").path("agent").path("name").asString()).isEqualTo("Gardener");
        assertThat(miras.transport.drain("notice")).isEmpty();

        miras.send(op(this.doc, "m1", "test.notice", "{\"to\":\"" + this.gardener.connectionId() + "\"}"));
        assertThat(olgas.transport.drain("notice")).as("a notice for the agent is not the person's").isEmpty();

    }

    @Test
    @DisplayName("an agent never takes a place of its person's tabs, nor a connection of hers")
    void agentIsNoSecondTab() {
        final List<Client> tabs = new ArrayList<>();
        final LiveLimits limits = this.hub.limits();
        for (int tab = 0; tab < Math.min(limits.membersPerPerson(), limits.connectionsPerPerson()); tab++) {
            final Client client = this.open(this.olga);
            client.subscribe(this.doc);
            tabs.add(client);
        }
        assertThat(this.agents.working(this.actor(), this.project, this.doc))
                .as("Olga holds every tab she may; her agent joins all the same").isTrue();
        assertThat(this.hub.members(this.doc)).hasSize(tabs.size() + 1);
        tabs.getFirst().send(op(this.doc, "same-id", "test.echo", "{}"));
        final LiveSubmitResult result = this.agents.submit(this.actor(), this.doc, List.of(echo("{}")));
        assertThat(result.applied()).isTrue();
        assertThat(this.seen).hasSize(2);
        assertThat(tabs.get(1).transport.drain("op")).hasSize(2);
    }

    @Test
    @DisplayName("the overview of a project shows the person her own agent, and others the agent beside her")
    void overviewShowsTheAgent() {
        final Client olgas = this.open(this.olga);
        olgas.send("{\"t\":\"watch\",\"project\":\"" + this.project + "\"}");
        final Client miras = this.open(this.mira);
        miras.send("{\"t\":\"watch\",\"project\":\"" + this.project + "\"}");
        final Client olgasTab = this.open(this.olga);
        olgasTab.subscribe(this.doc);
        this.agents.working(this.actor(), this.project, this.doc);
        this.scheduler.advance(Duration.ofSeconds(1));

        final JsonNode toOlga = olgas.transport.drain("overview").getLast();
        assertThat(toOlga.path("documents").get(0).path("people")).singleElement()
                .satisfies(person -> assertThat(person.path("agent").path("name").asString()).isEqualTo("Gardener"));
        final JsonNode toMira = miras.transport.drain("overview").getLast();
        assertThat(toMira.path("documents").get(0).path("people")).hasSize(2);
    }

    @Test
    @DisplayName("an agent shows in presence while it works and is gone two minutes after its last call there")
    void presenceEndsAfterTheQuietTime() {
        final Client miras = this.open(this.mira);
        miras.subscribe(this.doc);
        miras.transport.drain();
        assertThat(this.agents.working(this.actor(), this.project, this.doc)).isTrue();
        this.scheduler.advance(Duration.ofSeconds(1));
        final List<JsonNode> joined = miras.transport.drain("presence");
        assertThat(joined.getLast().path("peers").get(0).path("person").path("agent").path("name").asString())
                .isEqualTo("Gardener");

        this.advance(Duration.ofSeconds(90), miras);
        assertThat(this.agents.submit(this.actor(), this.doc, List.of(echo("{}"))).applied()).isTrue();
        this.advance(Duration.ofSeconds(119), miras);
        assertThat(this.hub.members(this.doc)).as("the last call restarted the two minutes").hasSize(2);
        assertThat(this.hub.connectionCount()).isEqualTo(2);
        this.advance(Duration.ofSeconds(1), miras);
        assertThat(this.hub.members(this.doc)).as("two minutes after the last call").hasSize(1);
        assertThat(this.hub.connectionCount()).as("an agent working nowhere holds no connection").isEqualTo(1);
        assertThat(miras.transport.drain("presence")).last()
                .satisfies(presence -> assertThat(presence.path("left")).hasSize(1));
    }

    @Test
    @DisplayName("a browser's idle timeout and session check never end an agent that is still within its two minutes")
    void browserTimeoutsDoNotEndAnAgent() {
        this.agents.working(this.actor(), this.project, this.doc);
        this.scheduler.advance(Duration.ofSeconds(100));
        assertThat(this.hub.members(this.doc)).hasSize(1);
        this.agents.working(this.actor(), this.project, this.doc);
        this.scheduler.advance(Duration.ofSeconds(100));
        assertThat(this.hub.members(this.doc)).as("200 s after joining, 100 s after its last call").hasSize(1);
    }

    @Test
    @DisplayName("each document has its own two minutes, and the one worked on longest ago leaves at the limit")
    void documentsLeaveOneByOne() {
        final UUID other = this.document();
        this.agents.working(this.actor(), this.project, this.doc);
        this.scheduler.advance(Duration.ofSeconds(60));
        this.agents.working(this.actor(), this.project, other);
        this.scheduler.advance(Duration.ofSeconds(60));
        assertThat(this.hub.members(this.doc)).isEmpty();
        assertThat(this.hub.members(other)).hasSize(1);
        this.scheduler.advance(Duration.ofSeconds(60));
        assertThat(this.hub.members(other)).isEmpty();

        final List<UUID> documents = new ArrayList<>();
        for (int index = 0; index <= this.hub.limits().subscriptions(); index++) {
            final UUID next = this.document();
            documents.add(next);
            assertThat(this.agents.working(this.actor(), this.project, next)).isTrue();
            this.scheduler.advance(Duration.ofMillis(10));
        }
        assertThat(this.hub.members(documents.getFirst())).as("the oldest left for the newest").isEmpty();
        assertThat(this.hub.members(documents.getLast())).hasSize(1);
        assertThat(this.hub.members(documents.get(1))).hasSize(1);
    }

    @Test
    @DisplayName("operations apply in order, and the first refused stops the rest, which come back skipped")
    void firstRefusalStopsTheRest() {
        final LiveSubmitResult result = this.agents.submit(this.actor(), this.doc, List.of(echo("{\"n\":1}"),
                new SubmittedOp("test.refuse", LiveTestKit.MAPPER.readTree("{}")), echo("{\"n\":3}")));
        assertThat(result.applied()).isFalse();
        assertThat(result.outcomes()).extracting(LiveSubmitResult.Outcome::applied).containsExactly(true, false,
                false);
        assertThat(result.outcomes()).extracting(LiveSubmitResult.Outcome::reason).containsExactly(null, "conflict",
                "skipped");
        assertThat(this.seen).extracting(op -> op.data().path("n").asInt()).containsExactly(1, 0);
    }

    @Test
    @DisplayName("an unknown kind, a document out of reach and one the agent may only read refuse every operation")
    void refusals() {
        assertThat(this.agents.submit(this.actor(), this.doc, List.of(new SubmittedOp("test.nothing",
                LiveTestKit.MAPPER.readTree("{}")), echo("{}"))).outcomes())
                .extracting(LiveSubmitResult.Outcome::reason).containsExactly("unknown-kind", "skipped");
        assertThat(this.agents.submit(this.actor(), this.doc, List.of(new SubmittedOp("Not A Kind",
                LiveTestKit.MAPPER.readTree("{}")))).outcomes())
                .extracting(LiveSubmitResult.Outcome::reason).containsExactly("invalid");
        assertThat(this.agents.submit(this.actor(), UUID.randomUUID(), List.of(echo("{}"), echo("{}"))).outcomes())
                .extracting(LiveSubmitResult.Outcome::reason).containsExactly("not-found", "not-found");

        final UUID hidden = this.document();
        this.access.grant(this.olga, hidden, LiveDocumentAccess.NONE);
        assertThat(this.agents.submit(this.actor(), hidden, List.of(echo("{}"))).outcomes())
                .extracting(LiveSubmitResult.Outcome::reason).containsExactly("not-found");
        assertThat(this.agents.working(this.actor(), this.project, hidden)).isFalse();

        this.access.grantAgent(this.gardener.connectionId(), this.doc, LiveDocumentAccess.READ);
        assertThat(this.agents.submit(this.actor(), this.doc, List.of(echo("{}"))).outcomes())
                .as("the agent's own access, narrower than Olga's").extracting(LiveSubmitResult.Outcome::reason)
                .containsExactly("read-only");
        assertThat(this.seen).isEmpty();
        assertThatThrownBy(() -> this.agents.submit(Actor.of(this.olgaAccount), this.doc, List.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("a rule change is told at once to every subscriber of the project; one who lost the doc is refused")
    void accessChangesAreToldAtOnce() {
        final UUID elsewhere = UUID.randomUUID();
        final UUID foreign = this.access.document(elsewhere);
        this.access.grant(this.mira, foreign, LiveDocumentAccess.CHANGE);
        final Client olgas = this.open(this.olga);
        final Client miras = this.open(this.mira);
        olgas.subscribe(this.doc);
        miras.subscribe(this.doc);
        miras.send("{\"t\":\"sub\",\"project\":\"" + elsewhere + "\",\"doc\":\"" + foreign + "\"}");
        this.agents.working(this.actor(), this.project, this.doc);
        olgas.transport.drain();
        miras.transport.drain();

        this.access.grant(this.olga, this.doc, LiveDocumentAccess.READ);
        this.access.grant(this.mira, this.doc, LiveDocumentAccess.NONE);
        this.hub.accessChanged(this.project);
        this.scheduler.runDue();

        final List<JsonNode> toOlga = olgas.transport.drain();
        assertThat(toOlga).filteredOn(message -> message.path("t").asString().equals("access")).singleElement()
                .satisfies(message -> {
                    assertThat(message.path("doc").asString()).isEqualTo(this.doc.toString());
                    assertThat(message.path("access").asString()).isEqualTo("read");
                });
        olgas.send(op(this.doc, "o2", "test.echo", "{}"));
        assertThat(olgas.transport.drain("nack").getFirst().path("reason").asString()).isEqualTo("read-only");
        assertThat(miras.transport.drain()).filteredOn(message -> !message.path("t").asString().equals("presence"))
                .singleElement().satisfies(message -> {
                    assertThat(message.path("t").asString()).isEqualTo("refused");
                    assertThat(message.path("doc").asString()).isEqualTo(this.doc.toString());
                });
        assertThat(this.agents.submit(this.actor(), this.doc, List.of(echo("{}"))).outcomes())
                .as("the agent's access follows its person's").extracting(LiveSubmitResult.Outcome::reason)
                .containsExactly("read-only");
        assertThat(this.access.agentQueries()).as("the agent's access is asked as the agent's").isPositive();

        this.access.grant(this.olga, this.doc, LiveDocumentAccess.CHANGE);
        this.hub.accessChanged();
        this.scheduler.runDue();
        assertThat(olgas.transport.drain("access")).singleElement()
                .satisfies(message -> assertThat(message.path("access").asString()).isEqualTo("change"));
    }

    @Test
    @DisplayName("the periodic check tells a subscriber whose access changed, and only that one")
    void periodicCheckTellsChanges() {
        final Client olgas = this.open(this.olga);
        final Client miras = this.open(this.mira);
        olgas.subscribe(this.doc);
        miras.subscribe(this.doc);
        olgas.transport.drain();
        miras.transport.drain();
        this.access.grant(this.olga, this.doc, LiveDocumentAccess.READ);
        this.scheduler.advance(this.hub.limits().accessRecheck().plus(this.hub.limits().sweepInterval()));
        assertThat(olgas.transport.drain("access")).singleElement()
                .satisfies(message -> assertThat(message.path("access").asString()).isEqualTo("read"));
        assertThat(miras.transport.drain("access")).isEmpty();
    }

    @Test
    @DisplayName("an agent whose connection is revoked or whose person is disabled leaves every document")
    void goneAndDisabled() {
        final UUID other = this.document();
        this.agents.working(this.actor(), this.project, this.doc);
        this.agents.working(this.actor(), this.project, other);
        this.agents.gone(this.gardener.connectionId());
        assertThat(this.hub.members(this.doc)).isEmpty();
        assertThat(this.hub.members(other)).isEmpty();
        assertThat(this.hub.connectionCount()).isZero();

        this.agents.working(this.actor(), this.project, this.doc);
        this.access.disable(this.olga);
        this.scheduler.advance(this.hub.limits().accessRecheck().plus(this.hub.limits().sweepInterval()));
        assertThat(this.hub.members(this.doc)).isEmpty();
        this.access.add(this.olga);
        assertThat(this.agents.working(this.actor(), this.project, this.doc))
                .as("a connection the hub ended is opened again on the next call").isTrue();
        assertThat(this.hub.members(this.doc)).hasSize(1);
    }

    @Test
    @DisplayName("an agent renamed meanwhile shows under its new name only")
    void renamedAgent() {
        final Client miras = this.open(this.mira);
        miras.subscribe(this.doc);
        this.agents.working(this.actor(), this.project, this.doc);
        final AgentRef renamed = new AgentRef(this.gardener.connectionId(), "Gärtner", true,
                this.gardener.clientId(), this.gardener.callId());
        this.agents.working(new Actor(this.olgaAccount, renamed), this.project, this.doc);
        assertThat(this.hub.members(this.doc)).extracting(connection -> connection.person().agent() == null
                ? "person" : connection.person().agent().name()).containsExactly("person", "Gärtner");
    }

    /**
     * Lets time pass in steps of at most ten seconds, with the given browsers pinging after each, as live browsers do.
     *
     * @param duration the time
     * @param alive    the browsers that keep their connections
     */
    private void advance(@NotNull final Duration duration, @NotNull final Client... alive) {
        Duration left = duration;
        while (left.isPositive()) {
            final Duration step = left.compareTo(Duration.ofSeconds(10)) < 0 ? left : Duration.ofSeconds(10);
            this.scheduler.advance(step);
            for (final Client client : alive) {
                client.send("{\"t\":\"ping\"}");
            }
            left = left.minus(step);
        }
    }

    /**
     * Returns Olga acting through her agent.
     *
     * @return the actor
     */
    @NotNull
    private Actor actor() {
        return new Actor(this.olgaAccount, this.gardener);
    }

    /**
     * Makes a document of the project that Olga and Mira may change.
     *
     * @return the document
     */
    @NotNull
    private UUID document() {
        final UUID document = this.access.document(this.project);
        this.projects.put(document, this.project);
        this.access.grant(this.olga, document, LiveDocumentAccess.CHANGE);
        this.access.grant(this.mira, document, LiveDocumentAccess.CHANGE);
        return document;
    }

    /**
     * Returns an operation the echo handler accepts.
     *
     * @param data the payload as JSON text
     * @return the operation
     */
    @NotNull
    private static SubmittedOp echo(@NotNull final String data) {
        return new SubmittedOp("test.echo", LiveTestKit.MAPPER.readTree(data));
    }

    /**
     * Makes a handler that records what it saw and answers with a function.
     *
     * @param kind   the kind
     * @param answer decides
     * @return the handler
     */
    @NotNull
    private LiveOpHandler handler(@NotNull final String kind, @NotNull final Function<LiveOp, LiveVerdict> answer) {
        return new Recording(kind, answer, this.seen);
    }

    /**
     * A handler of one kind that records what it saw and answers with a function.
     *
     * @param kind   the kind
     * @param answer decides
     * @param seen   collects the operations
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Recording(@NotNull String kind,
                             @NotNull Function<LiveOp, LiveVerdict> answer,
                             @NotNull List<LiveOp> seen) implements LiveOpHandler {

        /**
         * Records the operation and decides with the function.
         *
         * @param op the operation
         * @return the verdict
         */
        @NotNull
        @Override
        public LiveVerdict handle(@NotNull final LiveOp op) {
            this.seen.add(op);
            return this.answer.apply(op);
        }
    }

    /**
     * Opens a browser connection and drops its welcome.
     *
     * @param person the person
     * @return the client
     */
    @NotNull
    private Client open(@NotNull final LivePerson person) {
        final FakeTransport transport = new FakeTransport();
        final LiveConnection connection = Objects.requireNonNull(this.hub.open(transport, person,
                "session-" + this.sessions++));
        transport.drain();
        return new Client(transport, connection);
    }

    /**
     * Writes an {@code op} message.
     *
     * @param documentId the document
     * @param id         the client's id
     * @param kind       the kind
     * @param data       the payload as JSON text
     * @return the message
     */
    @NotNull
    private static String op(@NotNull final UUID documentId,
                             @NotNull final String id,
                             @NotNull final String kind,
                             @NotNull final String data) {
        return "{\"t\":\"op\",\"doc\":\"" + documentId + "\",\"id\":\"" + id + "\",\"kind\":\"" + kind
                + "\",\"data\":" + data + "}";
    }

    /**
     * A browser connection under test.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class Client {

        /**
         * The socket.
         */
        @NotNull
        private final FakeTransport transport;

        /**
         * The hub's connection.
         */
        @NotNull
        private final LiveConnection connection;

        /**
         * Creates a client.
         *
         * @param transport  the socket
         * @param connection the hub's connection
         */
        Client(@NotNull final FakeTransport transport, @NotNull final LiveConnection connection) {
            this.transport = transport;
            this.connection = connection;
        }

        /**
         * Sends a message as the browser would.
         *
         * @param text the message
         */
        void send(@NotNull final String text) {
            LiveAgentHubTest.this.hub.receive(this.connection, text);
        }

        /**
         * Subscribes to a document of the project.
         *
         * @param documentId the document
         */
        void subscribe(@NotNull final UUID documentId) {
            this.send("{\"t\":\"sub\",\"project\":\"" + LiveAgentHubTest.this.project + "\",\"doc\":\""
                    + documentId + "\"}");
        }
    }
}
