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
package de.splatgames.parison.server.identity.agent.settings.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The request and response bodies of the agent settings: what administrators set beyond the two switches, and what
 * a person needs to connect an agent.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class AgentSettingsViews {

    /**
     * Prevents instantiation; the class only groups records.
     */
    private AgentSettingsViews() {
    }

    /**
     * The installation's agent settings, as administrators see them.
     *
     * @param selfRegistration     whether client programs may register themselves when they first connect
     * @param redirectAllowlist    the addresses a sign-in may return to, one entry each
     * @param callsPerMinute       how many calls one agent may make per minute
     * @param writesPerHour        how many changes one agent may store per hour
     * @param resultCharacters     how many characters one tool result or resource read may send an agent
     * @param keyLifetimeDays      how many days a new connection key works unless its person chooses otherwise
     * @param unusedExpiryDays     after how many unused days an agent expires, after a notice to its person
     * @param registrationsPerHour how many client programs one network address may register per hour; set in the
     *                             server's configuration, not here
     * @param address              the address agents connect to
     * @param publicUrl            the public address the administrator set; {@code null} when none is set
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "The installation's agent settings beyond the two switches.")
    public record Settings(
            @Schema(description = "Whether client programs may register themselves when they first connect.")
            boolean selfRegistration,
            @Schema(description = "The addresses a sign-in may return to. An entry is an exact address, an address "
                    + "ending in /* for everything below it, or http://localhost/* and http://127.0.0.1/* for "
                    + "programs on the person's own computer, on any port.")
            @NotNull @Unmodifiable List<String> redirectAllowlist,
            @Schema(description = "How many calls one agent may make per minute.", example = "120") int callsPerMinute,
            @Schema(description = "How many changes one agent may store per hour.", example = "2000")
            int writesPerHour,
            @Schema(description = "How many characters one tool result or resource read may send an agent; a larger "
                    + "one is refused with a sentence that asks the agent to narrow its request.", example = "100000")
            int resultCharacters,
            @Schema(description = "How many days a new connection key works unless its person chooses otherwise.",
                    example = "90") int keyLifetimeDays,
            @Schema(description = "After how many unused days an agent expires, after a notice to its person.",
                    example = "90") int unusedExpiryDays,
            @Schema(description = "How many client programs one network address may register per hour; set in the "
                    + "server's configuration (parison.agents.registrations-per-hour), not here.", example = "30")
            int registrationsPerHour,
            @Schema(description = "The address agents connect to.", example = "https://parison.example.com/mcp")
            @NotNull String address,
            @Schema(description = "The public address the administrator set; absent when none is set.",
                    nullable = true) @Nullable String publicUrl) {
    }

    /**
     * A change to the agent settings; what is absent stays as it is.
     *
     * @param selfRegistration  whether client programs may register themselves
     * @param redirectAllowlist the addresses a sign-in may return to, replacing the list
     * @param callsPerMinute    calls per minute per agent, 1 to 100,000
     * @param writesPerHour     stored changes per hour per agent, 1 to 1,000,000
     * @param resultCharacters  characters of one tool result or resource read, 10,000 to 10,000,000
     * @param keyLifetimeDays   days a new connection key works, 1 to 365
     * @param unusedExpiryDays  unused days until an agent expires, 15 to 3,650
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "A change to the agent settings; what is absent stays as it is.")
    public record Change(
            @Schema(description = "Whether client programs may register themselves.", nullable = true)
            @Nullable Boolean selfRegistration,
            @Schema(description = "The addresses a sign-in may return to, replacing the list; at most 50.",
                    nullable = true) @Nullable List<String> redirectAllowlist,
            @Schema(description = "Calls per minute per agent, 1 to 100,000.", nullable = true)
            @Nullable Integer callsPerMinute,
            @Schema(description = "Stored changes per hour per agent, 1 to 1,000,000.", nullable = true)
            @Nullable Integer writesPerHour,
            @Schema(description = "Characters of one tool result or resource read, 10,000 to 10,000,000.",
                    nullable = true) @Nullable Integer resultCharacters,
            @Schema(description = "Days a new connection key works, 1 to 365.", nullable = true)
            @Nullable Integer keyLifetimeDays,
            @Schema(description = "Unused days until an agent expires, 15 to 3,650; a person is told 14 days before.",
                    nullable = true) @Nullable Integer unusedExpiryDays) {
    }

    /**
     * What a person needs to connect an agent.
     *
     * @param enabled     whether agents are switched on for the installation
     * @param keysAllowed whether connection keys work
     * @param address     the address to give the agent's program
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "What a person needs to connect an agent.")
    public record Connect(
            @Schema(description = "Whether agents are switched on for the installation.") boolean enabled,
            @Schema(description = "Whether connection keys work.") boolean keysAllowed,
            @Schema(description = "The address to give the agent's program.",
                    example = "https://parison.example.com/mcp") @NotNull String address) {
    }
}
