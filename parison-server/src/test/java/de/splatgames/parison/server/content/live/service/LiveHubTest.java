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

import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.server.content.live.service.LiveTestKit.FakeAccess;
import de.splatgames.parison.server.content.live.service.LiveTestKit.FakeTransport;
import de.splatgames.parison.server.content.live.service.LiveTestKit.ManualScheduler;
import de.splatgames.parison.server.content.live.service.access.LiveDocumentAccess;
import de.splatgames.parison.server.content.live.service.access.LivePerson;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Checks the live hub with a fake socket, fake access rules and time moved by hand: subscribing and refusals,
 * sequencing and acknowledgements, catch-up, presence, the overview, and every bound.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LiveHubTest {

    /**
     * The project of the documents.
     */
    @NotNull
    private final UUID project = UUID.randomUUID();

    /**
     * The access rules.
     */
    @NotNull
    private final FakeAccess access = new FakeAccess();

    /**
     * The clock and timer.
     */
    @NotNull
    private final ManualScheduler scheduler = new ManualScheduler();

    /**
     * The documents whose streams retired, as a handler heard of them.
     */
    @NotNull
    private final List<UUID> retired = new CopyOnWriteArrayList<>();

    /**
     * Counted down when the waiting handler starts.
     */
    @NotNull
    private final CountDownLatch entered = new CountDownLatch(1);

    /**
     * Lets the waiting handler finish.
     */
    @NotNull
    private final CountDownLatch release = new CountDownLatch(1);

    /**
     * An editor.
     */
    private LivePerson ada;

    /**
     * Another editor.
     */
    private LivePerson bob;

    /**
     * A viewer.
     */
    private LivePerson vera;

    /**
     * The document everyone may read.
     */
    private UUID doc;

    /**
     * The hub under test.
     */
    private LiveHub hub;

    /**
     * Counts the sessions opened, so each client has its own.
     */
    private int sessions;

    @BeforeEach
    void createHub() {
        this.ada = this.access.person("ada");
        this.bob = this.access.person("bob");
        this.vera = this.access.person("vera");
        this.doc = this.access.document(this.project);
        this.access.grant(this.ada, this.doc, LiveDocumentAccess.CHANGE);
        this.access.grant(this.bob, this.doc, LiveDocumentAccess.CHANGE);
        this.access.grant(this.vera, this.doc, LiveDocumentAccess.READ);
        this.hub = this.hub(LiveTestKit.limits(512, 240, 60.0, 1024));
    }

    @Test
    @DisplayName("an open connection is welcomed with the version, its id, the heartbeat and the limits")
    void welcomes() {
        final FakeTransport transport = new FakeTransport();
        final LiveConnection connection = this.hub.open(transport, this.ada, "s");
        final JsonNode welcome = transport.drain().getFirst();
        assertThat(welcome.path("t").asString()).isEqualTo("welcome");
        assertThat(welcome.path("v").asInt()).isEqualTo(1);
        assertThat(welcome.path("connection").asString()).isEqualTo(Objects.requireNonNull(connection).id());
        assertThat(welcome.path("heartbeatMs").asLong()).isEqualTo(20_000L);
        assertThat(welcome.path("limits").path("messageBytes").asInt()).isEqualTo(65_536);
        assertThat(welcome.path("limits").path("presenceBytes").asInt()).isEqualTo(4096);
        assertThat(welcome.path("limits").path("opBytes").asInt()).isEqualTo(32_768);
        assertThat(welcome.path("limits").path("subscriptions").asInt()).isEqualTo(32);
    }

    @Test
    @DisplayName("subscribing to a readable document answers with the epoch, sequence 0 and the others there")
    void subscribes() {
        final Client bobs = this.open(this.bob);
        bobs.subscribe(this.doc);
        final Client adas = this.open(this.ada);
        final JsonNode subscribed = adas.subscribe(this.doc);
        assertThat(subscribed.path("t").asString()).isEqualTo("subscribed");
        assertThat(subscribed.path("doc").asString()).isEqualTo(this.doc.toString());
        assertThat(subscribed.path("seq").asLong()).isZero();
        assertThat(subscribed.path("resync").asBoolean()).isFalse();
        assertThat(subscribed.path("epoch").asString()).isNotEmpty();
        assertThat(subscribed.path("peers")).hasSize(1);
        assertThat(subscribed.path("peers").get(0).path("person").path("displayName").asString()).isEqualTo("Bob");
        assertThat(subscribed.path("peers").get(0).path("states").isEmpty()).isTrue();
    }

    @Test
    @DisplayName("a hidden document and a missing one are refused with the same words, and leave no trace")
    void refusesHiddenLikeMissing() {
        final UUID hidden = this.access.document(this.project);
        this.access.grant(this.bob, hidden, LiveDocumentAccess.CHANGE);
        final Client bobs = this.open(this.bob);
        bobs.subscribe(hidden);
        final Client adas = this.open(this.ada);
        adas.send("{\"t\":\"sub\",\"project\":\"" + this.project + "\",\"doc\":\"" + hidden + "\"}");
        final JsonNode refusedHidden = adas.transport.drain().getFirst();
        final UUID missing = UUID.randomUUID();
        adas.send("{\"t\":\"sub\",\"project\":\"" + this.project + "\",\"doc\":\"" + missing + "\"}");
        final JsonNode refusedMissing = adas.transport.drain().getFirst();
        assertThat(refusedHidden.toString().replace(hidden.toString(), "X"))
                .isEqualTo(refusedMissing.toString().replace(missing.toString(), "X"))
                .isEqualTo("{\"t\":\"refused\",\"doc\":\"X\",\"reason\":\"not-found\"}");
        adas.send("{\"t\":\"presence\",\"doc\":\"" + hidden + "\",\"module\":\"core.translation\",\"state\":"
                + "{\"cursor\":1}}");
        adas.send(op(hidden, "o1", "test.echo", "1"));
        this.scheduler.advance(Duration.ofSeconds(1));
        assertThat(bobs.transport.drain("presence")).allSatisfy(presence -> assertThat(presence.path("peers"))
                .isEmpty());
        assertThat(adas.transport.drain()).extracting(message -> message.path("reason").asString())
                .containsExactly("not-subscribed");
    }

    @Test
    @DisplayName("a document of another project reads as missing too")
    void refusesOtherProject() {
        final Client adas = this.open(this.ada);
        adas.send("{\"t\":\"sub\",\"project\":\"" + UUID.randomUUID() + "\",\"doc\":\"" + this.doc + "\"}");
        assertThat(adas.transport.drain().getFirst().path("reason").asString()).isEqualTo("not-found");
    }

    @Test
    @DisplayName("operations are sequenced per document, sent to the others in order, and acknowledged")
    void sequencesOperations() {
        final Client adas = this.open(this.ada);
        final Client bobs = this.open(this.bob);
        adas.subscribe(this.doc);
        bobs.subscribe(this.doc);
        this.scheduler.runDue();
        adas.transport.drain();
        bobs.transport.drain();

        adas.send(op(this.doc, "a1", "test.echo", "{\"x\":1}"));
        bobs.send(op(this.doc, "b1", "test.echo", "{\"x\":2}"));
        adas.send(op(this.doc, "a2", "test.echo", "{\"x\":3}"));

        assertThat(adas.transport.drain()).extracting(message -> message.path("t").asString() + ":"
                + message.path("id").asString() + ":" + message.path("seq").asLong())
                .containsExactly("ack:a1:1", "op:b1:2", "ack:a2:3");
        final List<JsonNode> received = bobs.transport.drain();
        assertThat(received).extracting(message -> message.path("t").asString() + ":"
                + message.path("id").asString() + ":" + message.path("seq").asLong())
                .containsExactly("op:a1:1", "ack:b1:2", "op:a2:3");
        assertThat(received.getFirst().path("data").path("x").asInt()).isEqualTo(1);
        assertThat(received.getFirst().path("kind").asString()).isEqualTo("test.echo");
        assertThat(received.getFirst().path("by").path("username").asString()).isEqualTo("ada");
    }

    @Test
    @DisplayName("an operation sent again after a reconnect is acknowledged with its first number and not repeated")
    void reacknowledgesResentOperations() {
        final Client adas = this.open(this.ada);
        final Client bobs = this.open(this.bob);
        adas.subscribe(this.doc);
        bobs.subscribe(this.doc);
        adas.send(op(this.doc, "a1", "test.echo", "1"));
        adas.close();
        bobs.transport.drain();

        final Client again = this.open(this.ada);
        again.subscribe(this.doc);
        again.send(op(this.doc, "a1", "test.echo", "1"));
        assertThat(again.transport.drain()).extracting(message -> message.path("t").asString() + ":"
                + message.path("seq").asLong()).containsExactly("ack:1");
        assertThat(bobs.transport.drain("op")).isEmpty();
    }

    @Test
    @DisplayName("operations are refused for viewers, unknown kinds, handler rejections, failures and size")
    void refusesOperations() {
        final Client veras = this.open(this.vera);
        veras.subscribe(this.doc);
        veras.send(op(this.doc, "v1", "test.echo", "1"));
        assertThat(veras.reasons()).containsExactly("read-only");

        final Client adas = this.open(this.ada);
        adas.subscribe(this.doc);
        adas.send(op(this.doc, "a1", "test.unknown", "1"));
        adas.send(op(this.doc, "a2", "test.refuse", "1"));
        adas.send(op(this.doc, "a3", "test.boom", "1"));
        adas.send(op(this.doc, "a4", "Not A Kind", "1"));
        adas.send(op(this.doc, "a5", "test.echo", "\"" + "x".repeat(32 * 1024) + "\""));
        adas.send(op(UUID.randomUUID(), "a6", "test.echo", "1"));
        assertThat(adas.reasons()).containsExactly("unknown-kind", "layer-locked", "failed", "invalid",
                "too-large", "not-subscribed");
        adas.send(op(this.doc, "a7", "test.echo", "1"));
        assertThat(adas.transport.drain().getFirst().path("seq").asLong()).as("refusals take no number")
                .isEqualTo(1L);
    }

    @Test
    @DisplayName("catching up in the same epoch sends exactly the missed operations after the subscription")
    void catchesUp() {
        final Client adas = this.open(this.ada);
        final JsonNode first = adas.subscribe(this.doc);
        final String epoch = first.path("epoch").asString();
        for (int i = 1; i <= 3; i++) {
            adas.send(op(this.doc, "a" + i, "test.echo", Integer.toString(i)));
        }
        final Client bobs = this.open(this.bob);
        bobs.send(sub(this.project, this.doc, 1L, epoch));
        final List<JsonNode> messages = bobs.transport.drain();
        assertThat(messages).extracting(message -> message.path("t").asString() + ":" + message.path("seq").asLong())
                .containsExactly("subscribed:3", "op:2", "op:3");
        assertThat(messages.getFirst().path("resync").asBoolean()).isFalse();

        final Client current = this.open(this.vera);
        current.send(sub(this.project, this.doc, 3L, epoch));
        assertThat(current.transport.drain()).extracting(message -> message.path("t").asString())
                .containsExactly("subscribed");
    }

    @Test
    @DisplayName("who sent an operation whose answer was lost learns its echo in the catch-up and when sending again")
    void repeatsTheEcho() {
        final Client adas = this.open(this.ada);
        final String epoch = adas.subscribe(this.doc).path("epoch").asString();
        adas.send(op(this.doc, "n1", "test.notice", "{\"to\":\"" + this.bob.id() + "\"}"));
        adas.close();

        final Client again = this.open(this.ada);
        again.send(sub(this.project, this.doc, 0L, epoch));
        final List<JsonNode> caughtUp = again.transport.drain("op");
        assertThat(caughtUp).hasSize(1);
        assertThat(caughtUp.getFirst().path("seq").asLong()).isEqualTo(1);
        assertThat(caughtUp.getFirst().path("echo").toString()).isEqualTo("{\"echo\":true}");
        again.send(op(this.doc, "n1", "test.notice", "{\"to\":\"" + this.bob.id() + "\"}"));
        final JsonNode ack = again.transport.drain("ack").getFirst();
        assertThat(ack.path("seq").asLong()).isEqualTo(1);
        assertThat(ack.path("data").toString()).isEqualTo("{\"echo\":true}");

        final Client bobs = this.open(this.bob);
        bobs.send(sub(this.project, this.doc, 0L, epoch));
        assertThat(bobs.transport.drain("op")).singleElement()
                .satisfies(message -> assertThat(message.has("echo")).as("nobody else's").isFalse());
    }

    @Test
    @DisplayName("over the byte bound the echoes go before any operation, and the bytes stay counted")
    void dropsEchoesFirst() {
        final LiveLimits base = LiveTestKit.limits(512, 240, 60.0, 8);
        final DocumentStream roomy = new DocumentStream(this.project, this.doc, "e", base, this.scheduler.now());
        final JsonNode echo = LiveTestKit.MAPPER.readTree("{\"was\":\"" + "x".repeat(200) + "\"}");
        roomy.append("ada:1", LiveProtocol.message("op"), null);
        final long bare = roomy.logBytes();
        roomy.append("ada:2", LiveProtocol.message("op"), echo);
        final long first = roomy.logBytes();
        assertThat(first - bare).as("the echo is counted").isGreaterThan(bare + 200);
        roomy.append("ada:3", LiveProtocol.message("op"), echo);
        assertThat(roomy.since("e", 0, "ada", true)).filteredOn(text -> text.contains("\"echo\"")).hasSize(2);
        assertThat(roomy.trim(1)).isPositive();
        assertThat(roomy.echo("ada:2")).as("the oldest went first").isNull();
        assertThat(roomy.echo("ada:3")).isNotNull();
        assertThat(roomy.since("e", 0, null, true)).as("every operation stayed").hasSize(3);
        roomy.trim(roomy.logBytes());
        assertThat(roomy.logBytes()).isZero();
        assertThat(roomy.echo("ada:3")).isNull();

        for (int index = 0; index < 20; index++) {
            roomy.append("bob:" + index, LiveProtocol.message("op"), echo);
        }
        assertThat(roomy.echo("bob:11")).as("gone with its operation").isNull();
        assertThat(roomy.echo("bob:12")).isNotNull();
        final long bytes = roomy.logBytes();
        assertThat(roomy.trim(Long.MAX_VALUE)).isEqualTo(bytes);
    }

    @Test
    @DisplayName("another epoch, a number from the future, or operations no longer kept ask the client to reload")
    void asksToResync() {
        this.hub = this.hub(LiveTestKit.limits(512, 240, 60.0, 2));
        final Client adas = this.open(this.ada);
        final String epoch = adas.subscribe(this.doc).path("epoch").asString();
        for (int i = 1; i <= 4; i++) {
            adas.send(op(this.doc, "a" + i, "test.echo", Integer.toString(i)));
        }
        final Client bobs = this.open(this.bob);
        bobs.send(sub(this.project, this.doc, 1L, epoch));
        assertThat(bobs.resyncs()).containsExactly(true);
        bobs.send(sub(this.project, this.doc, 2L, epoch));
        assertThat(bobs.transport.drain()).extracting(message -> message.path("t").asString() + ":"
                + message.path("seq").asLong()).containsExactly("subscribed:4", "op:3", "op:4");
        bobs.send(sub(this.project, this.doc, 2L, "another-epoch"));
        assertThat(bobs.resyncs()).containsExactly(true);
        bobs.send(sub(this.project, this.doc, 9L, epoch));
        assertThat(bobs.resyncs()).containsExactly(true);
    }

    @Test
    @DisplayName("a document nobody had open for the retention time starts a new epoch")
    void retiresIdleStreams() {
        final Client adas = this.open(this.ada);
        final String epoch = adas.subscribe(this.doc).path("epoch").asString();
        adas.send(op(this.doc, "a1", "test.echo", "1"));
        adas.close();
        this.scheduler.advance(Duration.ofMinutes(10).plusSeconds(5));
        final Client again = this.open(this.ada);
        again.send(sub(this.project, this.doc, 1L, epoch));
        final JsonNode subscribed = again.transport.drain().getFirst();
        assertThat(subscribed.path("epoch").asString()).isNotEqualTo(epoch);
        assertThat(subscribed.path("seq").asLong()).isZero();
        assertThat(subscribed.path("resync").asBoolean()).isTrue();
    }

    @Test
    @DisplayName("a retired stream lets every handler drop what it keeps for the document")
    void tellsHandlersOfRetiredStreams() {
        final Client adas = this.open(this.ada);
        adas.subscribe(this.doc);
        adas.close();
        assertThat(this.retired).isEmpty();
        this.scheduler.advance(Duration.ofMinutes(10).plusSeconds(5));
        assertThat(this.retired).contains(this.doc);
    }

    @Test
    @DisplayName("a notice reaches only the person it is for, and the echo only the sender's acknowledgment")
    void sendsNoticesToOnePerson() {
        final Client adas = this.open(this.ada);
        final Client bobs = this.open(this.bob);
        final Client veras = this.open(this.vera);
        final String epoch = adas.subscribe(this.doc).path("epoch").asString();
        bobs.subscribe(this.doc);
        veras.subscribe(this.doc);
        this.scheduler.advance(Duration.ofSeconds(1));
        bobs.transport.drain();
        veras.transport.drain();

        adas.send(op(this.doc, "n1", "test.notice", "{\"to\":\"" + this.bob.id() + "\"}"));

        final JsonNode ack = adas.transport.drain("ack").getFirst();
        assertThat(ack.path("data").toString()).isEqualTo("{\"echo\":true}");
        final List<JsonNode> toBob = bobs.transport.drain();
        assertThat(toBob).extracting(message -> message.path("t").asString()).containsExactly("op", "notice");
        assertThat(toBob.get(0).path("data").has("for")).isFalse();
        assertThat(toBob.get(1).path("data").toString()).isEqualTo("{\"for\":\"bob\"}");
        assertThat(toBob.get(1).path("by").path("username").asString()).isEqualTo("ada");
        assertThat(veras.transport.drain()).extracting(message -> message.path("t").asString())
                .containsExactly("op");
        final Client late = this.open(this.vera);
        late.send(sub(this.project, this.doc, 0L, epoch));
        assertThat(late.transport.drain()).noneMatch(message -> message.path("t").asString().equals("notice"));
    }

    @Test
    @DisplayName("a handler waiting for the database holds up neither presence nor subscriptions")
    void runsHandlersOutsideTheMonitor() throws Exception {
        final Client adas = this.open(this.ada);
        adas.subscribe(this.doc);
        final Thread sender = new Thread(() -> adas.send(op(this.doc, "w1", "test.wait", "1")));
        sender.start();
        await(this.entered);
        final Client bobs = this.open(this.bob);
        assertThat(bobs.subscribe(this.doc).path("t").asString()).isEqualTo("subscribed");
        bobs.send(presence(this.doc, "{\"cursor\":1}"));
        this.release.countDown();
        sender.join(TimeUnit.SECONDS.toMillis(Patience.seconds(10)));
        assertThat(sender.isAlive()).as("the operation finished").isFalse();
        assertThat(adas.transport.drain("ack")).hasSize(1);
        assertThat(bobs.transport.drain("op")).hasSize(1);
    }

    @Test
    @DisplayName("a change outside the channel is a sequenced resync, heard live and in a catch-up")
    void sequencesResyncs() {
        final Client bobs = this.open(this.bob);
        final String epoch = bobs.subscribe(this.doc).path("epoch").asString();
        bobs.transport.drain();

        this.hub.stale(this.doc, List.of("tiles/ground/0,0", "@head"));

        final JsonNode resync = bobs.transport.drain("resync").getFirst();
        assertThat(resync.path("seq").asLong()).isEqualTo(1);
        assertThat(resync.path("keys").toString()).isEqualTo("[\"tiles/ground/0,0\",\"@head\"]");
        final Client again = this.open(this.bob);
        again.send(sub(this.project, this.doc, 0L, epoch));
        assertThat(again.transport.drain()).extracting(message -> message.path("t").asString())
                .contains("subscribed", "resync");
        this.hub.stale(UUID.randomUUID(), null);
        this.hub.stale(this.doc, null);
        assertThat(bobs.transport.drain("resync").getFirst().has("keys")).isFalse();
    }

    @Test
    @DisplayName("a change of comments reaches every subscriber unsequenced, with the thread and the person only")
    void announcesComments() {
        final Client adas = this.open(this.ada);
        final Client bobs = this.open(this.bob);
        adas.subscribe(this.doc);
        bobs.subscribe(this.doc);
        adas.transport.drain();
        bobs.transport.drain();
        final UUID thread = UUID.randomUUID();

        this.hub.comments(this.doc, thread, "replied", this.ada);
        this.hub.comments(UUID.randomUUID(), thread, "created", this.ada);

        for (final Client client : List.of(adas, bobs)) {
            final List<JsonNode> heard = client.transport.drain("comments");
            assertThat(heard).hasSize(1);
            assertThat(heard.getFirst().path("doc").asString()).isEqualTo(this.doc.toString());
            assertThat(heard.getFirst().path("thread").asString()).isEqualTo(thread.toString());
            assertThat(heard.getFirst().path("change").asString()).isEqualTo("replied");
            assertThat(heard.getFirst().path("by").path("username").asString()).isEqualTo("ada");
            assertThat(heard.getFirst().has("seq")).isFalse();
        }
    }

    @Test
    @DisplayName("presence is coalesced, keeps only its three fields, and names the person")
    void sharesPresence() {
        final Client adas = this.open(this.ada);
        final Client bobs = this.open(this.bob);
        adas.subscribe(this.doc);
        bobs.subscribe(this.doc);
        this.scheduler.advance(Duration.ofSeconds(1));
        bobs.transport.drain();
        adas.send(presence(this.doc, "{\"cursor\":{\"row\":1},\"secret\":true}"));
        adas.send(presence(this.doc, "{\"cursor\":{\"row\":2},\"selection\":[1,2]}"));
        adas.send(presence(this.doc, "{\"cursor\":{\"row\":3},\"viewport\":{\"top\":0}}"));
        this.scheduler.advance(Duration.ofMillis(49));
        final List<JsonNode> presences = bobs.transport.drain("presence");
        assertThat(presences).as("one message for three changes within the interval").hasSize(1);
        final JsonNode peer = presences.getFirst().path("peers").get(0);
        assertThat(peer.path("person").path("username").asString()).isEqualTo("ada");
        assertThat(peer.path("states").toString())
                .isEqualTo("{\"core.translation\":{\"cursor\":{\"row\":3},\"viewport\":{\"top\":0}}}");
        assertThat(presences.getFirst().path("peers")).hasSize(1);
    }

    @Test
    @DisplayName("a presence state over the limit is dropped and the last valid one stays")
    void dropsLargePresence() {
        final Client adas = this.open(this.ada);
        final Client bobs = this.open(this.bob);
        adas.subscribe(this.doc);
        bobs.subscribe(this.doc);
        adas.send(presence(this.doc, "{\"cursor\":1}"));
        this.scheduler.advance(Duration.ofSeconds(1));
        bobs.transport.drain();
        adas.send(presence(this.doc, "{\"cursor\":\"" + "x".repeat(5000) + "\"}"));
        this.scheduler.advance(Duration.ofSeconds(1));
        assertThat(bobs.transport.drain("presence")).isEmpty();
        assertThat(adas.transport.closeCode()).isEqualTo(-1);
    }

    @Test
    @DisplayName("presence ends when the person unsubscribes, publishes null or the connection closes")
    void expiresPresence() {
        final Client adas = this.open(this.ada);
        final Client bobs = this.open(this.bob);
        adas.subscribe(this.doc);
        bobs.subscribe(this.doc);
        adas.send(presence(this.doc, "{\"cursor\":1}"));
        this.scheduler.advance(Duration.ofSeconds(1));
        bobs.transport.drain();

        adas.send("{\"t\":\"presence\",\"doc\":\"" + this.doc + "\",\"module\":\"core.translation\",\"state\":null}");
        this.scheduler.advance(Duration.ofSeconds(1));
        assertThat(bobs.lastPeers().get(0).path("states").isEmpty()).isTrue();

        adas.send("{\"t\":\"unsub\",\"doc\":\"" + this.doc + "\"}");
        this.scheduler.advance(Duration.ofSeconds(1));
        assertThat(bobs.lastPeers()).isEmpty();

        adas.subscribe(this.doc);
        this.scheduler.advance(Duration.ofSeconds(1));
        assertThat(bobs.lastPeers()).hasSize(1);
        adas.close();
        this.scheduler.advance(Duration.ofSeconds(1));
        assertThat(bobs.lastPeers()).isEmpty();
    }

    @Test
    @DisplayName("the overview names who else has which document open, only for documents the watcher can read")
    void sendsFilteredOverview() {
        final UUID hidden = this.access.document(this.project);
        this.access.grant(this.ada, hidden, LiveDocumentAccess.CHANGE);
        final Client veras = this.open(this.vera);
        veras.send("{\"t\":\"watch\",\"project\":\"" + this.project + "\"}");
        assertThat(veras.transport.drain().getFirst().path("documents")).isEmpty();
        veras.subscribe(this.doc);

        final Client adas = this.open(this.ada);
        adas.subscribe(this.doc);
        adas.subscribe(hidden);
        this.scheduler.advance(Duration.ofSeconds(1));
        final List<JsonNode> overviews = veras.transport.drain("overview");
        assertThat(overviews).as("coalesced").hasSize(1);
        final JsonNode documents = overviews.getFirst().path("documents");
        assertThat(documents).hasSize(1);
        assertThat(documents.get(0).path("doc").asString()).isEqualTo(this.doc.toString());
        assertThat(documents.get(0).path("people")).extracting(person -> person.path("displayName").asString())
                .as("the watcher is not listed").containsExactly("Ada");
        assertThat(overviews.getFirst().toString()).doesNotContain(hidden.toString());

        adas.close();
        this.scheduler.advance(Duration.ofSeconds(1));
        assertThat(veras.transport.drain("overview").getLast().path("documents")).isEmpty();
    }

    @Test
    @DisplayName("watching a project the person cannot reach is refused")
    void refusesForeignWatch() {
        final Client adas = this.open(this.ada);
        adas.send("{\"t\":\"watch\",\"project\":\"" + UUID.randomUUID() + "\"}");
        assertThat(adas.transport.drain().getFirst().toString()).contains("\"t\":\"refused\"")
                .contains("\"reason\":\"not-found\"");
    }

    @Test
    @DisplayName("losing access while subscribed refuses the document and removes the person's presence")
    void dropsLostAccess() {
        final Client adas = this.open(this.ada);
        final Client bobs = this.open(this.bob);
        adas.subscribe(this.doc);
        bobs.subscribe(this.doc);
        this.scheduler.advance(Duration.ofSeconds(1));
        adas.transport.drain();
        this.access.grant(this.ada, this.doc, LiveDocumentAccess.NONE);
        this.scheduler.advance(Duration.ofSeconds(16));
        assertThat(adas.transport.drain("refused")).extracting(message -> message.path("reason").asString())
                .containsExactly("not-found");
        assertThat(bobs.lastPeers()).isEmpty();
        adas.send(op(this.doc, "a1", "test.echo", "1"));
        assertThat(adas.reasons()).containsExactly("not-subscribed");
    }

    @Test
    @DisplayName("losing the right to change turns operations into read-only refusals at the next check")
    void downgradesAccess() {
        final Client adas = this.open(this.ada);
        adas.subscribe(this.doc);
        this.access.grant(this.ada, this.doc, LiveDocumentAccess.READ);
        this.scheduler.advance(Duration.ofSeconds(16));
        adas.transport.drain();
        adas.send(op(this.doc, "a1", "test.echo", "1"));
        assertThat(adas.reasons()).containsExactly("read-only");
    }

    @Test
    @DisplayName("an ended session or a disabled account closes the connection with 4401")
    void endsWithTheSession() {
        final Client adas = this.open(this.ada);
        final Client bobs = this.open(this.bob);
        this.access.endSession(adas.session);
        this.access.disable(this.bob);
        this.scheduler.advance(Duration.ofSeconds(16));
        assertThat(adas.transport.closeCode()).isEqualTo(LiveProtocol.SESSION_ENDED);
        assertThat(bobs.transport.closeCode()).isEqualTo(LiveProtocol.SESSION_ENDED);
    }

    @Test
    @DisplayName("who has to agree to a new legal document is let go at once, and everyone else works on")
    void letsGoWhoHasToAgree() {
        final Client adas = this.open(this.ada);
        adas.subscribe(this.doc);
        final Client bobs = this.open(this.bob);
        bobs.subscribe(this.doc);
        this.access.needAgreement(this.ada, true);
        this.hub.admissionChanged();
        this.scheduler.advance(Duration.ofMillis(1));
        assertThat(adas.transport.closeCode()).isEqualTo(LiveProtocol.SESSION_ENDED);
        assertThat(bobs.transport.closeCode()).isEqualTo(-1);
        this.access.needAgreement(this.ada, false);
        final Client again = this.open(this.ada);
        assertThat(again.subscribe(this.doc).path("t").asString()).isEqualTo("subscribed");
    }

    @Test
    @DisplayName("a connection that slipped in while a document was published ends with the next access check")
    void findsWhoSlippedIn() {
        final Client adas = this.open(this.ada);
        this.access.needAgreement(this.ada, true);
        this.scheduler.advance(Duration.ofSeconds(16));
        assertThat(adas.transport.closeCode()).isEqualTo(LiveProtocol.SESSION_ENDED);
    }

    @Test
    @DisplayName("a connection that stays silent for the idle timeout is closed; pings keep it open")
    void closesSilentConnections() {
        final Client silent = this.open(this.ada);
        final Client pinging = this.open(this.bob);
        for (int i = 0; i < 4; i++) {
            this.scheduler.advance(Duration.ofSeconds(20));
            pinging.send("{\"t\":\"ping\"}");
        }
        assertThat(silent.transport.closeCode()).isEqualTo(LiveProtocol.IDLE);
        assertThat(pinging.transport.closeCode()).isEqualTo(-1);
        assertThat(pinging.transport.drain("pong")).hasSize(4);
    }

    @Test
    @DisplayName("a client that does not read fills its bounded queue and is closed with 4503")
    void closesSlowConsumers() {
        this.hub = this.hub(LiveTestKit.limits(3, 240, 60.0, 1024));
        final Client slow = this.open(this.bob);
        slow.subscribe(this.doc);
        slow.transport.hold();
        final Client adas = this.open(this.ada);
        adas.subscribe(this.doc);
        for (int i = 1; i <= 5; i++) {
            adas.send(op(this.doc, "a" + i, "test.echo", Integer.toString(i)));
        }
        assertThat(slow.transport.closeCode()).as("the close waits for the scheduler").isEqualTo(-1);
        this.scheduler.runDue();
        assertThat(slow.transport.closeCode()).isEqualTo(LiveProtocol.SLOW);
        assertThat(adas.transport.closeCode()).isEqualTo(-1);
        assertThat(this.hub.connectionCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("a message over the size limit closes with 1009, one byte under it is read")
    void limitsMessageSize() {
        final Client adas = this.open(this.ada);
        final String prefix = "{\"t\":\"ping\",\"pad\":\"";
        final String suffix = "\"}";
        final int room = 64 * 1024 - prefix.length() - suffix.length();
        adas.send(prefix + "x".repeat(room) + suffix);
        assertThat(adas.transport.drain("pong")).hasSize(1);
        adas.send(prefix + "x".repeat(room + 1) + suffix);
        assertThat(adas.transport.closeCode()).isEqualTo(LiveProtocol.TOO_BIG);
    }

    @Test
    @DisplayName("more messages than the burst at once close with 4429; after a refill the rate holds again")
    void limitsRate() {
        this.hub = this.hub(LiveTestKit.limits(512, 3, 1.0, 1024));
        final Client steady = this.open(this.bob);
        for (int i = 0; i < 3; i++) {
            steady.send("{\"t\":\"ping\"}");
        }
        this.scheduler.advance(Duration.ofSeconds(1));
        steady.send("{\"t\":\"ping\"}");
        assertThat(steady.transport.closeCode()).isEqualTo(-1);

        final Client flooding = this.open(this.ada);
        for (int i = 0; i < 4; i++) {
            flooding.send("{\"t\":\"ping\"}");
        }
        assertThat(flooding.transport.closeCode()).isEqualTo(LiveProtocol.TOO_MANY);
    }

    @Test
    @DisplayName("a message that is no JSON object, has no known type or lacks fields closes with 4400")
    void rejectsMalformedMessages() {
        for (final String text : List.of("not json", "[1]", "{\"t\":\"dance\"}", "{\"t\":\"sub\",\"doc\":\"x\"}",
                "{\"type\":\"ping\"}")) {
            final Client client = this.open(this.ada);
            client.send(text);
            assertThat(client.transport.drain()).extracting(message -> message.path("t").asString())
                    .as(text).containsExactly("error");
            assertThat(client.transport.closeCode()).as(text).isEqualTo(LiveProtocol.BAD_MESSAGE);
        }
    }

    @Test
    @DisplayName("a person may hold only so many connections at once")
    void limitsConnectionsPerPerson() {
        for (int i = 0; i < 3; i++) {
            this.open(this.ada);
        }
        assertThat(this.hub.admits(this.ada.id())).isFalse();
        assertThat(this.hub.admits(this.bob.id())).isTrue();
        final FakeTransport refused = new FakeTransport();
        assertThat(this.hub.open(refused, this.ada, "s")).isNull();
        assertThat(refused.closeCode()).isEqualTo(LiveProtocol.TOO_MANY);
    }

    @Test
    @DisplayName("more subscriptions than allowed are refused with the reason limit")
    void limitsSubscriptions() {
        final Client adas = this.open(this.ada);
        for (int i = 0; i < 32; i++) {
            final UUID other = this.access.document(this.project);
            this.access.grant(this.ada, other, LiveDocumentAccess.READ);
            adas.subscribe(other);
        }
        adas.send(sub(this.project, this.doc, null, null));
        assertThat(adas.transport.drain().getFirst().path("reason").asString()).isEqualTo("limit");
    }

    @Test
    @DisplayName("closing the hub closes every connection with 1001 and refuses new ones")
    void closesEverything() {
        final Client adas = this.open(this.ada);
        this.hub.close();
        this.hub.close();
        assertThat(adas.transport.closeCode()).isEqualTo(LiveProtocol.GOING_AWAY);
        final FakeTransport late = new FakeTransport();
        assertThat(this.hub.open(late, this.bob, "s")).isNull();
        assertThat(late.closeCode()).isEqualTo(LiveProtocol.GOING_AWAY);
    }

    @Test
    @DisplayName("two handlers of one kind, or a kind of the wrong form, fail at construction")
    void checksHandlers() {
        assertThatThrownBy(() -> new LiveHub(this.access, List.of(handler("same"), handler("same")), this.scheduler,
                LiveLimits.defaults())).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("same");
        assertThatThrownBy(() -> new LiveHub(this.access, List.of(handler("Bad Kind")), this.scheduler,
                LiveLimits.defaults())).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("a catch-up the queue cannot take whole is answered with a reload, not a close")
    void reloadsInsteadOfOverflowing() {
        this.hub = this.hub(LiveTestKit.limits(64, 100_000, 100_000.0, 1024));
        final Client adas = this.open(this.ada);
        final Client bobs = this.open(this.bob);
        adas.subscribe(this.doc);
        final String epoch = bobs.subscribe(this.doc).path("epoch").asString();
        bobs.close();
        for (int index = 0; index < 100; index++) {
            adas.send(op(this.doc, "a" + index, "test.echo", "1"));
        }
        final FakeTransport slow = new FakeTransport();
        slow.hold();
        final LiveConnection again = Objects.requireNonNull(this.hub.open(slow, this.bob, "slow"));
        this.hub.receive(again, sub(this.project, this.doc, 0L, epoch));
        this.scheduler.runDue();
        assertThat(slow.closeCode()).as("the connection stays open").isEqualTo(-1);
        final List<JsonNode> received = slow.drain();
        assertThat(received).extracting(message -> message.path("t").asString())
                .as("only the welcome went out; the answer waits behind it").containsExactly("welcome");
    }

    @Test
    @DisplayName("a catch-up that fits half the free queue arrives whole, behind a send still in flight")
    void catchesUpBehindASlowSend() {
        this.hub = this.hub(LiveTestKit.limits(64, 100_000, 100_000.0, 1024));
        final Client adas = this.open(this.ada);
        final Client bobs = this.open(this.bob);
        adas.subscribe(this.doc);
        final String epoch = bobs.subscribe(this.doc).path("epoch").asString();
        bobs.close();
        for (int index = 0; index < 20; index++) {
            adas.send(op(this.doc, "a" + index, "test.echo", "1"));
        }
        final FakeTransport slow = new FakeTransport();
        final LiveConnection again = Objects.requireNonNull(this.hub.open(slow, this.bob, "slow"));
        this.scheduler.runDue();
        slow.drain();
        slow.hold();
        this.hub.receive(again, sub(this.project, this.doc, 0L, epoch));
        assertThat(again.queued()).as("the subscribed message is in flight, the 20 operations wait").isEqualTo(20);
        this.scheduler.runDue();
        assertThat(slow.closeCode()).isEqualTo(-1);
    }

    @Test
    @DisplayName("the default window always fits half of an empty queue")
    void windowFitsTheQueue() {
        final LiveLimits limits = LiveLimits.defaults();
        assertThat(limits.retainedOps() + 1).isLessThanOrEqualTo(limits.queueMessages() / 2);
        assertThat(limits.retainedBytes()).isLessThanOrEqualTo(limits.queueBytes() / 2);
    }

    @Test
    @DisplayName("an operation id is answered with its first number while kept, and a catch-up past the window reloads")
    void dedupesWithinTheWindowOnly() {
        this.hub = this.hub(LiveTestKit.limits(4096, 100_000, 100_000.0, 16));
        final Client adas = this.open(this.ada);
        final String epoch = adas.subscribe(this.doc).path("epoch").asString();
        adas.send(op(this.doc, "x", "test.echo", "1"));
        adas.send(op(this.doc, "x", "test.echo", "1"));
        assertThat(adas.transport.drain("ack")).extracting(ack -> ack.path("seq").asLong()).containsExactly(1L, 1L);
        for (int index = 0; index < 20; index++) {
            adas.send(op(this.doc, "y" + index, "test.echo", "1"));
        }
        adas.close();
        final Client again = this.open(this.ada);
        again.send(sub(this.project, this.doc, 0L, epoch));
        assertThat(again.resyncs())
                .as("a client whose answer to x was lost cannot catch up, so it reloads instead of sending x again")
                .containsExactly(true);
    }

    @Test
    @DisplayName("a connection that closes while it subscribes or watches never stays a member")
    void closeRacingSubscribeLeavesNoMember() throws Exception {
        final SystemLiveScheduler system = new SystemLiveScheduler(java.time.Clock.systemUTC());
        final LiveHub racing = new LiveHub(this.access, List.of(handler("test.echo")), system,
                LiveLimits.defaults());
        final List<UUID> documents = new ArrayList<>();
        for (int run = 0; run < 2000; run++) {
            final UUID document = this.access.document(this.project);
            this.access.grant(this.ada, document, LiveDocumentAccess.CHANGE);
            documents.add(document);
        }
        final ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            int members = 0;
            int watchers = 0;
            for (final UUID document : documents) {
                final FakeTransport transport = new FakeTransport();
                final LiveConnection connection = Objects.requireNonNull(racing.open(transport, this.ada, "s"));
                final CountDownLatch go = new CountDownLatch(1);
                final Future<?> subscribing = pool.submit(() -> {
                    await(go);
                    racing.receive(connection, sub(this.project, document, null, null));
                    racing.receive(connection, "{\"t\":\"watch\",\"project\":\"" + this.project + "\"}");
                });
                final Future<?> closing = pool.submit(() -> {
                    await(go);
                    racing.close(connection, 1000, "gone");
                });
                go.countDown();
                subscribing.get(Patience.seconds(10), TimeUnit.SECONDS);
                closing.get(Patience.seconds(10), TimeUnit.SECONDS);
                members += racing.members(document).contains(connection) ? 1 : 0;
                watchers += racing.watching(this.project).contains(connection) ? 1 : 0;
            }
            assertThat(members).as("closed connections left as members").isZero();
            assertThat(watchers).as("closed connections left as watchers").isZero();
        } finally {
            pool.shutdownNow();
            racing.close();
            system.close();
        }
    }

    @Test
    @DisplayName("activity in a document the watcher cannot see sends the watcher nothing")
    void overviewIgnoresHiddenActivity() {
        final UUID hidden = this.access.document(this.project);
        this.access.grant(this.ada, hidden, LiveDocumentAccess.CHANGE);
        final Client veras = this.open(this.vera);
        veras.send("{\"t\":\"watch\",\"project\":\"" + this.project + "\"}");
        this.scheduler.advance(Duration.ofSeconds(1));
        veras.transport.drain();
        final Client adas = this.open(this.ada);
        adas.subscribe(hidden);
        this.scheduler.advance(Duration.ofSeconds(1));
        assertThat(veras.transport.drain("overview")).as("after Ada opened the hidden document").isEmpty();
        adas.send("{\"t\":\"unsub\",\"doc\":\"" + hidden + "\"}");
        this.scheduler.advance(Duration.ofSeconds(1));
        assertThat(veras.transport.drain("overview")).as("after Ada closed it").isEmpty();
        this.scheduler.advance(Duration.ofSeconds(20));
        assertThat(veras.transport.drain("overview")).as("after the access check").isEmpty();
        adas.subscribe(this.doc);
        this.scheduler.advance(Duration.ofSeconds(1));
        assertThat(veras.transport.drain("overview")).as("a visible change is sent").hasSize(1);
    }

    @Test
    @DisplayName("all streams together keep at most the global bound, taking from documents nobody has open first")
    void boundsRetainedOperations() {
        final LiveLimits base = LiveTestKit.limits(4096, 100_000, 100_000.0, 1024);
        this.hub = this.hub(new LiveLimits(base.messageBytes(), base.presenceBytes(), base.opBytes(),
                base.subscriptions(), base.watches(), base.connectionsPerPerson(), base.queueMessages(),
                base.queueBytes(), base.ratePerSecond(), base.burst(), base.heartbeat(), base.idleTimeout(),
                base.sweepInterval(), base.accessRecheck(), base.presenceInterval(), base.overviewInterval(),
                base.retainedOps(), base.retainedBytes(), base.streamRetention(), 20_000L,
                base.membersPerPerson()));
        final UUID other = this.access.document(this.project);
        this.access.grant(this.ada, other, LiveDocumentAccess.CHANGE);
        final Client adas = this.open(this.ada);
        final String idleEpoch = adas.subscribe(other).path("epoch").asString();
        for (int index = 0; index < 50; index++) {
            adas.send(op(other, "o" + index, "test.echo", "\"" + "x".repeat(100) + "\""));
        }
        adas.send("{\"t\":\"unsub\",\"doc\":\"" + other + "\"}");
        final String busyEpoch = adas.subscribe(this.doc).path("epoch").asString();
        for (int index = 0; index < 100; index++) {
            adas.send(op(this.doc, "d" + index, "test.echo", "\"" + "x".repeat(100) + "\""));
        }
        assertThat(this.hub.retainedBytes()).isLessThanOrEqualTo(20_000L);
        final Client bobs = this.open(this.bob);
        this.access.grant(this.bob, other, LiveDocumentAccess.READ);
        bobs.send(sub(this.project, other, 1L, idleEpoch));
        assertThat(bobs.resyncs()).as("the idle document gave up its window first").containsExactly(true);
        bobs.send(sub(this.project, this.doc, 99L, busyEpoch));
        assertThat(bobs.resyncs()).as("the open document keeps its newest operations").containsExactly(false);
    }

    @Test
    @DisplayName("after a busy answer no later operation of the run lands, until a new run starts from the first")
    void nothingLandsBeforeABusyOperation() {
        final UUID other = this.access.document(this.project);
        this.access.grant(this.ada, other, LiveDocumentAccess.CHANGE);
        this.hub = this.hub(LiveLimits.defaults());
        final Client adas = this.open(this.ada);
        adas.subscribe(this.doc);
        adas.subscribe(other);
        adas.send(inRun(1, op(this.doc, "first", "test.echo", "1")));
        adas.send(inRun(1, op(this.doc, "busy", "test.busy", "2")));
        adas.send(inRun(1, op(this.doc, "later", "test.echo", "3")));
        adas.send(inRun(1, op(this.doc, "first", "test.echo", "1")));
        adas.send(inRun(1, op(other, "elsewhere", "test.echo", "4")));
        assertThat(adas.answers()).as("what landed is still answered, and another document is not held up")
                .containsExactly("ack first", "nack busy", "nack later", "ack first", "ack elsewhere");
        adas.send(inRun(2, op(this.doc, "busy", "test.echo", "2")));
        adas.send(inRun(2, op(this.doc, "later", "test.echo", "3")));
        assertThat(adas.answers()).containsExactly("ack busy", "ack later");
    }

    @Test
    @DisplayName("a busy answer holds up neither a client that names no run nor another connection")
    void busyHoldsUpItsRunOnly() {
        this.hub = this.hub(LiveLimits.defaults());
        final Client old = this.open(this.ada);
        final Client tab = this.open(this.ada);
        old.subscribe(this.doc);
        tab.subscribe(this.doc);
        old.send(op(this.doc, "o1", "test.busy", "1"));
        old.send(op(this.doc, "o2", "test.echo", "2"));
        assertThat(old.answers()).containsExactly("nack o1", "ack o2");
        tab.send(inRun(1, op(this.doc, "t1", "test.busy", "1")));
        old.send(inRun(1, op(this.doc, "o3", "test.echo", "3")));
        assertThat(old.answers()).containsExactly("ack o3");
    }

    @Test
    @DisplayName("one person may have a document open in at most four connections")
    void boundsMembersPerPerson() {
        this.hub = this.hub(LiveLimits.defaults());
        final List<Client> tabs = new ArrayList<>();
        for (int index = 0; index < 4; index++) {
            final Client tab = this.open(this.ada);
            tab.subscribe(this.doc);
            tabs.add(tab);
        }
        final Client fifth = this.open(this.ada);
        fifth.send(sub(this.project, this.doc, null, null));
        final JsonNode refused = fifth.transport.drain().getFirst();
        assertThat(refused.path("t").asString()).isEqualTo("refused");
        assertThat(refused.path("reason").asString()).isEqualTo("limit");
        tabs.getFirst().close();
        assertThat(fifth.subscribe(this.doc).path("t").asString()).isEqualTo("subscribed");
    }

    @Test
    @DisplayName("a presence message names only the peers that changed and those that left")
    void sendsPresenceChanges() {
        final Client adas = this.open(this.ada);
        final Client bobs = this.open(this.bob);
        final Client veras = this.open(this.vera);
        adas.subscribe(this.doc);
        bobs.subscribe(this.doc);
        veras.subscribe(this.doc);
        this.scheduler.advance(Duration.ofSeconds(1));
        veras.transport.drain();
        adas.send(presence(this.doc, "{\"cursor\":1}"));
        this.scheduler.advance(Duration.ofSeconds(1));
        final JsonNode changed = veras.transport.drain("presence").getLast();
        assertThat(changed.path("peers")).extracting(peer -> peer.path("person").path("username").asString())
                .containsExactly("ada");
        assertThat(changed.path("left")).isEmpty();
        bobs.close();
        this.scheduler.advance(Duration.ofSeconds(1));
        final JsonNode gone = veras.transport.drain("presence").getLast();
        assertThat(gone.path("peers")).isEmpty();
        assertThat(gone.path("left")).extracting(JsonNode::asString).containsExactly(bobs.connection.id());
        this.scheduler.advance(Duration.ofSeconds(1));
        assertThat(veras.transport.drain("presence")).as("nothing changed, nothing sent").isEmpty();
    }

    @Test
    @DisplayName("each module keeps its own presence, and withdrawing one leaves the others")
    void keepsPresencePerModule() {
        final Client adas = this.open(this.ada);
        final Client bobs = this.open(this.bob);
        adas.subscribe(this.doc);
        bobs.subscribe(this.doc);
        adas.send(presence(this.doc, "{\"cursor\":1}"));
        adas.send("{\"t\":\"presence\",\"doc\":\"" + this.doc + "\",\"module\":\"acme.map\",\"state\":{\"cursor\":2}}");
        this.scheduler.advance(Duration.ofSeconds(1));
        assertThat(bobs.lastPeers().get(0).path("states").toString())
                .isEqualTo("{\"core.translation\":{\"cursor\":1},\"acme.map\":{\"cursor\":2}}");
        adas.send("{\"t\":\"presence\",\"doc\":\"" + this.doc + "\",\"module\":\"acme.map\",\"state\":null}");
        this.scheduler.advance(Duration.ofSeconds(1));
        assertThat(bobs.lastPeers().get(0).path("states").toString())
                .isEqualTo("{\"core.translation\":{\"cursor\":1}}");
        adas.send("{\"t\":\"presence\",\"doc\":\"" + this.doc + "\",\"state\":{\"cursor\":3}}");
        assertThat(adas.transport.closeCode()).as("a state names its module").isEqualTo(LiveProtocol.BAD_MESSAGE);
    }

    @Test
    @DisplayName("the access check asks once per person and document, and keeps active sessions alive")
    void batchesAccessChecks() {
        final Client first = this.open(this.ada);
        final Client second = this.open(this.ada);
        first.subscribe(this.doc);
        second.subscribe(this.doc);
        final Client idle = this.open(this.bob);
        idle.subscribe(this.doc);
        this.scheduler.advance(Duration.ofSeconds(16));
        first.send(presence(this.doc, "{\"cursor\":1}"));
        idle.send("{\"t\":\"ping\"}");
        final int before = this.access.queries();
        final int keptBefore = this.access.keptAlive().size();
        this.scheduler.advance(Duration.ofSeconds(15));
        assertThat(this.access.queries() - before).as("Ada's two tabs ask once, Bob once").isEqualTo(2);
        assertThat(this.access.keptAlive().subList(keptBefore, this.access.keptAlive().size()))
                .as("only the session that did more than ping").containsExactly(first.session);
    }

    @Test
    @DisplayName("parallel handshakes of one person never open more connections than allowed")
    void boundsConnectionsUnderRace() throws Exception {
        this.hub = this.hub(LiveLimits.defaults());
        final ExecutorService pool = Executors.newFixedThreadPool(16);
        try {
            final CountDownLatch go = new CountDownLatch(1);
            final List<Future<?>> opened = new ArrayList<>();
            for (int index = 0; index < 64; index++) {
                opened.add(pool.submit(() -> {
                    await(go);
                    this.hub.open(new FakeTransport(), this.ada, "s");
                }));
            }
            go.countDown();
            for (final Future<?> future : opened) {
                future.get(Patience.seconds(10), TimeUnit.SECONDS);
            }
            assertThat(this.hub.connectionCount()).isEqualTo(16);
            assertThat(this.hub.admits(this.ada.id())).isFalse();
        } finally {
            pool.shutdownNow();
        }
    }

    /**
     * Waits for a latch, at most ten seconds.
     *
     * @param latch the latch
     * @throws IllegalStateException if it did not open in time or the thread was interrupted
     */
    private static void await(@NotNull final CountDownLatch latch) {
        try {
            if (!latch.await(Patience.seconds(10), TimeUnit.SECONDS)) {
                throw new IllegalStateException("The start signal did not come within ten seconds");
            }
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for the start signal", exception);
        }
    }

    /**
     * Makes a hub with the test handlers: {@code test.echo} accepts, {@code test.refuse} rejects with
     * {@code layer-locked}, {@code test.boom} throws.
     *
     * @param limits the bounds
     * @return the hub
     */
    @NotNull
    private LiveHub hub(@NotNull final LiveLimits limits) {
        return new LiveHub(this.access, List.of(handler("test.echo"),
                new Handler("test.refuse", op -> LiveVerdict.reject("layer-locked")),
                new Handler("test.busy", op -> LiveVerdict.reject("busy")),
                new Handler("test.boom", op -> {
                    throw new IllegalStateException("boom");
                }),
                new Handler("test.notice", op -> {
                    final ObjectNode shared = (ObjectNode) op.data().deepCopy();
                    shared.remove("to");
                    return LiveVerdict.accept(shared, LiveTestKit.MAPPER.readTree("{\"echo\":true}"), Map.of(
                            UUID.fromString(op.data().path("to").asString()), LiveTestKit.MAPPER.readTree(
                                    "{\"for\":\"bob\"}")));
                }),
                new Handler("test.wait", op -> {
                    this.entered.countDown();
                    await(this.release);
                    return LiveVerdict.accept(op.data());
                }),
                new Retiring(this.retired)), this.scheduler, limits);
    }

    /**
     * A handler that records the documents whose streams retired.
     *
     * @param retired collects the documents
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Retiring(@NotNull List<UUID> retired) implements LiveOpHandler {

        /**
         * Returns the kind.
         *
         * @return {@code test.retiring}
         */
        @NotNull
        @Override
        public String kind() {
            return "test.retiring";
        }

        /**
         * Accepts every operation.
         *
         * @param op the operation
         * @return the operation's payload
         */
        @NotNull
        @Override
        public LiveVerdict handle(@NotNull final LiveOp op) {
            return LiveVerdict.accept(op.data());
        }

        /**
         * Records a retired document.
         *
         * @param documentId the document
         */
        @Override
        public void retired(@NotNull final UUID documentId) {
            this.retired.add(documentId);
        }
    }

    /**
     * Makes a handler that accepts every operation of a kind as it came.
     *
     * @param kind the kind
     * @return the handler
     */
    @NotNull
    private static LiveOpHandler handler(@NotNull final String kind) {
        return new Handler(kind, op -> LiveVerdict.accept(op.data()));
    }

    /**
     * A handler of one kind that answers with a function.
     *
     * @param kind   the kind
     * @param answer the function that decides
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Handler(@NotNull String kind, @NotNull Function<LiveOp, LiveVerdict> answer)
            implements LiveOpHandler {

        /**
         * Decides with the function.
         *
         * @param op the operation
         * @return the verdict
         */
        @NotNull
        @Override
        public LiveVerdict handle(@NotNull final LiveOp op) {
            return this.answer.apply(op);
        }
    }

    /**
     * Opens a client for a person and drops the welcome.
     *
     * @param person the person
     * @return the client
     */
    @NotNull
    private Client open(@NotNull final LivePerson person) {
        final FakeTransport transport = new FakeTransport();
        final String session = "session-" + this.sessions++;
        final LiveConnection connection = Objects.requireNonNull(this.hub.open(transport, person, session));
        transport.drain();
        return new Client(transport, connection, session);
    }

    /**
     * Writes a {@code sub} message.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param since      the last sequence number known, or {@code null}
     * @param epoch      the epoch it counts in, or {@code null}
     * @return the message
     */
    @NotNull
    private static String sub(@NotNull final UUID projectId,
                              @NotNull final UUID documentId,
                              @Nullable final Long since,
                              @Nullable final String epoch) {
        return "{\"t\":\"sub\",\"project\":\"" + projectId + "\",\"doc\":\"" + documentId + "\""
                + (since == null ? "" : ",\"since\":" + since)
                + (epoch == null ? "" : ",\"epoch\":\"" + epoch + "\"") + "}";
    }

    /**
     * Writes an {@code op} message.
     *
     * @param documentId the document
     * @param id         the client's operation id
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
     * Names the run an operation is sent in.
     *
     * @param run the number of the run
     * @param op  the {@code op} message
     * @return the message with the run
     */
    @NotNull
    private static String inRun(final long run, @NotNull final String op) {
        return "{\"run\":" + run + "," + op.substring(1);
    }

    /**
     * Writes a {@code presence} message of the translation module.
     *
     * @param documentId the document
     * @param state      the state as JSON text
     * @return the message
     */
    @NotNull
    private static String presence(@NotNull final UUID documentId, @NotNull final String state) {
        return "{\"t\":\"presence\",\"doc\":\"" + documentId + "\",\"module\":\"core.translation\",\"state\":"
                + state + "}";
    }

    /**
     * One open connection as a test drives it.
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
         * The session it was opened with.
         */
        @NotNull
        private final String session;

        /**
         * Creates a client.
         *
         * @param transport  the socket
         * @param connection the hub's connection
         * @param session    the session
         */
        private Client(@NotNull final FakeTransport transport,
                       @NotNull final LiveConnection connection,
                       @NotNull final String session) {
            this.transport = transport;
            this.connection = connection;
            this.session = session;
        }

        /**
         * Sends a message to the hub.
         *
         * @param text the message
         */
        void send(@NotNull final String text) {
            LiveHubTest.this.hub.receive(this.connection, text);
        }

        /**
         * Subscribes to a document of the project without catch-up and returns the answer; what arrived before is
         * dropped.
         *
         * @param documentId the document
         * @return the {@code subscribed} message
         */
        @NotNull
        JsonNode subscribe(@NotNull final UUID documentId) {
            this.transport.drain();
            this.send(sub(LiveHubTest.this.project, documentId, null, null));
            final JsonNode answer = this.transport.drain().getFirst();
            assertThat(answer.path("t").asString()).as(answer.toString()).isEqualTo("subscribed");
            return answer;
        }

        /**
         * Returns the reasons of the refusals received since the last drain.
         *
         * @return the reasons, in order
         */
        @NotNull
        List<String> reasons() {
            return this.transport.drain("nack").stream().map(message -> message.path("reason").asString()).toList();
        }

        /**
         * Returns what became of the operations answered since the last drain.
         *
         * @return the kind of each answer and the operation's id, in order
         */
        @NotNull
        List<String> answers() {
            return this.transport.drain().stream()
                    .filter(message -> message.path("t").asString().endsWith("ack"))
                    .map(message -> message.path("t").asString() + " " + message.path("id").asString()).toList();
        }

        /**
         * Returns the resync flags of the subscriptions answered since the last drain.
         *
         * @return the flags, in order
         */
        @NotNull
        List<Boolean> resyncs() {
            return this.transport.drain("subscribed").stream().map(message -> message.path("resync").asBoolean())
                    .toList();
        }

        /**
         * Returns the peers of the last presence message received since the last drain.
         *
         * @return the peers
         */
        @NotNull
        JsonNode lastPeers() {
            final List<JsonNode> presences = this.transport.drain("presence");
            assertThat(presences).as("a presence message arrived").isNotEmpty();
            return presences.getLast().path("peers");
        }

        /**
         * Closes the socket from the client's side.
         */
        void close() {
            LiveHubTest.this.hub.closed(this.connection);
        }
    }
}
