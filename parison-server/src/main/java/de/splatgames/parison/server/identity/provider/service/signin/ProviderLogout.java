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

package de.splatgames.parison.server.identity.provider.service.signin;

import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.identity.account.service.signin.PasswordSignIn;
import de.splatgames.parison.server.identity.account.service.signin.SignInThrottle;
import de.splatgames.parison.server.identity.provider.persistence.ProviderSessionEntity;
import de.splatgames.parison.server.identity.provider.persistence.ProviderSessionRepository;
import de.splatgames.parison.server.identity.provider.persistence.SignInProviderEntity;
import de.splatgames.parison.server.identity.provider.persistence.SignInProviderRepository;
import de.splatgames.parison.server.identity.provider.service.ProviderKeys;
import de.splatgames.parison.server.identity.provider.service.ProviderType;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEventKind;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEvents;
import de.splatgames.parison.server.platform.settings.service.ServerSettings;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.time.Duration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Ends sign-ins through providers: when a provider says its session ended (back-channel logout), and when a person
 * signs out of Parison and the provider should end its session too.
 *
 * <h2>Back-channel logout</h2>
 * A provider posts a signed logout token to {@code /api/v1/sign-in/providers/{key}/back-channel-logout}.
 * {@link ProviderTokens#logoutToken} checks it. The token names the provider's session ({@code sid}), the person
 * ({@code sub}), or both; every browser sign-in through this provider that matches ends: its Parison session is
 * deleted from the session store, so its next request is signed out. The sign-ins are found through Parison's own
 * table and the session attribute {@link ProviderSessionMarker}, not through Spring Security's in-memory registry,
 * so they survive a restart and work with the session store's own cookie.
 *
 * <h2>Signing out of the provider too</h2>
 * When the provider is set to and offers an end-session endpoint, {@link #signOutAddress} returns the address the
 * browser goes to after Parison ended its session: the endpoint with the ID token as hint, the client id, and the
 * sign-in page as return address.
 *
 * <p>The service is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class ProviderLogout {

    /**
     * What the throttle and the security log call a back-channel logout.
     */
    private static final String LOGOUT = "back-channel-logout";

    /**
     * Stores the providers.
     */
    @NotNull
    private final SignInProviderRepository providers;

    /**
     * Stores the provider sign-ins.
     */
    @NotNull
    private final ProviderSessionRepository sessions;

    /**
     * Stores accounts.
     */
    @NotNull
    private final UserRepository users;

    /**
     * Checks logout tokens.
     */
    @NotNull
    private final ProviderTokens tokens;

    /**
     * Reads and deletes browser sessions; present in the web server only.
     */
    @NotNull
    private final ObjectProvider<FindByIndexNameSessionRepository<? extends Session>> store;

    /**
     * Knows the public address.
     */
    @NotNull
    private final ServerSettings settings;

    /**
     * Writes the security log.
     */
    @NotNull
    private final SecurityEvents events;

    /**
     * Holds back addresses that send tokens that do not check out.
     */
    @NotNull
    private final SignInThrottle throttle;

    /**
     * Runs the database part of a logout in its own transaction.
     */
    @NotNull
    private final TransactionTemplate transactions;

    /**
     * Creates the service.
     *
     * @param providers stores the providers
     * @param sessions  stores the provider sign-ins
     * @param users     stores accounts
     * @param tokens    checks logout tokens
     * @param store     reads and deletes browser sessions
     * @param settings  knows the public address
     * @param events    writes the security log
     * @param throttle  holds back addresses that send tokens that do not check out
     * @param transactions runs the database part of a logout in its own transaction
     * @throws NullPointerException if an argument is {@code null}
     */
    public ProviderLogout(@NotNull final SignInProviderRepository providers,
                          @NotNull final ProviderSessionRepository sessions,
                          @NotNull final UserRepository users,
                          @NotNull final ProviderTokens tokens,
                          @NotNull final ObjectProvider<FindByIndexNameSessionRepository<? extends Session>> store,
                          @NotNull final ServerSettings settings,
                          @NotNull final SecurityEvents events,
                          @NotNull final SignInThrottle throttle,
                          @NotNull final PlatformTransactionManager transactions) {
        this.providers = Objects.requireNonNull(providers, "providers");
        this.sessions = Objects.requireNonNull(sessions, "sessions");
        this.users = Objects.requireNonNull(users, "users");
        this.tokens = Objects.requireNonNull(tokens, "tokens");
        this.store = Objects.requireNonNull(store, "store");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.events = Objects.requireNonNull(events, "events");
        this.throttle = Objects.requireNonNull(throttle, "throttle");
        this.transactions = new TransactionTemplate(Objects.requireNonNull(transactions, "transactions"));
    }

    /**
     * Ends the sign-ins a provider's logout token names.
     *
     * <p>Anybody can call the logout address, so the work it costs is bounded: a provider that is unknown, turned
     * off or is Discord (which has no back-channel logout) is refused before anything is fetched; the token is checked
     * outside a database transaction, with keys {@link ProviderKeys} keeps; an address whose tokens keep failing
     * waits like a failed sign-in; and a failure is written to the security log once a minute per provider and
     * address, not once per request.
     *
     * @param key     the provider key
     * @param token   the logout token, or {@code null} if the request has none
     * @param address the network address of the request, or {@code null}
     * @return how many browser sessions ended
     * @throws ApiException with status 400 if there is no such provider, no token, or the token does not check out,
     *                      429 if the address sent too many tokens that did not check out
     */
    public int backChannel(@NotNull final String key, @Nullable final String token, @Nullable final String address) {
        final Duration wait = this.throttle.failureWait(LOGOUT, address);
        if (!wait.isZero()) {
            throw ApiException.tooManyRequests("Too many logout tokens from here did not check out; try again in "
                    + PasswordSignIn.words(wait), wait);
        }
        final SignInProviderEntity provider = this.providers.findByKey(key).orElse(null);
        if (provider == null) {
            // Made-up keys are counted, never logged: a log entry per key would let anybody fill the log.
            this.throttle.requestFailed(LOGOUT, address);
            throw badRequest("There is no sign-in provider " + key + " that takes back-channel logouts");
        }
        if (!provider.enabled() || !ProviderType.valueOf(provider.type()).openIdConnect()
                || provider.jwkSetUri() == null) {
            throw this.refused(key, address, "provider", "There is no sign-in provider " + key
                    + " that takes back-channel logouts");
        }
        if (token == null || token.isBlank()) {
            throw this.refused(key, address, "no-token", "The request carries no logout_token");
        }
        final Jwt checked;
        try {
            checked = this.tokens.logoutToken(provider, token);
        } catch (final JwtException | IllegalStateException exception) {
            throw this.refused(key, address, "invalid-token", "The logout token does not check out");
        }
        return Objects.requireNonNull(this.transactions.execute(status -> this.end(provider, checked)));
    }

    /**
     * Ends the browser sessions a checked logout token names.
     *
     * @param provider the provider
     * @param checked  the checked token
     * @return how many browser sessions ended
     */
    private int end(@NotNull final SignInProviderEntity provider, @NotNull final Jwt checked) {
        final String key = provider.key();
        final String sid = checked.getClaimAsString("sid");
        final String subject = checked.getSubject();
        final List<ProviderSessionEntity> found = sid != null
                ? this.sessions.findByProviderIdAndSid(provider.id(), sid).stream()
                        .filter(row -> subject == null || row.subject().equals(subject)).toList()
                : this.sessions.findByProviderIdAndSubject(provider.id(), Objects.requireNonNull(subject));
        final Map<UUID, Set<UUID>> byUser = new LinkedHashMap<>();
        for (final ProviderSessionEntity row : found) {
            byUser.computeIfAbsent(row.userId(), user -> new HashSet<>()).add(row.id());
        }
        int ended = 0;
        for (final Map.Entry<UUID, Set<UUID>> entry : byUser.entrySet()) {
            final Optional<UserEntity> user = this.users.findById(entry.getKey());
            if (user.isEmpty()) {
                continue;
            }
            final int count = this.end(user.get(), entry.getValue());
            ended += count;
            this.events.event(SecurityEventKind.SESSIONS_ENDED).subject(user.get()).detail("provider", key)
                    .detail("how", "back-channel-logout").detail("endedSessions", count).record();
        }
        this.sessions.deleteAll(found);
        return ended;
    }

    /**
     * Counts and, once a minute per provider and address, logs a refused logout, and builds its answer.
     *
     * @param key     the provider key
     * @param address the network address, or {@code null}
     * @param reason  why it was refused, for the security log
     * @param detail  the answer's detail
     * @return the {@code 400} answer
     */
    @NotNull
    private ApiException refused(@NotNull final String key,
                                 @Nullable final String address,
                                 @NotNull final String reason,
                                 @NotNull final String detail) {
        this.throttle.requestFailed(LOGOUT, address);
        if (this.throttle.firstRefusal(LOGOUT, key, address)) {
            this.events.event(SecurityEventKind.SIGN_IN_FAILED).detail("method", LOGOUT).detail("provider", key)
                    .detail("reason", reason).recordAlone();
        }
        return badRequest(detail);
    }

    /**
     * Returns where the browser goes to sign out of the provider too, for a session about to end.
     *
     * @param request the request of the session
     * @return the provider's end-session address, or empty if the session was not signed in through a provider that
     *         is set to sign out too
     */
    @NotNull
    @Transactional(readOnly = true)
    public Optional<String> signOutAddress(@NotNull final HttpServletRequest request) {
        final HttpSession session = request.getSession(false);
        if (session == null || !(session.getAttribute(ProviderSessionMarker.ATTRIBUTE)
                instanceof final ProviderSessionMarker marker)) {
            return Optional.empty();
        }
        return this.providers.findByKey(marker.provider())
                .filter(provider -> provider.providerLogout() && provider.endSessionUri() != null)
                .map(provider -> {
                    final UriComponentsBuilder address = UriComponentsBuilder.fromUriString(
                            Objects.requireNonNull(provider.endSessionUri()))
                            .queryParam("client_id", provider.clientId())
                            .queryParam("post_logout_redirect_uri", this.returnAddress(request));
                    if (marker.idToken() != null) {
                        address.queryParam("id_token_hint", marker.idToken());
                    }
                    return address.encode().build().toUriString();
                });
    }

    /**
     * Returns the address a provider sends the browser back to after signing it out: the sign-in page.
     *
     * @param request the request, whose address is used when the server's public address is not set
     * @return the address
     */
    @NotNull
    public String returnAddress(@NotNull final HttpServletRequest request) {
        return this.settings.publicUrl().map(Object::toString)
                .orElseGet(() -> ServletUriComponentsBuilder.fromContextPath(request).build().toUriString())
                + "/login";
    }

    /**
     * Ends the browser sessions of an account that carry one of some provider sign-ins.
     *
     * @param user    the account
     * @param signIns the ids of the provider sign-ins
     * @return how many sessions ended
     */
    private int end(@NotNull final UserEntity user, @NotNull final Set<UUID> signIns) {
        final FindByIndexNameSessionRepository<? extends Session> repository = this.store.getIfAvailable();
        if (repository == null) {
            return 0;
        }
        final Set<String> ids = repository.findByPrincipalName(user.username()).entrySet().stream()
                .filter(entry -> entry.getValue().getAttribute(ProviderSessionMarker.ATTRIBUTE)
                        instanceof final ProviderSessionMarker marker && signIns.contains(marker.id()))
                .map(Map.Entry::getKey).collect(Collectors.toSet());
        ids.forEach(repository::deleteById);
        return ids.size();
    }

    /**
     * Builds the answer to a logout request that cannot be followed.
     *
     * @param detail what is wrong
     * @return the exception, with status 400
     */
    @NotNull
    private static ApiException badRequest(@NotNull final String detail) {
        return ApiException.badRequest(detail);
    }
}
