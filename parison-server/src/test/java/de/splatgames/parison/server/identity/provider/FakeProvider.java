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

package de.splatgames.parison.server.identity.provider;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Base64;
import java.util.Date;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.json.JsonMapper;

/**
 * A sign-in provider inside the test: OpenID Connect (a Keycloak-like realm), Microsoft Entra ID and Discord, served
 * over HTTP on a local port.
 *
 * <h2>What it serves</h2>
 * <ul>
 *   <li>OpenID Connect at {@link #issuer()}: discovery, authorization, token, key set, user info and end-session
 *       endpoints, with ID tokens signed by an RSA key it makes at start.</li>
 *   <li>Entra ID at {@link #entraAuthority()}{@code /{tenant}/...}: authorization, token and keys; an ID token's
 *       issuer is the authority followed by the person's {@code tid} and {@code /v2.0}.</li>
 *   <li>Discord at {@link #discordBase()}: authorization, token, {@code /api/users/@me} and the server membership
 *       endpoint.</li>
 * </ul>
 * The authorization endpoint signs the next person in at once (no form) and sends the browser back with a code; the
 * token endpoint checks the client's secret, the redirect address and the PKCE verifier. Tests set the person with
 * {@link #next(Map)} and can make the provider misbehave: a wrong nonce, another issuer, a missing {@code iss}, an
 * error answer.
 *
 * <p>It can also run on its own ({@link #main(String[])}) for a live check of a server copy. The class is
 * thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class FakeProvider implements AutoCloseable {

    /**
     * The client id the provider knows.
     */
    public static final String CLIENT_ID = "parison";

    /**
     * The client secret the provider knows.
     */
    public static final String CLIENT_SECRET = "a client secret of the fake provider";

    /**
     * The claim that says when the person signed in at the provider; an ID token carries the time of its making
     * unless the person's claims name another (a number of seconds) or {@link #OMIT}.
     */
    public static final String AUTH_TIME = "auth_time";

    /**
     * A claim value that leaves the claim out of the ID token.
     */
    public static final String OMIT = "omit";

    /**
     * Parses and writes JSON.
     */
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * The HTTP server.
     */
    @NotNull
    private final HttpServer server;

    /**
     * The signing key.
     */
    @NotNull
    private final RSAKey key;

    /**
     * The person who signs in, the only element once one is set.
     */
    @NotNull
    private final Deque<Map<String, Object>> people = new ArrayDeque<>();

    /**
     * The open authorization codes.
     */
    @NotNull
    private final Map<String, Grant> grants = new ConcurrentHashMap<>();

    /**
     * How often the key set was fetched.
     */
    @NotNull
    private final AtomicInteger keyFetches = new AtomicInteger();

    /**
     * The person each access token was issued for.
     */
    @NotNull
    private final Map<String, Map<String, Object>> accessTokens = new ConcurrentHashMap<>();

    /**
     * The Discord server members by user id, each with their roles.
     */
    @NotNull
    private final Map<String, List<String>> members = new ConcurrentHashMap<>();

    /**
     * Whether the next ID token carries a nonce other than the requested one.
     */
    private volatile boolean wrongNonce;

    /**
     * The issuer the next ID token names instead of the right one, or {@code null}.
     */
    @Nullable
    private volatile String wrongIssuer;

    /**
     * Whether answers carry {@code iss}.
     */
    private volatile boolean sendIss = true;

    /**
     * The {@code iss} the next answer carries instead of the right one, or {@code null}.
     */
    @Nullable
    private volatile String answerIssuer;

    /**
     * The error the next authorization answers with, or {@code null}.
     */
    @Nullable
    private volatile String error;

    /**
     * Starts the provider on a free local port.
     *
     * @throws IOException if the port cannot be opened
     */
    public FakeProvider() throws IOException {
        this(0);
    }

    /**
     * Starts the provider on a local port.
     *
     * @param port the port, or 0 for a free one
     * @throws IOException if the port cannot be opened
     */
    public FakeProvider(final int port) throws IOException {
        try {
            this.key = new RSAKeyGenerator(2048).keyID("fake-" + UUID.randomUUID()).generate();
        } catch (final JOSEException exception) {
            throw new IOException("No RSA key", exception);
        }
        this.server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 0);
        this.server.setExecutor(Executors.newFixedThreadPool(4));
        this.server.createContext("/", this::handle);
        this.server.start();
    }

    /**
     * Runs the provider on its own until the process ends, for a live check of a server copy.
     *
     * @param args the port, 9090 if absent
     * @throws IOException if the port cannot be opened
     */
    public static void main(@NotNull final String[] args) throws IOException {
        final FakeProvider provider = new FakeProvider(args.length > 0 ? Integer.parseInt(args[0]) : 9090);
        provider.next(Map.of("sub", "aiko-0001", "email", "aiko@studio.example", "email_verified", true,
                "name", "Aiko Tanaka", "preferred_username", "aiko", "groups", List.of("artists", "translators")));
        System.out.println("Fake provider at " + provider.issuer() + " (client " + CLIENT_ID + ", secret "
                + CLIENT_SECRET + ")");
    }

    /**
     * Returns the address of the server.
     *
     * @return the address, such as {@code http://127.0.0.1:41234}
     */
    @NotNull
    public String base() {
        return "http://127.0.0.1:" + this.server.getAddress().getPort();
    }

    /**
     * Returns the OpenID Connect issuer.
     *
     * @return the issuer
     */
    @NotNull
    public String issuer() {
        return this.base() + "/realms/studio";
    }

    /**
     * Returns the Entra ID authority.
     *
     * @return the authority
     */
    @NotNull
    public String entraAuthority() {
        return this.base() + "/entra";
    }

    /**
     * Returns the Discord base address.
     *
     * @return the base address
     */
    @NotNull
    public String discordBase() {
        return this.base() + "/discord";
    }

    /**
     * Sets the person who signs in from now on, until another is set.
     *
     * @param claims the person's claims (for Discord: the user object)
     * @return this provider
     */
    @NotNull
    public FakeProvider next(@NotNull final Map<String, Object> claims) {
        synchronized (this.people) {
            this.people.clear();
            this.people.addLast(new LinkedHashMap<>(claims));
        }
        return this;
    }

    /**
     * Makes a Discord user a member of a server, with roles.
     *
     * @param userId the user id
     * @param roles  the role ids
     * @return this provider
     */
    @NotNull
    public FakeProvider member(@NotNull final String userId, @NotNull final List<String> roles) {
        this.members.put(userId, List.copyOf(roles));
        return this;
    }

    /**
     * Returns how often the key set was fetched.
     *
     * @return the number
     */
    public int keyFetches() {
        return this.keyFetches.get();
    }

    /**
     * Makes the next ID token carry a wrong nonce.
     *
     * @return this provider
     */
    @NotNull
    public FakeProvider wrongNonce() {
        this.wrongNonce = true;
        return this;
    }

    /**
     * Makes the next ID token name another issuer.
     *
     * @param issuer the issuer to name
     * @return this provider
     */
    @NotNull
    public FakeProvider wrongIssuer(@NotNull final String issuer) {
        this.wrongIssuer = issuer;
        return this;
    }

    /**
     * Makes the next answer name another issuer in its {@code iss} parameter.
     *
     * @param issuer the issuer to name
     * @return this provider
     */
    @NotNull
    public FakeProvider answerIssuer(@NotNull final String issuer) {
        this.answerIssuer = issuer;
        return this;
    }

    /**
     * Turns the {@code iss} parameter of answers on or off.
     *
     * @param send whether answers carry it
     * @return this provider
     */
    @NotNull
    public FakeProvider sendIss(final boolean send) {
        this.sendIss = send;
        return this;
    }

    /**
     * Makes the next authorization answer with an error.
     *
     * @param code the error code, such as {@code access_denied}
     * @return this provider
     */
    @NotNull
    public FakeProvider error(@NotNull final String code) {
        this.error = code;
        return this;
    }

    /**
     * Signs a back-channel logout token.
     *
     * @param issuer  the issuer to name
     * @param subject the subject, or {@code null}
     * @param sid     the provider session id, or {@code null}
     * @return the signed token
     */
    @NotNull
    @SuppressWarnings("JavaUtilDate")
    public String logoutToken(@NotNull final String issuer,
                              @Nullable final String subject,
                              @Nullable final String sid) {
        final JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder().issuer(issuer).audience(CLIENT_ID)
                .issueTime(new Date()).jwtID(UUID.randomUUID().toString())
                .claim("events", Map.of("http://schemas.openid.net/event/backchannel-logout", Map.of()));
        if (subject != null) {
            claims.subject(subject);
        }
        if (sid != null) {
            claims.claim("sid", sid);
        }
        return this.sign(claims.build());
    }

    /**
     * Stops the server.
     */
    @Override
    public void close() {
        this.server.stop(0);
        ((java.util.concurrent.ExecutorService) Objects.requireNonNull(this.server.getExecutor())).shutdownNow();
    }

    /**
     * Answers a request.
     *
     * @param exchange the request and its answer
     * @throws IOException if the answer cannot be written
     */
    private void handle(@NotNull final HttpExchange exchange) throws IOException {
        try {
            final String path = exchange.getRequestURI().getPath();
            final Map<String, String> query = form(exchange.getRequestURI().getRawQuery());
            if (path.equals("/realms/studio/.well-known/openid-configuration")) {
                final String issuer = this.issuer();
                json(exchange, 200, Map.of("issuer", issuer,
                        "authorization_endpoint", issuer + "/protocol/openid-connect/auth",
                        "token_endpoint", issuer + "/protocol/openid-connect/token",
                        "jwks_uri", issuer + "/protocol/openid-connect/certs",
                        "userinfo_endpoint", issuer + "/protocol/openid-connect/userinfo",
                        "end_session_endpoint", issuer + "/protocol/openid-connect/logout",
                        "authorization_response_iss_parameter_supported", true,
                        "code_challenge_methods_supported", List.of("S256")));
            } else if (path.endsWith("/certs") || path.endsWith("/discovery/v2.0/keys")) {
                this.keyFetches.incrementAndGet();
                json(exchange, 200, new JWKSet(this.key.toPublicJWK()).toJSONObject());
            } else if (path.endsWith("/auth") || path.endsWith("/authorize")) {
                this.authorize(exchange, path, query);
            } else if (path.endsWith("/token")) {
                this.token(exchange);
            } else if (path.endsWith("/userinfo") || path.equals("/discord/api/users/@me")) {
                final Map<String, Object> person = this.bearer(exchange);
                if (person == null) {
                    json(exchange, 401, Map.of("error", "invalid_token"));
                } else {
                    json(exchange, 200, person);
                }
            } else if (path.startsWith("/discord/api/users/@me/guilds/") && path.endsWith("/member")) {
                final Map<String, Object> person = this.bearer(exchange);
                final List<String> roles = person == null ? null : this.members.get(String.valueOf(person.get("id")));
                if (roles == null) {
                    json(exchange, 404, Map.of("message", "Unknown Guild", "code", 10004));
                } else {
                    json(exchange, 200, Map.of("roles", roles, "nick", ""));
                }
            } else {
                json(exchange, 404, Map.of("error", "not_found"));
            }
        } catch (final RuntimeException exception) {
            json(exchange, 500, Map.of("error", String.valueOf(exception)));
        }
    }

    /**
     * Signs the next person in and sends the browser back with a code.
     *
     * @param exchange the request
     * @param path     the path
     * @param query    the request's parameters
     * @throws IOException if the answer cannot be written
     */
    private void authorize(@NotNull final HttpExchange exchange,
                           @NotNull final String path,
                           @NotNull final Map<String, String> query) throws IOException {
        final String redirect = Objects.requireNonNull(query.get("redirect_uri"), "redirect_uri");
        final StringBuilder answer = new StringBuilder(redirect).append(redirect.contains("?") ? '&' : '?');
        final String failure = this.error;
        if (failure != null) {
            this.error = null;
            answer.append("error=").append(failure);
        } else {
            final Map<String, Object> person;
            synchronized (this.people) {
                person = this.people.getFirst();
            }
            final String code = UUID.randomUUID().toString();
            this.grants.put(code, new Grant(flavor(path), query.get("client_id"), redirect, query.get("nonce"),
                    query.get("code_challenge"), new LinkedHashMap<>(person), tenantOf(path)));
            answer.append("code=").append(code);
        }
        answer.append("&state=").append(encode(Objects.requireNonNullElse(query.get("state"), "")));
        final String issuer = this.answerIssuer != null ? this.answerIssuer : this.issuerOf(flavor(path));
        this.answerIssuer = null;
        if (this.sendIss && issuer != null) {
            answer.append("&iss=").append(encode(issuer));
        }
        exchange.getResponseHeaders().add("Location", answer.toString());
        exchange.sendResponseHeaders(302, -1);
        exchange.close();
    }

    /**
     * Exchanges a code for tokens.
     *
     * @param exchange the request
     * @throws IOException if the answer cannot be written
     */
    @SuppressWarnings("JavaUtilDate")
    private void token(@NotNull final HttpExchange exchange) throws IOException {
        final Map<String, String> body = form(new String(exchange.getRequestBody().readAllBytes(),
                StandardCharsets.UTF_8));
        final String authorization = exchange.getRequestHeaders().getFirst("Authorization");
        final String expected = "Basic " + Base64.getEncoder().encodeToString((encode(CLIENT_ID) + ":"
                + encode(CLIENT_SECRET)).getBytes(StandardCharsets.UTF_8));
        if (!expected.equals(authorization)) {
            json(exchange, 401, Map.of("error", "invalid_client"));
            return;
        }
        final Grant grant = this.grants.remove(Objects.requireNonNullElse(body.get("code"), ""));
        if (grant == null || !grant.redirect().equals(body.get("redirect_uri"))
                || grant.challenge() == null || !grant.challenge().equals(challenge(body.get("code_verifier")))) {
            json(exchange, 400, Map.of("error", "invalid_grant"));
            return;
        }
        final String accessToken = UUID.randomUUID().toString();
        this.accessTokens.put(accessToken, grant.person());
        final Map<String, Object> answer = new HashMap<>(Map.of("access_token", accessToken, "token_type", "Bearer",
                "expires_in", 300));
        if (!"discord".equals(grant.flavor())) {
            final JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder();
            grant.person().forEach(claims::claim);
            final String tenant = String.valueOf(grant.person().getOrDefault("tid", grant.tenant()));
            final String issuer = this.wrongIssuer != null ? this.wrongIssuer
                    : "entra".equals(grant.flavor()) ? this.entraAuthority() + "/" + tenant + "/v2.0" : this.issuer();
            this.wrongIssuer = null;
            final Instant now = Instant.now();
            claims.issuer(issuer).audience(grant.clientId()).issueTime(Date.from(now))
                    .expirationTime(Date.from(now.plusSeconds(300)));
            final Object authTime = grant.person().get(AUTH_TIME);
            if (authTime == null) {
                claims.claim(AUTH_TIME, now.getEpochSecond());
            } else if (OMIT.equals(authTime)) {
                claims.claim(AUTH_TIME, null);
            }
            if (grant.nonce() != null) {
                claims.claim("nonce", this.wrongNonce ? "not-the-nonce" : grant.nonce());
            }
            this.wrongNonce = false;
            answer.put("id_token", this.sign(claims.build()));
            answer.put("scope", "openid profile email");
        } else {
            answer.put("scope", "identify email");
        }
        json(exchange, 200, answer);
    }

    /**
     * Returns the person an access token in the request belongs to.
     *
     * @param exchange the request
     * @return the person, or {@code null} for no or an unknown token
     */
    @Nullable
    private Map<String, Object> bearer(@NotNull final HttpExchange exchange) {
        final String authorization = exchange.getRequestHeaders().getFirst("Authorization");
        return authorization == null || !authorization.startsWith("Bearer ") ? null
                : this.accessTokens.get(authorization.substring("Bearer ".length()));
    }

    /**
     * Signs claims with the provider's key.
     *
     * @param claims the claims
     * @return the signed token
     */
    @NotNull
    private String sign(@NotNull final JWTClaimsSet claims) {
        try {
            final SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(this.key.getKeyID())
                    .build(), claims);
            jwt.sign(new RSASSASigner(this.key));
            return jwt.serialize();
        } catch (final JOSEException exception) {
            throw new IllegalStateException("Cannot sign", exception);
        }
    }

    /**
     * Names the issuer an answer of a flavor carries.
     *
     * @param flavor the flavor
     * @return the issuer, or {@code null} for Discord, whose answers carry none here
     */
    @Nullable
    private String issuerOf(@NotNull final String flavor) {
        return switch (flavor) {
            case "entra" -> null;
            case "discord" -> null;
            default -> this.issuer();
        };
    }

    /**
     * Tells which provider a path belongs to.
     *
     * @param path the path
     * @return {@code oidc}, {@code entra} or {@code discord}
     */
    @NotNull
    private static String flavor(@NotNull final String path) {
        if (path.startsWith("/entra/")) {
            return "entra";
        }
        return path.startsWith("/discord/") ? "discord" : "oidc";
    }

    /**
     * Reads the tenant from an Entra ID path.
     *
     * @param path the path
     * @return the tenant, or {@code null}
     */
    @Nullable
    private static String tenantOf(@NotNull final String path) {
        if (!path.startsWith("/entra/")) {
            return null;
        }
        final String rest = path.substring("/entra/".length());
        return rest.substring(0, rest.indexOf('/'));
    }

    /**
     * Computes a PKCE S256 challenge.
     *
     * @param verifier the verifier, or {@code null}
     * @return the challenge, or {@code null} without a verifier
     */
    @Nullable
    private static String challenge(@Nullable final String verifier) {
        if (verifier == null) {
            return null;
        }
        try {
            return Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256")
                    .digest(verifier.getBytes(StandardCharsets.US_ASCII)));
        } catch (final NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    /**
     * Parses form or query parameters.
     *
     * @param raw the encoded parameters, or {@code null}
     * @return the parameters
     */
    @NotNull
    private static Map<String, String> form(@Nullable final String raw) {
        final Map<String, String> values = new HashMap<>();
        if (raw == null || raw.isEmpty()) {
            return values;
        }
        for (final String pair : raw.split("&", -1)) {
            final int equals = pair.indexOf('=');
            final String name = URLDecoder.decode(equals < 0 ? pair : pair.substring(0, equals),
                    StandardCharsets.UTF_8);
            values.put(name, equals < 0 ? "" : URLDecoder.decode(pair.substring(equals + 1), StandardCharsets.UTF_8));
        }
        return values;
    }

    /**
     * Encodes a value for a query.
     *
     * @param value the value
     * @return the encoded value
     */
    @NotNull
    private static String encode(@NotNull final String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    /**
     * Writes a JSON answer.
     *
     * @param exchange the request
     * @param status   the status
     * @param body     the body
     * @throws IOException if it cannot be written
     */
    private static void json(@NotNull final HttpExchange exchange, final int status, @NotNull final Object body)
            throws IOException {
        final byte[] bytes = JSON.writeValueAsBytes(body);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    /**
     * Returns where a test browser goes next: the path and query of an address on the same server.
     *
     * @param location an absolute or relative address
     * @return the path with its query
     */
    @NotNull
    public static String pathOf(@NotNull final String location) {
        final URI uri = URI.create(location);
        return uri.getRawPath() + (uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery());
    }

    /**
     * An open authorization code.
     *
     * @param flavor    the provider it was issued by
     * @param clientId  the client it was issued to
     * @param redirect  the redirect address it was issued for
     * @param nonce     the nonce of the request, or {@code null}
     * @param challenge the PKCE challenge of the request, or {@code null}
     * @param person    the person who signed in
     * @param tenant    the Entra ID tenant of the path, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Grant(@NotNull String flavor,
                         @Nullable String clientId,
                         @NotNull String redirect,
                         @Nullable String nonce,
                         @Nullable String challenge,
                         @NotNull Map<String, Object> person,
                         @Nullable String tenant) {
    }
}
