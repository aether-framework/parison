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
import de.splatgames.parison.server.identity.account.service.signin.LinkPurpose;
import de.splatgames.parison.server.identity.account.service.signin.OneTimeLinks;
import de.splatgames.parison.server.identity.agent.authorization.AgentEndpoints;
import de.splatgames.parison.server.identity.provider.persistence.SignInProviderEntity;
import de.splatgames.parison.server.identity.provider.persistence.SignInProviderRepository;
import de.splatgames.parison.server.identity.provider.service.DatabaseClientRegistrationRepository;
import de.splatgames.parison.server.identity.provider.service.ProviderClaims;
import de.splatgames.parison.server.identity.provider.service.ProviderHttp;
import de.splatgames.parison.server.identity.provider.service.ProviderTest;
import de.splatgames.parison.server.identity.provider.service.ProviderTests;
import de.splatgames.parison.server.identity.provider.service.ProviderType;
import de.splatgames.parison.server.identity.secondfactor.service.BrowserSignIn;
import de.splatgames.parison.server.identity.secondfactor.service.SecondFactors;
import de.splatgames.parison.server.identity.secondfactor.service.SessionlessStore;
import de.splatgames.parison.server.identity.secondfactor.service.SignInSteps;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEventKind;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEvents;
import de.splatgames.parison.server.platform.settings.service.ServerSettings;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.Serializable;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.FactorGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.authentication.OAuth2LoginAuthenticationProvider;
import org.springframework.security.oauth2.client.authentication.OAuth2LoginAuthenticationToken;
import org.springframework.security.oauth2.client.endpoint.RestClientAuthorizationCodeTokenResponseClient;
import org.springframework.security.oauth2.client.oidc.authentication.OidcAuthorizationCodeAuthenticationProvider;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserService;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.userinfo.DefaultOAuth2UserService;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationExchange;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationResponse;
import org.springframework.security.oauth2.core.endpoint.OAuth2ParameterNames;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

/**
 * Runs a sign-in through a provider: sends the browser to the provider and takes its answer.
 *
 * <h2>The flow</h2>
 * <ol>
 *   <li>{@link #start} builds the authorization request with Spring Security's resolver: a random {@code state},
 *       PKCE, and for OpenID Connect a nonce. The request is kept in the browser's session, so only the browser that
 *       started a sign-in can finish it. What the sign-in is for ({@link Intent}) travels with it, on the server.</li>
 *   <li>The provider sends the browser back to the provider's own redirect address, where {@link #finish} takes the
 *       kept request by its {@code state}, checks that the answer belongs to this provider, and when the answer names
 *       an issuer ({@code iss}, RFC 9207) that it is this provider's; a provider that always names it must name
 *       it.</li>
 *   <li>Spring Security exchanges the code (with the PKCE verifier) and checks the ID token ({@link ProviderTokens}:
 *       signature, issuer, audience, time, nonce), or for Discord reads {@code /users/@me}. Tokens stay on the server;
 *       only what the provider said about the person ({@link ProviderClaims}) is used.</li>
 *   <li>What happens next depends on the intent, and every outcome sends the browser back to a page of the shell
 *       with {@code ?problem=} and the reason when it was refused ({@link ProviderRefusal}).</li>
 * </ol>
 *
 * <h2>Intents</h2>
 * <ul>
 *   <li>{@link Intent#SIGN_IN}: {@link ProviderAccounts#signIn} finds or creates the account; the browser is signed in
 *       with {@code FACTOR_AUTHORIZATION_CODE}. The provider's second factor stands for Parison's: a provider sign-in
 *       never asks for a local second step.</li>
 *   <li>{@link Intent#JOIN}: an invitation is accepted by connecting the provider account, inside the invitation's
 *       redemption, and the browser is signed in.</li>
 *   <li>{@link Intent#CONNECT}: the signed-in person connects a provider account.</li>
 *   <li>{@link Intent#CONFIRM}: the signed-in person confirms it is them by signing in at the provider again (the
 *       provider is asked to ask for the person's credentials anew); the confirmation counts as a fresh factor.</li>
 *   <li>{@link Intent#TEST}: an administrator tries a provider, turned on or not; nothing is signed in or connected,
 *       and what the provider said is kept by {@link ProviderTests} for every administrator to read.</li>
 * </ul>
 *
 * <p>Connecting and confirming return to the page that started them ({@link ReturnPath}, {@code /account} when none
 * was given), so that page can carry on with what asked for the confirmation. A sign-in refused because an account
 * has the provider's verified address keeps that address in the browser's session for {@link #matched}: the person
 * who just proved it at the provider may read it once; nobody else, and the security log never holds it.
 *
 * <p>The service is thread-safe; the state of a sign-in lives in the browser's session.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class ProviderSignIn {

    /**
     * The path below which sign-ins start and return.
     */
    public static final String BASE = "/api/v1/sign-in/providers";

    /**
     * How recently a confirmation through a provider must have made the person sign in there.
     */
    public static final Duration CONFIRM_WINDOW = Duration.ofMinutes(2);

    /**
     * The attribute of the authorization request that holds the intent.
     */
    private static final String INTENT = "parison.intent";

    /**
     * The attribute of the authorization request that holds the signed-in account.
     */
    private static final String USER = "parison.user";

    /**
     * The attribute of the authorization request that holds an invitation's token.
     */
    private static final String TOKEN = "parison.token";

    /**
     * The attribute of the authorization request that holds the agent's sign-in to continue, for
     * {@link Intent#SIGN_IN}.
     */
    private static final String NEXT = "parison.next";

    /**
     * The attribute of the authorization request that holds the checked return path.
     */
    private static final String RETURN = "parison.return";

    /**
     * The session attribute that holds the verified address of a sign-in refused for an existing account.
     */
    private static final String MATCHED = "parison.provider.matched";

    /**
     * The page connecting and confirming return to when no return path was given.
     */
    private static final String ACCOUNT = "/account";

    /**
     * The name the authorization request is kept under until the provider answers.
     */
    private static final String AUTHORIZATION = "parison.provider.authorization";

    /**
     * The attribute of an authorization request that says when the sign-in started, in epoch milliseconds.
     */
    private static final String STARTED = "parison.started";

    /**
     * Stores the providers.
     */
    @NotNull
    private final SignInProviderRepository providers;

    /**
     * Builds the client registrations.
     */
    @NotNull
    private final DatabaseClientRegistrationRepository registrations;

    /**
     * Checks ID tokens.
     */
    @NotNull
    private final ProviderTokens tokens;

    /**
     * Connects to providers.
     */
    @NotNull
    private final ProviderHttp http;

    /**
     * Finds and connects accounts.
     */
    @NotNull
    private final ProviderAccounts accounts;

    /**
     * Redeems invitations.
     */
    @NotNull
    private final OneTimeLinks links;

    /**
     * Signs browsers in.
     */
    @NotNull
    private final BrowserSignIn browser;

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
     * Keeps the results of test sign-ins.
     */
    @NotNull
    private final ProviderTests tests;

    /**
     * The source of timestamps.
     */
    @NotNull
    private final Clock clock;

    /**
     * Continues a sign-in with the person's own second factor.
     */
    @NotNull
    private final SignInSteps steps;

    /**
     * Knows the server's public address.
     */
    @NotNull
    private final ServerSettings settings;

    /**
     * Tells whether an account signs in through providers only.
     */
    @NotNull
    private final SecondFactors factors;

    /**
     * Keeps the sign-ins of browsers without a session.
     */
    @NotNull
    private final SessionlessStore sessionless;

    /**
     * Creates the service.
     *
     * @param providers     stores the providers
     * @param registrations builds the client registrations
     * @param tokens        checks ID tokens
     * @param http          connects to providers
     * @param accounts      finds and connects accounts
     * @param links         redeems invitations
     * @param browser       signs browsers in
     * @param users         stores accounts
     * @param events        writes the security log
     * @param tests         keeps the results of test sign-ins
     * @param clock         the source of timestamps
     * @param steps         continues a sign-in with the person's own second factor
     * @param settings      knows the server's public address
     * @param factors       tells whether an account signs in through providers only
     * @param sessionless   keeps the sign-ins of browsers without a session
     * @throws NullPointerException if an argument is {@code null}
     */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public ProviderSignIn(@NotNull final SignInProviderRepository providers,
                          @NotNull final DatabaseClientRegistrationRepository registrations,
                          @NotNull final ProviderTokens tokens,
                          @NotNull final ProviderHttp http,
                          @NotNull final ProviderAccounts accounts,
                          @NotNull final OneTimeLinks links,
                          @NotNull final BrowserSignIn browser,
                          @NotNull final UserRepository users,
                          @NotNull final SecurityEvents events,
                          @NotNull final ProviderTests tests,
                          @NotNull final Clock clock,
                          @NotNull final SignInSteps steps,
                          @NotNull final ServerSettings settings,
                          @NotNull final SecondFactors factors,
                          @NotNull final SessionlessStore sessionless) {
        this.providers = Objects.requireNonNull(providers, "providers");
        this.registrations = Objects.requireNonNull(registrations, "registrations");
        this.tokens = Objects.requireNonNull(tokens, "tokens");
        this.http = Objects.requireNonNull(http, "http");
        this.accounts = Objects.requireNonNull(accounts, "accounts");
        this.links = Objects.requireNonNull(links, "links");
        this.browser = Objects.requireNonNull(browser, "browser");
        this.users = Objects.requireNonNull(users, "users");
        this.events = Objects.requireNonNull(events, "events");
        this.tests = Objects.requireNonNull(tests, "tests");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.steps = Objects.requireNonNull(steps, "steps");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.factors = Objects.requireNonNull(factors, "factors");
        this.sessionless = Objects.requireNonNull(sessionless, "sessionless");
    }

    /**
     * Starts a sign-in: keeps the authorization request (in the browser's session, or for a browser without one in
     * {@link SessionlessStore}) and returns where to send the browser.
     *
     * @param key      the provider key
     * @param intent   what the sign-in is for
     * @param user     the signed-in account for {@link Intent#CONNECT}, {@link Intent#CONFIRM} and
     *                 {@link Intent#TEST}, otherwise {@code null}
     * @param token    the invitation's token for {@link Intent#JOIN}, otherwise {@code null}
     * @param returnTo the page {@link Intent#CONNECT} and {@link Intent#CONFIRM} return to, or {@code null} for
     *                 {@code /account}; for {@link Intent#SIGN_IN} the agent's sign-in to continue after signing in,
     *                 kept only when it is one ({@link AgentEndpoints#isSignInReturn(String)}); ignored otherwise
     * @param request  the request, whose session keeps the authorization request
     * @param response the response
     * @return the provider's authorization address with the request's parameters
     * @throws ApiException with status 404 if there is no provider with the key, 409 if it is turned off (except for
     *                      a test) or the server's public address is not set, 422 if the return path could lead
     *                      anywhere but a page of this server
     */
    @NotNull
    public URI start(@NotNull final String key,
                     @NotNull final Intent intent,
                     @Nullable final UserEntity user,
                     @Nullable final String token,
                     @Nullable final String returnTo,
                     @NotNull final HttpServletRequest request,
                     @NotNull final HttpServletResponse response) {
        final String back = intent == Intent.CONNECT || intent == Intent.CONFIRM ? ReturnPath.checked(returnTo)
                : null;
        final String next = intent == Intent.SIGN_IN && returnTo != null && AgentEndpoints.isSignInReturn(returnTo)
                ? returnTo : null;
        final SignInProviderEntity provider = this.providers.findByKey(key)
                .orElseThrow(() -> ApiException.notFound("There is no sign-in provider " + key));
        if (!provider.enabled() && intent != Intent.TEST) {
            throw ApiException.conflict(provider.label() + " is turned off for signing in");
        }
        this.requireAddress();
        final long started = this.clock.millis();
        final DefaultOAuth2AuthorizationRequestResolver resolver = new DefaultOAuth2AuthorizationRequestResolver(
                this.registrations, BASE);
        resolver.setAuthorizationRequestCustomizer(builder -> {
            builder.attributes(attributes -> {
                attributes.put(INTENT, intent.name());
                attributes.put(STARTED, Long.toString(started));
                if (user != null) {
                    attributes.put(USER, user.id().toString());
                }
                if (token != null) {
                    attributes.put(TOKEN, token);
                }
                if (back != null) {
                    attributes.put(RETURN, back);
                }
                if (next != null) {
                    attributes.put(NEXT, next);
                }
            });
            if (intent == Intent.CONFIRM && !ProviderType.DISCORD.name().equals(provider.type())) {
                builder.additionalParameters(parameters -> {
                    parameters.put("prompt", "login");
                    parameters.put("max_age", "0");
                });
            }
        });
        final OAuth2AuthorizationRequest authorization = Objects.requireNonNull(resolver.resolve(request, key));
        this.sessionless.keep(request, response, AUTHORIZATION, authorization);
        return URI.create(authorization.getAuthorizationRequestUri());
    }

    /**
     * Tells whether provider sign-ins can start: the server's public address must be set, since it is the only
     * trustworthy source of the address the provider sends the person back to.
     *
     * @return {@code true} if it is set
     */
    public boolean addressSet() {
        return this.settings.publicUrl().isPresent();
    }

    /**
     * Refuses while the server's public address is not set.
     *
     * @throws ApiException with status 409 if it is not set
     */
    private void requireAddress() {
        if (!this.addressSet()) {
            throw ApiException.conflict("Set the server's public address in Server settings first; a sign-in "
                    + "provider needs it to send people back here");
        }
    }

    /**
     * Takes the authorization request a provider's answer belongs to, once.
     *
     * @param request the request with the answer's {@code state}
     * @return the authorization request, or {@code null} if none is kept or its state differs
     */
    @Nullable
    private OAuth2AuthorizationRequest takeAuthorization(@NotNull final HttpServletRequest request) {
        final String state = request.getParameter(OAuth2ParameterNames.STATE);
        final OAuth2AuthorizationRequest kept = this.sessionless.take(request, AUTHORIZATION,
                OAuth2AuthorizationRequest.class).orElse(null);
        return kept == null || state == null || !state.equals(kept.getState()) ? null : kept;
    }

    /**
     * Takes a provider's answer and finishes the sign-in.
     *
     * @param key      the provider key from the redirect address
     * @param request  the request with the answer's parameters
     * @param response the response
     * @return the page of the shell to send the browser to, such as {@code /} or
     *         {@code /login?provider=keycloak&problem=unknown}
     */
    @NotNull
    public String finish(@NotNull final String key,
                         @NotNull final HttpServletRequest request,
                         @NotNull final HttpServletResponse response) {
        final OAuth2AuthorizationRequest authorization = this.takeAuthorization(request);
        if (authorization == null) {
            // Anybody can call this address; without a sign-in of this browser there is nothing to log.
            return problem("/login", key, ProviderRefusal.Reason.EXPIRED);
        }
        final Intent intent = Intent.valueOf(Objects.requireNonNull(
                (String) authorization.getAttribute(INTENT)));
        final String token = authorization.getAttribute(TOKEN);
        final String userId = authorization.getAttribute(USER);
        final String stored = authorization.getAttribute(RETURN);
        final String back = stored != null && ReturnPath.safe(stored) ? stored : ACCOUNT;
        final String keptNext = authorization.getAttribute(NEXT);
        final String next = keptNext != null && AgentEndpoints.isSignInReturn(keptNext) ? keptNext : null;
        ProviderClaims claims = null;
        try {
            if (!key.equals(authorization.getAttribute(OAuth2ParameterNames.REGISTRATION_ID))) {
                throw this.failed(key, "The answer came back to another provider's address");
            }
            final SignInProviderEntity provider = this.providers.findByKey(key)
                    .orElseThrow(() -> this.failed(key, "The provider is gone"));
            if (!provider.enabled() && intent != Intent.TEST) {
                throw new ProviderRefusal(ProviderRefusal.Reason.OFF, "The provider is turned off");
            }
            final Answer answer = this.authenticate(provider, authorization, request);
            claims = answer.claims();
            final ProviderClaims said = claims;
            return switch (intent) {
                case SIGN_IN -> {
                    this.requireSecondFactor(provider, answer);
                    final UserEntity user = this.accounts.signIn(provider, said);
                    this.signInBrowser(provider, user, answer, request, response);
                    yield next != null ? next : "/";
                }
                case JOIN -> {
                    this.requireSecondFactor(provider, answer);
                    final UserEntity user = this.join(provider, said, Objects.requireNonNull(token), request);
                    this.accounts.signedIn(provider, user, said);
                    this.signInBrowser(provider, user, answer, request, response);
                    yield "/";
                }
                case CONNECT -> {
                    final UserEntity user = this.signedIn(userId);
                    this.accounts.bind(user, provider, said, "account");
                    yield ReturnPath.with(back, "connected=" + encode(key));
                }
                case CONFIRM -> {
                    final UserEntity user = this.signedIn(userId);
                    this.accounts.requireOwn(user, provider, said);
                    this.requireFresh(provider, user, answer, authorization);
                    this.browser.confirm(BrowserSignIn.factor(FactorGrantedAuthority.AUTHORIZATION_CODE_AUTHORITY,
                            this.clock.instant()), request, response);
                    yield ReturnPath.with(back, "confirmed=" + encode(key));
                }
                case TEST -> {
                    final UserEntity tester = this.signedIn(userId);
                    final ProviderAccounts.Preview preview = this.accounts.preview(provider, said);
                    this.tests.keep(provider, tester, new ProviderTest(key, this.clock.instant(), null, null, said,
                            preview));
                    yield "/server/sign-in?provider=" + encode(key) + "&test=done";
                }
            };
        } catch (final ProviderRefusal refusal) {
            return switch (intent) {
                case SIGN_IN -> {
                    keepMatched(request, key, refusal, claims);
                    yield problem("/login", key, refusal.reason()) + (next != null ? "&next=" + encode(next) : "");
                }
                case JOIN -> problem("/join/" + encode(Objects.requireNonNullElse(token, "")), key,
                        refusal.reason());
                case CONNECT, CONFIRM -> problem(back, key, refusal.reason());
                case TEST -> {
                    this.keepFailedTest(key, userId, new ProviderTest(key, this.clock.instant(),
                            refusal.reason().code(), refusal.getMessage(), null, null));
                    yield problem("/server/sign-in", key, refusal.reason()) + "&test=done";
                }
            };
        }
    }

    /**
     * Returns, once, the verified address of this browser's last sign-in with a provider that was refused because an
     * account here has that address.
     *
     * <p>The browser that signed in at the provider proved the address there, so it is told which address it was:
     * the person then knows which of their accounts to sign in to. The address is forgotten when it is read, and it
     * is never written anywhere else.
     *
     * @param key     the provider key
     * @param request the request
     * @return the address, or empty if this browser has none for the provider
     */
    @NotNull
    public Optional<String> matched(@NotNull final String key, @NotNull final HttpServletRequest request) {
        final HttpSession session = request.getSession(false);
        if (session == null || !(session.getAttribute(MATCHED) instanceof final Matched matched)
                || !matched.provider().equals(key)) {
            return Optional.empty();
        }
        session.removeAttribute(MATCHED);
        return Optional.of(matched.email());
    }

    /**
     * Exchanges the code and reads what the provider says about the person.
     *
     * @param provider      the provider
     * @param authorization the kept authorization request
     * @param request       the request with the answer
     * @return what the provider said, and its ID token
     * @throws ProviderRefusal if the answer does not check out or the person canceled
     */
    @NotNull
    private Answer authenticate(@NotNull final SignInProviderEntity provider,
                                        @NotNull final OAuth2AuthorizationRequest authorization,
                                        @NotNull final HttpServletRequest request) {
        this.requireIssuer(provider, request.getParameter("iss"));
        final String error = request.getParameter(OAuth2ParameterNames.ERROR);
        final String state = request.getParameter(OAuth2ParameterNames.STATE);
        if (error != null) {
            throw new ProviderRefusal("access_denied".equals(error) ? ProviderRefusal.Reason.CANCELED
                    : ProviderRefusal.Reason.FAILED, "The provider answered " + error);
        }
        final String code = request.getParameter(OAuth2ParameterNames.CODE);
        if (code == null || code.isEmpty()) {
            throw this.failed(provider.key(), "The answer carries no code");
        }
        final OAuth2AuthorizationResponse answer = OAuth2AuthorizationResponse.success(code).state(state)
                .redirectUri(authorization.getRedirectUri()).build();
        final ClientRegistration registration = this.registrations.registration(provider);
        final OAuth2LoginAuthenticationToken attempt = new OAuth2LoginAuthenticationToken(registration,
                new OAuth2AuthorizationExchange(authorization, answer));
        final RestClientAuthorizationCodeTokenResponseClient tokenClient =
                new RestClientAuthorizationCodeTokenResponseClient();
        tokenClient.setRestClient(this.http.tokenClient());
        final DefaultOAuth2UserService userService = new DefaultOAuth2UserService();
        userService.setRestOperations(this.http.operations());
        final OAuth2LoginAuthenticationToken result;
        try {
            if (ProviderType.valueOf(provider.type()).openIdConnect()) {
                final OidcUserService oidcUsers = new OidcUserService();
                oidcUsers.setOauth2UserService(userService);
                final OidcAuthorizationCodeAuthenticationProvider oidc =
                        new OidcAuthorizationCodeAuthenticationProvider(tokenClient, oidcUsers);
                oidc.setJwtDecoderFactory(this.tokens);
                result = (OAuth2LoginAuthenticationToken) oidc.authenticate(attempt);
            } else {
                result = (OAuth2LoginAuthenticationToken) new OAuth2LoginAuthenticationProvider(tokenClient,
                        userService).authenticate(attempt);
            }
        } catch (final OAuth2AuthenticationException exception) {
            throw this.failed(provider.key(), "The sign-in did not check out: "
                    + exception.getError().getErrorCode());
        } catch (final ProviderHttp.ProviderHttpException | IllegalStateException
                       | org.springframework.web.client.RestClientException exception) {
            throw this.failed(provider.key(), "The provider could not be asked: " + exception.getClass()
                    .getSimpleName());
        }
        if (result == null || result.getPrincipal() == null) {
            throw this.failed(provider.key(), "The provider sent no person");
        }
        if (result.getPrincipal() instanceof final OidcUser oidc) {
            final OidcIdToken token = oidc.getIdToken();
            return new Answer(this.claims(provider, result), token.getTokenValue(),
                    Objects.requireNonNullElse(token.getAuthenticationMethods(), List.<String>of()),
                    token.getAuthenticationContextClass(), token.getAuthenticatedAt());
        }
        return new Answer(this.claims(provider, result), null, List.of(), null, null);
    }

    /**
     * Reads what the provider said about the person.
     *
     * @param provider the provider
     * @param result   the checked sign-in
     * @return the claims
     */
    @NotNull
    private ProviderClaims claims(@NotNull final SignInProviderEntity provider,
                                  @NotNull final OAuth2LoginAuthenticationToken result) {
        final OAuth2User principal = Objects.requireNonNull(result.getPrincipal());
        final Map<String, Object> claims = principal.getAttributes();
        final ProviderType type = ProviderType.valueOf(provider.type());
        if (principal instanceof final OidcUser oidc) {
            final String issuer = Objects.requireNonNull(oidc.getIdToken().getIssuer()).toString();
            final boolean entra = type == ProviderType.ENTRA;
            final String subject = entra && ProviderClaims.text(claims.get("oid")) != null
                    ? Objects.requireNonNull(ProviderClaims.text(claims.get("oid"))) : oidc.getSubject();
            final List<String> groups = new ArrayList<>(ProviderClaims.texts(claims.get(
                    Objects.requireNonNullElse(provider.groupsClaim(), "groups"))));
            if (entra) {
                groups.addAll(ProviderClaims.texts(claims.get("roles")));
                final String tenant = ProviderClaims.text(claims.get("tid"));
                if (tenant == null || !tenant.equalsIgnoreCase(homeTenant(provider))) {
                    // Another tenant's administrators choose its group names and app roles; they never match a
                    // name the studio set up unless it names that tenant.
                    groups.replaceAll(group -> Objects.requireNonNullElse(tenant, "?") + "/" + group);
                }
            }
            final String email = ProviderClaims.text(claims.get("email"));
            return new ProviderClaims(issuer, subject, email == null ? null : email.toLowerCase(Locale.ROOT),
                    !entra && ProviderClaims.yes(claims.get("email_verified")), ProviderClaims.text(claims.get(
                    "name")), ProviderClaims.text(claims.get("preferred_username")), groups,
                    ProviderClaims.text(claims.get("tid")), oidc.getIdToken().getClaimAsString("sid"), true,
                    ProviderClaims.text(claims));
        }
        final String subject = Objects.requireNonNull(ProviderClaims.text(claims.get("id")), "id");
        final String email = ProviderClaims.text(claims.get("email"));
        boolean member = true;
        final List<String> groups = new ArrayList<>();
        if (provider.guildId() != null) {
            final Optional<JsonNode> membership = this.guildMember(provider,
                    Objects.requireNonNull(result.getAccessToken()).getTokenValue());
            member = membership.isPresent();
            membership.ifPresent(found -> found.path("roles").forEach(role -> groups.add(role.asString())));
        }
        final String global = ProviderClaims.text(claims.get("global_name"));
        return new ProviderClaims(provider.issuer(), subject, email == null ? null : email.toLowerCase(Locale.ROOT),
                ProviderClaims.yes(claims.get("verified")), global, ProviderClaims.text(claims.get("username")),
                groups, null, null, member, ProviderClaims.text(claims));
    }

    /**
     * Returns the Entra ID tenant whose groups and app roles count as they are: the tenant the sign-in goes to when it
     * names one by id, otherwise the first allowed tenant.
     *
     * @param provider the Entra ID provider
     * @return the tenant id
     */
    @NotNull
    static String homeTenant(@NotNull final SignInProviderEntity provider) {
        final String tenant = provider.tenant();
        if (tenant != null && provider.allowedTenants().contains(tenant.toLowerCase(Locale.ROOT))) {
            return tenant.toLowerCase(Locale.ROOT);
        }
        return provider.allowedTenants().isEmpty() ? "" : provider.allowedTenants().getFirst();
    }

    /**
     * Reads the person's membership in the provider's Discord server.
     *
     * @param provider    the provider
     * @param accessToken the access token of the sign-in
     * @return the member object, or empty if the person is no member
     * @throws ProviderRefusal if Discord could not be asked
     */
    @NotNull
    private Optional<JsonNode> guildMember(@NotNull final SignInProviderEntity provider,
                                           @NotNull final String accessToken) {
        final String userInfo = Objects.requireNonNull(provider.userInfoUri());
        final String api = userInfo.substring(0, userInfo.length() - "/users/@me".length());
        try {
            return this.http.json(URI.create(api + "/users/@me/guilds/" + provider.guildId() + "/member"),
                    accessToken);
        } catch (final ProviderHttp.ProviderHttpException exception) {
            throw this.failed(provider.key(), "Discord " + exception.getMessage());
        }
    }

    /**
     * Checks the issuer an answer names, as RFC 9207 asks.
     *
     * @param provider the provider
     * @param issuer   the {@code iss} parameter, or {@code null}
     * @throws ProviderRefusal if it names another issuer, or is missing although the provider always sends it
     */
    private void requireIssuer(@NotNull final SignInProviderEntity provider, @Nullable final String issuer) {
        if (issuer == null) {
            if (provider.issParameter()) {
                throw this.failed(provider.key(), "The answer does not name its issuer");
            }
            return;
        }
        final boolean matches;
        if (ProviderType.ENTRA.name().equals(provider.type())) {
            matches = provider.allowedTenants().stream()
                    .anyMatch(tenant -> ProviderTokens.entraIssuer(provider.issuer(), tenant).equals(issuer));
        } else {
            matches = provider.issuer().equals(issuer);
        }
        if (!matches) {
            throw this.failed(provider.key(), "The answer names another issuer");
        }
    }

    /**
     * Accepts an invitation by connecting the provider account.
     *
     * @param provider the provider
     * @param claims   what the provider said
     * @param token    the invitation's token
     * @param request  the request
     * @return the account, active
     * @throws ProviderRefusal if the invitation does not work or the provider account cannot be connected
     */
    @NotNull
    private UserEntity join(@NotNull final SignInProviderEntity provider,
                            @NotNull final ProviderClaims claims,
                            @NotNull final String token,
                            @NotNull final HttpServletRequest request) {
        try {
            return this.links.redeem(token, request.getRemoteAddr(), (account, purpose) -> {
                if (purpose != LinkPurpose.INVITE) {
                    throw ApiException.conflict("A provider is chosen on an invitation");
                }
                this.accounts.bind(account, provider, claims, "invitation");
                return "provider";
            });
        } catch (final ApiException refused) {
            throw new ProviderRefusal(ProviderRefusal.Reason.LINK, "The invitation does not work: "
                    + refused.status().value());
        }
    }

    /**
     * Refuses a sign-in through a provider set to check a second factor itself whose ID token does not show one.
     *
     * @param provider the provider
     * @param answer   what the provider said
     * @throws ProviderRefusal with {@link ProviderRefusal.Reason#SECOND_FACTOR} if it does not
     */
    private void requireSecondFactor(@NotNull final SignInProviderEntity provider, @NotNull final Answer answer) {
        if (provider.checksSecondFactor() && !ProviderSecondFactor.shown(provider, answer.amr(), answer.acr())) {
            this.events.event(SecurityEventKind.SIGN_IN_FAILED).detail("method", "provider")
                    .detail("provider", provider.key()).detail("reason", ProviderRefusal.Reason.SECOND_FACTOR.code())
                    .recordAlone();
            throw new ProviderRefusal(ProviderRefusal.Reason.SECOND_FACTOR, "The provider does not show a second "
                    + "factor");
        }
    }

    /**
     * Refuses a confirmation through a provider that is not a fresh sign-in there: the provider must be an OpenID
     * Connect one, the account must have no other way to confirm, and the ID token's {@code auth_time} must lie
     * within {@link #CONFIRM_WINDOW} and not before the confirmation started. Asking the provider for
     * {@code prompt=login} is not enough, since the browser can drop it from the address.
     *
     * @param provider      the provider
     * @param user          the signed-in account
     * @param answer        what the provider said
     * @param authorization the authorization request, with the time the confirmation started
     * @throws ProviderRefusal with {@link ProviderRefusal.Reason#NOT_FRESH} if it is not fresh
     */
    private void requireFresh(@NotNull final SignInProviderEntity provider,
                              @NotNull final UserEntity user,
                              @NotNull final Answer answer,
                              @NotNull final OAuth2AuthorizationRequest authorization) {
        final Instant now = this.clock.instant();
        final String startedText = authorization.getAttribute(STARTED);
        final Instant started = startedText == null ? now : Instant.ofEpochMilli(Long.parseLong(startedText));
        final Instant at = answer.authTime();
        final boolean fresh = OwnIdentities.confirms(provider) && this.factors.providerOnly(user.username())
                && at != null && !at.isBefore(now.minus(CONFIRM_WINDOW))
                && !at.isBefore(started.truncatedTo(ChronoUnit.SECONDS));
        if (!fresh) {
            this.events.event(SecurityEventKind.SIGN_IN_FAILED).subject(user).detail("method", "provider")
                    .detail("provider", provider.key()).detail("purpose", "confirm")
                    .detail("reason", ProviderRefusal.Reason.NOT_FRESH.code()).recordAlone();
            throw new ProviderRefusal(ProviderRefusal.Reason.NOT_FRESH, "The provider did not ask the person to sign "
                    + "in again just now");
        }
    }

    /**
     * Signs the browser in through a provider and marks its session for the provider's logout: at once when the
     * provider checked a second factor itself, otherwise after the person's own second step, when they have a second
     * factor or the server requires one (the browser then finds the step waiting on {@code /}).
     *
     * @param provider the provider
     * @param user     the account
     * @param answer   what the provider said, and its ID token
     * @param request  the request
     * @param response the response
     */
    private void signInBrowser(@NotNull final SignInProviderEntity provider,
                               @NotNull final UserEntity user,
                               @NotNull final Answer answer,
                               @NotNull final HttpServletRequest request,
                               @NotNull final HttpServletResponse response) {
        final UUID id = this.accounts.remember(provider, user, answer.claims());
        final Map<String, Serializable> keep = Map.of(ProviderSessionMarker.ATTRIBUTE,
                new ProviderSessionMarker(provider.key(), id, answer.idToken()));
        if (provider.checksSecondFactor()) {
            this.steps.signInChecked(user, provider.key(), keep, request, response);
        } else {
            this.steps.afterProvider(user, provider.key(), keep, request, response);
        }
    }

    /**
     * Returns the signed-in account a started sign-in belongs to.
     *
     * @param userId the account the sign-in was started by
     * @return the account
     * @throws ProviderRefusal if the browser is no longer signed in as that account
     */
    @NotNull
    private UserEntity signedIn(@Nullable final String userId) {
        final Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        final Optional<UserEntity> user = userId == null || authentication == null ? Optional.empty()
                : this.users.findById(UUID.fromString(userId))
                        .filter(found -> found.username().equals(authentication.getName()) && found.active());
        return user.orElseThrow(() -> new ProviderRefusal(ProviderRefusal.Reason.EXPIRED, "The browser is no "
                + "longer signed in as the account that started"));
    }

    /**
     * Keeps the result of a test that was refused, when the browser is still signed in as the administrator who
     * started it; otherwise the earlier result stays.
     *
     * @param key    the provider key
     * @param userId the id of the administrator who started the test, or {@code null}
     * @param test   the result
     */
    private void keepFailedTest(@NotNull final String key,
                                @Nullable final String userId,
                                @NotNull final ProviderTest test) {
        final Optional<SignInProviderEntity> provider = this.providers.findByKey(key);
        if (provider.isEmpty()) {
            return;
        }
        final UserEntity tester;
        try {
            tester = this.signedIn(userId);
        } catch (final ProviderRefusal notSignedIn) {
            // The browser is no longer the administrator's; its answer replaces nothing.
            return;
        }
        this.tests.keep(provider.get(), tester, test);
    }

    /**
     * Remembers, in the browser's session, the verified address of a sign-in refused because an account here has
     * it.
     *
     * @param request the request
     * @param key     the provider key
     * @param refusal the refusal
     * @param claims  what the provider said, or {@code null} if its answer did not check out
     */
    private static void keepMatched(@NotNull final HttpServletRequest request,
                                    @NotNull final String key,
                                    @NotNull final ProviderRefusal refusal,
                                    @Nullable final ProviderClaims claims) {
        if (refusal.reason() == ProviderRefusal.Reason.LINK_EXISTING && claims != null && claims.emailVerified()
                && claims.email() != null) {
            request.getSession(true).setAttribute(MATCHED, new Matched(key, claims.email()));
        }
    }

    /**
     * Builds a refusal for an answer that did not check out, and writes it to the security log.
     *
     * @param key     the provider key
     * @param message what did not check out
     * @return the refusal to throw
     */
    @NotNull
    private ProviderRefusal failed(@NotNull final String key, @NotNull final String message) {
        this.events.event(SecurityEventKind.SIGN_IN_FAILED).detail("method", "provider").detail("provider", key)
                .detail("reason", ProviderRefusal.Reason.FAILED.code()).detail("problem", message).recordAlone();
        return new ProviderRefusal(ProviderRefusal.Reason.FAILED, message);
    }

    /**
     * Builds the address of a page with a refusal.
     *
     * @param page   the page's path, which may have a query already
     * @param key    the provider key
     * @param reason why
     * @return the address
     */
    @NotNull
    private static String problem(@NotNull final String page,
                                  @NotNull final String key,
                                  @NotNull final ProviderRefusal.Reason reason) {
        return ReturnPath.with(page, "provider=" + encode(key) + "&problem=" + reason.code());
    }

    /**
     * Encodes a value for a query or a path segment.
     *
     * @param value the value
     * @return the encoded value
     */
    @NotNull
    private static String encode(@NotNull final String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    /**
     * The verified address of a refused sign-in, kept in the browser's session until it is read.
     *
     * @param provider the provider key
     * @param email    the address
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Matched(@NotNull String provider, @NotNull String email) implements Serializable {

        /**
         * Returns a description without the address.
         *
         * @return the description
         */
        @NotNull
        @Override
        public String toString() {
            return "Matched[" + this.provider + "]";
        }
    }

    /**
     * What a checked answer of a provider brought.
     *
     * @param claims   what the provider said about the person
     * @param idToken  the ID token, or {@code null} for a provider without one; it never leaves the server
     * @param amr      how the person signed in at the provider ({@code amr}), empty if it does not say
     * @param acr      the level of the sign-in ({@code acr}), or {@code null}
     * @param authTime when the person last signed in at the provider ({@code auth_time}), or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Answer(@NotNull ProviderClaims claims,
                          @Nullable String idToken,
                          @NotNull List<String> amr,
                          @Nullable String acr,
                          @Nullable Instant authTime) {

        /**
         * Returns a description without the token.
         *
         * @return the description
         */
        @NotNull
        @Override
        public String toString() {
            return "Answer[" + this.claims + "]";
        }
    }

    /**
     * What a sign-in through a provider is for.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Intent {

        /**
         * Signing in from the sign-in page.
         */
        SIGN_IN,

        /**
         * Accepting an invitation.
         */
        JOIN,

        /**
         * Connecting a provider account to the signed-in account.
         */
        CONNECT,

        /**
         * Confirming it is the signed-in person.
         */
        CONFIRM,

        /**
         * Trying a provider as an administrator.
         */
        TEST
    }
}
