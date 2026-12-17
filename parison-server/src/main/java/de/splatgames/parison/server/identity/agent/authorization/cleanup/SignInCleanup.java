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

package de.splatgames.parison.server.identity.agent.authorization.cleanup;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
import org.springframework.stereotype.Component;

/**
 * Removes the sign-ins and clients of agents that nobody can use any more.
 *
 * <p>Every run ({@code parison.agents.cleanup-cron}, every 15 minutes by default) removes:
 * <ul>
 *   <li>sign-ins still waiting for the person's consent after {@code parison.agents.pending-sign-in-age} (one hour
 *       by default): the person left the consent page;</li>
 *   <li>sign-ins whose code, access token and refresh token have all expired: nothing of them works any more;</li>
 *   <li>the remembered hashes of replaced refresh tokens older than the longest refresh token lives, and of sign-ins
 *       that are gone;</li>
 *   <li>clients registered more than a day ago that have no sign-in left: a client that never signed anybody in, or
 *       whose sign-ins all ended, registers again when it needs to.</li>
 * </ul>
 * A connection is never removed here; its tokens are. Sign-ins are removed through the authorization store, so what is
 * kept beside them goes too.
 *
 * <p>The component is thread-safe; runs do not overlap.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class SignInCleanup {

    /**
     * How long a client without sign-ins is kept after its registration.
     */
    @NotNull
    public static final Duration UNUSED_CLIENT = Duration.ofDays(1);

    /**
     * How long the hash of a replaced refresh token is remembered: the longest a refresh token lives.
     */
    @NotNull
    public static final Duration ROTATED_REFRESH = Duration.ofDays(30);

    /**
     * The sign-ins.
     */
    @NotNull
    private final OAuth2AuthorizationService authorizations;

    /**
     * The database.
     */
    @NotNull
    private final JdbcClient jdbc;

    /**
     * How long a sign-in may wait for consent.
     */
    @NotNull
    private final Duration pendingAge;

    /**
     * Creates the component.
     *
     * @param authorizations the sign-ins
     * @param jdbc           the database
     * @param pendingAge     how long a sign-in may wait for consent, from
     *                       {@code parison.agents.pending-sign-in-age}
     */
    public SignInCleanup(@NotNull final OAuth2AuthorizationService authorizations,
                         @NotNull final JdbcClient jdbc,
                         @NotNull @Value("${parison.agents.pending-sign-in-age:1h}") final Duration pendingAge) {
        this.authorizations = Objects.requireNonNull(authorizations, "authorizations");
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
        this.pendingAge = Objects.requireNonNull(pendingAge, "pendingAge");
    }

    /**
     * Runs the cleanup now; the scheduler calls it.
     */
    @Scheduled(cron = "${parison.agents.cleanup-cron:0 */15 * * * *}")
    public void run() {
        this.clean(Instant.now());
    }

    /**
     * Removes what nobody can use any more at a time.
     *
     * @param now the time to judge by
     * @return how many sign-ins and clients were removed
     */
    public synchronized int clean(@NotNull final Instant now) {
        final Timestamp at = Timestamp.from(now);
        final List<String> abandoned = this.jdbc.sql("SELECT authorization_id FROM agent_sign_in WHERE pending AND "
                + "created_at < :before").param("before", Timestamp.from(now.minus(this.pendingAge)))
                .query(String.class).list();
        final List<String> expired = this.jdbc.sql("SELECT id FROM oauth2_authorization WHERE state IS NULL AND "
                + "(authorization_code_expires_at IS NULL OR authorization_code_expires_at < :now) AND "
                + "(access_token_expires_at IS NULL OR access_token_expires_at < :now) AND "
                + "(refresh_token_expires_at IS NULL OR refresh_token_expires_at < :now)").param("now", at)
                .query(String.class).list();
        int removed = 0;
        for (final String id : concat(abandoned, expired)) {
            final OAuth2Authorization authorization = this.authorizations.findById(id);
            if (authorization != null) {
                this.authorizations.remove(authorization);
                removed++;
            } else {
                this.jdbc.sql("DELETE FROM agent_sign_in WHERE authorization_id = :id").param("id", id).update();
            }
        }
        this.jdbc.sql("DELETE FROM agent_rotated_refresh WHERE rotated_at < :before OR authorization_id NOT IN "
                + "(SELECT id FROM oauth2_authorization)").param("before", Timestamp.from(now.minus(ROTATED_REFRESH)))
                .update();
        removed += this.jdbc.sql("DELETE FROM oauth2_registered_client WHERE client_id_issued_at < :before AND id NOT "
                + "IN (SELECT registered_client_id FROM oauth2_authorization)")
                .param("before", Timestamp.from(now.minus(UNUSED_CLIENT))).update();
        return removed;
    }

    /**
     * Joins two lists of ids without repeating one.
     *
     * @param first  the first list
     * @param second the second list
     * @return the ids of both, each once
     */
    @NotNull
    private static List<String> concat(@NotNull final List<String> first, @NotNull final List<String> second) {
        return Stream.concat(first.stream(), second.stream()).distinct().toList();
    }
}
