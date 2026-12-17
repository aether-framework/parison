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

package de.splatgames.parison.server.identity.agent.dto;

import de.splatgames.parison.server.identity.agent.grant.AgentMode;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * The request and response bodies of the agents API: a person's agents and their keys, the administrators' overview
 * and the switches.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class AgentViews {

    /**
     * Prevents instantiation; the class only groups records.
     */
    private AgentViews() {
    }

    /**
     * The client program an agent signed in with, as it described itself.
     *
     * @param id           the client's id
     * @param name         the name the client claims; not checked by anyone
     * @param redirectHost the host the sign-in returned to; empty for an agent that only uses keys
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "The client program an agent signed in with, as it described itself.")
    public record Client(@Schema(description = "The client's id.") @NotNull String id,
                         @Schema(description = "The name the client claims; not checked by anyone.")
                         @NotNull String name,
                         @Schema(description = "The host the sign-in returned to.") @NotNull String redirectHost) {
    }

    /**
     * A person, as the administrators' overview names them.
     *
     * @param username    the login name
     * @param displayName the shown name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "A person.")
    public record Person(@Schema(description = "The login name.") @NotNull String username,
                         @Schema(description = "The shown name.") @NotNull String displayName) {
    }

    /**
     * One of the person's agents.
     *
     * @param id             the connection's id
     * @param name           the name the agent appears with
     * @param client         the client it signed in with
     * @param ownParticipant whether it appears as a participant of its own
     * @param mode           the loosest way it may store its changes
     * @param grant          what it may reach, as a connection grant
     * @param created        when it was connected
     * @param lastUsed       when it last did work, or {@code null} if it never did
     * @param revoked        when it was revoked or expired, or {@code null} while it works
     * @param expiresAt      when it expires unless it is used, or {@code null} once revoked
     * @param expiryNoticed  whether its person was told that it expires soon
     * @param noticeLanguage the language its expiry notice is emailed in: {@code en}, {@code de} or {@code ja}
     * @param calls          how many calls it made
     * @param changes        how many changes its calls stored
     * @param openSuggestions how many of its suggestions nobody decided yet, in every project
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "One of the person's agents.")
    public record Agent(@Schema(description = "The connection's id.") @NotNull UUID id,
                        @Schema(description = "The name the agent appears with.") @NotNull String name,
                        @Schema(description = "The client it signed in with.") @NotNull Client client,
                        @Schema(description = "Whether it appears as a participant of its own.") boolean ownParticipant,
                        @Schema(description = "The loosest way it may store its changes.") @NotNull AgentMode mode,
                        @Schema(description = "What it may reach, as a connection grant {\"projects\": [...]}.")
                        @NotNull JsonNode grant,
                        @Schema(description = "When it was connected.") @NotNull Instant created,
                        @Schema(description = "When it last did work: a tool call, a resource read or a "
                                + "prompt; connecting and listing what it may use do not count. Absent if it "
                                + "never did.")
                        @Nullable Instant lastUsed,
                        @Schema(description = "When it was revoked or expired; absent while it works.")
                        @Nullable Instant revoked,
                        @Schema(description = "When it expires unless it is used; absent once revoked.")
                        @Nullable Instant expiresAt,
                        @Schema(description = "Whether its person was told that it expires soon.")
                        boolean expiryNoticed,
                        @Schema(description = "The language its expiry notice is emailed in: en, de or ja.")
                        @NotNull String noticeLanguage,
                        @Schema(description = "How many calls it made.") long calls,
                        @Schema(description = "How many changes its calls stored.") long changes,
                        @Schema(description = "How many of its suggestions nobody accepted or rejected yet, in every "
                                + "project; what rejecting its open suggestions on revoking would reject.")
                        long openSuggestions) {
    }

    /**
     * A change to an agent; what is absent stays as it is.
     *
     * @param name           the new name, 1 to 128 characters after trimming
     * @param ownParticipant whether it appears as a participant of its own
     * @param mode           the loosest way it may store its changes
     * @param grant          what it may reach, as a connection grant
     * @param language       the language its expiry notice is emailed in: {@code en}, {@code de} or {@code ja}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "A change to an agent; what is absent stays as it is.")
    public record Change(@Schema(description = "The new name, 1 to 128 characters.") @Nullable String name,
                         @Schema(description = "Whether it appears as a participant of its own.")
                         @Nullable Boolean ownParticipant,
                         @Schema(description = "The loosest way it may store its changes.") @Nullable AgentMode mode,
                         @Schema(description = "What it may reach, as a connection grant {\"projects\": [...]}.")
                         @Nullable JsonNode grant,
                         @Schema(description = "The language its expiry notice is emailed in: en, de or ja; the "
                                 + "agents page sends the interface language.") @Nullable String language) {
    }

    /**
     * What revoking an agent should also do.
     *
     * @param undo              whether to undo everything it did, as far as nobody built on it; this also rejects
     *                          its open suggestions
     * @param rejectSuggestions whether to reject its open suggestions
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "What revoking an agent should also do; both are off unless asked for.")
    public record Revoke(@Schema(description = "Whether to undo everything it did, as far as nobody built on it; this "
                                 + "also rejects its open suggestions.") boolean undo,
                         @Schema(description = "Whether to reject its open suggestions.") boolean rejectSuggestions) {
    }

    /**
     * What revoking an agent did.
     *
     * @param agent               the agent, revoked
     * @param undone              how many of its changes were undone
     * @param leftAlone           how many of its changes were left because someone changed the place since
     * @param rejectedSuggestions how many of its open suggestions were rejected
     * @param notRun              the follow-ups that were asked for but this server cannot run yet: undoing, and
     *                            rejecting the open suggestions
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "What revoking an agent did.")
    public record Revoked(@Schema(description = "The agent, revoked.") @NotNull Agent agent,
                          @Schema(description = "How many of its changes were undone.") int undone,
                          @Schema(description = "How many of its changes were left because someone changed the "
                                  + "place since.") int leftAlone,
                          @Schema(description = "How many of its open suggestions were rejected.")
                          int rejectedSuggestions,
                          @Schema(description = "The follow-ups asked for that this server cannot run: undo, "
                                  + "rejectSuggestions.") @NotNull @Unmodifiable List<String> notRun) {
    }

    /**
     * A request for a new connection key.
     *
     * @param days how many days the key works, 1 to 365; absent for the server's default
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "A request for a new connection key.")
    public record KeyRequest(@Schema(description = "How many days the key works, 1 to 365; absent for the server's "
            + "default.") @Nullable Integer days) {
    }

    /**
     * A connection key, without its secret.
     *
     * @param id       the key's id
     * @param hint     the first characters of its secret
     * @param created  when it was issued
     * @param expires  when it stops working
     * @param lastUsed when it was last used, or {@code null} if it never was
     * @param revoked  when it was revoked, or {@code null} if it was not
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "A connection key, without its secret.")
    public record Key(@Schema(description = "The key's id.") @NotNull UUID id,
                      @Schema(description = "The first characters of its secret.") @NotNull String hint,
                      @Schema(description = "When it was issued.") @NotNull Instant created,
                      @Schema(description = "When it stops working.") @NotNull Instant expires,
                      @Schema(description = "When it was last used; absent if it never was.")
                      @Nullable Instant lastUsed,
                      @Schema(description = "When it was revoked; absent if it was not.") @Nullable Instant revoked) {
    }

    /**
     * A key just issued, with its secret; the secret is never shown again.
     *
     * @param key    the key
     * @param secret the secret to paste into the client
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "A key just issued, with its secret; the secret is never shown again.")
    public record IssuedKey(@Schema(description = "The key.") @NotNull Key key,
                            @Schema(description = "The secret to paste into the client, shown once.")
                            @NotNull String secret) {

        /**
         * Describes the key without its secret.
         *
         * @return the description
         */
        @NotNull
        @Override
        public String toString() {
            return "IssuedKey[key=" + this.key.id() + "]";
        }
    }

    /**
     * One connection in the administrators' overview.
     *
     * @param id       the connection's id
     * @param name     the name the agent appears with
     * @param person   whose agent it is
     * @param client   the client it signed in with
     * @param created  when it was connected
     * @param lastUsed when it last did work, or {@code null} if it never did
     * @param revoked  when it was revoked or expired, or {@code null} while it works
     * @param calls    how many calls it made
     * @param changes  how many changes its calls stored
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "One connection in the administrators' overview.")
    public record Overview(@Schema(description = "The connection's id.") @NotNull UUID id,
                           @Schema(description = "The name the agent appears with.") @NotNull String name,
                           @Schema(description = "Whose agent it is; absent if the account was deleted.")
                           @Nullable Person person,
                           @Schema(description = "The client it signed in with.") @NotNull Client client,
                           @Schema(description = "When it was connected.") @NotNull Instant created,
                           @Schema(description = "When it last did work: a tool call, a resource read or a "
                                   + "prompt; connecting and listing what it may use do not count. Absent if it "
                                   + "never did.")
                           @Nullable Instant lastUsed,
                           @Schema(description = "When it was revoked or expired; absent while it works.")
                           @Nullable Instant revoked,
                           @Schema(description = "How many calls it made.") long calls,
                           @Schema(description = "How many changes its calls stored.") long changes) {
    }

    /**
     * One page of the administrators' overview, newest connections first.
     *
     * @param agents the connections
     * @param next   the cursor of the next page, or {@code null} on the last
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "One page of the administrators' overview, newest connections first.")
    public record OverviewPage(@Schema(description = "The connections.") @NotNull @Unmodifiable List<Overview> agents,
                               @Schema(description = "The cursor of the next page; absent on the last.")
                               @Nullable String next) {
    }

    /**
     * The installation's agent switches.
     *
     * @param agentsEnabled whether people may connect agents and agents may work
     * @param keysAllowed   whether connection keys work
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "The installation's agent switches.")
    public record Switches(@Schema(description = "Whether people may connect agents and agents may work.")
                           boolean agentsEnabled,
                           @Schema(description = "Whether connection keys work.") boolean keysAllowed) {
    }

    /**
     * A change to the installation's agent switches; what is absent stays as it is.
     *
     * @param agentsEnabled whether people may connect agents and agents may work
     * @param keysAllowed   whether connection keys work
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "A change to the installation's agent switches; what is absent stays as it is.")
    public record SwitchChange(@Schema(description = "Whether people may connect agents and agents may work.")
                               @Nullable Boolean agentsEnabled,
                               @Schema(description = "Whether connection keys work.") @Nullable Boolean keysAllowed) {
    }

    /**
     * An agent that may work in a project, as the project lists it apart from its members.
     *
     * @param id             the connection's id
     * @param name           the name the agent appears with
     * @param person         whose agent it is
     * @param ownParticipant whether it appears as a participant of its own
     * @param mode           the loosest way it may store its changes
     * @param clientName     the name its client claims; not checked by anyone
     * @param lastUsed       when it last did work, or {@code null} if it never did
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "An agent that may work in a project; never a member, its rights are its person's.")
    public record ProjectAgent(@Schema(description = "The connection's id.") @NotNull UUID id,
                               @Schema(description = "The name the agent appears with.") @NotNull String name,
                               @Schema(description = "Whose agent it is.") @NotNull Person person,
                               @Schema(description = "Whether it appears as a participant of its own.")
                               boolean ownParticipant,
                               @Schema(description = "The loosest way it may store its changes.")
                               @NotNull AgentMode mode,
                               @Schema(description = "The name its client claims; not checked by anyone.")
                               @NotNull String clientName,
                               @Schema(description = "When it last did work: a tool call, a resource read or a "
                                       + "prompt; connecting and listing what it may use do not count. Absent if it "
                                       + "never did.")
                               @Nullable Instant lastUsed) {
    }

    /**
     * A project's agent switch.
     *
     * @param enabled whether agents may work in the project
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "A project's agent switch.")
    public record ProjectSwitch(@Schema(description = "Whether agents may work in the project.") boolean enabled) {
    }
}
