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

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.content.history.web.v1.SettableClock;
import de.splatgames.parison.server.content.live.agent.AgentPresence;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.identity.agent.grant.AgentMode;
import de.splatgames.parison.server.identity.agent.grant.ConnectionGrant;
import de.splatgames.parison.server.identity.agent.grant.ProjectGrant;
import de.splatgames.parison.server.testing.AgentSignIn;
import de.splatgames.parison.server.testing.HttpTestClient;
import de.splatgames.parison.server.workspace.project.permission.AccessChanged;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * What the tests of agent connections share: a server on a clock the test moves, a presence that records which agents
 * it was told are gone, and people and projects made over HTTP.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ConnectionRig {

    /**
     * Numbers the people each test makes, so tests sharing a server never meet.
     */
    @NotNull
    private static final AtomicInteger PEOPLE = new AtomicInteger();

    /**
     * The port of the server.
     */
    private final int port;

    /**
     * Finds accounts.
     */
    @NotNull
    private final UserRepository users;

    /**
     * Writes settings directly.
     */
    @NotNull
    private final JdbcClient jdbc;

    /**
     * The administrator's browser, made on first use.
     */
    private HttpTestClient admin;

    /**
     * Creates the rig.
     *
     * @param port  the port of the server
     * @param users finds accounts
     * @param jdbc  writes settings directly
     */
    ConnectionRig(final int port, @NotNull final UserRepository users, @NotNull final JdbcClient jdbc) {
        this.port = port;
        this.users = users;
        this.jdbc = jdbc;
    }

    /**
     * Switches agents and keys on or off by writing the settings directly.
     *
     * @param agents whether agents are on
     * @param keys   whether keys are allowed
     */
    void switches(final boolean agents, final boolean keys) {
        AgentSignIn.setting(this.jdbc, "agents.enabled", Boolean.toString(agents));
        AgentSignIn.setting(this.jdbc, "agents.keys", Boolean.toString(keys));
    }

    /**
     * Returns the administrator's browser.
     *
     * @return the browser
     */
    @NotNull
    HttpTestClient admin() {
        if (this.admin == null) {
            this.admin = new HttpTestClient(this.port).loginAsAdministrator();
        }
        return this.admin;
    }

    /**
     * Returns the administrator as an actor.
     *
     * @return the actor
     */
    @NotNull
    Actor adminActor() {
        this.admin();
        return Actor.of(this.users.findByUsername("admin").orElseThrow());
    }

    /**
     * Makes a person with a browser logged in as them.
     *
     * @param prefix what the login name starts with
     * @return the person
     */
    @NotNull
    Person person(@NotNull final String prefix) {
        final String username = prefix + PEOPLE.incrementAndGet();
        final HttpTestClient browser = this.admin().createUser(this.port, username);
        return new Person(this.users.findByUsername(username).orElseThrow(), browser);
    }

    /**
     * Adds a person to a project.
     *
     * @param owner   the project's owner
     * @param project the project
     * @param member  the person to add
     * @param role    the role
     */
    void member(@NotNull final Person owner,
                @NotNull final UUID project,
                @NotNull final Person member,
                @NotNull final String role) {
        final HttpTestClient.Answer added = owner.browser().send("PUT", "/api/v1/projects/" + project + "/members/"
                + member.entity().username(), HttpTestClient.json(Map.of("role", role)));
        assertThat(added.status()).as(added.body()).isBetween(200, 204);
    }

    /**
     * Makes a project the person owns.
     *
     * @param owner the owner
     * @return the project's id
     */
    @NotNull
    UUID project(@NotNull final Person owner) {
        final HttpTestClient.Answer created = owner.browser().send("POST", "/api/v1/projects",
                HttpTestClient.json(Map.of("name", "Sonnenbach " + PEOPLE.incrementAndGet())));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return UUID.fromString(created.location().substring(created.location().lastIndexOf('/') + 1));
    }

    /**
     * Returns a grant of whole projects.
     *
     * @param projects the projects
     * @return the grant
     */
    @NotNull
    static ConnectionGrant grant(@NotNull final UUID... projects) {
        final List<ProjectGrant> granted = new ArrayList<>();
        for (final UUID project : projects) {
            granted.add(new ProjectGrant(project.toString(), Optional.empty(), Optional.empty(), Map.of(), false));
        }
        return new ConnectionGrant(granted);
    }

    /**
     * Returns what a person consents to.
     *
     * @param person the person
     * @param name   the agent's name
     * @param grant  what it may reach
     * @return the request
     */
    @NotNull
    static ConnectionRequest request(@NotNull final Person person,
                                     @NotNull final String name,
                                     @NotNull final ConnectionGrant grant) {
        return new ConnectionRequest(person.entity().id(), "client-test", "Claude", "claude.ai", name, false,
                AgentMode.ACCEPT_ALL, grant);
    }

    /**
     * A person of a test.
     *
     * @param entity  the account
     * @param browser a browser logged in as them
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Person(@NotNull UserEntity entity, @NotNull HttpTestClient browser) {

        /**
         * Returns the person as an actor in person.
         *
         * @return the actor
         */
        @NotNull
        Actor actor() {
            return Actor.of(this.entity);
        }
    }

    /**
     * A presence that records which agents it was told are gone.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class RecordingPresence implements AgentPresence {

        /**
         * The connections it was told are gone, in order.
         */
        @NotNull
        private final List<UUID> gone = new ArrayList<>();

        /**
         * Creates the presence.
         */
        RecordingPresence() {
        }

        /**
         * Accepts the work and reports it as shown.
         *
         * @param actor      the agent
         * @param projectId  the project
         * @param documentId the document
         * @return always {@code true}
         */
        @Override
        public boolean working(@NotNull final Actor actor,
                               @NotNull final UUID projectId,
                               @NotNull final UUID documentId) {
            return true;
        }

        /**
         * Records a connection that is gone.
         *
         * @param connectionId the connection
         */
        @Override
        public synchronized void gone(@NotNull final UUID connectionId) {
            this.gone.add(connectionId);
        }

        /**
         * Returns the connections it was told are gone, and forgets them.
         *
         * @return the connections, in order
         */
        @NotNull
        @Unmodifiable
        synchronized List<UUID> take() {
            final List<UUID> taken = List.copyOf(this.gone);
            this.gone.clear();
            return taken;
        }
    }

    /**
     * Records the projects whose rights changed, as the live channel hears of them: after the change commits.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class RecordingAccess {

        /**
         * The projects, in the order they were heard of.
         */
        @NotNull
        private final List<UUID> projects = new ArrayList<>();

        /**
         * Creates the recorder.
         */
        RecordingAccess() {
        }

        /**
         * Records a project whose rights changed, after the commit.
         *
         * @param event the event
         */
        @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
        public synchronized void accessChanged(@NotNull final AccessChanged event) {
            this.projects.add(event.projectId());
        }

        /**
         * Returns the projects heard of, and forgets them.
         *
         * @return the projects, in order
         */
        @NotNull
        @Unmodifiable
        synchronized List<UUID> take() {
            final List<UUID> taken = List.copyOf(this.projects);
            this.projects.clear();
            return taken;
        }
    }

    /**
     * The beans the tests replace: the clock and the presence.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @TestConfiguration(proxyBeanMethods = false)
    static class Beans {

        /**
         * Creates the configuration.
         */
        Beans() {
        }

        /**
         * Returns the clock every component of the server uses.
         *
         * @return the clock
         */
        @NotNull
        @Bean
        @Primary
        SettableClock settableClock() {
            return new SettableClock();
        }

        /**
         * Returns the presence that records gone agents.
         *
         * @return the presence
         */
        @NotNull
        @Bean
        @Primary
        RecordingPresence recordingPresence() {
            return new RecordingPresence();
        }

        /**
         * Returns the recorder of changed rights.
         *
         * @return the recorder
         */
        @NotNull
        @Bean
        RecordingAccess recordingAccess() {
            return new RecordingAccess();
        }
    }
}
