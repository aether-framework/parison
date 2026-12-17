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

package de.splatgames.parison.server.identity.agent.policy.persistence;

import de.splatgames.parison.server.identity.agent.grant.AgentMode;
import de.splatgames.parison.server.identity.agent.policy.AgentPolicy;
import de.splatgames.parison.server.workspace.project.permission.Action;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

/**
 * Stores the agent policies of projects and reads the projects' agent switch.
 *
 * <p>A project without a row has {@link AgentPolicy#defaults(UUID)}. {@code actions_json} is a JSON array of action
 * names in declaration order. Every statement runs in the caller's transaction. The store is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Repository
public class AgentPolicyRows {

    /**
     * Reads and writes the action lists.
     */
    @NotNull
    private static final JsonMapper MAPPER = JsonMapper.builder().build();


    /**
     * Runs the statements.
     */
    @NotNull
    private final NamedParameterJdbcTemplate jdbc;

    /**
     * Creates the store.
     *
     * @param jdbc runs the statements
     * @throws NullPointerException if {@code jdbc} is {@code null}
     */
    public AgentPolicyRows(@NotNull final NamedParameterJdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    }

    /**
     * Tells whether agents may work in a project, by its switch.
     *
     * @param projectId the project
     * @return the switch, or empty if there is no such project
     */
    @NotNull
    public Optional<Boolean> agentsEnabled(@NotNull final UUID projectId) {
        return this.jdbc.query("select agents_enabled from project where id = :project",
                new MapSqlParameterSource("project", projectId), (row, number) -> row.getBoolean(1)).stream()
                .findFirst();
    }

    /**
     * Reads a project's policy.
     *
     * @param projectId     the project
     * @param agentsAllowed the project's switch, which the policy carries
     * @return the stored policy, or empty if the project's owners set none
     */
    @NotNull
    public Optional<AgentPolicy> find(@NotNull final UUID projectId, final boolean agentsAllowed) {
        return this.jdbc.query("select loosest_mode, actions_json, accept_by_other, new_write_tools from agent_policy "
                + "where project_id = :project", new MapSqlParameterSource("project", projectId), (row, number) ->
                new AgentPolicy(projectId, agentsAllowed, AgentMode.valueOf(row.getString(1)),
                        actions(row.getString(2)), row.getBoolean(3), row.getBoolean(4))).stream().findFirst();
    }

    /**
     * Stores a project's policy, replacing the one it had; the switch it carries is not stored here.
     *
     * @param policy the policy
     * @param by     who set it, or {@code null}
     * @param now    when
     */
    public void put(@NotNull final AgentPolicy policy, @Nullable final UUID by, @NotNull final Instant now) {
        final EnumSet<Action> actions = EnumSet.noneOf(Action.class);
        actions.addAll(policy.actions());
        final MapSqlParameterSource parameters = new MapSqlParameterSource("project", policy.projectId())
                .addValue("mode", policy.loosestMode().name())
                .addValue("actions", MAPPER.writeValueAsString(actions.stream().map(Action::name).toList()))
                .addValue("other", policy.acceptByOther()).addValue("tools", policy.newWriteTools())
                .addValue("by", by)
                .addValue("now", now.atOffset(ZoneOffset.UTC));
        final String update = "update agent_policy set loosest_mode = :mode, actions_json = :actions, "
                + "accept_by_other = :other, new_write_tools = :tools, changed_at = :now, changed_by = :by where "
                + "project_id = :project";
        if (this.jdbc.update(update, parameters) == 0 && this.jdbc.update("insert into agent_policy (project_id, "
                + "loosest_mode, actions_json, accept_by_other, new_write_tools, changed_at, changed_by) values "
                + "(:project, :mode, :actions, :other, :tools, :now, :by) on conflict do nothing", parameters) == 0) {
            this.jdbc.update(update, parameters);
        }
    }

    /**
     * Reads a stored action list.
     *
     * @param json the list
     * @return the actions; names this server does not know are left out
     */
    @NotNull
    private static Set<Action> actions(@Nullable final String json) {
        final EnumSet<Action> actions = EnumSet.noneOf(Action.class);
        if (json == null) {
            return actions;
        }
        for (final String name : MAPPER.readValue(json, String[].class)) {
            for (final Action action : Action.values()) {
                if (action.name().equals(name)) {
                    actions.add(action);
                }
            }
        }
        return actions;
    }
}
