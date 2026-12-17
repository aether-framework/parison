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

package de.splatgames.parison.server.platform.mcp.tool.persistence;

import de.splatgames.parison.server.platform.mcp.tool.ToolOffers;
import de.splatgames.parison.server.platform.modules.agent.tool.ModuleTool;
import de.splatgames.parison.server.platform.modules.agent.tool.ModuleTools;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The {@link ToolOffers} of Parison: records, at each start, when each tool of the active modules was first offered.
 *
 * <p>Modules are loaded at start, so the tools of a start never change while it runs. Once every bean exists, each
 * tool not recorded yet is stored with the time of this start; on the very first start, when nothing is recorded
 * yet, every tool is stored with the earliest time, as no agent was connected before it. Several servers on one
 * database record the same tool once: the first insert wins. The times are then read once and kept in memory.
 *
 * <p>Thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Repository
public class JdbcToolOffers implements ToolOffers, SmartInitializingSingleton {

    /**
     * Runs the statements.
     */
    @NotNull
    private final JdbcClient jdbc;

    /**
     * The tools of the active modules.
     */
    @NotNull
    private final ModuleTools tools;

    /**
     * Tells the time of this start.
     */
    @NotNull
    private final Clock clock;

    /**
     * When each tool was first offered, once recorded; {@code null} before.
     */
    @Nullable
    private volatile Map<String, Instant> offered;

    /**
     * Creates the store.
     *
     * @param jdbc  runs the statements
     * @param tools the tools of the active modules
     * @param clock tells the time of this start
     * @throws NullPointerException if an argument is {@code null}
     */
    public JdbcToolOffers(@NotNull final JdbcClient jdbc,
                          @NotNull final ModuleTools tools,
                          @NotNull final Clock clock) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
        this.tools = Objects.requireNonNull(tools, "tools");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Records the tools of this start, once every bean exists and the schema is in place.
     */
    @Override
    public void afterSingletonsInstantiated() {
        this.recorded();
    }

    /**
     * Returns when the server first offered a tool.
     *
     * @param tool the tool's id
     * @return the time, or {@code null} for a tool no module of this start offers
     * @throws NullPointerException if {@code tool} is {@code null}
     */
    @Nullable
    @Override
    public Instant firstOffered(@NotNull final String tool) {
        Objects.requireNonNull(tool, "tool");
        return this.recorded().get(tool);
    }

    /**
     * Records the tools of this start if that has not happened yet, and returns every recorded time.
     *
     * @return the times by tool id
     */
    @NotNull
    private Map<String, Instant> recorded() {
        final Map<String, Instant> known = this.offered;
        if (known != null) {
            return known;
        }
        synchronized (this) {
            if (this.offered == null) {
                this.offered = this.record();
            }
            return Objects.requireNonNull(this.offered);
        }
    }

    /**
     * Stores the tools not recorded yet and reads every recorded time.
     *
     * @return the times by tool id
     */
    @NotNull
    private Map<String, Instant> record() {
        final boolean first = this.jdbc.sql("select count(*) from agent_tool_offer").query(Long.class).single() == 0;
        final OffsetDateTime at = (first ? Instant.EPOCH : this.clock.instant()).atOffset(ZoneOffset.UTC);
        for (final ModuleTool<?, ?> tool : this.tools.all()) {
            this.jdbc.sql("insert into agent_tool_offer (tool_name, first_offered_at) values (:tool, :at) "
                    + "on conflict do nothing").param("tool", tool.registered().name()).param("at", at).update();
        }
        final Map<String, Instant> times = new HashMap<>();
        for (final Map.Entry<String, Instant> row : this.jdbc.sql("select tool_name, first_offered_at from "
                + "agent_tool_offer").query((found, number) -> Map.entry(Objects.requireNonNull(found.getString(1)),
                found.getObject(2, OffsetDateTime.class).toInstant())).list()) {
            times.put(row.getKey(), row.getValue());
        }
        return Map.copyOf(times);
    }
}
