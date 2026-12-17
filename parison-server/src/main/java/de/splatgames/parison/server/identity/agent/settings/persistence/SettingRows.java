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
package de.splatgames.parison.server.identity.agent.settings.persistence;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Writes one agent setting into {@code server_setting}, the table the server settings read.
 *
 * <p>The names are the ones {@link de.splatgames.parison.server.platform.settings.service.ServerSettings#agents()}
 * reads, so a value written here is in force at the next read; there is no cache in between.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Repository
public class SettingRows {

    /**
     * Whether client programs may register themselves.
     */
    @NotNull
    public static final String SELF_REGISTRATION = "agents.dynamic-registration";

    /**
     * The redirect allowlist, one entry per line.
     */
    @NotNull
    public static final String REDIRECT_ALLOWLIST = "agents.redirect-allowlist";

    /**
     * Calls per minute per agent.
     */
    @NotNull
    public static final String CALLS_PER_MINUTE = "agents.calls-per-minute";

    /**
     * Stored changes per hour per agent.
     */
    @NotNull
    public static final String WRITES_PER_HOUR = "agents.writes-per-hour";

    /**
     * The most characters of one tool result or resource read.
     */
    @NotNull
    public static final String RESULT_CHARACTERS = "agents.result-characters";

    /**
     * The default lifetime of a connection key, as an ISO-8601 duration.
     */
    @NotNull
    public static final String KEY_LIFETIME = "agents.key-lifetime";

    /**
     * How long an agent may go unused before it expires, as an ISO-8601 duration.
     */
    @NotNull
    public static final String UNUSED_EXPIRY = "agents.unused-expiry";

    /**
     * Runs the statements.
     */
    @NotNull
    private final NamedParameterJdbcTemplate jdbc;

    /**
     * Creates the rows.
     *
     * @param jdbc runs the statements
     */
    public SettingRows(@NotNull final NamedParameterJdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    }

    /**
     * Writes a setting, replacing its value or adding it.
     *
     * @param name  the setting's name, one of this class's constants
     * @param value the value, as {@code ServerSettings} reads it
     * @param now   when it was changed
     * @param by    the account id of who changed it
     */
    public void write(@NotNull final String name,
                      @NotNull final String value,
                      @NotNull final Instant now,
                      @NotNull final UUID by) {
        final MapSqlParameterSource parameters = new MapSqlParameterSource("name", Objects.requireNonNull(name, "name"))
                .addValue("value", Objects.requireNonNull(value, "value"))
                .addValue("now", Objects.requireNonNull(now, "now").atOffset(ZoneOffset.UTC))
                .addValue("by", Objects.requireNonNull(by, "by"));
        if (this.jdbc.update("update server_setting set setting_value = :value, updated_at = :now, updated_by = :by "
                + "where name = :name", parameters) == 0) {
            this.jdbc.update("insert into server_setting (name, setting_value, updated_at, updated_by) values (:name, "
                    + ":value, :now, :by)", parameters);
        }
    }
}
