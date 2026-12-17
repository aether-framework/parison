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

package de.splatgames.parison.server.workspace.project.permission.persistence;

import de.splatgames.parison.server.workspace.project.permission.AccessWay;
import de.splatgames.parison.server.workspace.project.permission.ModuleAccess;
import de.splatgames.parison.server.workspace.project.permission.ModuleRule;
import de.splatgames.parison.server.workspace.project.permission.ScopeRule;
import de.splatgames.parison.server.workspace.project.service.AccessSource;
import de.splatgames.parison.server.workspace.project.service.ProjectRole;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

/**
 * Stores module and scope rules.
 *
 * <p>A rule names its way by kind and id, without a foreign key: the way is a {@code project_member} row or a
 * {@code team_project} row. When the way goes, its rules stay behind as orphans until
 * {@link #deleteOrphans(UUID)} removes them; an orphan never narrows anyone, since nobody reaches a project through a
 * way that is gone, and a way that comes back is a new row with a new id. Every statement runs in the caller's
 * transaction. The store is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Repository
public class RuleRows {

    /**
     * Reads and writes the sorted value lists of scope rules.
     */
    @NotNull
    private static final JsonMapper MAPPER = JsonMapper.builder().build();


    /**
     * The condition that a rule's way no longer exists.
     */
    @NotNull
    private static final String ORPHAN = "((source_kind = 'DIRECT' and not exists (select 1 from project_member m "
            + "where m.id = source_id)) or (source_kind = 'TEAM' and not exists (select 1 from team_project t "
            + "where t.id = source_id)))";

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
    public RuleRows(@NotNull final NamedParameterJdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    }

    /**
     * Returns a project's module rules.
     *
     * @param projectId the project
     * @return the rules, by way kind, way and module
     */
    @NotNull
    @Unmodifiable
    public List<ModuleRule> moduleRules(@NotNull final UUID projectId) {
        return List.copyOf(this.jdbc.query("select id, project_id, source_kind, source_id, module_id, access from "
                        + "module_rule where project_id = :project order by source_kind, source_id, module_id",
                new MapSqlParameterSource("project", projectId), RuleRows::moduleRule));
    }

    /**
     * Returns the module rules of some ways into a project.
     *
     * @param projectId the project
     * @param sourceIds the ids of the ways
     * @return the rules of those ways
     */
    @NotNull
    @Unmodifiable
    public List<ModuleRule> moduleRules(@NotNull final UUID projectId, @NotNull final Collection<UUID> sourceIds) {
        if (sourceIds.isEmpty()) {
            return List.of();
        }
        return List.copyOf(this.jdbc.query("select id, project_id, source_kind, source_id, module_id, access from "
                        + "module_rule where project_id = :project and source_id in (:sources)",
                new MapSqlParameterSource("project", projectId).addValue("sources", List.copyOf(sourceIds)),
                RuleRows::moduleRule));
    }

    /**
     * Returns a project's scope rules.
     *
     * @param projectId the project
     * @return the rules, by way kind, way, module and scope
     */
    @NotNull
    @Unmodifiable
    public List<ScopeRule> scopeRules(@NotNull final UUID projectId) {
        return List.copyOf(this.jdbc.query("select id, project_id, source_kind, source_id, module_id, scope_id, "
                        + "values_json from scope_rule where project_id = :project order by source_kind, source_id, "
                        + "module_id, scope_id", new MapSqlParameterSource("project", projectId),
                RuleRows::scopeRule));
    }

    /**
     * Returns the scope rules of some ways into a project.
     *
     * @param projectId the project
     * @param sourceIds the ids of the ways
     * @return the rules of those ways
     */
    @NotNull
    @Unmodifiable
    public List<ScopeRule> scopeRules(@NotNull final UUID projectId, @NotNull final Collection<UUID> sourceIds) {
        if (sourceIds.isEmpty()) {
            return List.of();
        }
        return List.copyOf(this.jdbc.query("select id, project_id, source_kind, source_id, module_id, scope_id, "
                        + "values_json from scope_rule where project_id = :project and source_id in (:sources)",
                new MapSqlParameterSource("project", projectId).addValue("sources", List.copyOf(sourceIds)),
                RuleRows::scopeRule));
    }

    /**
     * Sets a way's module rule, replacing the one it had.
     *
     * @param id        the id of a new rule
     * @param projectId the project
     * @param way       the way
     * @param moduleId  the module
     * @param access    the most the way allows in the module
     * @param by        who sets it, or {@code null}
     * @param now       when
     */
    public void putModuleRule(@NotNull final UUID id,
                              @NotNull final UUID projectId,
                              @NotNull final AccessWay way,
                              @NotNull final String moduleId,
                              @NotNull final ModuleAccess access,
                              @Nullable final UUID by,
                              @NotNull final Instant now) {
        final MapSqlParameterSource parameters = key(projectId, way, moduleId).addValue("id", id)
                .addValue("access", access.name()).addValue("by", by).addValue("now", now.atOffset(ZoneOffset.UTC));
        final String update = "update module_rule set access = :access, changed_at = :now, changed_by = :by where "
                + "project_id = :project and source_kind = :kind and source_id = :source and module_id = :module";
        if (this.jdbc.update(update, parameters) == 0 && this.jdbc.update("insert into module_rule (id, project_id, "
                + "source_kind, source_id, module_id, access, changed_at, changed_by) values (:id, :project, :kind, "
                + ":source, :module, :access, :now, :by) on conflict do nothing", parameters) == 0) {
            // Another transaction inserted the rule between the two statements; this one's value wins, as it came
            // last.
            this.jdbc.update(update, parameters);
        }
    }

    /**
     * Removes a way's module rule.
     *
     * @param projectId the project
     * @param way       the way
     * @param moduleId  the module
     * @return {@code true} if there was one
     */
    public boolean deleteModuleRule(@NotNull final UUID projectId,
                                    @NotNull final AccessWay way,
                                    @NotNull final String moduleId) {
        return this.jdbc.update("delete from module_rule where project_id = :project and source_kind = :kind and "
                + "source_id = :source and module_id = :module", key(projectId, way, moduleId)) > 0;
    }

    /**
     * Sets a way's scope rule, replacing the one it had.
     *
     * @param id        the id of a new rule
     * @param projectId the project
     * @param way       the way
     * @param moduleId  the module
     * @param scopeId   the scope
     * @param values    the values the way may change
     * @param by        who sets it, or {@code null}
     * @param now       when
     */
    public void putScopeRule(@NotNull final UUID id,
                             @NotNull final UUID projectId,
                             @NotNull final AccessWay way,
                             @NotNull final String moduleId,
                             @NotNull final String scopeId,
                             @NotNull final Set<String> values,
                             @Nullable final UUID by,
                             @NotNull final Instant now) {
        final MapSqlParameterSource parameters = key(projectId, way, moduleId).addValue("id", id)
                .addValue("scope", scopeId).addValue("values", MAPPER.writeValueAsString(new TreeSet<>(values)))
                .addValue("by", by).addValue("now", now.atOffset(ZoneOffset.UTC));
        final String update = "update scope_rule set values_json = :values, changed_at = :now, changed_by = :by "
                + "where project_id = :project and source_kind = :kind and source_id = :source and module_id = "
                + ":module and scope_id = :scope";
        if (this.jdbc.update(update, parameters) == 0 && this.jdbc.update("insert into scope_rule (id, project_id, "
                + "source_kind, source_id, module_id, scope_id, values_json, changed_at, changed_by) values (:id, "
                + ":project, :kind, :source, :module, :scope, :values, :now, :by) on conflict do nothing",
                parameters) == 0) {
            this.jdbc.update(update, parameters);
        }
    }

    /**
     * Removes a way's scope rule.
     *
     * @param projectId the project
     * @param way       the way
     * @param moduleId  the module
     * @param scopeId   the scope
     * @return {@code true} if there was one
     */
    public boolean deleteScopeRule(@NotNull final UUID projectId,
                                   @NotNull final AccessWay way,
                                   @NotNull final String moduleId,
                                   @NotNull final String scopeId) {
        return this.jdbc.update("delete from scope_rule where project_id = :project and source_kind = :kind and "
                + "source_id = :source and module_id = :module and scope_id = :scope",
                key(projectId, way, moduleId).addValue("scope", scopeId)) > 0;
    }

    /**
     * Removes the rules of a project whose ways are gone.
     *
     * @param projectId the project
     * @return how many rules were removed
     */
    public int deleteOrphans(@NotNull final UUID projectId) {
        final MapSqlParameterSource project = new MapSqlParameterSource("project", projectId);
        return this.jdbc.update("delete from module_rule where project_id = :project and " + ORPHAN, project)
                + this.jdbc.update("delete from scope_rule where project_id = :project and " + ORPHAN, project);
    }

    /**
     * Finds the project, role and name of a way.
     *
     * @param way the way
     * @return what the way is, or empty if it is gone
     */
    @NotNull
    public Optional<WayRow> way(@NotNull final AccessWay way) {
        final String sql = switch (way.source()) {
            case DIRECT -> "select m.project_id, m.role, u.username, null from project_member m join app_user u on "
                    + "u.id = m.user_id where m.id = :id";
            case TEAM -> "select t.project_id, t.role, team.name, team.id from team_project t join team on "
                    + "team.id = t.team_id where t.id = :id";
            case ORGANIZATION -> throw new IllegalArgumentException("A rule never names an organization's owners");
        };
        return this.jdbc.query(sql, new MapSqlParameterSource("id", way.sourceId()), (row, number) -> new WayRow(
                way, row.getObject(1, UUID.class), ProjectRole.valueOf(row.getString(2)),
                Objects.requireNonNull(row.getString(3)), row.getObject(4, UUID.class))).stream().findFirst();
    }

    /**
     * A way into a project as it is stored.
     *
     * @param way       the way
     * @param projectId the project it leads into
     * @param role      the role it gives
     * @param name      the member's username, or the team's name
     * @param teamId    the team, for a team's way; {@code null} for a membership
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record WayRow(@NotNull AccessWay way,
                         @NotNull UUID projectId,
                         @NotNull ProjectRole role,
                         @NotNull String name,
                         @Nullable UUID teamId) {
    }

    /**
     * Builds the parameters naming one way's rule of a module.
     *
     * @param projectId the project
     * @param way       the way
     * @param moduleId  the module
     * @return the parameters {@code project}, {@code kind}, {@code source} and {@code module}
     */
    @NotNull
    private static MapSqlParameterSource key(@NotNull final UUID projectId,
                                             @NotNull final AccessWay way,
                                             @NotNull final String moduleId) {
        return new MapSqlParameterSource("project", projectId).addValue("kind", way.source().name())
                .addValue("source", way.sourceId()).addValue("module", moduleId);
    }

    /**
     * Reads a module rule.
     *
     * @param row    the row
     * @param number the row's number
     * @return the rule
     * @throws SQLException if the row cannot be read
     */
    @NotNull
    private static ModuleRule moduleRule(@NotNull final ResultSet row, final int number) throws SQLException {
        return new ModuleRule(row.getObject("id", UUID.class), row.getObject("project_id", UUID.class),
                way(row), Objects.requireNonNull(row.getString("module_id")),
                ModuleAccess.valueOf(row.getString("access")));
    }

    /**
     * Reads a scope rule.
     *
     * @param row    the row
     * @param number the row's number
     * @return the rule
     * @throws SQLException if the row cannot be read
     */
    @NotNull
    private static ScopeRule scopeRule(@NotNull final ResultSet row, final int number) throws SQLException {
        return new ScopeRule(row.getObject("id", UUID.class), row.getObject("project_id", UUID.class), way(row),
                Objects.requireNonNull(row.getString("module_id")), Objects.requireNonNull(row.getString("scope_id")),
                Set.copyOf(List.of(MAPPER.readValue(row.getString("values_json"), String[].class))));
    }

    /**
     * Reads the way of a rule.
     *
     * @param row the row
     * @return the way
     * @throws SQLException if the row cannot be read
     */
    @NotNull
    private static AccessWay way(@NotNull final ResultSet row) throws SQLException {
        return new AccessWay(AccessSource.valueOf(row.getString("source_kind")),
                row.getObject("source_id", UUID.class));
    }
}
