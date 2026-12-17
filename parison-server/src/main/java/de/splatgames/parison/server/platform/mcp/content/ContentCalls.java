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

package de.splatgames.parison.server.platform.mcp.content;

import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.platform.mcp.audit.AgentCall;
import de.splatgames.parison.server.platform.mcp.audit.AgentCalls;
import de.splatgames.parison.server.platform.mcp.tool.EditCount;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * Writes the prompts an agent renders and the resources it reads into the connection's call log, next to its tool
 * calls, so the person sees on the agents page what the agent looked at.
 *
 * <p>The agents' endpoint records here, too, every other request that does work (lists and completions) and every
 * request its call budget refused, so the log shows everything that counted against the agent's limit. A log that
 * cannot be written is reported in the server log and never fails the request.
 *
 * <p>Thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class ContentCalls {

    /**
     * Logs failures of the call log.
     */
    @NotNull
    private static final Logger LOG = LoggerFactory.getLogger(ContentCalls.class);

    /**
     * The call log, when it is installed.
     */
    @NotNull
    private final ObjectProvider<AgentCalls> log;

    /**
     * Tells the time.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the writer.
     *
     * @param log   the call log, when it is installed
     * @param clock tells the time
     * @throws NullPointerException if an argument is {@code null}
     */
    public ContentCalls(@NotNull final ObjectProvider<AgentCalls> log, @NotNull final Clock clock) {
        this.log = Objects.requireNonNull(log, "log");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Returns the time a request starts, for {@link #record}.
     *
     * @return now
     */
    @NotNull
    public Instant start() {
        return this.clock.instant();
    }

    /**
     * Records one request of an agent.
     *
     * @param actor     the agent and its person; nothing is recorded for a person acting alone
     * @param method    the protocol method, such as {@code resources/read}
     * @param name      what the request named, such as a prompt's name or a resource's address
     * @param projectId the project it worked in, or {@code null} if none
     * @param outcome   {@code ok}, {@code unknown}, {@code invalid}, {@code limited} or {@code failed}
     * @param started   when it started
     * @throws NullPointerException if an argument other than {@code projectId} is {@code null}
     */
    public void record(@NotNull final Actor actor,
                       @NotNull final String method,
                       @NotNull final String name,
                       @Nullable final UUID projectId,
                       @NotNull final String outcome,
                       @NotNull final Instant started) {
        Objects.requireNonNull(method, "method");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(outcome, "outcome");
        Objects.requireNonNull(started, "started");
        final AgentCalls calls = this.log.getIfAvailable();
        if (calls == null || actor.agent() == null) {
            return;
        }
        try {
            final Duration took = Duration.between(started, this.clock.instant());
            calls.record(new AgentCall(UUID.randomUUID(), actor.agent().connectionId(), actor.person().id(),
                    actor.agent().clientId(), method, name, projectId, outcome, EditCount.NONE,
                    took.isNegative() ? Duration.ZERO : took, started));
        } catch (final RuntimeException failure) {
            LOG.warn("An agent's {} could not be logged", method, failure);
        }
    }
}
