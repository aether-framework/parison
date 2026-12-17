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

package de.splatgames.parison.server.identity.agent.service;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.document.web.v1.ChaosRun;
import de.splatgames.parison.server.content.history.web.v1.SettableClock;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.identity.agent.dto.AgentViews;
import de.splatgames.parison.server.identity.agent.grant.AgentMode;
import de.splatgames.parison.server.identity.agent.service.connection.ConnectionService;
import de.splatgames.parison.server.identity.agent.service.key.KeySecrets;
import de.splatgames.parison.server.identity.agent.service.key.KeyService;
import de.splatgames.parison.server.identity.agent.service.switches.AgentSwitches;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;

/**
 * A seeded model-based test of the life of agent connections and their keys.
 *
 * <p>Two people connect agents, issue and revoke keys, rename and revoke agents (each other's too), an administrator
 * revokes and switches agents and keys off and on, keys are used, time passes in hours and weeks, and unused
 * connections are noticed and expired. A reference model predicts every answer: which call succeeds and with which
 * refusal, which key authenticates, which connection is revoked, noticed or used when. After every step the stored
 * state is compared with the model. The invariants: a revoked connection or key never works again, a key works only
 * while it, its connection, agents and keys are live, nobody acts on someone else's connection, and a connection
 * expires only after its person was told at least two weeks before.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"parison.agents.expiry-cron=-", "parison.test.scenario=agent-lifecycle"})
@ActiveProfiles("test")
@Import(ConnectionRig.Beans.class)
final class ConnectionLifecycleChaosTest {

    /**
     * How long a connection may stay unused, the server's default.
     */
    @NotNull
    private static final Duration UNUSED = Duration.ofDays(90);

    /**
     * How long before the end its person is told.
     */
    @NotNull
    private static final Duration NOTICE = Duration.ofDays(14);

    /**
     * How many operations a run makes.
     */
    private static final int STEPS = 120;

    /**
     * The port of the server.
     */
    @LocalServerPort
    private int port;

    /**
     * The connections under test.
     */
    @Autowired
    private ConnectionService connections;

    /**
     * The keys under test.
     */
    @Autowired
    private KeyService keys;

    /**
     * The switches under test.
     */
    @Autowired
    private AgentSwitches switches;

    /**
     * The clock of the server.
     */
    @Autowired
    private SettableClock clock;

    /**
     * Finds accounts.
     */
    @Autowired
    private UserRepository users;

    /**
     * Reads rows directly.
     */
    @Autowired
    private JdbcClient jdbc;

    /**
     * Returns the seeds of the lifecycle.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream lifecycleSeeds() {
        return ChaosRun.seeds(2, 1, 2, 3, 5, 8, 13, 21, 34);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("lifecycleSeeds")
    void lifecycle(final long seed) {
        final ChaosRun run = new ChaosRun("the life of agent connections and keys", seed);
        final ConnectionRig rig = new ConnectionRig(this.port, this.users, this.jdbc);
        rig.switches(true, true);
        final List<Actor> people = List.of(rig.person("ai").actor(), rig.person("bo").actor());
        final Actor admin = rig.adminActor();
        final Model model = new Model();
        for (int step = 0; step < STEPS; step++) {
            final int choice = run.below(100);
            if (choice < 12 || model.connections.isEmpty()) {
                this.connect(run, model, run.below(2), people);
            } else if (choice < 26) {
                this.issue(run, model, run.pick(people), people);
            } else if (choice < 33) {
                this.revokeKey(run, model, run.chance(0.2) ? admin : run.pick(people), people);
            } else if (choice < 40) {
                this.revoke(run, model, run.chance(0.2) ? admin : run.pick(people), people);
            } else if (choice < 46) {
                this.rename(run, model, run.pick(people), people);
            } else if (choice < 58) {
                this.advance(run);
            } else if (choice < 63) {
                this.toggle(run, model, admin);
            } else if (choice < 90) {
                this.authenticate(run, model);
            } else {
                this.expire(run, model);
            }
            this.verify(run, model);
        }
    }

    /**
     * Connects an agent.
     *
     * @param run    the run
     * @param model  the model
     * @param owner  the index of the person
     * @param people the people
     */
    private void connect(@NotNull final ChaosRun run,
                         @NotNull final Model model,
                         final int owner,
                         @NotNull final List<Actor> people) {
        final Actor person = people.get(owner);
        final Outcome<AgentConnection> outcome = attempt(() -> this.connections.connect(new ConnectionRequest(
                person.person().id(), "client-chaos", "Claude", "claude.ai", "agent " + run.next(), false,
                AgentMode.ACCEPT_ALL, ConnectionRig.grant())));
        run.step("connect for person " + owner + " -> " + outcome);
        if (model.agentsOn) {
            run.require(outcome.value() != null, () -> "connecting failed with " + outcome.status());
            final AgentConnection connection = Objects.requireNonNull(outcome.value());
            model.connections.add(new ModelConnection(connection.id(), owner, connection.name(),
                    this.clock.instant()));
        } else {
            run.require(outcome.status() == HttpStatus.FORBIDDEN, () -> "connecting with agents off gave "
                    + outcome);
        }
    }

    /**
     * Issues a key.
     *
     * @param run    the run
     * @param model  the model
     * @param by     who issues it
     * @param people the people
     */
    private void issue(@NotNull final ChaosRun run,
                       @NotNull final Model model,
                       @NotNull final Actor by,
                       @NotNull final List<Actor> people) {
        final ModelConnection connection = run.pick(model.connections);
        final Duration lifetime = Duration.ofDays(1 + run.below(60));
        final Outcome<IssuedKey> outcome = attempt(() -> this.keys.issue(by, connection.id, lifetime));
        run.step(name(by, people) + " issues a key of " + lifetime.toDays() + " days for " + connection.name
                + " -> " + outcome);
        final HttpStatus expected;
        if (!model.agentsOn || !model.keysOn) {
            expected = HttpStatus.FORBIDDEN;
        } else if (people.indexOf(by) != connection.owner) {
            expected = HttpStatus.NOT_FOUND;
        } else if (connection.revoked) {
            expected = HttpStatus.CONFLICT;
        } else {
            expected = null;
        }
        run.require(Objects.equals(outcome.status(), expected), () -> "expected " + expected + ", got " + outcome);
        if (outcome.value() != null) {
            model.keys.add(new ModelKey(outcome.value().keyId(), outcome.value().secret(), connection,
                    this.clock.instant().plus(lifetime)));
        }
    }

    /**
     * Revokes a key.
     *
     * @param run    the run
     * @param model  the model
     * @param by     who revokes it
     * @param people the people
     */
    private void revokeKey(@NotNull final ChaosRun run,
                           @NotNull final Model model,
                           @NotNull final Actor by,
                           @NotNull final List<Actor> people) {
        if (model.keys.isEmpty()) {
            return;
        }
        final ModelKey key = run.pick(model.keys);
        final Outcome<Boolean> outcome = attempt(() -> {
            this.keys.revoke(by, key.id);
            return true;
        });
        run.step(name(by, people) + " revokes key " + key.secret.substring(0, 12) + " -> " + outcome);
        final boolean allowed = by.person().administrator() || people.indexOf(by) == key.connection.owner;
        run.require(allowed == (outcome.value() != null), () -> "revoking a key gave " + outcome);
        if (allowed) {
            run.require(outcome.status() == null, () -> "revoking a key gave " + outcome);
            key.revoked = true;
        } else {
            run.require(outcome.status() == HttpStatus.NOT_FOUND, () -> "a foreign key gave " + outcome);
        }
    }

    /**
     * Revokes a connection.
     *
     * @param run    the run
     * @param model  the model
     * @param by     who revokes it
     * @param people the people
     */
    private void revoke(@NotNull final ChaosRun run,
                        @NotNull final Model model,
                        @NotNull final Actor by,
                        @NotNull final List<Actor> people) {
        final ModelConnection connection = run.pick(model.connections);
        final Outcome<RevokeResult> outcome = attempt(() -> this.connections.revoke(by, connection.id, false,
                false));
        run.step(name(by, people) + " revokes " + connection.name + " -> " + outcome);
        final boolean allowed = by.person().administrator() || people.indexOf(by) == connection.owner;
        if (allowed) {
            run.require(outcome.value() != null && outcome.value().connection().isRevoked(),
                    () -> "revoking gave " + outcome);
            model.revoke(connection);
        } else {
            run.require(outcome.status() == HttpStatus.NOT_FOUND, () -> "a foreign revoke gave " + outcome);
        }
    }

    /**
     * Renames a connection.
     *
     * @param run    the run
     * @param model  the model
     * @param by     who renames it
     * @param people the people
     */
    private void rename(@NotNull final ChaosRun run,
                        @NotNull final Model model,
                        @NotNull final Actor by,
                        @NotNull final List<Actor> people) {
        final ModelConnection connection = run.pick(model.connections);
        final String name = "renamed " + run.next();
        final Outcome<AgentConnection> outcome = attempt(() -> this.connections.change(by, connection.id,
                new ConnectionChange(name, null, null, null)));
        run.step(name(by, people) + " renames " + connection.name + " -> " + outcome);
        final HttpStatus expected = people.indexOf(by) != connection.owner ? HttpStatus.NOT_FOUND
                : connection.revoked ? HttpStatus.CONFLICT : null;
        run.require(Objects.equals(outcome.status(), expected), () -> "expected " + expected + ", got " + outcome);
        if (expected == null) {
            connection.name = name;
        }
    }

    /**
     * Lets time pass.
     *
     * @param run the run
     */
    private void advance(@NotNull final ChaosRun run) {
        final Duration amount = run.chance(0.3) ? Duration.ofDays(1 + run.below(40))
                : Duration.ofMinutes(1 + run.below(72 * 60));
        this.clock.advance(amount);
        run.step("time passes by " + amount);
    }

    /**
     * Switches agents or keys for the installation.
     *
     * @param run   the run
     * @param model the model
     * @param admin the administrator
     */
    private void toggle(@NotNull final ChaosRun run, @NotNull final Model model, @NotNull final Actor admin) {
        if (run.chance(0.5)) {
            model.agentsOn = !model.agentsOn;
            this.switches.installation(admin, new AgentViews.SwitchChange(model.agentsOn, null));
            run.step("agents " + (model.agentsOn ? "on" : "off"));
        } else {
            model.keysOn = !model.keysOn;
            this.switches.installation(admin, new AgentViews.SwitchChange(null, model.keysOn));
            run.step("keys " + (model.keysOn ? "on" : "off"));
        }
    }

    /**
     * Uses a key, or a secret nobody issued.
     *
     * @param run   the run
     * @param model the model
     */
    private void authenticate(@NotNull final ChaosRun run, @NotNull final Model model) {
        final Instant now = this.clock.instant();
        if (model.keys.isEmpty() || run.chance(0.1)) {
            final String forged = run.chance(0.5) ? KeySecrets.create() : "mcp_at_" + run.next();
            final Optional<AgentConnection> found = this.keys.authenticate(forged);
            run.step("a forged secret -> " + found.map(AgentConnection::id));
            run.require(found.isEmpty(), () -> "a forged secret authenticated");
            return;
        }
        final ModelKey key = run.pick(model.keys);
        final boolean live = model.agentsOn && model.keysOn && !key.revoked && key.expires.isAfter(now)
                && !key.connection.revoked;
        final Optional<AgentConnection> found = this.keys.authenticate(key.secret);
        run.step("key " + key.secret.substring(0, 12) + " of " + key.connection.name + " -> "
                + found.map(AgentConnection::id));
        run.require(found.isPresent() == live, () -> "the key should " + (live ? "" : "not ") + "authenticate");
        run.require(found.isEmpty() || found.get().id().equals(key.connection.id),
                () -> "the key authenticated as another connection");
        if (live && (key.connection.lastUsed == null || key.connection.lastUsed.isBefore(now.minusSeconds(60)))) {
            key.connection.lastUsed = now;
            key.connection.noticed = null;
        }
    }

    /**
     * Notices and expires unused connections now.
     *
     * @param run   the run
     * @param model the model
     */
    private void expire(@NotNull final ChaosRun run, @NotNull final Model model) {
        final Instant now = this.clock.instant();
        this.connections.expireUnused(now);
        run.step("expiry runs at " + now);
        for (final ModelConnection connection : model.connections) {
            final Instant unusedSince = connection.lastUsed == null ? connection.created : connection.lastUsed;
            if (!connection.revoked && connection.noticed == null
                    && !unusedSince.isAfter(now.minus(UNUSED).plus(NOTICE))) {
                connection.noticed = now;
            }
        }
        for (final ModelConnection connection : model.connections) {
            final Instant unusedSince = connection.lastUsed == null ? connection.created : connection.lastUsed;
            if (!connection.revoked && connection.noticed != null && !connection.noticed.isAfter(now.minus(NOTICE))
                    && !unusedSince.isAfter(now.minus(UNUSED))) {
                model.revoke(connection);
            }
        }
    }

    /**
     * Compares the stored state with the model.
     *
     * @param run   the run
     * @param model the model
     */
    private void verify(@NotNull final ChaosRun run, @NotNull final Model model) {
        for (final ModelConnection expected : model.connections) {
            final AgentConnection stored = this.connections.find(expected.id).orElseThrow();
            run.require(stored.isRevoked() == expected.revoked, () -> expected.name + " should "
                    + (expected.revoked ? "" : "not ") + "be revoked");
            run.require(stored.name().equals(expected.name), () -> expected.name + " is stored as " + stored.name());
            run.require(Objects.equals(stored.lastUsed(), expected.lastUsed), () -> expected.name + " was last used "
                    + stored.lastUsed() + ", the model says " + expected.lastUsed);
            final boolean noticed = this.jdbc.sql("select expiry_noticed_at from agent_connection where id = :id")
                    .param("id", expected.id).query((row, number) -> row.getObject(1) != null).single();
            run.require(noticed == (expected.noticed != null), () -> expected.name + " should "
                    + (expected.noticed == null ? "not " : "") + "carry a notice");
            for (final AgentKey key : this.keys.of(expected.id)) {
                final ModelKey modelKey = model.keys.stream().filter(candidate -> candidate.id.equals(key.id()))
                        .findFirst().orElseThrow();
                run.require((key.revoked() != null) == modelKey.revoked, () -> "a key of " + expected.name
                        + " should " + (modelKey.revoked ? "" : "not ") + "be revoked");
            }
        }
    }

    /**
     * Names an actor for the log.
     *
     * @param by     the actor
     * @param people the people
     * @return the name
     */
    @NotNull
    private static String name(@NotNull final Actor by, @NotNull final List<Actor> people) {
        return people.contains(by) ? "person " + people.indexOf(by) : "the administrator";
    }

    /**
     * Runs a call and catches its refusal.
     *
     * @param call the call
     * @param <T>  what it returns
     * @return its value or the status it was refused with
     */
    @NotNull
    private static <T> Outcome<T> attempt(@NotNull final Supplier<T> call) {
        try {
            return new Outcome<>(call.get(), null);
        } catch (final ApiException problem) {
            return new Outcome<>(null, problem.status());
        }
    }

    /**
     * What a call gave.
     *
     * @param value  its value, or {@code null} if it was refused
     * @param status the status it was refused with, or {@code null}
     * @param <T>    the value's type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Outcome<T>(@Nullable T value, @Nullable HttpStatus status) {

        /**
         * Describes the outcome for the log.
         *
         * @return the description
         */
        @NotNull
        @Override
        public String toString() {
            return this.status == null ? "ok" : this.status.toString();
        }
    }

    /**
     * The reference model of a run.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Model {

        /**
         * The connections, in the order they were made.
         */
        @NotNull
        private final List<ModelConnection> connections = new ArrayList<>();

        /**
         * The keys, in the order they were issued.
         */
        @NotNull
        private final List<ModelKey> keys = new ArrayList<>();

        /**
         * Whether agents are on.
         */
        private boolean agentsOn = true;

        /**
         * Whether keys are allowed.
         */
        private boolean keysOn = true;

        /**
         * Creates an empty model.
         */
        Model() {
        }

        /**
         * Revokes a connection and its keys.
         *
         * @param connection the connection
         */
        void revoke(@NotNull final ModelConnection connection) {
            connection.revoked = true;
            this.keys.stream().filter(key -> key.connection == connection).forEach(key -> key.revoked = true);
        }
    }

    /**
     * A connection in the model.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ModelConnection {

        /**
         * Its id.
         */
        @NotNull
        private final UUID id;

        /**
         * The index of its person.
         */
        private final int owner;

        /**
         * When it was made.
         */
        @NotNull
        private final Instant created;

        /**
         * Its name.
         */
        @NotNull
        private String name;

        /**
         * Whether it is revoked.
         */
        private boolean revoked;

        /**
         * When it was last used, or {@code null}.
         */
        @Nullable
        private Instant lastUsed;

        /**
         * When its person was told it expires, or {@code null}.
         */
        @Nullable
        private Instant noticed;

        /**
         * Creates a connection.
         *
         * @param id      its id
         * @param owner   the index of its person
         * @param name    its name
         * @param created when it was made
         */
        ModelConnection(@NotNull final UUID id,
                        final int owner,
                        @NotNull final String name,
                        @NotNull final Instant created) {
            this.id = id;
            this.owner = owner;
            this.name = name;
            this.created = created;
        }
    }

    /**
     * A key in the model.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ModelKey {

        /**
         * Its id.
         */
        @NotNull
        private final UUID id;

        /**
         * Its secret.
         */
        @NotNull
        private final String secret;

        /**
         * Its connection.
         */
        @NotNull
        private final ModelConnection connection;

        /**
         * When it expires.
         */
        @NotNull
        private final Instant expires;

        /**
         * Whether it is revoked.
         */
        private boolean revoked;

        /**
         * Creates a key.
         *
         * @param id         its id
         * @param secret     its secret
         * @param connection its connection
         * @param expires    when it expires
         */
        ModelKey(@NotNull final UUID id,
                 @NotNull final String secret,
                 @NotNull final ModelConnection connection,
                 @NotNull final Instant expires) {
            this.id = id;
            this.secret = secret;
            this.connection = connection;
            this.expires = expires;
        }
    }
}
