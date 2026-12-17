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

package de.splatgames.parison.server.identity.agent.service.connection;

import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.ids.OrderedIds;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.history.revert.AgentRevert;
import de.splatgames.parison.server.content.history.revert.DocumentRevert;
import de.splatgames.parison.server.content.history.revert.DocumentStep;
import de.splatgames.parison.server.content.history.revert.RevertPreview;
import de.splatgames.parison.server.content.history.revert.RevertResult;
import de.splatgames.parison.server.content.history.revert.RevertScope;
import de.splatgames.parison.server.content.history.revert.RevertWindow;
import de.splatgames.parison.server.content.suggestion.service.Suggestions;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.identity.agent.dto.AgentViews;
import de.splatgames.parison.server.identity.agent.grant.AgentMode;
import de.splatgames.parison.server.identity.agent.grant.ConnectionGrant;
import de.splatgames.parison.server.identity.agent.grant.ProjectGrant;
import de.splatgames.parison.server.identity.agent.persistence.ConnectionRows;
import de.splatgames.parison.server.identity.agent.persistence.KeyRows;
import de.splatgames.parison.server.identity.agent.service.AgentConnection;
import de.splatgames.parison.server.identity.agent.service.AgentConnections;
import de.splatgames.parison.server.identity.agent.service.ConnectionChange;
import de.splatgames.parison.server.identity.agent.service.ConnectionPage;
import de.splatgames.parison.server.identity.agent.service.ConnectionRequest;
import de.splatgames.parison.server.identity.agent.service.RevokeResult;
import de.splatgames.parison.server.identity.agent.service.expiry.ConnectionExpiry;
import de.splatgames.parison.server.identity.agent.service.expiry.ExpiryNotice;
import de.splatgames.parison.server.identity.agent.service.signal.LiveSignals;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEventKind;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEvents;
import de.splatgames.parison.server.platform.settings.service.ServerSettings;
import de.splatgames.parison.server.workspace.project.service.ProjectRole;
import de.splatgames.parison.server.workspace.project.service.ProjectService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

/**
 * Keeps the agent connections: "which agents have I let in, and what may they do?".
 *
 * <h2>Rules</h2>
 * <ul>
 *   <li>A connection is made from its person's consent, while agents are switched on. Its name has 1 to
 *       {@value #LONGEST_NAME} characters after trimming; its grant names only projects the person reaches.</li>
 *   <li>Only its person changes it, and not once it is revoked. A change of grant or mode makes the projects of the
 *       old and the new grant check access again; a change of name or appearance takes the agent out of presence, so
 *       it comes back under its new name with its next call.</li>
 *   <li>Its person and administrators revoke it; revoking twice changes nothing. The revocation, with the end of its
 *       keys, commits before anything else, so it holds even if a follow-up fails. The follow-ups are its person's:
 *       undoing everything it did (which also rejects its open suggestions) and rejecting its open suggestions. Each
 *       runs as the person, in its own transaction, through the services that own history and suggestions; a server
 *       without one of them reports that follow-up as not run.</li>
 *   <li>A revoked connection leaves every document's presence, and its projects check access again, once the
 *       revocation commits.</li>
 *   <li>A use is recorded at most once a minute and withdraws a notice of expiry; connections nobody uses expire as
 *       {@link ConnectionExpiry} describes.</li>
 *   <li>Only administrators list every connection. An agent never manages connections; someone else's connection is
 *       answered as missing.</li>
 *   <li>Connecting, changing and revoking write the security log.</li>
 * </ul>
 *
 * <p>The service is thread-safe; changes to one connection lock its row and run one after the other.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class ConnectionService implements AgentConnections {

    /**
     * The longest name of an agent.
     */
    public static final int LONGEST_NAME = 128;

    /**
     * The most connections on one page of the overview.
     */
    public static final int MAX_PAGE = 200;

    /**
     * How long a recorded use stands for later ones.
     */
    @NotNull
    private static final Duration USE_GAP = Duration.ofMinutes(1);

    /**
     * How often a revert whose plan changed meanwhile is planned again.
     */
    private static final int REVERT_ATTEMPTS = 3;

    /**
     * Stores the connections.
     */
    @NotNull
    private final ConnectionRows rows;

    /**
     * Revokes the keys of a revoked connection.
     */
    @NotNull
    private final KeyRows keys;

    /**
     * Finds the persons.
     */
    @NotNull
    private final UserRepository users;

    /**
     * Tells whether a person reaches a project.
     */
    @NotNull
    private final ProjectService projects;

    /**
     * Reads whether agents are switched on.
     */
    @NotNull
    private final ServerSettings settings;

    /**
     * Writes the security log.
     */
    @NotNull
    private final SecurityEvents events;

    /**
     * Tells the live channel.
     */
    @NotNull
    private final LiveSignals signals;

    /**
     * Expires unused connections and tells when one expires.
     */
    @NotNull
    private final ConnectionExpiry expiry;

    /**
     * Undoes what an agent did, where the server has it.
     */
    @NotNull
    private final ObjectProvider<AgentRevert> reverts;

    /**
     * Rejects an agent's suggestions, where the server has them.
     */
    @NotNull
    private final ObjectProvider<Suggestions> suggestions;

    /**
     * Commits the revocation before its follow-ups.
     */
    @NotNull
    private final TransactionTemplate transactions;

    /**
     * Tells the time.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the service.
     *
     * @param rows         stores the connections
     * @param keys         revokes the keys of a revoked connection
     * @param users        finds the persons
     * @param projects     tells whether a person reaches a project
     * @param settings     reads whether agents are switched on
     * @param events       writes the security log
     * @param signals      tells the live channel
     * @param expiry       expires unused connections and tells when one expires
     * @param reverts      undoes what an agent did, where the server has it
     * @param suggestions  rejects an agent's suggestions, where the server has them
     * @param transactions commits the revocation before its follow-ups
     * @param clock        tells the time
     */
    public ConnectionService(@NotNull final ConnectionRows rows,
                             @NotNull final KeyRows keys,
                             @NotNull final UserRepository users,
                             @NotNull final ProjectService projects,
                             @NotNull final ServerSettings settings,
                             @NotNull final SecurityEvents events,
                             @NotNull final LiveSignals signals,
                             @NotNull final ConnectionExpiry expiry,
                             @NotNull final ObjectProvider<AgentRevert> reverts,
                             @NotNull final ObjectProvider<Suggestions> suggestions,
                             @NotNull final PlatformTransactionManager transactions,
                             @NotNull final Clock clock) {
        this.rows = Objects.requireNonNull(rows, "rows");
        this.keys = Objects.requireNonNull(keys, "keys");
        this.users = Objects.requireNonNull(users, "users");
        this.projects = Objects.requireNonNull(projects, "projects");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.events = Objects.requireNonNull(events, "events");
        this.signals = Objects.requireNonNull(signals, "signals");
        this.expiry = Objects.requireNonNull(expiry, "expiry");
        this.reverts = Objects.requireNonNull(reverts, "reverts");
        this.suggestions = Objects.requireNonNull(suggestions, "suggestions");
        this.transactions = new TransactionTemplate(Objects.requireNonNull(transactions, "transactions"));
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Creates a connection from the person's consent.
     *
     * @param request what the person consented to
     * @return the new connection
     * @throws ApiException with status 403 if agents are switched off, 404 if the person does not exist or is not
     *                      active, 422 if the name is not 1 to {@value #LONGEST_NAME} characters or the grant names a
     *                      project the person cannot reach
     */
    @NotNull
    @Override
    @Transactional
    public AgentConnection connect(@NotNull final ConnectionRequest request) {
        if (!this.settings.agents().agentsEnabled()) {
            throw ApiException.forbidden("Agents are switched off on this server");
        }
        final UserEntity person = this.users.findById(request.personId()).filter(UserEntity::active)
                .orElseThrow(() -> ApiException.notFound("There is no active person " + request.personId()));
        final String name = name(request.name());
        this.requireReachable(person, request.grant());
        final AgentConnection connection = new AgentConnection(UUID.fromString(OrderedIds.next(this.clock)),
                person.id(), request.clientId(), request.clientName(), request.redirectHost(), name,
                request.ownParticipant(), request.mode(), request.grant(), this.clock.instant(), null, null);
        this.rows.insert(connection, ExpiryNotice.fromRequest());
        this.events.event(SecurityEventKind.AGENT_CONNECTED).self(person).detail("connection", connection.id())
                .detail("client", connection.clientId()).detail("clientName", connection.clientName())
                .detail("redirectHost", connection.redirectHost()).detail("name", connection.name())
                .detail("mode", connection.mode()).record();
        return connection;
    }

    /**
     * Finds a connection, revoked or not.
     *
     * @param id the connection's id
     * @return the connection, or empty if there is none
     */
    @NotNull
    @Override
    @Transactional(readOnly = true)
    public Optional<AgentConnection> find(@NotNull final UUID id) {
        return this.rows.find(id).map(ConnectionRows.Stored::connection);
    }

    /**
     * Returns a person's connections.
     *
     * @param personId the person
     * @return the connections, newest first, revoked ones included
     */
    @NotNull
    @Override
    @Unmodifiable
    @Transactional(readOnly = true)
    public List<AgentConnection> of(@NotNull final UUID personId) {
        return this.rows.ofPerson(personId).stream().map(ConnectionRows.Stored::connection).toList();
    }

    /**
     * Returns one page of every connection, for administrators.
     *
     * @param by     who asks; an administrator
     * @param cursor the cursor of the page, or {@code null} for the first
     * @param limit  the most connections on the page, at most {@value #MAX_PAGE}
     * @return the page, newest connections first
     * @throws ApiException with status 400 if the cursor is not one this service gave out, 403 if {@code by} is not
     *                      an active administrator acting in person
     */
    @NotNull
    @Override
    @Transactional(readOnly = true)
    public ConnectionPage all(@NotNull final Actor by, @Nullable final String cursor, final int limit) {
        final List<ConnectionRows.Stored> page = this.page(by, cursor, limit);
        final int size = Math.clamp(limit, 1, MAX_PAGE);
        final boolean more = page.size() > size;
        final List<AgentConnection> connections = page.stream().limit(size).map(ConnectionRows.Stored::connection)
                .toList();
        return new ConnectionPage(connections, more ? connections.getLast().id().toString() : null);
    }

    /**
     * Changes a connection.
     *
     * @param by     who changes it; its person
     * @param id     the connection
     * @param change what changes; an absent part stays
     * @return the changed connection
     * @throws ApiException with status 403 if {@code by} is an agent, 404 if the connection is not {@code by}'s, 409
     *                      if it is revoked, 422 if the name is not 1 to {@value #LONGEST_NAME} characters or the
     *                      grant names a project the person cannot reach
     */
    @NotNull
    @Override
    @Transactional
    public AgentConnection change(@NotNull final Actor by,
                                  @NotNull final UUID id,
                                  @NotNull final ConnectionChange change) {
        Callers.requirePerson(by);
        final AgentConnection old = this.rows.lock(id).map(ConnectionRows.Stored::connection)
                .filter(found -> Callers.isOwner(by, found)).orElseThrow(() -> Callers.missing(id));
        if (old.isRevoked()) {
            throw ApiException.conflict("The agent " + old.name() + " is revoked; connect it again");
        }
        final String name = change.name() == null ? old.name() : name(change.name());
        final boolean ownParticipant = change.ownParticipant() == null ? old.ownParticipant() : change.ownParticipant();
        final AgentMode mode = change.mode() == null ? old.mode() : change.mode();
        final ConnectionGrant grant = change.grant() == null ? old.grant() : change.grant();
        final List<String> changed = new ArrayList<>();
        if (!name.equals(old.name())) {
            changed.add("name");
        }
        if (ownParticipant != old.ownParticipant()) {
            changed.add("appearance");
        }
        if (mode != old.mode()) {
            changed.add("mode");
        }
        if (!grant.equals(old.grant())) {
            this.requireReachable(by.person(), grant);
            changed.add("grant");
        }
        if (changed.isEmpty()) {
            return old;
        }
        this.rows.change(id, name, ownParticipant, mode, grant, changed.contains("grant") ? this.clock.instant()
                : null);
        this.events.event(SecurityEventKind.AGENT_CHANGED).self(by.person()).detail("connection", id)
                .detail("changed", String.join(",", changed)).detail("name", name).detail("mode", mode).record();
        if (changed.contains("grant") || changed.contains("mode")) {
            final Set<UUID> touched = new LinkedHashSet<>(projectsOf(old.grant()));
            touched.addAll(projectsOf(grant));
            this.signals.accessChanged(touched);
        }
        if (changed.contains("name") || changed.contains("appearance")) {
            this.signals.gone(List.of(id));
        }
        return this.rows.find(id).map(ConnectionRows.Stored::connection).orElseThrow();
    }

    /**
     * Revokes a connection, with its optional follow-ups.
     *
     * @param by                who revokes it; its person or an administrator
     * @param id                the connection
     * @param undo              whether to undo everything the agent did, as far as nobody built on it
     * @param rejectSuggestions whether to reject the agent's open suggestions
     * @return what revoking did
     * @throws ApiException with status 403 if {@code by} is an agent, 404 if {@code by} is neither the connection's
     *                      person nor an administrator, 422 if an administrator asks for a follow-up of someone else's
     *                      connection
     */
    @NotNull
    @Override
    public RevokeResult revoke(@NotNull final Actor by,
                               @NotNull final UUID id,
                               final boolean undo,
                               final boolean rejectSuggestions) {
        return this.revokeWithReport(by, id, undo, rejectSuggestions).result();
    }

    /**
     * Revokes a connection, with its optional follow-ups, and reports the follow-ups this server cannot run.
     *
     * @param by                who revokes it; its person or an administrator
     * @param id                the connection
     * @param undo              whether to undo everything the agent did, as far as nobody built on it
     * @param rejectSuggestions whether to reject the agent's open suggestions
     * @return what revoking did
     * @throws ApiException with status 403 if {@code by} is an agent, 404 if {@code by} is neither the connection's
     *                      person nor an administrator, 422 if an administrator asks for a follow-up of someone else's
     *                      connection
     */
    @NotNull
    public Revocation revokeWithReport(@NotNull final Actor by,
                                       @NotNull final UUID id,
                                       final boolean undo,
                                       final boolean rejectSuggestions) {
        Callers.requirePerson(by);
        final Instant now = this.clock.instant();
        final Revoked revoked = Objects.requireNonNull(this.transactions.execute(status -> {
            final AgentConnection connection = this.rows.lock(id).map(ConnectionRows.Stored::connection)
                    .filter(found -> Callers.isOwner(by, found) || Callers.isAdministrator(by))
                    .orElseThrow(() -> Callers.missing(id));
            if ((undo || rejectSuggestions) && !Callers.isOwner(by, connection)) {
                throw ApiException.invalid("Only the agent's person can undo what it did or reject its suggestions");
            }
            final boolean revokedNow = this.rows.revoke(id, now);
            if (revokedNow) {
                this.keys.revokeAll(id, now);
                this.signals.gone(List.of(id));
                this.signals.accessChanged(projectsOf(connection.grant()));
            }
            return new Revoked(this.rows.find(id).map(ConnectionRows.Stored::connection).orElseThrow(), revokedNow);
        }));
        final AgentConnection connection = revoked.connection();
        final Set<Revocation.FollowUp> notRun = EnumSet.noneOf(Revocation.FollowUp.class);
        int undone = 0;
        int leftAlone = 0;
        int rejected = 0;
        try {
            if (undo || rejectSuggestions) {
                final Actor person = Actor.of(by.person());
                if (undo) {
                    final AgentRevert revert = this.reverts.getIfAvailable();
                    if (revert == null) {
                        notRun.add(Revocation.FollowUp.UNDO);
                    } else {
                        final Undone counts = undo(revert, person, id);
                        undone = counts.undone();
                        leftAlone = counts.leftAlone();
                        rejected += counts.rejected();
                    }
                }
                if (rejectSuggestions) {
                    final Suggestions open = this.suggestions.getIfAvailable();
                    if (open == null) {
                        notRun.add(Revocation.FollowUp.REJECT_SUGGESTIONS);
                    } else {
                        rejected += open.rejectAll(person, id);
                    }
                }
            }
        } finally {
            if (revoked.now()) {
                this.recordRevoked(by, connection, undo, rejectSuggestions, undone, rejected);
            }
        }
        return new Revocation(new RevokeResult(connection, undone, leftAlone, rejected), notRun);
    }

    /**
     * Sets the language a connection's expiry notice is emailed in.
     *
     * @param by       who sets it; the connection's person
     * @param id       the connection
     * @param language {@code en}, {@code de} or {@code ja}
     * @throws ApiException with status 403 if {@code by} is an agent, 404 if the connection is not {@code by}'s, 422
     *                      if the language is none of those
     */
    @Transactional
    public void language(@NotNull final Actor by, @NotNull final UUID id, @NotNull final String language) {
        Callers.requirePerson(by);
        final String chosen = ExpiryNotice.language(language);
        if (chosen == null || !chosen.equals(language.strip())) {
            throw ApiException.invalid("A notice is written in en, de or ja");
        }
        if (this.rows.find(id).filter(found -> Callers.isOwner(by, found.connection())).isEmpty()) {
            throw Callers.missing(id);
        }
        this.rows.language(id, chosen);
    }

    /**
     * Records that a connection made a call; at most one use a minute is written, and a use withdraws a notice of
     * expiry. A revoked connection is not touched.
     *
     * @param id the connection
     * @param at when
     */
    @Override
    @Transactional
    public void touch(@NotNull final UUID id, @NotNull final Instant at) {
        this.rows.touch(id, at, at.minus(USE_GAP));
    }

    /**
     * Records the notices of expiry that are due, then expires the connections whose notice ran out.
     *
     * @param now the current time
     * @return how many connections expired
     */
    @Override
    public int expireUnused(@NotNull final Instant now) {
        this.expiry.notice(now);
        return this.expiry.expire(now);
    }

    /**
     * Returns a person's agents as the agents page shows them.
     *
     * @param by who asks, in person
     * @return the agents, newest first, revoked ones included
     * @throws ApiException with status 403 if {@code by} is an agent
     */
    @NotNull
    @Unmodifiable
    @Transactional(readOnly = true)
    public List<AgentViews.Agent> agents(@NotNull final Actor by) {
        Callers.requirePerson(by);
        final List<ConnectionRows.Stored> stored = this.rows.ofPerson(by.person().id());
        final Map<UUID, ConnectionRows.Usage> usage = this.rows.usage(stored.stream()
                .map(found -> found.connection().id()).toList());
        final Instant now = this.clock.instant();
        return stored.stream().map(found -> this.view(found, usage, now)).toList();
    }

    /**
     * Returns one of a person's agents as the agents page shows it.
     *
     * @param by who asks, in person
     * @param id the connection
     * @return the agent
     * @throws ApiException with status 403 if {@code by} is an agent, 404 if the connection is not {@code by}'s
     */
    @NotNull
    @Transactional(readOnly = true)
    public AgentViews.Agent agent(@NotNull final Actor by, @NotNull final UUID id) {
        Callers.requirePerson(by);
        final ConnectionRows.Stored stored = this.rows.find(id).filter(found -> Callers.isOwner(by, found.connection()))
                .orElseThrow(() -> Callers.missing(id));
        return this.view(stored, this.rows.usage(List.of(id)), this.clock.instant());
    }

    /**
     * Returns one page of every connection as the administrators' overview shows it.
     *
     * @param by     who asks; an active administrator acting in person
     * @param cursor the cursor of the page, or {@code null} for the first
     * @param limit  the most connections on the page, at most {@value #MAX_PAGE}
     * @return the page, newest connections first
     * @throws ApiException with status 400 if the cursor is not one this service gave out, 403 if {@code by} is not
     *                      an administrator
     */
    @NotNull
    @Transactional(readOnly = true)
    public AgentViews.OverviewPage overview(@NotNull final Actor by, @Nullable final String cursor, final int limit) {
        final List<ConnectionRows.Stored> page = this.page(by, cursor, limit);
        final int size = Math.clamp(limit, 1, MAX_PAGE);
        final List<AgentConnection> connections = page.stream().limit(size).map(ConnectionRows.Stored::connection)
                .toList();
        final Map<UUID, ConnectionRows.Usage> usage = this.rows.usage(connections.stream().map(AgentConnection::id)
                .toList());
        final Map<UUID, UserEntity> people = this.users.findAllById(connections.stream()
                .map(AgentConnection::personId).collect(Collectors.toSet())).stream()
                .collect(Collectors.toMap(UserEntity::id, user -> user));
        final List<AgentViews.Overview> views = connections.stream().map(connection -> {
            final UserEntity person = people.get(connection.personId());
            final ConnectionRows.Usage used = usage.getOrDefault(connection.id(), ConnectionRows.Usage.NONE);
            return new AgentViews.Overview(connection.id(), connection.name(), person == null ? null
                    : new AgentViews.Person(person.username(), person.displayName()), client(connection),
                    connection.created(), used.lastWork(), connection.revoked(), used.calls(), used.changes());
        }).toList();
        return new AgentViews.OverviewPage(views, page.size() > size ? connections.getLast().id().toString() : null);
    }

    /**
     * Lists the agents that may work in a project: not revoked, granted the project, and of a person who still reaches
     * it.
     *
     * @param by        who asks; someone who reaches the project, in person
     * @param projectId the project
     * @return the agents, newest first
     * @throws ApiException with status 403 if {@code by} is an agent, 404 if {@code by} cannot reach the project
     */
    @NotNull
    @Unmodifiable
    @Transactional(readOnly = true)
    public List<AgentViews.ProjectAgent> projectAgents(@NotNull final Actor by, @NotNull final UUID projectId) {
        Callers.requirePerson(by);
        this.projects.require(projectId, by.person(), ProjectRole.VIEWER);
        final List<AgentConnection> granted = this.rows.liveIn(projectId).stream()
                .map(ConnectionRows.Stored::connection)
                .sorted(Comparator.comparing(AgentConnection::created).reversed()).toList();
        final Map<UUID, UserEntity> people = this.users.findAllById(granted.stream().map(AgentConnection::personId)
                .collect(Collectors.toSet())).stream().filter(UserEntity::active)
                .filter(person -> this.projects.roleOf(projectId, person).isPresent())
                .collect(Collectors.toMap(UserEntity::id, person -> person));
        final Map<UUID, ConnectionRows.Usage> usage = this.rows.usage(granted.stream().map(AgentConnection::id)
                .toList());
        return granted.stream().filter(connection -> people.containsKey(connection.personId())).map(connection -> {
            final UserEntity person = people.get(connection.personId());
            return new AgentViews.ProjectAgent(connection.id(), connection.name(),
                    new AgentViews.Person(person.username(), person.displayName()), connection.ownParticipant(),
                    connection.mode(), connection.clientName(), usage.getOrDefault(connection.id(),
                    ConnectionRows.Usage.NONE).lastWork());
        }).toList();
    }

    /**
     * Shows a connection as its own API does.
     *
     * @param connection the connection
     * @return the view, with its use
     */
    @NotNull
    public AgentViews.Agent view(@NotNull final AgentConnection connection) {
        return this.view(this.rows.find(connection.id()).orElse(new ConnectionRows.Stored(connection, null, null)),
                this.rows.usage(List.of(connection.id())), this.clock.instant());
    }

    /**
     * Reads a grant from a request body.
     *
     * @param json the grant's JSON
     * @return the grant
     * @throws ApiException with status 422 if it is not a grant
     */
    @NotNull
    public static ConnectionGrant grant(@NotNull final JsonNode json) {
        try {
            return ConnectionGrant.CODEC.parse(JsonNodeOps.INSTANCE, json)
                    .getOrThrow(problem -> ApiException.invalid("The grant is not valid: " + problem));
        } catch (final IllegalArgumentException exception) {
            throw ApiException.invalid("The grant is not valid: " + exception.getMessage());
        }
    }

    /**
     * Reads one page of every connection after checking who asks.
     *
     * @param by     who asks
     * @param cursor the cursor of the page, or {@code null} for the first
     * @param limit  the most connections on the page
     * @return up to one more connection than the page holds, which tells whether another page follows
     * @throws ApiException with status 400 for a bad cursor, 403 if {@code by} is not an administrator
     */
    @NotNull
    private List<ConnectionRows.Stored> page(@NotNull final Actor by, @Nullable final String cursor, final int limit) {
        if (!Callers.isAdministrator(by)) {
            throw ApiException.forbidden("Only administrators see every agent");
        }
        final UUID before;
        try {
            before = cursor == null || cursor.isBlank() ? null : UUID.fromString(cursor);
        } catch (final IllegalArgumentException exception) {
            throw ApiException.badRequest("The cursor " + cursor + " is not one this server gave out");
        }
        return this.rows.page(before, Math.clamp(limit, 1, MAX_PAGE) + 1);
    }

    /**
     * Shows a connection.
     *
     * @param stored the connection with its notice
     * @param usage  the use of connections
     * @param now    the current time
     * @return the view
     */
    @NotNull
    private AgentViews.Agent view(@NotNull final ConnectionRows.Stored stored,
                                  @NotNull final Map<UUID, ConnectionRows.Usage> usage,
                                  @NotNull final Instant now) {
        final AgentConnection connection = stored.connection();
        final ConnectionRows.Usage used = usage.getOrDefault(connection.id(), ConnectionRows.Usage.NONE);
        final JsonNode grant = ConnectionGrant.CODEC.encodeStart(JsonNodeOps.INSTANCE, connection.grant())
                .getOrThrow(problem -> new IllegalStateException("A grant always encodes: " + problem));
        return new AgentViews.Agent(connection.id(), connection.name(), client(connection),
                connection.ownParticipant(), connection.mode(), grant, connection.created(), used.lastWork(),
                connection.revoked(), this.expiry.expiresAt(stored, now).orElse(null),
                !connection.isRevoked() && stored.expiryNoticed() != null,
                Objects.requireNonNullElse(stored.noticeLanguage(), "en"), used.calls(), used.changes(),
                used.openSuggestions());
    }

    /**
     * Refuses a grant that names a project the person cannot reach.
     *
     * @param person the person
     * @param grant  the grant
     * @throws ApiException with status 422 naming the first such project
     */
    private void requireReachable(@NotNull final UserEntity person, @NotNull final ConnectionGrant grant) {
        for (final ProjectGrant project : grant.projects()) {
            if (this.projects.roleOf(project.project(), person).isEmpty()) {
                throw ApiException.invalid("The grant names the project " + project.projectId()
                        + ", which you cannot reach");
            }
        }
    }

    /**
     * Undoes everything an agent did, as far as nobody built on it, planning again when the plan changed meanwhile.
     *
     * @param revert undoes
     * @param person the agent's person
     * @param id     the connection
     * @return what was undone
     * @throws ApiException with status 409 if the plan kept changing
     */
    @NotNull
    private static Undone undo(@NotNull final AgentRevert revert, @NotNull final Actor person, @NotNull final UUID id) {
        final RevertScope scope = new RevertScope(id, RevertWindow.ALL, null);
        RevertPreview preview = revert.preview(person, scope);
        for (int attempt = 0; attempt < REVERT_ATTEMPTS; attempt++) {
            if (preview.documents().isEmpty() && preview.suggestionsToReject() == 0) {
                return new Undone(0, 0, 0);
            }
            final RevertResult result = revert.run(person, scope, preview.token());
            if (result.ran()) {
                int undone = 0;
                int left = 0;
                for (final DocumentRevert document : result.documents()) {
                    undone += document.undone() + (int) document.steps().stream().filter(DocumentStep::undone)
                            .count();
                    left += document.left().size() + (int) document.steps().stream().filter(step -> !step.undone())
                            .count();
                }
                return new Undone(undone, left, result.rejectedSuggestions());
            }
            preview = Objects.requireNonNull(result.fresh());
        }
        throw ApiException.conflict("The agent is revoked, but what it did kept changing while it was undone; undo "
                + "it again from its history");
    }

    /**
     * Records a revocation in the security log, in a transaction of its own.
     *
     * @param by                who revoked
     * @param connection        the connection
     * @param undo              whether undoing was asked for
     * @param rejectSuggestions whether rejecting suggestions was asked for
     * @param undone            how many changes were undone
     * @param rejected          how many suggestions were rejected
     */
    private void recordRevoked(@NotNull final Actor by,
                               @NotNull final AgentConnection connection,
                               final boolean undo,
                               final boolean rejectSuggestions,
                               final int undone,
                               final int rejected) {
        this.events.event(SecurityEventKind.AGENT_REVOKED).actor(by.person())
                .subject(this.users.findById(connection.personId()).orElse(null))
                .detail("connection", connection.id()).detail("name", connection.name()).detail("reason", "revoked")
                .detail("undone", undo ? undone : null)
                .detail("rejectedSuggestions", undo || rejectSuggestions ? rejected : null).recordAlone();
    }

    /**
     * Returns the projects a grant names.
     *
     * @param grant the grant
     * @return the projects
     */
    @NotNull
    private static List<UUID> projectsOf(@NotNull final ConnectionGrant grant) {
        return grant.projects().stream().map(ProjectGrant::project).toList();
    }

    /**
     * Checks and trims an agent's name.
     *
     * @param name the name
     * @return the name, trimmed
     * @throws ApiException with status 422 if it is not 1 to {@value #LONGEST_NAME} characters after trimming
     */
    @NotNull
    private static String name(@Nullable final String name) {
        final String trimmed = name == null ? "" : name.strip();
        if (trimmed.isEmpty() || trimmed.length() > LONGEST_NAME) {
            throw ApiException.invalid("An agent's name has 1 to " + LONGEST_NAME + " characters");
        }
        return trimmed;
    }

    /**
     * Shows a connection's client.
     *
     * @param connection the connection
     * @return the client
     */
    @NotNull
    private static AgentViews.Client client(@NotNull final AgentConnection connection) {
        return new AgentViews.Client(connection.clientId(), connection.clientName(), connection.redirectHost());
    }

    /**
     * A connection after the revoking transaction.
     *
     * @param connection the connection, revoked
     * @param now        whether this call revoked it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Revoked(@NotNull AgentConnection connection, boolean now) {
    }

    /**
     * What undoing an agent's work did.
     *
     * @param undone    the changes undone
     * @param leftAlone the changes left because someone changed the place since
     * @param rejected  the suggestions rejected
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Undone(int undone, int leftAlone, int rejected) {
    }
}
