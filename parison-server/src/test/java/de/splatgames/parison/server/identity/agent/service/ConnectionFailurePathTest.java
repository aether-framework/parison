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
import de.splatgames.parison.server.common.actor.AgentRef;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.history.revert.AgentRevert;
import de.splatgames.parison.server.content.history.web.v1.SettableClock;
import de.splatgames.parison.server.content.suggestion.service.Suggestions;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.identity.agent.authorization.ConnectionLiveness;
import de.splatgames.parison.server.identity.agent.authorization.token.TokenHashes;
import de.splatgames.parison.server.identity.agent.dto.AgentViews;
import de.splatgames.parison.server.identity.agent.grant.AgentMode;
import de.splatgames.parison.server.identity.agent.service.connection.ConnectionService;
import de.splatgames.parison.server.identity.agent.service.connection.Revocation;
import de.splatgames.parison.server.identity.agent.service.key.KeySecrets;
import de.splatgames.parison.server.identity.agent.service.key.KeyService;
import de.splatgames.parison.server.identity.agent.service.switches.AgentSwitches;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import tools.jackson.databind.JsonNode;

/**
 * Tests the failure paths of agent connections and their keys: an expired, revoked or foreign key, a revoked
 * connection, keys or agents switched off by an administrator, an agent trying to manage agents, grants beyond the
 * person, the expiry of unused connections with its notice, the administrators' overview, and what the live channel
 * and the security log are told.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "parison.agents.expiry-cron=-")
@ActiveProfiles("test")
@Import(ConnectionRig.Beans.class)
final class ConnectionFailurePathTest {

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
     * The check the agents' endpoint runs on a key.
     */
    @Autowired
    private ConnectionLiveness liveness;

    /**
     * The clock of the server.
     */
    @Autowired
    private SettableClock clock;

    /**
     * Records the agents the live channel is told are gone.
     */
    @Autowired
    private ConnectionRig.RecordingPresence presence;

    /**
     * Records the projects whose rights changed, after the commit.
     */
    @Autowired
    private ConnectionRig.RecordingAccess access;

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
     * Tells which follow-up services the server has.
     */
    @Autowired
    private ApplicationContext context;

    /**
     * People and projects.
     */
    private ConnectionRig rig;

    /**
     * Switches agents and keys on and forgets earlier signals.
     */
    @BeforeEach
    void agentsOn() {
        this.rig = new ConnectionRig(this.port, this.users, this.jdbc);
        this.rig.switches(true, true);
        this.presence.take();
        this.access.take();
    }

    @Test
    @DisplayName("a key works until it expires and never after")
    void expiredKey() {
        final ConnectionRig.Person aiko = this.rig.person("aiko");
        final AgentConnection connection = this.connect(aiko, "Claude");
        final IssuedKey key = this.keys.issue(aiko.actor(), connection.id(), Duration.ofDays(1));

        assertThat(key.secret()).startsWith("mcp_key_");
        assertThat(this.keys.authenticate(key.secret())).map(AgentConnection::id).hasValue(connection.id());
        assertThat(this.liveness.checkKey(key.secret())).isPresent();

        this.clock.advance(Duration.ofDays(1));

        assertThat(this.keys.authenticate(key.secret())).isEmpty();
        assertThat(this.liveness.checkKey(key.secret())).isEmpty();
    }

    @Test
    @DisplayName("a revoked key stops at once, and revoking it again changes nothing")
    void revokedKey() {
        final ConnectionRig.Person aiko = this.rig.person("aiko");
        final AgentConnection connection = this.connect(aiko, "Claude");
        final IssuedKey key = this.keys.issue(aiko.actor(), connection.id(), Duration.ofDays(30));
        final IssuedKey other = this.keys.issue(aiko.actor(), connection.id(), Duration.ofDays(30));

        this.keys.revoke(aiko.actor(), key.keyId());
        this.keys.revoke(aiko.actor(), key.keyId());

        assertThat(this.keys.authenticate(key.secret())).isEmpty();
        assertThat(this.keys.authenticate(other.secret())).isPresent();
        assertThat(this.events("AGENT_KEY_REVOKED", connection.id())).isEqualTo(1);
    }

    @Test
    @DisplayName("a revoked connection stops every key, leaves presence after the commit, and is logged once")
    void revokedConnection() {
        final ConnectionRig.Person aiko = this.rig.person("aiko");
        final AgentConnection connection = this.connect(aiko, "Claude");
        final IssuedKey key = this.keys.issue(aiko.actor(), connection.id(), Duration.ofDays(30));
        this.presence.take();

        final RevokeResult revoked = this.connections.revoke(aiko.actor(), connection.id(), false, false);
        final RevokeResult again = this.connections.revoke(aiko.actor(), connection.id(), false, false);

        assertThat(revoked.connection().isRevoked()).isTrue();
        assertThat(again.connection().revoked()).isEqualTo(revoked.connection().revoked());
        assertThat(this.keys.authenticate(key.secret())).isEmpty();
        assertThat(this.keys.of(connection.id())).allSatisfy(found -> assertThat(found.revoked()).isNotNull());
        assertThat(this.presence.take()).containsExactly(connection.id());
        assertThat(this.events("AGENT_REVOKED", connection.id())).isEqualTo(1);
        assertThatThrownBy(() -> this.connections.change(aiko.actor(), connection.id(),
                new ConnectionChange("Other", null, null, null)))
                .isInstanceOfSatisfying(ApiException.class, problem ->
                        assertThat(problem.status()).isEqualTo(HttpStatus.CONFLICT));
        assertThatThrownBy(() -> this.keys.issue(aiko.actor(), connection.id(), Duration.ofDays(3)))
                .isInstanceOfSatisfying(ApiException.class, problem ->
                        assertThat(problem.status()).isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    @DisplayName("keys switched off by an administrator stop every key and cannot be issued; agents off stop all")
    void switchedOff() {
        final ConnectionRig.Person aiko = this.rig.person("aiko");
        final AgentConnection connection = this.connect(aiko, "Claude");
        final IssuedKey key = this.keys.issue(aiko.actor(), connection.id(), Duration.ofDays(30));
        this.presence.take();

        this.switches.installation(this.rig.adminActor(), new AgentViews.SwitchChange(null, false));

        assertThat(this.keys.authenticate(key.secret())).isEmpty();
        assertThat(this.presence.take()).contains(connection.id());
        assertThat(this.status(() -> this.keys.issue(aiko.actor(), connection.id(), Duration.ofDays(3))))
                .isEqualTo(HttpStatus.FORBIDDEN);

        this.switches.installation(this.rig.adminActor(), new AgentViews.SwitchChange(false, true));

        assertThat(this.keys.authenticate(key.secret())).isEmpty();
        assertThat(this.liveness.check(connection.id().toString(), aiko.entity().username())).isEmpty();
        assertThat(this.status(() -> this.connect(aiko, "Second"))).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(this.presence.take()).contains(connection.id());
        assertThat(this.status(() -> this.switches.installation(aiko.actor(), new AgentViews.SwitchChange(true,
                null)))).isEqualTo(HttpStatus.FORBIDDEN);

        this.switches.installation(this.rig.adminActor(), new AgentViews.SwitchChange(true, null));

        assertThat(this.keys.authenticate(key.secret())).isPresent();
    }

    @Test
    @DisplayName("someone else's connection or key is missing to a person, never usable")
    void foreignKey() {
        final ConnectionRig.Person aiko = this.rig.person("aiko");
        final ConnectionRig.Person bob = this.rig.person("bob");
        final AgentConnection connection = this.connect(aiko, "Claude");
        final IssuedKey key = this.keys.issue(aiko.actor(), connection.id(), Duration.ofDays(30));

        assertThat(this.status(() -> this.keys.issue(bob.actor(), connection.id(), Duration.ofDays(3))))
                .isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(this.status(() -> this.keys.revoke(bob.actor(), key.keyId()))).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(this.status(() -> this.keys.of(bob.actor(), connection.id()))).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(this.status(() -> this.connections.change(bob.actor(), connection.id(),
                new ConnectionChange("Mine", null, null, null)))).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(this.status(() -> this.connections.revoke(bob.actor(), connection.id(), false, false)))
                .isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(this.status(() -> this.connections.agent(bob.actor(), connection.id())))
                .isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(this.keys.authenticate(key.secret())).isPresent();

        final HttpTestClient.Answer answer = bob.browser().send("GET", "/api/v1/agents/" + connection.id() + "/keys",
                null);
        assertThat(answer.status()).isEqualTo(404);

        this.keys.revoke(this.rig.adminActor(), key.keyId());

        assertThat(this.keys.authenticate(key.secret())).isEmpty();
    }

    @Test
    @DisplayName("an agent never manages agents or keys, not even its own")
    void agentRefused() {
        final ConnectionRig.Person aiko = this.rig.person("aiko");
        final AgentConnection connection = this.connect(aiko, "Claude");
        final Actor agent = new Actor(aiko.entity(), new AgentRef(connection.id(), connection.name(), false,
                connection.clientId(), null));

        assertThat(this.status(() -> this.keys.issue(agent, connection.id(), Duration.ofDays(3))))
                .isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(this.status(() -> this.connections.change(agent, connection.id(),
                new ConnectionChange(null, null, null, ConnectionRig.grant())))).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(this.status(() -> this.connections.revoke(agent, connection.id(), false, false)))
                .isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(this.status(() -> this.switches.project(agent, UUID.randomUUID(), false)))
                .isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(this.connections.find(connection.id()).orElseThrow().isRevoked()).isFalse();
    }

    @Test
    @DisplayName("only a hash of a key's secret is stored, and secrets of the wrong form are never looked up")
    void hashedSecrets() {
        final ConnectionRig.Person aiko = this.rig.person("aiko");
        final AgentConnection connection = this.connect(aiko, "Claude");
        final IssuedKey key = this.keys.issue(aiko.actor(), connection.id(), Duration.ofDays(30));

        final Map<String, Object> row = this.jdbc.sql("select secret_hash, hint from agent_key where id = :id")
                .param("id", key.keyId()).query().singleRow();
        assertThat(row.get("secret_hash")).isEqualTo(TokenHashes.hash(key.secret()))
                .isNotEqualTo(key.secret());
        assertThat((String) row.get("secret_hash")).startsWith("sha256:");
        assertThat(key.secret()).startsWith((String) row.get("hint"));
        assertThat(this.jdbc.sql("select count(*) from security_event where details like :secret")
                .param("secret", "%" + key.secret().substring(8) + "%").query(Long.class).single()).isZero();
        assertThat(key.toString()).doesNotContain(key.secret());

        assertThat(this.keys.authenticate("mcp_key_")).isEmpty();
        assertThat(this.keys.authenticate(key.secret().replace("mcp_key_", "mcp_at_"))).isEmpty();
        assertThat(this.keys.authenticate(TokenHashes.hash(key.secret()))).isEmpty();
        assertThat(this.keys.authenticate(key.secret() + "x")).isEmpty();
        assertThat(this.keys.authenticate(KeySecrets.create())).isEmpty();
        assertThat(this.status(() -> this.keys.issue(aiko.actor(), connection.id(), Duration.ofHours(1))))
                .isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
        assertThat(this.status(() -> this.keys.issue(aiko.actor(), connection.id(), Duration.ofDays(366))))
                .isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
    }

    @Test
    @DisplayName("a client connecting and listing at its start is no work: calls and the last work count only tool "
            + "calls, resource reads and prompts")
    void housekeepingIsNoWork() {
        final ConnectionRig.Person aiko = this.rig.person("aiko");
        final AgentConnection connection = this.connect(aiko, "Kenji's Claude", this.rig.project(aiko));
        final Instant start = Instant.parse("2026-12-09T08:00:00Z");
        for (final String method : List.of("tools/list", "prompts/list", "resources/list",
                "resources/templates/list", "completion/complete")) {
            this.call(connection, aiko, method, start);
        }
        this.call(connection, aiko, "tools/list", start.plusSeconds(600));

        final AgentViews.Agent idle = this.connections.agents(aiko.actor()).getFirst();
        assertThat(idle.calls()).isZero();
        assertThat(idle.lastUsed()).as("listing at the client's start is not the agent's last work").isNull();

        this.call(connection, aiko, "tools/call", start.plusSeconds(60));
        this.call(connection, aiko, "resources/read", start.plusSeconds(120));
        this.call(connection, aiko, "prompts/get", start.plusSeconds(180));
        this.call(connection, aiko, "tools/list", start.plusSeconds(900));

        final AgentViews.Agent working = this.connections.agents(aiko.actor()).getFirst();
        assertThat(working.calls()).isEqualTo(3);
        assertThat(working.lastUsed()).isEqualTo(start.plusSeconds(180));
        assertThat(this.connections.view(connection).lastUsed()).isEqualTo(start.plusSeconds(180));
    }

    @Test
    @DisplayName("a grant never names a project its person cannot reach, and names are checked")
    void grantBeyondPerson() {
        final ConnectionRig.Person aiko = this.rig.person("aiko");
        final ConnectionRig.Person bob = this.rig.person("bob");
        final UUID own = this.rig.project(aiko);
        final UUID foreign = this.rig.project(bob);

        assertThat(this.status(() -> this.connections.connect(ConnectionRig.request(aiko, "Claude",
                ConnectionRig.grant(own, foreign))))).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
        assertThat(this.status(() -> this.connections.connect(ConnectionRig.request(aiko, "  ",
                ConnectionRig.grant(own))))).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
        assertThat(this.status(() -> this.connections.connect(ConnectionRig.request(aiko, "x".repeat(129),
                ConnectionRig.grant(own))))).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);

        final AgentConnection connection = this.connections.connect(ConnectionRig.request(aiko, "  Claude  ",
                ConnectionRig.grant(own)));
        assertThat(connection.name()).isEqualTo("Claude");
        assertThat(this.status(() -> this.connections.change(aiko.actor(), connection.id(),
                new ConnectionChange(null, null, null, ConnectionRig.grant(own, foreign)))))
                .isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
        assertThat(this.connections.find(connection.id()).orElseThrow().grant()).isEqualTo(ConnectionRig.grant(own));
    }

    @Test
    @DisplayName("a grant change makes no agent leave; a new name does, and both are logged")
    void changes() {
        final ConnectionRig.Person aiko = this.rig.person("aiko");
        final UUID project = this.rig.project(aiko);
        final AgentConnection connection = this.connect(aiko, "Claude");
        this.presence.take();
        assertThat(connection.toolsApproved()).as("its person approves the tools offered when connecting")
                .isEqualTo(connection.created());
        final Instant regranted = this.clock.advance(Duration.ofHours(1));

        final AgentConnection widened = this.connections.change(aiko.actor(), connection.id(),
                new ConnectionChange(null, null, null, ConnectionRig.grant(project)));

        assertThat(widened.grant()).isEqualTo(ConnectionRig.grant(project));
        assertThat(widened.toolsApproved()).as("a changed grant approves the tools offered now").isEqualTo(regranted);
        assertThat(this.presence.take()).isEmpty();
        this.clock.advance(Duration.ofHours(1));

        final AgentConnection renamed = this.connections.change(aiko.actor(), connection.id(),
                new ConnectionChange("Lektor", true, null, null));

        assertThat(renamed.toolsApproved()).as("a new name approves nothing").isEqualTo(regranted);
        assertThat(renamed.name()).isEqualTo("Lektor");
        assertThat(renamed.ownParticipant()).isTrue();
        assertThat(this.presence.take()).containsExactly(connection.id());
        assertThat(this.events("AGENT_CHANGED", connection.id())).isEqualTo(2);
    }

    @Test
    @DisplayName("an unused connection is noticed first and expires only after the notice; a use withdraws it")
    void expiry() {
        final ConnectionRig.Person aiko = this.rig.person("aiko");
        final AgentConnection quiet = this.connect(aiko, "Quiet");
        final AgentConnection busy = this.connect(aiko, "Busy");
        final IssuedKey key = this.keys.issue(aiko.actor(), quiet.id(), Duration.ofDays(365));
        final Instant start = this.clock.instant();
        this.presence.take();

        assertThat(this.connections.expireUnused(start.plus(Duration.ofDays(75)))).isZero();
        assertThat(this.noticed(quiet.id())).isFalse();

        assertThat(this.connections.expireUnused(start.plus(Duration.ofDays(80)))).isZero();
        assertThat(this.noticed(quiet.id())).isTrue();
        assertThat(this.noticed(busy.id())).isTrue();
        assertThat(this.connections.agents(aiko.actor())).filteredOn(view -> view.id().equals(quiet.id()))
                .singleElement().satisfies(view -> assertThat(view.expiryNoticed()).isTrue());

        this.connections.touch(busy.id(), start.plus(Duration.ofDays(85)));
        assertThat(this.noticed(busy.id())).isFalse();

        assertThat(this.connections.expireUnused(start.plus(Duration.ofDays(93)))).isZero();
        assertThat(this.connections.find(quiet.id()).orElseThrow().isRevoked()).isFalse();

        assertThat(this.connections.expireUnused(start.plus(Duration.ofDays(94)).plusSeconds(1))).isPositive();
        assertThat(this.connections.find(quiet.id()).orElseThrow().isRevoked()).isTrue();
        assertThat(this.connections.find(busy.id()).orElseThrow().isRevoked()).isFalse();
        assertThat(this.keys.authenticate(key.secret())).isEmpty();
        assertThat(this.presence.take()).contains(quiet.id()).doesNotContain(busy.id());
        assertThat(this.jdbc.sql("select count(*) from security_event where kind = 'AGENT_REVOKED' and via = "
                + "'SERVER' and details like :connection").param("connection", "%" + quiet.id() + "%")
                .query(Long.class).single()).isEqualTo(1);
    }

    @Test
    @DisplayName("revoking with follow-ups is the person's alone, and a follow-up the server lacks is reported")
    void followUps() {
        final ConnectionRig.Person aiko = this.rig.person("aiko");
        final AgentConnection byAdmin = this.connect(aiko, "Claude");
        final AgentConnection byPerson = this.connect(aiko, "Lektor");

        assertThat(this.status(() -> this.connections.revoke(this.rig.adminActor(), byAdmin.id(), true, false)))
                .isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
        assertThat(this.connections.find(byAdmin.id()).orElseThrow().isRevoked()).isFalse();
        assertThat(this.connections.revoke(this.rig.adminActor(), byAdmin.id(), false, false).connection()
                .isRevoked()).isTrue();

        final Revocation revocation = this.connections.revokeWithReport(aiko.actor(), byPerson.id(), true, true);

        assertThat(revocation.result().connection().isRevoked()).isTrue();
        final Set<Revocation.FollowUp> missing = EnumSet.noneOf(Revocation.FollowUp.class);
        if (this.context.getBeanProvider(AgentRevert.class).getIfAvailable() == null) {
            missing.add(Revocation.FollowUp.UNDO);
        }
        if (this.context.getBeanProvider(Suggestions.class).getIfAvailable() == null) {
            missing.add(Revocation.FollowUp.REJECT_SUGGESTIONS);
        }
        assertThat(revocation.notRun()).isEqualTo(missing);
        assertThat(revocation.result().undone()).isZero();
    }

    @Test
    @DisplayName("only administrators page through every connection, with its use")
    void overview() {
        final ConnectionRig.Person aiko = this.rig.person("aiko");
        this.clock.advance(Duration.ofSeconds(1));
        final AgentConnection first = this.connect(aiko, "First");
        this.clock.advance(Duration.ofSeconds(1));
        final AgentConnection second = this.connect(aiko, "Second");
        this.jdbc.sql("insert into agent_call (id, connection_id, person_id, client_id, method, outcome, stored, "
                + "suggested, refused, took_ms, called_at) values (:id, :connection, :person, 'client-test', "
                + "'tools/call', 'OK', 7, 0, 0, 3, CURRENT_TIMESTAMP)").param("id", UUID.randomUUID())
                .param("connection", second.id()).param("person", aiko.entity().id()).update();

        assertThat(this.status(() -> this.connections.overview(aiko.actor(), null, 10)))
                .isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(this.status(() -> this.connections.overview(this.rig.adminActor(), "nonsense", 10)))
                .isEqualTo(HttpStatus.BAD_REQUEST);

        final AgentViews.OverviewPage page = this.connections.overview(this.rig.adminActor(), null, 1);
        assertThat(page.agents()).singleElement().satisfies(view -> {
            assertThat(view.id()).isEqualTo(second.id());
            assertThat(view.calls()).isEqualTo(1);
            assertThat(view.changes()).isEqualTo(7);
            assertThat(view.person()).isNotNull();
            assertThat(view.person().username()).isEqualTo(aiko.entity().username());
        });
        assertThat(page.next()).isNotNull();
        final AgentViews.OverviewPage next = this.connections.overview(this.rig.adminActor(), page.next(), 1);
        assertThat(next.agents()).singleElement().satisfies(view -> assertThat(view.id()).isEqualTo(first.id()));

        final JsonNode listed = this.rig.admin().send("GET", "/api/v1/server/agents?limit=200", null).tree();
        assertThat(listed.get("agents").valueStream().map(node -> node.get("id").stringValue()))
                .contains(first.id().toString(), second.id().toString());
        assertThat(aiko.browser().send("GET", "/api/v1/server/agents", null).status()).isEqualTo(403);
    }

    @Test
    @DisplayName("over HTTP a person lists, renames and revokes an own agent and issues a key shown once")
    void http() {
        final ConnectionRig.Person aiko = this.rig.person("aiko");
        final AgentConnection connection = this.connect(aiko, "Claude");
        final String path = "/api/v1/agents/" + connection.id();

        assertThat(aiko.browser().send("GET", "/api/v1/agents", null).tree().valueStream()
                .map(node -> node.get("id").stringValue())).containsExactly(connection.id().toString());
        assertThat(aiko.browser().send("PATCH", path, HttpTestClient.json(Map.of("name", "Lektor"))).tree()
                .get("name").stringValue()).isEqualTo("Lektor");

        final HttpTestClient.Answer issued = aiko.browser().send("POST", path + "/keys",
                HttpTestClient.json(Map.of("days", 7)));
        assertThat(issued.status()).as(issued.body()).isEqualTo(201);
        final String secret = issued.tree().get("secret").stringValue();
        assertThat(this.keys.authenticate(secret)).isPresent();
        final JsonNode listedKeys = aiko.browser().send("GET", path + "/keys", null).tree();
        assertThat(listedKeys.toString()).doesNotContain(secret);

        final HttpTestClient.Answer revoked = aiko.browser().send("POST", path + "/revoke",
                HttpTestClient.json(Map.of("undo", false, "rejectSuggestions", false)));
        assertThat(revoked.status()).as(revoked.body()).isEqualTo(200);
        assertThat(revoked.tree().get("agent").get("revoked").isNull()).isFalse();
        assertThat(this.keys.authenticate(secret)).isEmpty();
    }

    @Test
    @DisplayName("only a project's owners switch agents for it; off makes its agents leave")
    void projectSwitch() {
        final ConnectionRig.Person aiko = this.rig.person("aiko");
        final ConnectionRig.Person bob = this.rig.person("bob");
        final UUID project = this.rig.project(aiko);
        final AgentConnection inside = this.connect(aiko, "Inside", project);
        final AgentConnection outside = this.connect(aiko, "Outside");
        this.presence.take();

        assertThat(this.status(() -> this.switches.project(bob.actor(), project, false)))
                .isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(this.switches.project(aiko.actor(), project, false).enabled()).isFalse();
        assertThat(this.jdbc.sql("select agents_enabled from project where id = :id").param("id", project)
                .query(Boolean.class).single()).isFalse();
        assertThat(this.presence.take()).containsExactly(inside.id()).doesNotContain(outside.id());

        final HttpTestClient.Answer answer = aiko.browser().send("PUT", "/api/v1/projects/" + project
                + "/agents/switch", HttpTestClient.json(Map.of("enabled", true)));
        assertThat(answer.status()).as(answer.body()).isEqualTo(200);
        assertThat(this.switches.project(aiko.actor(), project).enabled()).isTrue();
    }

    @Test
    @DisplayName("projects check access again after a grant change, a revoke or a switch commits, never on a refusal")
    void accessChangedAfterCommit() {
        final ConnectionRig.Person aiko = this.rig.person("aiko");
        final ConnectionRig.Person bob = this.rig.person("bob");
        final UUID first = this.rig.project(aiko);
        final UUID second = this.rig.project(aiko);
        final UUID foreign = this.rig.project(bob);
        final AgentConnection connection = this.connect(aiko, "Claude", first);
        this.access.take();

        this.connections.change(aiko.actor(), connection.id(), new ConnectionChange(null, null, null,
                ConnectionRig.grant(second)));
        assertThat(this.access.take()).containsExactlyInAnyOrder(first, second);

        assertThat(this.status(() -> this.connections.change(aiko.actor(), connection.id(),
                new ConnectionChange(null, null, null, ConnectionRig.grant(second, foreign)))))
                .isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
        assertThat(this.status(() -> this.connections.revoke(bob.actor(), connection.id(), false, false)))
                .isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(this.access.take()).isEmpty();

        this.connections.change(aiko.actor(), connection.id(), new ConnectionChange(null, null,
                AgentMode.SUGGEST_FIRST, null));
        assertThat(this.access.take()).containsExactly(second);

        this.switches.project(aiko.actor(), first, false);
        assertThat(this.access.take()).containsExactly(first);
        this.switches.project(aiko.actor(), first, false);
        assertThat(this.access.take()).isEmpty();

        this.connections.revoke(aiko.actor(), connection.id(), false, false);
        assertThat(this.access.take()).containsExactly(second);
        this.connections.revoke(aiko.actor(), connection.id(), false, false);
        assertThat(this.access.take()).isEmpty();
    }

    @Test
    @DisplayName("a project lists the live agents of the people who reach it, apart from members, without keys")
    void projectAgents() {
        final ConnectionRig.Person aiko = this.rig.person("aiko");
        final ConnectionRig.Person bob = this.rig.person("bob");
        final ConnectionRig.Person carl = this.rig.person("carl");
        final UUID project = this.rig.project(aiko);
        this.rig.member(aiko, project, bob, "VIEWER");
        final AgentConnection granted = this.connect(aiko, "Granted", project);
        final AgentConnection elsewhere = this.connect(aiko, "Elsewhere");
        final AgentConnection revoked = this.connect(aiko, "Revoked", project);
        final AgentConnection bobs = this.connect(bob, "Lektor", project);
        final IssuedKey key = this.keys.issue(aiko.actor(), granted.id(), Duration.ofDays(30));
        this.connections.revoke(aiko.actor(), revoked.id(), false, false);
        final String path = "/api/v1/projects/" + project + "/agents";

        final HttpTestClient.Answer listed = bob.browser().send("GET", path, null);
        assertThat(listed.status()).as(listed.body()).isEqualTo(200);
        assertThat(listed.tree().valueStream().map(node -> node.get("id").stringValue()))
                .containsExactlyInAnyOrder(granted.id().toString(), bobs.id().toString())
                .doesNotContain(elsewhere.id().toString(), revoked.id().toString());
        assertThat(listed.body()).doesNotContain(key.secret()).doesNotContain(key.secret().substring(0, 12))
                .doesNotContain("grant");
        assertThat(listed.tree().valueStream().filter(node -> node.get("id").stringValue()
                .equals(granted.id().toString())).findFirst().orElseThrow().get("person").get("username")
                .stringValue()).isEqualTo(aiko.entity().username());
        assertThat(carl.browser().send("GET", path, null).status()).isEqualTo(404);

        assertThat(aiko.browser().send("DELETE", "/api/v1/projects/" + project + "/members/"
                + bob.entity().username(), null).status()).isEqualTo(204);

        assertThat(this.connections.projectAgents(aiko.actor(), project)).extracting(AgentViews.ProjectAgent::id)
                .containsExactly(granted.id());
        assertThat(bob.browser().send("GET", path, null).status()).isEqualTo(404);
    }

    @Test
    @DisplayName("the agents page counts each agent's open suggestions, never decided ones or another agent's")
    void openSuggestions() {
        final ConnectionRig.Person aiko = this.rig.person("aiko");
        final UUID project = this.rig.project(aiko);
        final AgentConnection claude = this.connect(aiko, "Claude", project);
        final AgentConnection lektor = this.connect(aiko, "Lektor", project);
        final AgentConnection quiet = this.connect(aiko, "Quiet", project);
        for (final String status : new String[] {"OPEN", "OPEN", "ACCEPTED", "REJECTED", "STALE"}) {
            this.suggestion(project, claude.id(), aiko, status);
        }
        this.suggestion(project, lektor.id(), aiko, "OPEN");

        assertThat(this.connections.agent(aiko.actor(), claude.id()).openSuggestions()).isEqualTo(2);
        assertThat(this.connections.agents(aiko.actor())).extracting(AgentViews.Agent::name,
                AgentViews.Agent::openSuggestions).contains(tuple("Claude", 2L),
                tuple("Lektor", 1L), tuple("Quiet", 0L));
        assertThat(aiko.browser().send("GET", "/api/v1/agents/" + quiet.id(), null).tree().get("openSuggestions")
                .longValue()).isZero();
        assertThat(aiko.browser().send("GET", "/api/v1/agents/" + claude.id(), null).tree().get("openSuggestions")
                .longValue()).isEqualTo(2);
    }

    @Test
    @DisplayName("the expiry notice's language is the person's choice, and only en, de or ja")
    void noticeLanguage() {
        final ConnectionRig.Person aiko = this.rig.person("aiko");
        final AgentConnection connection = this.connect(aiko, "Claude");
        final String path = "/api/v1/agents/" + connection.id();

        assertThat(aiko.browser().send("GET", path, null).tree().get("noticeLanguage").stringValue())
                .isEqualTo("en");
        assertThat(aiko.browser().send("PATCH", path, HttpTestClient.json(Map.of("language", "de"))).tree()
                .get("noticeLanguage").stringValue()).isEqualTo("de");
        assertThat(aiko.browser().send("PATCH", path, HttpTestClient.json(Map.of("language", "fr"))).status())
                .isEqualTo(422);
        assertThat(this.jdbc.sql("select notice_language from agent_connection where id = :id")
                .param("id", connection.id()).query(String.class).single()).isEqualTo("de");
    }

    /**
     * Stores a suggestion of an agent with a status, as the suggestions would.
     *
     * @param project    the project
     * @param connection the agent
     * @param person     its person
     * @param status     the status
     */
    private void suggestion(@NotNull final UUID project,
                            @NotNull final UUID connection,
                            @NotNull final ConnectionRig.Person person,
                            @NotNull final String status) {
        this.jdbc.sql("insert into suggestion (id, project_id, connection_id, person_id, agent_name, call_id, kind, "
                        + "target, proposed, status, created_at) values (:id, :project, :connection, :person, 'Agent', "
                        + ":call, 'PATH', '/a', '1', :status, :at)").param("id", UUID.randomUUID())
                .param("project", project).param("connection", connection).param("person", person.entity().id())
                .param("call", UUID.randomUUID()).param("status", status)
                .param("at", OffsetDateTime.ofInstant(this.clock.instant(), ZoneOffset.UTC))
                .update();
    }

    /**
     * Connects an agent of a person without a grant.
     *
     * @param person   the person
     * @param name     the agent's name
     * @param projects the projects it may reach
     * @return the connection
     */
    @NotNull
    private AgentConnection connect(@NotNull final ConnectionRig.Person person,
                                    @NotNull final String name,
                                    @NotNull final UUID... projects) {
        return this.connections.connect(ConnectionRig.request(person, name, ConnectionRig.grant(projects)));
    }

    /**
     * Runs work that must fail and returns the status it failed with.
     *
     * @param work the work
     * @return the status
     */
    @NotNull
    private HttpStatus status(@NotNull final Runnable work) {
        try {
            work.run();
        } catch (final ApiException problem) {
            return problem.status();
        }
        throw new AssertionError("The work did not fail");
    }

    /**
     * Counts the security-log entries of a kind that name a connection.
     *
     * @param kind       the kind
     * @param connection the connection
     * @return the count
     */
    private long events(@NotNull final String kind, @NotNull final UUID connection) {
        return this.jdbc.sql("select count(*) from security_event where kind = :kind and details like :connection")
                .param("kind", kind).param("connection", "%" + connection + "%").query(Long.class).single();
    }

    /**
     * Tells whether a connection's person was told it expires.
     *
     * @param connection the connection
     * @return whether a notice is recorded
     */
    private boolean noticed(@NotNull final UUID connection) {
        return this.jdbc.sql("select expiry_noticed_at from agent_connection where id = :id").param("id", connection)
                .query((row, number) -> row.getObject(1) != null).single();
    }

    /**
     * Writes one entry of a connection's call log.
     *
     * @param connection the connection
     * @param person     its person
     * @param method     the method
     * @param at         when
     */
    private void call(@NotNull final AgentConnection connection,
                      @NotNull final ConnectionRig.Person person,
                      @NotNull final String method,
                      @NotNull final Instant at) {
        this.jdbc.sql("INSERT INTO agent_call (id, connection_id, person_id, client_id, method, name, project_id, "
                        + "outcome, stored, suggested, refused, took_ms, called_at) VALUES (:id, :connection, :person, "
                        + "'client', :method, null, null, 'ok', 0, 0, 0, 1, :at)")
                .param("id", UUID.randomUUID()).param("connection", connection.id())
                .param("person", person.entity().id()).param("method", method)
                .param("at", OffsetDateTime.ofInstant(at, ZoneOffset.UTC)).update();
    }
}
