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

package de.splatgames.parison.server.identity.account.service.signin;

import de.splatgames.parison.server.common.ids.OrderedIds;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.common.web.Names;
import de.splatgames.parison.server.identity.account.persistence.ApiTokenEntity;
import de.splatgames.parison.server.identity.account.persistence.ApiTokenRepository;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEventKind;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEvents;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Creates, lists, revokes and checks personal API tokens.
 *
 * <p>A token is {@value #PREFIX} followed by 43 characters of URL-safe Base64 for 256 random bits. It is returned once,
 * when it is created; the server keeps only its SHA-256 hash, so a token that is lost must be replaced. A token acts
 * for its user with the user's rights and stops working while the user is disabled.
 *
 * <p>Every public method runs in its own transaction. The service is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class TokenService {

    /**
     * The start of every token, so tokens are easy to recognize, for example by secret scanners.
     */
    public static final String PREFIX = "pat_";

    /**
     * The number of characters of a token kept as its visible prefix.
     */
    private static final int VISIBLE_LENGTH = 12;

    /**
     * The random source of tokens.
     */
    private static final SecureRandom RANDOM = new SecureRandom();

    /**
     * Stores tokens.
     */
    @NotNull
    private final ApiTokenRepository tokens;

    /**
     * Stores accounts.
     */
    @NotNull
    private final UserRepository users;

    /**
     * Writes the security log.
     */
    @NotNull
    private final SecurityEvents events;

    /**
     * The source of timestamps.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the service.
     *
     * @param tokens stores tokens
     * @param users  stores accounts
     * @param events writes the security log
     * @param clock  the source of timestamps
     * @throws NullPointerException if an argument is {@code null}
     */
    public TokenService(@NotNull final ApiTokenRepository tokens,
                        @NotNull final UserRepository users,
                        @NotNull final SecurityEvents events,
                        @NotNull final Clock clock) {
        this.tokens = Objects.requireNonNull(tokens, "tokens");
        this.users = Objects.requireNonNull(users, "users");
        this.events = Objects.requireNonNull(events, "events");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Creates a token for a user.
     *
     * @param user the user the token acts for
     * @param name the name the user gives it, or {@code null} if the request has none
     * @return the stored token and its text, which is never shown again
     * @throws ApiException with status 422 if the name breaks a rule of {@link Names}
     */
    @NotNull
    @Transactional
    public CreatedToken create(@NotNull final UserEntity user, @Nullable final String name) {
        final String checked = Names.require("token name", name);
        final byte[] secret = new byte[32];
        RANDOM.nextBytes(secret);
        final String token = PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(secret);
        final ApiTokenEntity stored = this.tokens.save(new ApiTokenEntity(UUID.fromString(OrderedIds.next(this.clock)),
                user.id(), checked, hash(token), token.substring(0, VISIBLE_LENGTH), this.clock.instant()));
        this.events.event(SecurityEventKind.TOKEN_CREATED).self(user).detail("token", checked).record();
        return new CreatedToken(stored, token);
    }

    /**
     * Returns the tokens of a user.
     *
     * @param user the user
     * @return the tokens, oldest first
     */
    @NotNull
    @Transactional(readOnly = true)
    public List<ApiTokenEntity> list(@NotNull final UserEntity user) {
        return this.tokens.findByUserIdOrderByCreatedAtAsc(user.id());
    }

    /**
     * Revokes a token of a user.
     *
     * @param user    the user
     * @param tokenId the token
     * @throws ApiException with status 404 if the user has no such token
     */
    @Transactional
    public void revoke(@NotNull final UserEntity user, @NotNull final UUID tokenId) {
        final ApiTokenEntity token = this.tokens.findById(tokenId).filter(found -> found.userId().equals(user.id()))
                .orElseThrow(() -> ApiException.notFound("You have no token " + tokenId));
        this.tokens.delete(token);
        this.events.event(SecurityEventKind.TOKEN_REVOKED).self(user).detail("token", token.name()).record();
    }

    /**
     * Revokes every token of a user, for example after a password change that asked for it.
     *
     * @param user  the user whose tokens go
     * @param actor who revokes them, or {@code null} on the host
     * @return the number of revoked tokens
     */
    @Transactional
    public int revokeAll(@NotNull final UserEntity user, @Nullable final UserEntity actor) {
        final int revoked = Math.toIntExact(this.tokens.deleteByUserId(user.id()));
        if (revoked > 0) {
            this.events.event(SecurityEventKind.TOKEN_REVOKED).actor(actor).subject(user).detail("count", revoked)
                    .record();
        }
        return revoked;
    }

    /**
     * Returns the enabled user a token acts for, with the token's name, and records the use.
     *
     * @param token the token text from a request
     * @return the user and the token name, or empty if the token is unknown or its user is not active
     */
    @NotNull
    @Transactional
    public Optional<Authenticated> authenticate(@NotNull final String token) {
        if (!token.startsWith(PREFIX)) {
            return Optional.empty();
        }
        return this.tokens.findByTokenHash(hash(token)).flatMap(stored -> {
            stored.markUsed(this.clock.instant());
            return this.users.findById(stored.userId()).filter(UserEntity::active)
                    .map(user -> new Authenticated(user, stored.name()));
        });
    }

    /**
     * Returns the SHA-256 hash of a token as lower-case hex digits.
     *
     * @param token the token text
     * @return 64 hex digits
     */
    @NotNull
    static String hash(@NotNull final String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (final NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is required by every Java runtime", exception);
        }
    }

    /**
     * The result of a successful token check.
     *
     * @param user      the enabled user the token acts for
     * @param tokenName the name the user gave the token
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Authenticated(@NotNull UserEntity user, @NotNull String tokenName) {
    }

    /**
     * A token that was just created.
     *
     * @param token the stored token
     * @param text  the token text, shown once
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record CreatedToken(@NotNull ApiTokenEntity token, @NotNull String text) {
    }
}
