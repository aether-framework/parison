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
package de.splatgames.parison.server.identity.agent.settings.service;

import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.identity.agent.authorization.client.RedirectAllowlist;
import de.splatgames.parison.server.identity.agent.service.connection.Callers;
import de.splatgames.parison.server.identity.agent.settings.dto.AgentSettingsViews;
import de.splatgames.parison.server.identity.agent.settings.persistence.SettingRows;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEventKind;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEvents;
import de.splatgames.parison.server.platform.settings.service.AgentSettings;
import de.splatgames.parison.server.platform.settings.service.ServerSettings;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reads and changes the agent settings an administrator sets beyond the two switches.
 *
 * <p>Every value is checked before anything is written, so a change with one bad value stores nothing; each change
 * that differs from the stored value goes to the security log as {@link SecurityEventKind#AGENTS_SWITCHED} with
 * {@code what} naming it ({@code registration}, {@code redirects}, {@code limits}).
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class AgentServerSettings {

    /**
     * The most entries the redirect allowlist may hold.
     */
    public static final int MAX_REDIRECTS = 50;

    /**
     * The fewest unused days before an agent expires: the notice goes out 14 days before, so one day more.
     */
    public static final int MIN_UNUSED_DAYS = 15;

    /**
     * The fewest characters one result may have: enough for every answer of Parison's own tools.
     */
    public static final int MIN_RESULT_CHARACTERS = 10_000;

    /**
     * The most characters one result may have.
     */
    public static final int MAX_RESULT_CHARACTERS = 10_000_000;

    /**
     * Knows the stored settings.
     */
    @NotNull
    private final ServerSettings settings;

    /**
     * Writes the settings.
     */
    @NotNull
    private final SettingRows rows;

    /**
     * Records changes in the security log.
     */
    @NotNull
    private final SecurityEvents events;

    /**
     * Tells the time of a change.
     */
    @NotNull
    private final Clock clock;

    /**
     * How many client programs one address may register per hour, from the server's configuration.
     */
    private final int registrationsPerHour;

    /**
     * Creates the service.
     *
     * @param settings             knows the stored settings
     * @param rows                 writes the settings
     * @param events               records changes in the security log
     * @param clock                tells the time of a change
     * @param registrationsPerHour how many client programs one address may register per hour
     */
    public AgentServerSettings(@NotNull final ServerSettings settings,
                               @NotNull final SettingRows rows,
                               @NotNull final SecurityEvents events,
                               @NotNull final Clock clock,
                               @Value("${parison.agents.registrations-per-hour:30}") final int registrationsPerHour) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.rows = Objects.requireNonNull(rows, "rows");
        this.events = Objects.requireNonNull(events, "events");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.registrationsPerHour = registrationsPerHour;
    }

    /**
     * Returns the settings.
     *
     * @param by     who asks; an administrator
     * @param origin the origin agents reach the server at, such as {@code https://parison.example.com}
     * @return the settings
     * @throws ApiException with status 403 if {@code by} is no administrator or an agent
     */
    @NotNull
    @Transactional(readOnly = true)
    public AgentSettingsViews.Settings settings(@NotNull final Actor by, @NotNull final String origin) {
        requireAdministrator(by);
        return view(this.settings.agents(), origin);
    }

    /**
     * Changes the settings.
     *
     * @param by     who changes them; an administrator
     * @param change what changes; absent values stay
     * @param origin the origin agents reach the server at
     * @return the settings after the change
     * @throws ApiException with status 403 if {@code by} is no administrator or an agent, 422 if a value is out of
     *                      range or an allowlist entry is no plain address
     */
    @NotNull
    @Transactional
    public AgentSettingsViews.Settings change(@NotNull final Actor by,
                                              @NotNull final AgentSettingsViews.Change change,
                                              @NotNull final String origin) {
        requireAdministrator(by);
        Objects.requireNonNull(change, "change");
        final List<String> allowlist = change.redirectAllowlist() == null ? null
                : allowlist(change.redirectAllowlist());
        final Integer calls = range(change.callsPerMinute(), 1, 100_000, "Calls per minute");
        final Integer writes = range(change.writesPerHour(), 1, 1_000_000, "Changes per hour");
        final Integer result = range(change.resultCharacters(), MIN_RESULT_CHARACTERS, MAX_RESULT_CHARACTERS,
                "The characters of one result");
        final Integer keyDays = range(change.keyLifetimeDays(), 1, 365, "The lifetime of a connection key in days");
        final Integer unusedDays = range(change.unusedExpiryDays(), MIN_UNUSED_DAYS, 3650,
                "The unused days before an agent expires");
        final AgentSettings before = this.settings.agents();
        final Instant now = this.clock.instant();
        final UUID person = by.person().id();
        final Boolean registration = change.selfRegistration();
        if (registration != null && registration != before.dynamicRegistration()) {
            this.rows.write(SettingRows.SELF_REGISTRATION, registration.toString(), now, person);
            this.events.event(SecurityEventKind.AGENTS_SWITCHED).actor(by.person()).detail("what", "registration")
                    .detail("on", registration).record();
        }
        if (allowlist != null && !allowlist.equals(before.redirectAllowlist())) {
            this.rows.write(SettingRows.REDIRECT_ALLOWLIST, String.join("\n", allowlist), now, person);
            this.events.event(SecurityEventKind.AGENTS_SWITCHED).actor(by.person()).detail("what", "redirects")
                    .detail("entries", allowlist.size()).record();
        }
        final List<String> limits = new ArrayList<>();
        if (calls != null && calls != before.callsPerMinute()) {
            this.rows.write(SettingRows.CALLS_PER_MINUTE, calls.toString(), now, person);
            limits.add("callsPerMinute");
        }
        if (writes != null && writes != before.writesPerHour()) {
            this.rows.write(SettingRows.WRITES_PER_HOUR, writes.toString(), now, person);
            limits.add("writesPerHour");
        }
        if (result != null && result != before.resultCharacters()) {
            this.rows.write(SettingRows.RESULT_CHARACTERS, result.toString(), now, person);
            limits.add("resultCharacters");
        }
        if (keyDays != null && !Duration.ofDays(keyDays).equals(before.keyLifetime())) {
            this.rows.write(SettingRows.KEY_LIFETIME, Duration.ofDays(keyDays).toString(), now, person);
            limits.add("keyLifetimeDays");
        }
        if (unusedDays != null && !Duration.ofDays(unusedDays).equals(before.unusedExpiry())) {
            this.rows.write(SettingRows.UNUSED_EXPIRY, Duration.ofDays(unusedDays).toString(), now, person);
            limits.add("unusedExpiryDays");
        }
        if (!limits.isEmpty()) {
            this.events.event(SecurityEventKind.AGENTS_SWITCHED).actor(by.person()).detail("what", "limits")
                    .detail("change", String.join(",", limits)).record();
        }
        return view(this.settings.agents(), origin);
    }

    /**
     * Returns what a person needs to connect an agent.
     *
     * @param by     who asks; any signed-in person
     * @param origin the origin agents reach the server at
     * @return whether agents and keys work, and the address
     * @throws ApiException with status 403 if {@code by} is an agent
     */
    @NotNull
    @Transactional(readOnly = true)
    public AgentSettingsViews.Connect connect(@NotNull final Actor by, @NotNull final String origin) {
        Callers.requirePerson(by);
        final AgentSettings agents = this.settings.agents();
        return new AgentSettingsViews.Connect(agents.agentsEnabled(), agents.connectionKeysAllowed(),
                address(origin));
    }

    /**
     * Builds the view of the settings.
     *
     * @param agents the settings
     * @param origin the origin agents reach the server at
     * @return the view
     */
    @NotNull
    private AgentSettingsViews.Settings view(@NotNull final AgentSettings agents, @NotNull final String origin) {
        return new AgentSettingsViews.Settings(agents.dynamicRegistration(), agents.redirectAllowlist(),
                agents.callsPerMinute(), agents.writesPerHour(), agents.resultCharacters(),
                (int) agents.keyLifetime().toDays(),
                (int) agents.unusedExpiry().toDays(), this.registrationsPerHour, address(origin),
                this.settings.publicUrl().map(URI::toString).orElse(null));
    }

    /**
     * Returns the address agents connect to.
     *
     * @param origin the origin agents reach the server at
     * @return the origin with {@code /mcp}
     */
    @NotNull
    private static String address(@NotNull final String origin) {
        return Objects.requireNonNull(origin, "origin") + "/mcp";
    }

    /**
     * Checks an allowlist: trimmed, without blank lines and doubles, at most {@link #MAX_REDIRECTS} entries, each one
     * an entry {@link RedirectAllowlist} accepts.
     *
     * @param entries the entries as sent
     * @return the entries in their stored form
     * @throws ApiException with status 422 naming the first bad entry
     */
    @NotNull
    private static List<String> allowlist(@NotNull final List<String> entries) {
        final LinkedHashSet<String> kept = new LinkedHashSet<>();
        for (final String entry : entries) {
            if (entry == null || entry.isBlank()) {
                continue;
            }
            final String trimmed = entry.strip();
            try {
                new RedirectAllowlist(List.of(trimmed));
            } catch (final IllegalArgumentException refused) {
                throw ApiException.invalid("The redirect address \"" + trimmed + "\" is not a plain http or https "
                        + "address, or has a * anywhere but in a final /*");
            }
            kept.add(trimmed);
        }
        if (kept.size() > MAX_REDIRECTS) {
            throw ApiException.invalid("The redirect allowlist holds at most " + MAX_REDIRECTS + " addresses");
        }
        return List.copyOf(kept);
    }

    /**
     * Checks that a value lies in a range.
     *
     * @param value the value, or {@code null} when it does not change
     * @param min   the least value
     * @param max   the greatest value
     * @param what  what the value is, for the refusal
     * @return the value
     * @throws ApiException with status 422 if the value lies outside the range
     */
    @Nullable
    private static Integer range(@Nullable final Integer value, final int min, final int max,
                                 @NotNull final String what) {
        if (value != null && (value < min || value > max)) {
            throw ApiException.invalid(what + " must be " + min + " to " + max);
        }
        return value;
    }

    /**
     * Refuses anyone but an administrator acting in person.
     *
     * @param by who asks
     * @throws ApiException with status 403 otherwise
     */
    private static void requireAdministrator(@NotNull final Actor by) {
        Callers.requirePerson(by);
        if (!Callers.isAdministrator(by)) {
            throw ApiException.forbidden("Only administrators change how agents are let in");
        }
    }
}
