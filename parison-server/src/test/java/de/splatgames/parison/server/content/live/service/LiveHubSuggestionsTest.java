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

import de.splatgames.parison.server.content.live.service.LiveTestKit.FakeAccess;
import de.splatgames.parison.server.content.live.service.LiveTestKit.FakeTransport;
import de.splatgames.parison.server.content.live.service.LiveTestKit.ManualScheduler;
import de.splatgames.parison.server.content.live.service.access.LiveDocumentAccess;
import de.splatgames.parison.server.content.live.service.access.LivePerson;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * Checks how the hub tells people that suggestions changed, and how it tells listeners about applied operations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LiveHubSuggestionsTest {

    /**
     * The project.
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
     * The hub's connection of each socket.
     */
    @NotNull
    private final IdentityHashMap<FakeTransport, LiveConnection> connections = new IdentityHashMap<>();

    /**
     * The hub under test.
     */
    private LiveHub hub;

    /**
     * The document.
     */
    private UUID doc;

    /**
     * One person.
     */
    private LivePerson aiko;

    /**
     * Another person.
     */
    private LivePerson jonas;

    @BeforeEach
    void setUp() {
        this.aiko = this.access.person("aiko");
        this.jonas = this.access.person("jonas");
        this.doc = this.access.document(this.project);
        this.access.grant(this.aiko, this.doc, LiveDocumentAccess.CHANGE);
        this.access.grant(this.jonas, this.doc, LiveDocumentAccess.CHANGE);
        this.hub = new LiveHub(this.access, List.of(new Echo()), this.scheduler, LiveTestKit.limits(512, 240, 60.0,
                1024));
    }

    @Test
    @DisplayName("a change of suggestions reaches the document's subscribers and the project's watchers once each")
    void suggestionsReachSubscribersAndWatchers() {
        final FakeTransport aikos = this.open(this.aiko);
        final FakeTransport jonass = this.open(this.jonas);
        this.send(aikos, "{\"t\":\"sub\",\"project\":\"" + this.project + "\",\"doc\":\"" + this.doc + "\"}");
        this.send(aikos, "{\"t\":\"watch\",\"project\":\"" + this.project + "\"}");
        this.send(jonass, "{\"t\":\"watch\",\"project\":\"" + this.project + "\"}");
        aikos.drain();
        jonass.drain();

        this.hub.suggestions(this.project, this.doc);

        final List<JsonNode> toAiko = aikos.drain("suggestions");
        assertThat(toAiko).as("subscriber and watcher on one connection hears it once").hasSize(1);
        assertThat(toAiko.getFirst().path("project").asString()).isEqualTo(this.project.toString());
        assertThat(toAiko.getFirst().path("doc").asString()).isEqualTo(this.doc.toString());
        assertThat(toAiko.getFirst().size()).as("the message carries nothing of a suggestion").isEqualTo(3);
        assertThat(jonass.drain("suggestions")).hasSize(1);

        this.hub.suggestions(this.project, null);
        assertThat(aikos.drain("suggestions")).singleElement().satisfies(message ->
                assertThat(message.has("doc")).isFalse());
        assertThat(jonass.drain("suggestions")).hasSize(1);

        this.hub.suggestions(UUID.randomUUID(), UUID.randomUUID());
        assertThat(aikos.drain("suggestions")).isEmpty();
    }

    @Test
    @DisplayName("listeners hear every applied operation, never a refused one, and stop hearing once removed")
    void listenersHearAppliedOperations() {
        final List<UUID> heard = new ArrayList<>();
        final Runnable remove = this.hub.onApplied((project, document) -> {
            assertThat(project).isEqualTo(this.project);
            heard.add(document);
        });
        this.hub.onApplied((project, document) -> {
            throw new IllegalStateException("a failing listener never breaks the hub");
        });
        final FakeTransport aikos = this.open(this.aiko);
        this.send(aikos, "{\"t\":\"sub\",\"project\":\"" + this.project + "\",\"doc\":\"" + this.doc + "\"}");
        aikos.drain();

        this.send(aikos, op("o1", "{}"));
        this.send(aikos, op("o2", "{\"refuse\":true}"));
        assertThat(heard).containsExactly(this.doc);
        assertThat(aikos.drain("ack")).hasSize(1);

        remove.run();
        this.send(aikos, op("o3", "{}"));
        assertThat(heard).containsExactly(this.doc);
    }

    /**
     * Opens a connection and drops its welcome.
     *
     * @param person the person
     * @return its socket
     */
    @NotNull
    private FakeTransport open(@NotNull final LivePerson person) {
        final FakeTransport transport = new FakeTransport();
        this.connections.put(transport, Objects.requireNonNull(this.hub.open(transport, person, "s-"
                + person.username())));
        transport.drain();
        return transport;
    }

    /**
     * Sends a message on a socket's connection.
     *
     * @param transport the socket
     * @param text      the message
     */
    private void send(@NotNull final FakeTransport transport, @NotNull final String text) {
        this.hub.receive(Objects.requireNonNull(this.connections.get(transport), "connection"), text);
    }

    /**
     * Writes an operation of the echo kind on the document.
     *
     * @param id   the client's id
     * @param data the payload
     * @return the message
     */
    @NotNull
    private String op(@NotNull final String id, @NotNull final String data) {
        return "{\"t\":\"op\",\"doc\":\"" + this.doc + "\",\"id\":\"" + id + "\",\"kind\":\"test.echo\",\"data\":"
                + data + "}";
    }

    /**
     * Echoes an operation, or refuses it when its payload says {@code refuse}.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Echo implements LiveOpHandler {

        /**
         * Returns the kind it handles.
         *
         * @return {@code test.echo}
         */
        @NotNull
        @Override
        public String kind() {
            return "test.echo";
        }

        /**
         * Echoes or refuses the operation.
         *
         * @param op the operation
         * @return the verdict
         */
        @NotNull
        @Override
        public LiveVerdict handle(@NotNull final LiveOp op) {
            return op.data().path("refuse").asBoolean() ? LiveVerdict.reject("conflict")
                    : LiveVerdict.accept(op.data());
        }
    }
}
