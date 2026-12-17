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
package de.splatgames.parison.server.identity.agent.persistence;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Stores the switches that turn agents on and off: the installation's in {@code server_setting}, a project's in
 * {@code project.agents_enabled}.
 *
 * <p>The installation's switches are the settings
 * {@link de.splatgames.parison.server.platform.settings.service.ServerSettings#agents()} reads; this store only
 * writes them. Every statement runs in the caller's transaction. The store is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Repository
public class SwitchRows {

    /**
     * The setting that turns agents on for the installation.
     */
    @NotNull
    public static final String AGENTS_ENABLED = "agents.enabled";

    /**
     * The setting that allows connection keys on the installation.
     */
    @NotNull
    public static final String KEYS_ALLOWED = "agents.keys";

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
    public SwitchRows(@NotNull final NamedParameterJdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    }

    /**
     * Writes a switch of the installation.
     *
     * @param name the setting, {@link #AGENTS_ENABLED} or {@link #KEYS_ALLOWED}
     * @param on   whether it is on
     * @param now  when
     * @param by   who switched it
     */
    public void setting(@NotNull final String name,
                        final boolean on,
                        @NotNull final Instant now,
                        @NotNull final UUID by) {
        final MapSqlParameterSource parameters = new MapSqlParameterSource("name", name)
                .addValue("value", Boolean.toString(on)).addValue("now", ConnectionRows.time(now)).addValue("by", by);
        if (this.jdbc.update("update server_setting set setting_value = :value, updated_at = :now, updated_by = :by "
                + "where name = :name", parameters) == 0) {
            this.jdbc.update("insert into server_setting (name, setting_value, updated_at, updated_by) values (:name, "
                    + ":value, :now, :by)", parameters);
        }
    }

    /**
     * Reads a project's agent switch.
     *
     * @param projectId the project
     * @return whether agents may work in it, or empty if there is no such project
     */
    @NotNull
    public Optional<Boolean> project(@NotNull final UUID projectId) {
        return this.jdbc.query("select agents_enabled from project where id = :project",
                new MapSqlParameterSource("project", projectId), (row, number) -> row.getBoolean(1)).stream()
                .findFirst();
    }

    /**
     * Writes a project's agent switch.
     *
     * @param projectId the project
     * @param on        whether agents may work in it
     * @return whether the switch changed
     */
    public boolean project(@NotNull final UUID projectId, final boolean on) {
        return this.jdbc.update("update project set agents_enabled = :on where id = :project and agents_enabled <> :on",
                new MapSqlParameterSource("project", projectId).addValue("on", on)) == 1;
    }
}
