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

package de.splatgames.parison.server.common.actor;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;

/**
 * The agent columns of one stored row: which connection wrote it, the agent's name at that time and the tool call.
 *
 * <p>Every table that names a person who changed something carries these three columns beside the person. All three
 * are {@code null} for a row a person wrote themselves; for a row an agent wrote the connection and the name are set,
 * the call when the agent wrote inside a tool call. Rows keep them for good: copies into the trash and back, and into
 * archives and back, carry them unchanged.
 *
 * <p>Two rows have the same author only if their person and their attribution are equal; that is the key every
 * coalescing window compares, so a person's edit and their agent's edit never become one row, nor two tool calls.
 *
 * @param connectionId the connection's id, or {@code null} for a person's own row
 * @param name         the agent's name when the row was written, at most {@value #NAME_LENGTH} characters, or
 *                     {@code null} for a person's own row
 * @param callId       the tool call's id, or {@code null} outside a tool call
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ActingAs#agentFor(UUID)
 */
public record Attribution(@Nullable UUID connectionId, @Nullable String name, @Nullable UUID callId) {

    /**
     * The longest agent name a row keeps; longer names are cut.
     */
    public static final int NAME_LENGTH = 128;

    /**
     * The attribution of a row a person wrote themselves.
     */
    @NotNull
    public static final Attribution NONE = new Attribution(null, null, null);

    /**
     * The three column names, in the order {@link #VALUES} binds them, for an insert's column list.
     */
    @NotNull
    public static final String COLUMNS = "agent_connection_id, agent_name, agent_call_id";

    /**
     * The three named parameters {@link #bind(MapSqlParameterSource)} sets, for an insert's value list.
     */
    @NotNull
    public static final String VALUES = ":agentConnection, :agentName, :agentCall";

    /**
     * An update's assignment of the three columns to the parameters {@link #bind(MapSqlParameterSource)} sets, for a
     * row whose person changes it again.
     */
    @NotNull
    public static final String ASSIGN = "agent_connection_id = :agentConnection, agent_name = :agentName, "
            + "agent_call_id = :agentCall";

    /**
     * A condition for a coalescing query: the row has the attribution bound by {@link #bind(MapSqlParameterSource)}.
     * Equal {@code null}s count as equal.
     */
    @NotNull
    public static final String SAME = "agent_connection_id is not distinct from :agentConnection "
            + "and agent_call_id is not distinct from :agentCall";

    /**
     * Validates the components.
     *
     * @throws IllegalArgumentException if a name or call is given without a connection, a connection without a name,
     *                                  or a name longer than {@value #NAME_LENGTH} characters
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Attribution {
        if (connectionId == null && (name != null || callId != null)) {
            throw new IllegalArgumentException("An agent's name or call needs its connection");
        }
        if (connectionId != null && name == null) {
            throw new IllegalArgumentException("An agent's connection needs its name");
        }
        if (name != null && name.length() > NAME_LENGTH) {
            throw new IllegalArgumentException("An agent's name in a row has at most " + NAME_LENGTH + " characters");
        }
    }

    /**
     * Returns the attribution of an agent's row.
     *
     * @param agent the agent, or {@code null} for a person's own row
     * @return the attribution, {@link #NONE} for {@code null}
     */
    @NotNull
    public static Attribution of(@Nullable final AgentRef agent) {
        if (agent == null) {
            return NONE;
        }
        final String name = agent.name().length() > NAME_LENGTH ? agent.name().substring(0, NAME_LENGTH)
                : agent.name();
        return new Attribution(agent.connectionId(), name, agent.callId());
    }

    /**
     * Returns the attribution of a row that names a person, as the current work writes it: the agent acting for that
     * person now, or {@link #NONE}.
     *
     * @param person the account id written into the row, or {@code null} for a row without a person
     * @return the attribution to write next to the person
     * @see ActingAs#agentFor(UUID)
     */
    @NotNull
    public static Attribution forPerson(@Nullable final UUID person) {
        return of(ActingAs.agentFor(person));
    }

    /**
     * Reads the three columns of a result row.
     *
     * @param result the result positioned on a row that selected {@link #COLUMNS}
     * @return the attribution
     * @throws SQLException if a column cannot be read
     */
    @NotNull
    public static Attribution read(@NotNull final ResultSet result) throws SQLException {
        Objects.requireNonNull(result, "result");
        final UUID connection = result.getObject("agent_connection_id", UUID.class);
        return connection == null ? NONE : new Attribution(connection, result.getString("agent_name"),
                result.getObject("agent_call_id", UUID.class));
    }

    /**
     * Tells whether a person wrote the row themselves.
     *
     * @return {@code true} without an agent
     */
    @Contract(pure = true)
    public boolean isNone() {
        return this.connectionId == null;
    }

    /**
     * Tells whether two rows of the same person have the same author, so a coalescing window may merge them: both
     * without an agent, or both of the same connection in the same tool call. The name is not compared; it is the same
     * within one call.
     *
     * @param other the other row's attribution
     * @return {@code true} if both rows have the same author
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @Contract(pure = true)
    public boolean sameAuthor(@NotNull final Attribution other) {
        Objects.requireNonNull(other, "other");
        return Objects.equals(this.connectionId, other.connectionId) && Objects.equals(this.callId, other.callId);
    }

    /**
     * Sets the parameters named in {@link #VALUES} and {@link #SAME}.
     *
     * @param parameters the parameters of a statement
     * @return {@code parameters}, for chaining
     * @throws NullPointerException if {@code parameters} is {@code null}
     */
    @NotNull
    public MapSqlParameterSource bind(@NotNull final MapSqlParameterSource parameters) {
        return Objects.requireNonNull(parameters, "parameters").addValue("agentConnection", this.connectionId)
                .addValue("agentName", this.name).addValue("agentCall", this.callId);
    }
}
