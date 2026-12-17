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

package de.splatgames.parison.server.platform.mcp.tool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.actor.AgentRef;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.agent.grant.AgentMode;
import de.splatgames.parison.server.identity.agent.grant.ConnectionGrant;
import de.splatgames.parison.server.identity.agent.grant.ModuleGrant;
import de.splatgames.parison.server.identity.agent.grant.ProjectGrant;
import de.splatgames.parison.server.identity.agent.policy.AgentPolicy;
import de.splatgames.parison.server.identity.agent.policy.AgentPolicyService;
import de.splatgames.parison.server.identity.agent.service.AgentConnection;
import de.splatgames.parison.server.identity.agent.service.AgentConnections;
import de.splatgames.parison.server.platform.mcp.tool.core.CoreTool;
import de.splatgames.parison.server.platform.mcp.tool.persistence.JdbcToolOffers;
import de.splatgames.parison.server.platform.mcp.tool.persistence.ToolQueries;
import de.splatgames.parison.server.platform.modules.agent.ModuleCall;
import de.splatgames.parison.server.platform.modules.agent.ModuleCalls;
import de.splatgames.parison.server.platform.modules.agent.tool.ModuleTool;
import de.splatgames.parison.server.platform.modules.agent.tool.ModuleTools;
import de.splatgames.parison.server.testing.AgentAccess;
import de.splatgames.parison.server.testing.AgentFixtures;
import de.splatgames.parison.server.workspace.project.permission.Action;
import de.splatgames.parison.server.workspace.project.permission.EffectiveAccess;
import de.splatgames.parison.server.workspace.project.permission.ModuleAccess;
import de.splatgames.parison.server.workspace.project.permission.Permissions;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.h2.jdbcx.JdbcDataSource;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * A module update that adds tools: its reading tool is available to existing connections at once, its writing tool
 * only once the person or the project allows writing tools that modules add later, or the person changes the grant
 * after the update. The times come from the real store across two starts of the server on one database.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class NewWriteToolsTest {

    /**
     * The project.
     */
    private static final UUID PROJECT = UUID.fromString("019a0000-0000-7000-8000-0000000000b1");

    /**
     * The person.
     */
    private static final UserEntity AIKO = AgentFixtures.person("aiko");

    /**
     * The agent.
     */
    private static final AgentRef AGENT = AgentFixtures.agent("Claude");

    /**
     * The agent as it calls.
     */
    private static final Actor ACTOR = AgentFixtures.actor(AIKO, AGENT);

    /**
     * When the first start ran: before the agent was connected.
     */
    private static final Instant FIRST_START = AgentFixtures.NOW.minus(Duration.ofDays(1));

    /**
     * When the server started again with the updated module: after the agent was connected.
     */
    private static final Instant UPDATE = AgentFixtures.NOW.plus(Duration.ofDays(1));

    /**
     * The database both starts share.
     */
    private JdbcClient jdbc;

    /**
     * Whether the project's policy lets new writing tools work at once.
     */
    private boolean policyAllows;

    /**
     * Creates the test class.
     */
    NewWriteToolsTest() {
        // JUnit instantiates it.
    }

    /**
     * Creates the database's table of offers, empty.
     */
    @BeforeEach
    void database() {
        final JdbcDataSource source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:offers-" + UUID.randomUUID() + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DB_CLOSE_DELAY=-1");
        this.jdbc = JdbcClient.create(source);
        this.jdbc.sql("create table agent_tool_offer (tool_name varchar(255) primary key, first_offered_at "
                + "timestamp with time zone not null)").update();
        this.policyAllows = false;
    }

    @Test
    @DisplayName("after an update, the new reading tool is listed at once and the new writing tool waits")
    void updateAddsWaitingWriteTool() {
        this.start(false, FIRST_START);
        final HostToolRegistry registry = this.registry(this.start(true, UPDATE), false, AgentFixtures.NOW);

        final List<String> names = registry.visible(ACTOR).stream().map(RegisteredTool::name).toList();
        assertThat(names).contains("acme_desk__cards_peek", "acme_desk__cards_change", "acme_desk__cards_read")
                .doesNotContain("acme_desk__cards_rename");
        assertThat(registry.find(ACTOR, "acme_desk__cards_rename")).as("unknown to the agent until allowed")
                .isEmpty();
    }

    @Test
    @DisplayName("the person's grant, the project's policy or a grant changed after the update lets it work")
    void allowedBy() {
        this.start(false, FIRST_START);
        final ToolOffers offers = this.start(true, UPDATE);

        assertThat(this.registry(offers, true, AgentFixtures.NOW).find(ACTOR, "acme_desk__cards_rename"))
                .as("the person lets new writing tools work at once").isPresent();
        this.policyAllows = true;
        assertThat(this.registry(offers, false, AgentFixtures.NOW).find(ACTOR, "acme_desk__cards_rename"))
                .as("the project's owners do").isPresent();
        this.policyAllows = false;
        assertThat(this.registry(offers, false, UPDATE.plusSeconds(1)).find(ACTOR, "acme_desk__cards_rename"))
                .as("the person changed the grant after the update").isPresent();
    }

    @Test
    @DisplayName("a tool keeps the time it was first offered across later starts, and the first start offers all")
    void firstOfferStays() {
        final ToolOffers first = this.start(false, FIRST_START);
        assertThat(first.firstOffered("acme.desk.cards_change")).as("nothing was connected before the first start")
                .isEqualTo(Instant.EPOCH);
        assertThat(first.firstOffered("acme.desk.cards_rename")).isNull();

        this.start(true, UPDATE);
        final ToolOffers later = this.start(true, UPDATE.plus(Duration.ofDays(30)));
        assertThat(later.firstOffered("acme.desk.cards_rename")).isEqualTo(UPDATE);
        assertThat(later.firstOffered("acme.desk.cards_peek")).isEqualTo(UPDATE);
        assertThat(later.firstOffered("acme.desk.cards_change")).isEqualTo(Instant.EPOCH);
    }

    @Test
    @DisplayName("reading tools never wait, whenever the person approved the connection's tools")
    void readingToolsNeverWait() {
        this.start(false, FIRST_START);
        final ToolOffers offers = this.start(true, UPDATE);
        final ModuleTools tools = new ModuleTools(List.of(ModuleDefinition.of(new DeskModule(true))));
        for (int day = -3; day <= 3; day++) {
            final List<String> visible = this.registry(offers, false, UPDATE.plus(Duration.ofDays(day)))
                    .visible(ACTOR).stream().map(RegisteredTool::name).toList();
            for (final ModuleTool<?, ?> tool : tools.all()) {
                if (tool.registered().intent() == ToolIntent.READ) {
                    assertThat(visible).as("day " + day).contains(PublishedNames.publish(tool.registered().name())
                            .orElseThrow());
                }
            }
        }
    }

    /**
     * Starts the server once: records the tools of the module's version, as each start does.
     *
     * @param upgraded whether the module is in its updated version
     * @param at       when the server starts
     * @return the offers of this start
     */
    @NotNull
    private ToolOffers start(final boolean upgraded, @NotNull final Instant at) {
        final JdbcToolOffers offers = new JdbcToolOffers(this.jdbc, new ModuleTools(List.of(ModuleDefinition.of(
                new DeskModule(upgraded)))), Clock.fixed(at, ZoneOffset.UTC));
        offers.afterSingletonsInstantiated();
        return offers;
    }

    /**
     * Builds the registry of the updated module for a connection that may read and change cards.
     *
     * @param offers        when the tools were first offered
     * @param newWriteTools whether the person lets new writing tools work at once
     * @param approved      when the person last approved the connection's tools
     * @return the registry
     */
    @NotNull
    private HostToolRegistry registry(@NotNull final ToolOffers offers,
                                      final boolean newWriteTools,
                                      @NotNull final Instant approved) {
        final Permissions permissions = mock(Permissions.class);
        when(permissions.of(eq(PROJECT), any())).thenReturn(new AgentAccess()
                .module(DeskModule.ID.value(), ModuleAccess.CHANGE).allow(Action.ADD, Action.CHANGE));
        final ConnectionGrant grant = new ConnectionGrant(List.of(new ProjectGrant(PROJECT.toString(),
                Optional.empty(), Optional.empty(), Map.of(DeskModule.ID.value(), new ModuleGrant(List.of(),
                List.of(Action.READ, Action.ADD, Action.CHANGE), Map.of(), false)), newWriteTools)));
        final AgentConnection connection = new AgentConnection(AGENT.connectionId(), AIKO.id(), AGENT.clientId(),
                "Claude", "claude.ai", AGENT.name(), false, AgentMode.ACCEPT_ALL, grant, AgentFixtures.NOW, null,
                null, approved);
        final AgentConnections connections = mock(AgentConnections.class);
        when(connections.find(AGENT.connectionId())).thenReturn(Optional.of(connection));
        final AgentPolicyService policies = mock(AgentPolicyService.class);
        when(policies.of(PROJECT)).thenReturn(new AgentPolicy(PROJECT, true, AgentMode.ACCEPT_ALL,
                EnumSet.allOf(Action.class), false, this.policyAllows));
        final ToolQueries queries = mock(ToolQueries.class);
        when(queries.projectNames(any())).thenReturn(Map.of(PROJECT, "Sonnenbach"));
        return new HostToolRegistry(new ModuleTools(List.of(ModuleDefinition.of(new DeskModule(true)))),
                new StaticListableBeanFactory().getBeanProvider(CoreTool.class), provided(Permissions.class,
                permissions), provided(AgentConnections.class, connections), new Desk(), queries, offers,
                provided(AgentPolicyService.class, policies));
    }

    /**
     * Returns a provider of one bean.
     *
     * @param <T>  the bean's type
     * @param type the bean's type
     * @param bean the bean
     * @return the provider
     */
    @NotNull
    private static <T> ObjectProvider<T> provided(@NotNull final Class<T> type, @NotNull final T bean) {
        final StaticListableBeanFactory factory = new StaticListableBeanFactory();
        factory.addBean(type.getSimpleName(), bean);
        return factory.getBeanProvider(type);
    }

    /**
     * Module calls that offer the desk in the project; the registry never opens a call.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Desk implements ModuleCalls {

        /**
         * Creates the calls.
         */
        Desk() {
        }

        /**
         * Offers the desk in the project.
         *
         * @param access    ignored
         * @param actor     ignored
         * @param projectId the project
         * @return the desk in the project, nothing elsewhere
         */
        @NotNull
        @Override
        public Set<ModuleId> visibleModules(@NotNull final EffectiveAccess access,
                                            @NotNull final Actor actor,
                                            @NotNull final UUID projectId) {
            return projectId.equals(PROJECT) ? Set.of(DeskModule.ID) : Set.of();
        }

        /**
         * Refuses: the registry never opens a call.
         *
         * @param access    ignored
         * @param actor     ignored
         * @param projectId ignored
         * @param module    ignored
         * @return never
         * @throws UnsupportedOperationException always
         */
        @NotNull
        @Override
        public ModuleCall open(@NotNull final EffectiveAccess access,
                               @NotNull final Actor actor,
                               @NotNull final UUID projectId,
                               @NotNull final ModuleId module) {
            throw new UnsupportedOperationException("The registry opens no call");
        }
    }
}
