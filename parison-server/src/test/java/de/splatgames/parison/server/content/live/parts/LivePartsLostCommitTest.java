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

package de.splatgames.parison.server.content.live.parts;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.content.live.service.LiveOp;
import de.splatgames.parison.server.content.live.service.access.LivePerson;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.platform.modules.loading.ContributorFixture;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Paints while the connection to the database breaks during the commit: the stroke is stored, but the server only hears
 * of a failure. Its sender must still learn that it landed, and its colleagues must read it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = {ParisonServerApplication.class, LivePartsLostCommitTest.Faults.class},
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class LivePartsLostCommitTest {

    /**
     * The directory with the fixture modules.
     */
    private static final Path MODULES = ContributorFixture.modulesDirectory();

    /**
     * Whether the next commit that remembers an operation reports a failure although it went through.
     */
    private static final AtomicBoolean LOSE_COMMIT = new AtomicBoolean();

    /**
     * How many connections fail to open after such a commit.
     */
    private static final AtomicInteger OUTAGE = new AtomicInteger();

    /**
     * How many connections still fail to open.
     */
    private static final AtomicInteger REFUSED = new AtomicInteger();

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * Applies edits below the live channel, as another service of the server does.
     */
    @Autowired
    private PartOps ops;

    /**
     * The accounts.
     */
    @Autowired
    private UserRepository users;

    /**
     * Opens transactions that roll back.
     */
    @Autowired
    private PlatformTransactionManager transactions;

    /**
     * Who paints.
     */
    private HttpTestClient ada;

    /**
     * Her username.
     */
    private String adasName;

    /**
     * Her colleague.
     */
    private HttpTestClient bea;

    /**
     * The project's id.
     */
    private String projectId;

    /**
     * The document.
     */
    private String canvas;

    /**
     * Registers the directory of the fixture modules.
     *
     * @param registry the registry
     */
    @DynamicPropertySource
    static void modules(@NotNull final DynamicPropertyRegistry registry) {
        registry.add("parison.modules.directory", MODULES::toString);
    }

    @BeforeEach
    void setUp() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final String run = UUID.randomUUID().toString().substring(0, 6);
        this.adasName = "ada" + run;
        this.ada = admin.createUser(this.port, this.adasName);
        this.bea = admin.createUser(this.port, "bea" + run);
        final String project = this.ada.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Commits " + run))).location();
        this.projectId = project.substring(project.lastIndexOf('/') + 1);
        this.ada.send("PUT", project + "/modules/" + ContributorFixture.ID, null);
        this.ada.send("PUT", project + "/members/bea" + run, HttpTestClient.json(Map.of("role", "EDITOR")));
        final String created = this.ada.send("POST", project + "/documents", HttpTestClient.json(Map.of("module",
                ContributorFixture.ID, "type", "canvas", "name", "Map"))).location();
        this.canvas = created.substring(created.lastIndexOf('/') + 1);
    }

    @AfterEach
    void heal() {
        LOSE_COMMIT.set(false);
        OUTAGE.set(0);
        REFUSED.set(0);
    }

    @Test
    @DisplayName("a stroke stored by a commit that reported a failure is confirmed to its sender at once, and its "
            + "colleagues read the document again")
    void confirmsWhatLanded() throws Exception {
        try (LiveSocket adas = LiveSocket.open(this.ada, this.port);
             LiveSocket beas = LiveSocket.open(this.bea, this.port)) {
            adas.subscribe(this.projectId, this.canvas, null, null);
            beas.subscribe(this.projectId, this.canvas, null, null);
            LOSE_COMMIT.set(true);

            final JsonNode answer = adas.op(this.canvas, "s1", "grid.set", set(7));

            assertThat(LOSE_COMMIT.get()).as("the commit was lost").isFalse();
            assertThat(answer.path("t").asString()).isEqualTo("ack");
            assertThat(answer.path("data").path("was").toString()).isEqualTo("[4,5,0]");
            assertThat(answer.has("repeated")).isTrue();
            beas.await(message -> message.path("t").asString().equals("resync"));
        }
    }

    @Test
    @DisplayName("while the database stays away the stroke and all that follow wait, and the colleagues read the "
            + "document again once the stroke turns out to have landed")
    void tellsWhatLandedLater() throws Exception {
        try (LiveSocket adas = LiveSocket.open(this.ada, this.port);
             LiveSocket beas = LiveSocket.open(this.bea, this.port)) {
            adas.subscribe(this.projectId, this.canvas, null, null);
            beas.subscribe(this.projectId, this.canvas, null, null);
            OUTAGE.set(1000);
            LOSE_COMMIT.set(true);

            assertThat(this.inRun(adas, "s1", 1, set(7)).path("reason").asString()).isEqualTo("busy");
            assertThat(this.inRun(adas, "s2", 1, set(8)).path("reason").asString()).isEqualTo("busy");
            REFUSED.set(0);
            final JsonNode again = this.inRun(adas, "s1", 2, set(7));
            assertThat(again.has("repeated")).isTrue();
            assertThat(again.path("data").path("was").toString()).isEqualTo("[4,5,0]");
            assertThat(this.inRun(adas, "s2", 2, set(8)).path("data").path("was").toString()).isEqualTo("[4,5,7]");

            assertThat(beas.collect(message -> message.path("t").asString().equals("op")).stream()
                    .map(message -> message.path("t").asString()).filter(type -> !type.equals("presence")))
                    .containsExactly("resync", "op");
        }
    }

    @Test
    @DisplayName("a colleague's next stroke also brings to light what landed, if its sender never comes back")
    void tellsWhatLandedWithoutItsSender() throws Exception {
        try (LiveSocket adas = LiveSocket.open(this.ada, this.port);
             LiveSocket beas = LiveSocket.open(this.bea, this.port)) {
            adas.subscribe(this.projectId, this.canvas, null, null);
            beas.subscribe(this.projectId, this.canvas, null, null);
            OUTAGE.set(1000);
            LOSE_COMMIT.set(true);
            assertThat(this.inRun(adas, "s1", 1, set(7)).path("reason").asString()).isEqualTo("busy");
            REFUSED.set(0);

            assertThat(beas.op(this.canvas, "grid.set", "{\"part\":\"tiles\",\"layer\":\"ground\","
                    + "\"cells\":[9,9,1]}").path("t").asString()).isEqualTo("ack");
            beas.await(message -> message.path("t").asString().equals("resync"));
        }
    }

    @Test
    @DisplayName("a stroke that landed although its commit reported a failure can be undone")
    void undoesWhatLanded() throws Exception {
        try (LiveSocket adas = LiveSocket.open(this.ada, this.port)) {
            adas.subscribe(this.projectId, this.canvas, null, null);
            adas.op(this.canvas, "s0", "grid.set", stroke("a", 7));
            LOSE_COMMIT.set(true);
            assertThat(adas.op(this.canvas, "s1", "grid.set", stroke("b", 8)).path("t").asString()).isEqualTo("ack");

            assertThat(adas.op(this.canvas, "u1", "grid.set", undo("b", 7, 8)).path("t").asString()).isEqualTo("ack");

            assertThat(this.painted(adas)).as("the stroke is taken back").isEqualTo(7);
        }
    }

    @Test
    @DisplayName("a stroke that landed while the database went away can be undone once it is back, also after others "
            + "painted over it")
    void undoesWhatLandedLater() throws Exception {
        try (LiveSocket adas = LiveSocket.open(this.ada, this.port);
             LiveSocket beas = LiveSocket.open(this.bea, this.port)) {
            adas.subscribe(this.projectId, this.canvas, null, null);
            beas.subscribe(this.projectId, this.canvas, null, null);
            adas.op(this.canvas, "s0", "grid.set", stroke("a", 7));
            OUTAGE.set(1000);
            LOSE_COMMIT.set(true);
            assertThat(this.inRun(adas, "s1", 1, stroke("b", 8)).path("reason").asString()).isEqualTo("busy");
            REFUSED.set(0);
            beas.op(this.canvas, "s2", "grid.set", stroke("c", 9));
            beas.op(this.canvas, "u2", "grid.set", undo("c", 8, 9));

            this.inRun(adas, "s1", 2, stroke("b", 8));
            this.inRun(adas, "u1", 2, undo("b", 7, 8));

            assertThat(this.painted(adas)).as("the stroke is taken back").isEqualTo(7);
        }
    }

    @Test
    @DisplayName("a stroke without an id that never landed is not taken for one that did once someone edits an object")
    void forgetsWhatNeverLanded() throws Exception {
        try (LiveSocket adas = LiveSocket.open(this.ada, this.port)) {
            final UserEntity me = this.users.findByUsername(this.adasName).orElseThrow();
            adas.subscribe(this.projectId, this.canvas, null, null);
            adas.op(this.canvas, "s0", "grid.set", stroke("a", 7));
            final LiveOp lost = new LiveOp(UUID.fromString(this.projectId), UUID.fromString(this.canvas),
                    new LivePerson(me.id(), me.username(), me.displayName()), "grid.set",
                    JsonMapper.builder().build().readTree(stroke("b", 8)));
            new TransactionTemplate(this.transactions).executeWithoutResult(status -> {
                this.ops.apply(lost);
                status.setRollbackOnly();
            });

            final String pin = "{\"part\":\"pins\",\"layer\":\"markers\","
                    + "\"id\":\"019a0000-0000-7000-8000-0000000000e1\","
                    + "\"object\":{\"x\":1,\"y\":1,\"name\":\"Cove\"}}";
            assertThat(adas.op(this.canvas, "o1", "objects.create", pin).path("t").asString()).isEqualTo("ack");
            adas.op(this.canvas, "u1", "grid.set", undo("a", 3, 7));

            assertThat(this.painted(adas)).as("the stroke that stands is taken back").isEqualTo(3);
        }
    }

    /**
     * Returns what the cell holds, by painting it once more.
     *
     * @param socket the connection
     * @return the value found there
     * @throws Exception if no answer arrives in time
     */
    private int painted(@NotNull final LiveSocket socket) throws Exception {
        return socket.op(this.canvas, UUID.randomUUID().toString(), "grid.set", set(0)).path("data").path("was")
                .path(2).asInt();
    }

    /**
     * Returns a named stroke of one cell.
     *
     * @param name  the stroke's name
     * @param value the value painted
     * @return the payload
     */
    @NotNull
    private static String stroke(@NotNull final String name, final int value) {
        return set(value).replace("{", "{\"stroke\":\"" + name + "\",");
    }

    /**
     * Returns the undo of a stroke of one cell.
     *
     * @param name  the stroke's name
     * @param value the value put back
     * @param over  the value the stroke painted
     * @return the payload
     */
    @NotNull
    private static String undo(@NotNull final String name, final int value, final int over) {
        return stroke("undo-" + name, value).replace("]}", "],\"expect\":[" + over + "],\"undoes\":\"" + name
                + "\"}");
    }

    /**
     * Sends an operation in a run and waits for its answer.
     *
     * @param socket the connection
     * @param id     the operation's id
     * @param run    the run
     * @param data   the payload
     * @return the answer
     * @throws Exception if none arrives in time
     */
    @NotNull
    private JsonNode inRun(@NotNull final LiveSocket socket,
                           @NotNull final String id,
                           final int run,
                           @NotNull final String data) throws Exception {
        socket.send("{\"t\":\"op\",\"run\":" + run + ",\"doc\":\"" + this.canvas + "\",\"id\":\"" + id
                + "\",\"kind\":\"grid.set\",\"data\":" + data + "}");
        return socket.await(message -> message.path("id").asString().equals(id)
                && (message.path("t").asString().equals("ack") || message.path("t").asString().equals("nack")));
    }

    /**
     * Returns a stroke of one cell.
     *
     * @param value the value painted
     * @return the payload
     */
    @NotNull
    private static String set(final int value) {
        return "{\"part\":\"tiles\",\"layer\":\"ground\",\"cells\":[4,5," + value + "]}";
    }

    /**
     * Puts the faults between the server and its database.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @TestConfiguration(proxyBeanMethods = false)
    static class Faults {

        /**
         * Wraps the data source.
         *
         * @return the processor that does so
         */
        @Bean
        @NotNull
        static BeanPostProcessor faultyDataSource() {
            return new Wrapping();
        }
    }

    /**
     * Wraps the data source in a {@link FaultySource}.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Wrapping implements BeanPostProcessor {

        /**
         * Wraps a data source and leaves every other bean as it is.
         *
         * @param bean the bean
         * @param name its name
         * @return the bean to use
         */
        @NotNull
        @Override
        public Object postProcessAfterInitialization(@NotNull final Object bean, @NotNull final String name) {
            return bean instanceof final DataSource source ? new FaultySource(source) : bean;
        }
    }

    /**
     * A data source whose commits and connections fail when the test asks for it.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FaultySource extends DelegatingDataSource {

        /**
         * Creates the source.
         *
         * @param source the real one
         */
        private FaultySource(@NotNull final DataSource source) {
            super(source);
        }

        /**
         * Opens a connection whose commit is reported as failed once, after it went through.
         *
         * @return the connection
         * @throws SQLException if the database is away
         */
        @NotNull
        @Override
        public Connection getConnection() throws SQLException {
            if (REFUSED.getAndUpdate(left -> Math.max(0, left - 1)) > 0) {
                throw new SQLException("The database is away", "08001");
            }
            final Connection real = super.getConnection();
            final AtomicBoolean remembers = new AtomicBoolean();
            return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(),
                    new Class<?>[] {Connection.class}, (proxy, method, arguments) -> {
                        if (method.getName().equals("prepareStatement")
                                && String.valueOf(arguments[0]).startsWith("insert into live_operation")) {
                            remembers.set(true);
                        }
                        final Object result;
                        try {
                            result = method.invoke(real, arguments);
                        } catch (final InvocationTargetException failure) {
                            throw failure.getCause();
                        }
                        if (method.getName().equals("commit") && remembers.getAndSet(false)
                                && LOSE_COMMIT.compareAndSet(true, false)) {
                            REFUSED.set(OUTAGE.get());
                            throw new SQLException("The connection broke during the commit", "08007");
                        }
                        return result;
                    });
        }
    }
}
