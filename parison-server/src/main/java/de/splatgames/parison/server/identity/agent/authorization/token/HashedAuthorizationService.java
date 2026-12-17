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

package de.splatgames.parison.server.identity.agent.authorization.token;

import de.splatgames.parison.server.identity.agent.authorization.AgentEndpoints;
import de.splatgames.parison.server.identity.agent.authorization.SignInEvents;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.function.UnaryOperator;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.OAuth2RefreshToken;
import org.springframework.security.oauth2.core.OAuth2Token;
import org.springframework.security.oauth2.core.endpoint.OAuth2ParameterNames;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationCode;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Keeps the sign-ins of agents with their credentials hashed, recognizes a replaced refresh token that comes back,
 * and keeps each person's waiting sign-ins few.
 *
 * <h2>Hashes, not credentials</h2>
 * Codes, access tokens and refresh tokens are stored as {@link TokenHashes#hash(String)}: whoever reads the database
 * gets nothing that works. A lookup hashes the presented credential and finds the row by the hash; the sign-in it
 * returns carries the presented credential in place of its hash, so the authorization server's own code, which
 * compares token values, works unchanged. Saving hashes every credential that is not a hash yet. The server's state of
 * a waiting sign-in is no credential (it only shows the person their own waiting sign-in) and is kept as it is.
 *
 * <p>A presented value is never taken for a hash: before anything is looked up, a refresh token must start with
 * {@value AgentEndpoints#REFRESH_TOKEN_PREFIX}, an access token with {@value AgentEndpoints#ACCESS_TOKEN_PREFIX}, and
 * a code (like any credential) may hold only the characters of base64url, which a stored hash, with its
 * {@value TokenHashes#PREFIX}, never does. So a hash read from the database or a backup opens nothing, whatever it is
 * presented as.
 *
 * <h2>Replayed refresh tokens</h2>
 * Every refresh replaces the refresh token; the replaced token's hash is remembered for the sign-in
 * ({@code agent_rotated_refresh}). When a remembered token is presented again, someone holds a copy: the whole
 * sign-in is removed, so the newest access and refresh token stop working too, the refresh is refused with
 * {@code invalid_grant}, and {@link SignInEvents#ended} records it.
 *
 * <p>Two refreshes with the same refresh token at the same moment are the same case: a refresh found by its token
 * carries the hash it was found by to {@link #save}, which locks the sign-in's row and stores the refresh only while
 * the sign-in still holds that token. The second of two racing refreshes waits for the first, finds the token
 * replaced, ends the sign-in and is refused with {@code invalid_grant}. So no two refreshes both receive working
 * tokens, and a stolen refresh token raced against its client ends the sign-in for both.
 *
 * <h2>Waiting sign-ins</h2>
 * Each sign-in's start is kept ({@code agent_sign_in}). When a person has more than the allowed number of sign-ins
 * waiting for their consent, the oldest ones are removed, so nobody can fill the table by starting sign-ins.
 *
 * <p>The service is thread-safe as far as its delegate is.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class HashedAuthorizationService implements OAuth2AuthorizationService {

    /**
     * The kind of token the server's state is stored as.
     */
    @NotNull
    private static final OAuth2TokenType STATE = new OAuth2TokenType(OAuth2ParameterNames.STATE);

    /**
     * The attribute under which a sign-in found by its refresh token carries that token's hash to {@link #save}; it
     * is never stored.
     */
    @NotNull
    static final String REFRESHED_FROM = "parison.agent.refreshed-from";

    /**
     * The longest value presented as a credential that is looked up at all.
     */
    private static final int LONGEST = 512;

    /**
     * Stores the rows.
     */
    @NotNull
    private final OAuth2AuthorizationService delegate;

    /**
     * Keeps the starts and the replaced refresh tokens.
     */
    @NotNull
    private final JdbcClient jdbc;

    /**
     * Records ended sign-ins.
     */
    @NotNull
    private final SignInEvents events;

    /**
     * Runs a refresh's rotation in one transaction.
     */
    @NotNull
    private final TransactionTemplate transaction;

    /**
     * The most sign-ins one person may have waiting.
     */
    private final int pendingPerPerson;

    /**
     * Creates the service.
     *
     * @param delegate         stores the rows
     * @param jdbc             keeps the starts and the replaced refresh tokens
     * @param events           records ended sign-ins
     * @param pendingPerPerson the most sign-ins one person may have waiting, at least one
     * @param transactions     runs a refresh's rotation in one transaction, on the delegate's database
     * @throws IllegalArgumentException if {@code pendingPerPerson} is below one
     */
    public HashedAuthorizationService(@NotNull final OAuth2AuthorizationService delegate,
                                      @NotNull final JdbcClient jdbc,
                                      @NotNull final SignInEvents events,
                                      final int pendingPerPerson,
                                      @NotNull final PlatformTransactionManager transactions) {
        if (pendingPerPerson < 1) {
            throw new IllegalArgumentException("At least one waiting sign-in per person");
        }
        this.delegate = Objects.requireNonNull(delegate, "delegate");
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
        this.events = Objects.requireNonNull(events, "events");
        this.pendingPerPerson = pendingPerPerson;
        this.transaction = new TransactionTemplate(Objects.requireNonNull(transactions, "transactions"));
    }

    /**
     * Saves a sign-in with its credentials hashed, remembers a replaced refresh token, and keeps the person's waiting
     * sign-ins within the limit.
     *
     * @param authorization the sign-in
     * @throws OAuth2AuthenticationException with {@code invalid_grant} if the sign-in was refreshed with a refresh
     *                                       token another refresh replaced first; the sign-in is ended
     */
    @Override
    public void save(@NotNull final OAuth2Authorization authorization) {
        final OAuth2Authorization stamped = map(authorization, TokenHashes::stored);
        final Object from = stamped.getAttribute(REFRESHED_FROM);
        final OAuth2Authorization hashed = from == null ? stamped : OAuth2Authorization.from(stamped)
                .attributes(attributes -> attributes.remove(REFRESHED_FROM)).build();
        final OAuth2Authorization.Token<OAuth2RefreshToken> after = hashed.getRefreshToken();
        if (from instanceof final String found && (after == null || !found.equals(after.getToken().getTokenValue()))) {
            if (!Boolean.TRUE.equals(this.transaction.execute(status -> this.rotate(found, hashed)))) {
                this.end(hashed.getId());
                throw new OAuth2AuthenticationException(OAuth2ErrorCodes.INVALID_GRANT);
            }
        } else {
            final OAuth2Authorization previous = this.delegate.findById(hashed.getId());
            final OAuth2Authorization.Token<OAuth2RefreshToken> before = previous == null ? null
                    : previous.getRefreshToken();
            if (before != null && (after == null || !before.getToken().getTokenValue().equals(
                    after.getToken().getTokenValue()))) {
                this.remember(before.getToken().getTokenValue(), hashed.getId());
            }
            this.delegate.save(hashed);
        }
        final boolean pending = isPending(hashed);
        final int updated = this.jdbc.sql("UPDATE agent_sign_in SET pending = :pending WHERE authorization_id = :id")
                .param("pending", pending).param("id", hashed.getId()).update();
        if (updated == 0) {
            this.jdbc.sql("INSERT INTO agent_sign_in (authorization_id, principal_name, created_at, pending) VALUES "
                    + "(:id, :person, :now, :pending)").param("id", hashed.getId())
                    .param("person", hashed.getPrincipalName()).param("now", Timestamp.from(Instant.now()))
                    .param("pending", pending).update();
            if (pending) {
                this.limitPending(hashed.getPrincipalName());
            }
        }
    }

    /**
     * Removes a sign-in with what is kept beside it.
     *
     * @param authorization the sign-in
     */
    @Override
    public void remove(@NotNull final OAuth2Authorization authorization) {
        this.delegate.remove(authorization);
        this.forget(authorization.getId());
    }

    /**
     * Finds a sign-in by its id, with its credentials as hashes.
     *
     * @param id the id
     * @return the sign-in, or {@code null}
     */
    @Nullable
    @Override
    public OAuth2Authorization findById(@NotNull final String id) {
        return this.delegate.findById(id);
    }

    /**
     * Finds a sign-in by a credential; a replaced refresh token ends its sign-in and finds nothing.
     *
     * @param token     the credential as presented, or the server's state
     * @param tokenType what kind of credential it is, or {@code null} for any
     * @return the sign-in with the presented credential in place of its hash, or {@code null}; {@code null} without a
     *         lookup for a value that cannot be a credential of the kind, a stored hash above all
     */
    @Nullable
    @Override
    public OAuth2Authorization findByToken(@NotNull final String token, @Nullable final OAuth2TokenType tokenType) {
        if (STATE.equals(tokenType)) {
            return this.delegate.findByToken(token, tokenType);
        }
        if (!presentable(token, tokenType)) {
            return null;
        }
        final String hash = TokenHashes.hash(token);
        final OAuth2Authorization found = this.delegate.findByToken(hash, tokenType);
        if (found != null) {
            final OAuth2Authorization presented = map(found, value -> value.equals(hash) ? token : value);
            if (!OAuth2TokenType.REFRESH_TOKEN.equals(tokenType)) {
                return presented;
            }
            return OAuth2Authorization.from(presented).attribute(REFRESHED_FROM, hash).build();
        }
        if (tokenType == null || OAuth2TokenType.REFRESH_TOKEN.equals(tokenType)) {
            this.endIfReplayed(hash);
        }
        return null;
    }

    /**
     * Tells whether a presented value can be a credential of the kind asked for at all, before anything is looked up.
     *
     * @param token     the presented value
     * @param tokenType the kind, or {@code null} for any
     * @return {@code false} for a stored hash, for anything outside base64url, and for a refresh or access token
     *         without its prefix
     */
    static boolean presentable(@NotNull final String token, @Nullable final OAuth2TokenType tokenType) {
        if (token.isEmpty() || token.length() > LONGEST || TokenHashes.isHash(token)) {
            return false;
        }
        for (int index = 0; index < token.length(); index++) {
            final char letter = token.charAt(index);
            if (!((letter >= 'A' && letter <= 'Z') || (letter >= 'a' && letter <= 'z')
                    || (letter >= '0' && letter <= '9') || letter == '-' || letter == '_')) {
                return false;
            }
        }
        if (OAuth2TokenType.REFRESH_TOKEN.equals(tokenType)) {
            return token.startsWith(AgentEndpoints.REFRESH_TOKEN_PREFIX);
        }
        if (OAuth2TokenType.ACCESS_TOKEN.equals(tokenType)) {
            return token.startsWith(AgentEndpoints.ACCESS_TOKEN_PREFIX);
        }
        return true;
    }

    /**
     * Stores a refreshed sign-in, but only while it still holds the refresh token the refresh was found by: the
     * sign-in's row is locked first, so of two refreshes with one token the second waits for the first and then finds
     * the token replaced.
     *
     * @param found     the hash of the refresh token the refresh was found by
     * @param refreshed the refreshed sign-in, hashed
     * @return {@code true} if it was stored; {@code false} if the sign-in is gone or holds another refresh token now
     */
    private boolean rotate(@NotNull final String found, @NotNull final OAuth2Authorization refreshed) {
        if (this.jdbc.sql("SELECT id FROM oauth2_authorization WHERE id = :id FOR UPDATE")
                .param("id", refreshed.getId()).query(String.class).list().isEmpty()) {
            return false;
        }
        final OAuth2Authorization current = this.delegate.findById(refreshed.getId());
        final OAuth2Authorization.Token<OAuth2RefreshToken> held = current == null ? null : current.getRefreshToken();
        if (held == null || !found.equals(held.getToken().getTokenValue())) {
            return false;
        }
        this.remember(found, refreshed.getId());
        this.delegate.save(refreshed);
        return true;
    }

    /**
     * Records a refresh token's hash as replaced.
     *
     * @param hash the hash
     * @param id   the sign-in
     */
    private void remember(@NotNull final String hash, @NotNull final String id) {
        this.jdbc.sql("DELETE FROM agent_rotated_refresh WHERE token_hash = :hash").param("hash", hash).update();
        this.jdbc.sql("INSERT INTO agent_rotated_refresh (token_hash, authorization_id, rotated_at) VALUES "
                + "(:hash, :id, :now)").param("hash", hash).param("id", id)
                .param("now", Timestamp.from(Instant.now())).update();
    }

    /**
     * Removes the sign-in of a replaced refresh token that came back.
     *
     * @param hash the token's hash
     */
    private void endIfReplayed(@NotNull final String hash) {
        final List<String> ids = this.jdbc.sql("SELECT authorization_id FROM agent_rotated_refresh WHERE token_hash = "
                + ":hash").param("hash", hash).query(String.class).list();
        for (final String id : ids) {
            this.end(id);
        }
    }

    /**
     * Ends a sign-in because one of its refresh tokens came back or was raced: removes it with what is kept beside it
     * and records the end.
     *
     * @param id the sign-in
     */
    private void end(@NotNull final String id) {
        final OAuth2Authorization ended = this.delegate.findById(id);
        this.forget(id);
        if (ended != null) {
            this.delegate.remove(ended);
            final Object connection = ended.getAttribute(AgentEndpoints.CONNECTION_ATTRIBUTE);
            this.events.ended(ended.getPrincipalName(), ended.getRegisteredClientId(),
                    connection instanceof final String text ? text : null);
        }
    }

    /**
     * Removes the oldest waiting sign-ins of a person beyond the limit.
     *
     * @param principalName the person's login name
     */
    private void limitPending(@NotNull final String principalName) {
        final List<String> waiting = this.jdbc.sql("SELECT authorization_id FROM agent_sign_in WHERE principal_name "
                + "= :person AND pending ORDER BY created_at DESC, authorization_id").param("person", principalName)
                .query(String.class).list();
        for (final String id : waiting.subList(Math.min(this.pendingPerPerson, waiting.size()), waiting.size())) {
            final OAuth2Authorization old = this.delegate.findById(id);
            if (old != null) {
                this.delegate.remove(old);
            }
            this.forget(id);
        }
    }

    /**
     * Forgets what is kept beside a sign-in.
     *
     * @param id the sign-in's id
     */
    private void forget(@NotNull final String id) {
        this.jdbc.sql("DELETE FROM agent_sign_in WHERE authorization_id = :id").param("id", id).update();
        this.jdbc.sql("DELETE FROM agent_rotated_refresh WHERE authorization_id = :id").param("id", id).update();
    }

    /**
     * Tells whether a sign-in still waits for the person's consent.
     *
     * @param authorization the sign-in
     * @return {@code true} if it has the server's state and neither a code nor an access token
     */
    private static boolean isPending(@NotNull final OAuth2Authorization authorization) {
        return authorization.getAttribute(OAuth2ParameterNames.STATE) != null
                && authorization.getToken(OAuth2AuthorizationCode.class) == null
                && authorization.getAccessToken() == null;
    }

    /**
     * Returns a sign-in whose code, access token and refresh token have their values mapped, everything else kept.
     *
     * @param authorization the sign-in
     * @param value         maps a token's value
     * @return the mapped sign-in
     */
    @NotNull
    static OAuth2Authorization map(@NotNull final OAuth2Authorization authorization,
                                   @NotNull final UnaryOperator<String> value) {
        final OAuth2Authorization.Builder builder = Copy.of(authorization);
        final OAuth2Authorization.Token<OAuth2AuthorizationCode> code = authorization.getToken(
                OAuth2AuthorizationCode.class);
        if (code != null) {
            final OAuth2AuthorizationCode token = code.getToken();
            copy(builder, new OAuth2AuthorizationCode(value.apply(token.getTokenValue()), token.getIssuedAt(),
                    token.getExpiresAt()), code);
        }
        final OAuth2Authorization.Token<OAuth2AccessToken> access = authorization.getAccessToken();
        if (access != null) {
            final OAuth2AccessToken token = access.getToken();
            copy(builder, new OAuth2AccessToken(token.getTokenType(), value.apply(token.getTokenValue()),
                    token.getIssuedAt(), token.getExpiresAt(), token.getScopes()), access);
        }
        final OAuth2Authorization.Token<OAuth2RefreshToken> refresh = authorization.getRefreshToken();
        if (refresh != null) {
            final OAuth2RefreshToken token = refresh.getToken();
            copy(builder, new OAuth2RefreshToken(value.apply(token.getTokenValue()), token.getIssuedAt(),
                    token.getExpiresAt()), refresh);
        }
        return builder.build();
    }

    /**
     * Adds a token with the metadata of the token it replaces.
     *
     * @param <T>      the type of the token
     * @param builder  the sign-in being built
     * @param token    the token
     * @param original the token it replaces, with its metadata
     */
    private static <T extends OAuth2Token> void copy(@NotNull final OAuth2Authorization.Builder builder,
                                                     @NotNull final T token,
                                                     @NotNull final OAuth2Authorization.Token<?> original) {
        builder.token(token, metadata -> metadata.putAll(original.getMetadata()));
    }

    /**
     * A builder that starts from a sign-in without its tokens.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Copy extends OAuth2Authorization.Builder {

        /**
         * Creates the builder.
         *
         * @param registeredClientId the client of the sign-in
         */
        private Copy(@NotNull final String registeredClientId) {
            super(registeredClientId);
        }

        /**
         * Starts a builder with everything of a sign-in but its tokens.
         *
         * @param authorization the sign-in
         * @return the builder
         */
        @NotNull
        static OAuth2Authorization.Builder of(@NotNull final OAuth2Authorization authorization) {
            return new Copy(authorization.getRegisteredClientId()).id(authorization.getId())
                    .principalName(authorization.getPrincipalName())
                    .authorizationGrantType(authorization.getAuthorizationGrantType())
                    .authorizedScopes(authorization.getAuthorizedScopes())
                    .attributes(attributes -> attributes.putAll(authorization.getAttributes()));
        }
    }
}
