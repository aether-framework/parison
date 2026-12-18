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

package de.splatgames.parison.server.identity.provider.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.identity.provider.FakeProvider;
import de.splatgames.parison.server.identity.secondfactor.service.Totp;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;

/**
 * Tests sign-in through providers over HTTP against a provider inside the test: OpenID Connect, Entra ID and Discord;
 * invitations, guided linking, new accounts, conditions, groups, back-channel logout, the checks of state, nonce and
 * issuer, a turned-off provider and a person removed from the server.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:providers;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
final class ProviderSignInApiTest {

    /**
     * The Entra ID tenant whose people may sign in.
     */
    private static final String GOOD_TENANT = "11111111-2222-3333-4444-555555555555";

    /**
     * An Entra ID tenant whose people may not sign in.
     */
    private static final String OTHER_TENANT = "99999999-8888-7777-6666-555555555555";

    /**
     * Follows the provider's redirects like a browser would, without cookies of the server.
     */
    private static final HttpClient BROWSER = HttpClient.newBuilder()
            .connectTimeout(Patience.of(Duration.ofSeconds(10)))
            .followRedirects(HttpClient.Redirect.NEVER).build();

    /**
     * Numbers the providers and people of the tests, so tests sharing the server never meet.
     */
    private static final AtomicInteger NEXT = new AtomicInteger();

    /**
     * The provider inside the test.
     */
    private static FakeProvider provider;

    /**
     * The port of the server.
     */
    @LocalServerPort
    private int port;

    /**
     * Reads the database directly, to count what anonymous requests stored.
     */
    @Autowired
    private JdbcClient jdbc;

    /**
     * Starts the provider.
     *
     * @throws IOException if it cannot start
     */
    @BeforeAll
    static void startProvider() throws IOException {
        provider = new FakeProvider();
    }

    /**
     * Stops the provider.
     */
    @AfterAll
    static void stopProvider() {
        provider.close();
    }

    /**
     * Sets the server's public address, which provider sign-ins need.
     */
    @BeforeEach
    void publicAddress() {
        final HttpTestClient.Answer set = this.admin().send("PATCH", "/api/v1/server/settings",
                HttpTestClient.json(Map.of("publicUrl", "http://localhost:" + this.port)));
        assertThat(set.status()).as(set.body()).isEqualTo(200);
    }

    @Test
    @DisplayName("an invitation accepted with a provider connects it, signs in, and the provider signs in again")
    void invitationConnects() {
        final HttpTestClient admin = this.admin();
        final String key = this.oidc(admin, Map.of());
        final String token = this.invite(admin, "Aiko Tanaka");
        final String subject = "aiko-" + NEXT.incrementAndGet();
        provider.next(person(subject, "aiko" + subject + "@studio.example", true, List.of()));

        final HttpTestClient newcomer = new HttpTestClient(this.port);
        final JsonNode offered = newcomer.send("GET", "/api/v1/sign-in", null).tree().get("methods");
        assertThat(offered.toString()).contains("\"kind\":\"PROVIDER\",\"id\":\"" + key + "\"");
        final HttpTestClient.Answer started = newcomer.send("POST", "/api/v1/links/provider",
                HttpTestClient.json(Map.of("token", token, "provider", key)));
        assertThat(started.status()).as(started.body()).isEqualTo(200);
        assertThat(this.follow(newcomer, started.tree().get("url").stringValue())).isEqualTo("/");
        final JsonNode user = newcomer.send("GET", "/api/v1/session", null).tree();
        assertThat(user.get("username").stringValue()).isEqualTo("aiko.tanaka");

        final JsonNode person = admin.send("GET", "/api/v1/people/aiko.tanaka", null).tree();
        assertThat(person.get("state").stringValue()).isEqualTo("ACTIVE");
        assertThat(person.get("signInMethods").get(0).get("kind").stringValue()).isEqualTo("PROVIDER");
        assertThat(this.kinds(admin, "aiko.tanaka")).contains("IDENTITY_LINKED", "LINK_REDEEMED",
                "SIGN_IN_SUCCEEDED");

        final HttpTestClient again = new HttpTestClient(this.port);
        assertThat(this.signIn(again, key)).isEqualTo("/");
        assertThat(again.send("GET", "/api/v1/session", null).tree().get("username").stringValue())
                .isEqualTo("aiko.tanaka");
        final JsonNode identities = again.send("GET", "/api/v1/me/identities", null).tree();
        assertThat(identities.get("connected").get(0).get("provider").stringValue()).isEqualTo(key);
        assertThat(identities.get("connected").get(0).get("onlyWay").booleanValue()).isTrue();
        assertThat(again.send("DELETE", "/api/v1/me/identities/" + key, null).status())
                .as("the only way to sign in stays").isEqualTo(409);
        assertThat(again.send("GET", "/api/v1/me/security", null).tree().get("providers").get(0).stringValue())
                .isEqualTo("Studio Keycloak");
    }

    @Test
    @DisplayName("a verified address of an existing account only offers signing in to it first, never connects it")
    void emailNeverLinks() {
        final HttpTestClient admin = this.admin();
        final String key = this.oidc(admin, Map.of("allowNewAccounts", true, "allowedDomains",
                List.of("studio.example")));
        final int number = NEXT.incrementAndGet();
        final String email = "bruno" + number + "@studio.example";
        this.invite(admin, "Bruno " + number, email);

        provider.next(person("bruno-" + number, email, true, List.of()));
        final HttpTestClient stranger = new HttpTestClient(this.port);
        assertThat(this.signIn(stranger, key)).isEqualTo("/login?provider=" + key + "&problem=link-existing");
        assertThat(stranger.send("GET", "/api/v1/session", null).status()).isEqualTo(401);
        assertThat(new HttpTestClient(this.port).send("GET", "/api/v1/sign-in/providers/" + key + "/matched", null)
                .status()).as("another browser is never told the address").isEqualTo(404);
        final HttpTestClient.Answer matched = stranger.send("GET", "/api/v1/sign-in/providers/" + key + "/matched",
                null);
        assertThat(matched.status()).as(matched.body()).isEqualTo(200);
        assertThat(matched.tree().get("email").stringValue()).as("the browser that proved it is told its address")
                .isEqualTo(email);
        assertThat(stranger.send("GET", "/api/v1/sign-in/providers/" + key + "/matched", null).status())
                .as("only once").isEqualTo(404);
        assertThat(admin.send("GET", "/api/v1/security-events?limit=200", null).body())
                .as("the security log never holds the address").doesNotContain(email);

        provider.next(person("bruno-unverified-" + number, email, false, List.of()));
        assertThat(this.signIn(new HttpTestClient(this.port), key))
                .as("an unverified address meets no domain condition and links nothing")
                .isEqualTo("/login?provider=" + key + "&problem=not-allowed");
    }

    @Test
    @DisplayName("a provider sign-in started from an agent's sign-in returns to it, never to an address elsewhere")
    void returnsToAnAgentsSignIn() {
        final HttpTestClient admin = this.admin();
        final String key = this.oidc(admin, Map.of());
        this.change(admin, key, Map.of("allowNewAccounts", true, "requiredGroup", "parison"));
        final int number = NEXT.incrementAndGet();
        final Map<String, Object> mia = new HashMap<>(person("mia-" + number, "mia" + number + "@elsewhere.example",
                true, List.of("parison")));
        mia.put("preferred_username", "mia" + number);
        final String next = "/oauth2/authorize?response_type=code&client_id=abc&redirect_uri="
                + "https%3A%2F%2Fclaude.ai%2Fapi%2Fmcp%2Fauth_callback&state=s1&scope=parison%3Aread";

        provider.next(mia);
        final HttpTestClient browser = new HttpTestClient(this.port);
        assertThat(this.follow(browser, this.start(browser, key + "?next=" + URLEncoder.encode(next,
                StandardCharsets.UTF_8)))).isEqualTo(next);

        provider.next(mia);
        final HttpTestClient other = new HttpTestClient(this.port);
        assertThat(this.follow(other, this.start(other, key + "?next=" + URLEncoder.encode(
                "https://evil.example/oauth2/authorize", StandardCharsets.UTF_8)))).isEqualTo("/");

        provider.next(person("max-" + number, "max" + number + "@elsewhere.example", true, List.of("others")));
        final HttpTestClient refused = new HttpTestClient(this.port);
        assertThat(this.follow(refused, this.start(refused, key + "?next=" + URLEncoder.encode(next,
                StandardCharsets.UTF_8)))).isEqualTo("/login?provider=" + key + "&problem=not-allowed&next="
                + URLEncoder.encode(next, StandardCharsets.UTF_8));
    }

    @Test
    @DisplayName("new accounts need a condition; without the group nobody gets one, with it the account is made")
    void newAccounts() {
        final HttpTestClient admin = this.admin();
        final String key = this.oidc(admin, Map.of());
        final JsonNode current = admin.send("GET", "/api/v1/server/sign-in/providers/" + key, null).tree();
        final HttpTestClient.Answer unguarded = admin.send("PATCH", "/api/v1/server/sign-in/providers/" + key,
                HttpTestClient.json(Map.of("version", current.get("version").longValue(), "allowNewAccounts", true)));
        assertThat(unguarded.status()).isEqualTo(422);
        this.change(admin, key, Map.of("allowNewAccounts", true, "requiredGroup", "parison"));

        final int number = NEXT.incrementAndGet();
        provider.next(person("chen-" + number, "chen" + number + "@elsewhere.example", true, List.of("others")));
        assertThat(this.signIn(new HttpTestClient(this.port), key))
                .isEqualTo("/login?provider=" + key + "&problem=not-allowed");

        final Map<String, Object> chen = new HashMap<>(person("chen-" + number, "chen" + number
                + "@elsewhere.example", true, List.of("parison")));
        chen.put("preferred_username", "chen" + number);
        provider.next(chen);
        final HttpTestClient browser = new HttpTestClient(this.port);
        assertThat(this.signIn(browser, key)).isEqualTo("/");
        final JsonNode user = browser.send("GET", "/api/v1/session", null).tree();
        assertThat(user.get("username").stringValue()).isEqualTo("chen" + number);
        final JsonNode person = admin.send("GET", "/api/v1/people/chen" + number, null).tree();
        assertThat(person.get("state").stringValue()).isEqualTo("ACTIVE");
        assertThat(person.get("email").stringValue()).isEqualTo("chen" + number + "@elsewhere.example");
        assertThat(person.get("administrator").booleanValue()).isFalse();
    }

    @Test
    @DisplayName("Entra ID through organizations admits only allowed tenants whose token names their own issuer")
    void entraTenants() {
        final HttpTestClient admin = this.admin();
        final String key = "entra-" + NEXT.incrementAndGet();
        final HttpTestClient.Answer open = admin.send("POST", "/api/v1/server/sign-in/providers",
                HttpTestClient.json(Map.of("type", "ENTRA", "key", key, "issuer", provider.entraAuthority(),
                        "tenant", "organizations", "clientId", FakeProvider.CLIENT_ID,
                        "clientSecret", FakeProvider.CLIENT_SECRET)));
        assertThat(open.status()).as("multi-tenant needs a tenant list").isEqualTo(422);
        final HttpTestClient.Answer created = admin.send("POST", "/api/v1/server/sign-in/providers",
                HttpTestClient.json(Map.of("type", "ENTRA", "key", key, "issuer", provider.entraAuthority(),
                        "tenant", "organizations", "allowedTenants", List.of(GOOD_TENANT),
                        "clientId", FakeProvider.CLIENT_ID, "clientSecret", FakeProvider.CLIENT_SECRET)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        this.change(admin, key, Map.of("enabled", true, "allowNewAccounts", true));

        final int number = NEXT.incrementAndGet();
        provider.next(entra("oid-" + number, OTHER_TENANT, "Eve " + number));
        assertThat(this.signIn(new HttpTestClient(this.port), key))
                .isEqualTo("/login?provider=" + key + "&problem=failed");

        provider.next(entra("oid-" + number, GOOD_TENANT, "Dana " + number))
                .wrongIssuer(provider.entraAuthority() + "/" + OTHER_TENANT + "/v2.0");
        assertThat(this.signIn(new HttpTestClient(this.port), key)).as("the issuer must be the token's own tenant")
                .isEqualTo("/login?provider=" + key + "&problem=failed");

        provider.next(entra("oid-" + number, GOOD_TENANT, "Dana " + number));
        final HttpTestClient dana = new HttpTestClient(this.port);
        assertThat(this.signIn(dana, key)).isEqualTo("/");
        final JsonNode user = dana.send("GET", "/api/v1/session", null).tree();
        assertThat(user.get("displayName").stringValue()).isEqualTo("Dana " + number);
        final JsonNode person = admin.send("GET", "/api/v1/people/" + user.get("username").stringValue(), null)
                .tree();
        assertThat(person.get("email").isNull()).as("Entra ID addresses are never trusted").isTrue();
    }

    @Test
    @DisplayName("Discord signs in through its user endpoint and can require a server and a role")
    void discord() {
        final HttpTestClient admin = this.admin();
        final String key = "discord-" + NEXT.incrementAndGet();
        final HttpTestClient.Answer created = admin.send("POST", "/api/v1/server/sign-in/providers",
                HttpTestClient.json(Map.of("type", "DISCORD", "key", key, "issuer", provider.discordBase(),
                        "clientId", FakeProvider.CLIENT_ID, "clientSecret", FakeProvider.CLIENT_SECRET,
                        "guildId", "4242")));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        assertThat(created.tree().get("addresses").get("backChannelLogoutUri").isNull()).isTrue();
        this.change(admin, key, Map.of("enabled", true, "allowNewAccounts", true, "requiredRole", "777"));

        final String outsider = String.valueOf(900_000 + NEXT.incrementAndGet());
        provider.next(Map.of("id", outsider, "username", "outsider" + outsider, "email", "o" + outsider
                + "@mail.example", "verified", true));
        assertThat(this.signIn(new HttpTestClient(this.port), key))
                .isEqualTo("/login?provider=" + key + "&problem=not-allowed");

        final String kiri = String.valueOf(900_000 + NEXT.incrementAndGet());
        provider.member(kiri, List.of("111"));
        provider.next(Map.of("id", kiri, "username", "kiri" + kiri, "global_name", "Kiri", "email", "kiri" + kiri
                + "@mail.example", "verified", true));
        assertThat(this.signIn(new HttpTestClient(this.port), key)).as("a member without the role")
                .isEqualTo("/login?provider=" + key + "&problem=not-allowed");

        provider.member(kiri, List.of("111", "777"));
        final HttpTestClient browser = new HttpTestClient(this.port);
        assertThat(this.signIn(browser, key)).isEqualTo("/");
        final JsonNode user = browser.send("GET", "/api/v1/session", null).tree();
        assertThat(user.get("username").stringValue()).isEqualTo("kiri" + kiri);
        assertThat(user.get("displayName").stringValue()).isEqualTo("Kiri");
    }

    @Test
    @DisplayName("groups fill teams at each sign-in, and a lost group takes the person out when the provider says so")
    void groupsFillTeams() {
        final HttpTestClient admin = this.admin();
        final String key = this.oidc(admin, Map.of("allowNewAccounts", true, "requiredGroup", "studio",
                "removeOnLoss", true));
        final int number = NEXT.incrementAndGet();
        final String slug = "guild-" + number;
        assertThat(admin.send("POST", "/api/v1/organizations", HttpTestClient.json(Map.of("name", "Guild " + number,
                "slug", slug, "owner", "admin"))).status()).isEqualTo(201);
        final String team = admin.send("POST", "/api/v1/organizations/" + slug + "/teams",
                HttpTestClient.json(Map.of("name", "Artists"))).tree().get("id").stringValue();
        assertThat(admin.send("POST", "/api/v1/organizations/" + slug + "/teams/" + team + "/groups",
                HttpTestClient.json(Map.of("provider", key, "group", "artists"))).status()).isEqualTo(200);

        final Map<String, Object> artist = new HashMap<>(person("finn-" + number, null, false,
                List.of("studio", "artists")));
        artist.put("preferred_username", "finn" + number);
        provider.next(artist);
        assertThat(this.signIn(new HttpTestClient(this.port), key)).isEqualTo("/");
        assertThat(this.members(admin, slug)).containsExactly("finn" + number);

        final Map<String, Object> moved = new HashMap<>(artist);
        moved.put("groups", List.of("studio"));
        provider.next(moved);
        assertThat(this.signIn(new HttpTestClient(this.port), key)).isEqualTo("/");
        assertThat(this.members(admin, slug)).isEmpty();
    }

    @Test
    @DisplayName("a back-channel logout ends the browser sessions of the provider session it names")
    void backChannelLogout() {
        final HttpTestClient admin = this.admin();
        final String key = this.oidc(admin, Map.of("allowNewAccounts", true, "requiredGroup", "studio"));
        final int number = NEXT.incrementAndGet();
        final Map<String, Object> gil = new HashMap<>(person("gil-" + number, null, false, List.of("studio")));
        gil.put("sid", "provider-session-" + number);
        provider.next(gil);
        final HttpTestClient browser = new HttpTestClient(this.port);
        assertThat(this.signIn(browser, key)).isEqualTo("/");
        assertThat(browser.send("GET", "/api/v1/session", null).status()).isEqualTo(200);

        final String path = "/api/v1/sign-in/providers/" + key + "/back-channel-logout";
        assertThat(this.logout(path, provider.logoutToken("https://elsewhere.example", "gil-" + number, null)))
                .as("a token of another issuer").isEqualTo(400);
        assertThat(browser.send("GET", "/api/v1/session", null).status()).isEqualTo(200);

        final String token = provider.logoutToken(provider.issuer(), null, "provider-session-" + number);
        assertThat(this.logout(path, token)).isEqualTo(200);
        assertThat(browser.send("GET", "/api/v1/session", null).status()).isEqualTo(401);
        assertThat(this.logout(path, token)).as("a token works once").isEqualTo(400);
    }

    @Test
    @DisplayName("a wrong state, nonce or issuer, a missing iss and a cancel are refused without signing in")
    void answersAreChecked() {
        final HttpTestClient admin = this.admin();
        final String key = this.oidc(admin, Map.of("allowNewAccounts", true, "requiredGroup", "studio"));
        final int number = NEXT.incrementAndGet();
        provider.next(person("hana-" + number, null, false, List.of("studio")));

        final HttpTestClient browser = new HttpTestClient(this.port);
        final String toProvider = this.start(browser, key);
        final String callback = this.atProvider(toProvider);
        final String forged = callback.replaceAll("state=[^&]*", "state=forged");
        assertThat(this.back(browser, forged)).isEqualTo("/login?provider=" + key + "&problem=expired");
        assertThat(browser.send("GET", "/api/v1/session", null).status()).isEqualTo(401);

        provider.wrongNonce();
        assertThat(this.signIn(new HttpTestClient(this.port), key))
                .isEqualTo("/login?provider=" + key + "&problem=failed");
        provider.wrongIssuer("https://elsewhere.example");
        assertThat(this.signIn(new HttpTestClient(this.port), key))
                .isEqualTo("/login?provider=" + key + "&problem=failed");
        provider.answerIssuer("https://elsewhere.example");
        assertThat(this.signIn(new HttpTestClient(this.port), key)).as("an answer naming another issuer (mix-up)")
                .isEqualTo("/login?provider=" + key + "&problem=failed");
        provider.sendIss(false);
        try {
            assertThat(this.signIn(new HttpTestClient(this.port), key)).as("a provider that always names itself")
                    .isEqualTo("/login?provider=" + key + "&problem=failed");
        } finally {
            provider.sendIss(true);
        }
        provider.error("access_denied");
        assertThat(this.signIn(new HttpTestClient(this.port), key))
                .isEqualTo("/login?provider=" + key + "&problem=canceled");

        final HttpTestClient fine = new HttpTestClient(this.port);
        assertThat(this.signIn(fine, key)).isEqualTo("/");
        assertThat(fine.send("GET", "/api/v1/session", null).status()).isEqualTo(200);
    }

    @Test
    @DisplayName("a turned-off provider is not offered and its sign-in does not start")
    void turnedOff() {
        final HttpTestClient admin = this.admin();
        final String key = this.oidc(admin, Map.of());
        this.change(admin, key, Map.of("enabled", false));
        final HttpTestClient browser = new HttpTestClient(this.port);
        assertThat(browser.send("GET", "/api/v1/sign-in", null).body()).doesNotContain("\"id\":\"" + key + "\"");
        final HttpResponse<String> start = browser.exchange("GET", "/api/v1/sign-in/providers/" + key, Map.of());
        assertThat(start.statusCode()).isEqualTo(302);
        assertThat(start.headers().firstValue("Location").orElseThrow())
                .isEqualTo("/login?provider=" + key + "&problem=provider-off");
    }

    @Test
    @DisplayName("removing a person from the server disconnects the provider, which then makes no new account")
    void removedPerson() {
        final HttpTestClient admin = this.admin();
        final String key = this.oidc(admin, Map.of("allowNewAccounts", true, "requiredGroup", "studio"));
        final int number = NEXT.incrementAndGet();
        final String token = this.invite(admin, "Ines " + number);
        provider.next(person("ines-" + number, null, false, List.of("studio")));
        final HttpTestClient ines = new HttpTestClient(this.port);
        ines.send("GET", "/api/v1/sign-in", null);
        final String url = ines.send("POST", "/api/v1/links/provider", HttpTestClient.json(Map.of("token", token,
                "provider", key))).tree().get("url").stringValue();
        assertThat(this.follow(ines, url)).isEqualTo("/");

        final HttpTestClient.Answer removed = admin.send("POST", "/api/v1/people/ines." + number + "/removal", null);
        assertThat(removed.status()).as(removed.body()).isEqualTo(200);
        assertThat(ines.send("GET", "/api/v1/session", null).status()).isEqualTo(401);
        assertThat(this.kinds(admin, "ines." + number)).contains("IDENTITY_UNLINKED");
        assertThat(this.signIn(new HttpTestClient(this.port), key))
                .isEqualTo("/login?provider=" + key + "&problem=removed");
    }

    @Test
    @DisplayName("people who connected a provider must use it when the policy says so; administrators keep passwords")
    void localLoginPolicy() {
        final HttpTestClient admin = this.admin();
        final String key = this.oidc(admin, Map.of());
        final int number = NEXT.incrementAndGet();
        final String username = "jun" + number;
        final HttpTestClient jun = admin.createUser(this.port, username);
        provider.next(person("jun-" + number, null, false, List.of()));
        final HttpTestClient.Answer connect = jun.send("POST", "/api/v1/me/identities",
                HttpTestClient.json(Map.of("provider", key)));
        assertThat(connect.status()).as(connect.body()).isEqualTo(200);
        assertThat(this.follow(jun, connect.tree().get("url").stringValue()))
                .isEqualTo("/account?connected=" + key);

        assertThat(admin.send("PATCH", "/api/v1/server/settings", HttpTestClient.json(Map.of("localLogin",
                "NOT_FOR_PROVIDER_ACCOUNTS"))).status()).isEqualTo(200);
        try {
            final HttpTestClient again = new HttpTestClient(this.port);
            again.send("GET", "/api/v1/sign-in", null);
            assertThat(again.send("POST", "/api/v1/session", HttpTestClient.json(Map.of("username", username,
                    "password", HttpTestClient.PASSWORD))).status()).isEqualTo(403);
            new HttpTestClient(this.port).loginAsAdministrator();
            assertThat(this.signIn(again, key)).isEqualTo("/");
        } finally {
            admin.send("PATCH", "/api/v1/server/settings", HttpTestClient.json(Map.of("localLogin", "EVERYONE")));
        }
    }

    @Test
    @DisplayName("confirming it is you at the provider counts as a fresh factor, but only with the connected account")
    void confirmThroughProvider() {
        final HttpTestClient admin = this.admin();
        final String key = this.oidc(admin, Map.of());
        final int number = NEXT.incrementAndGet();
        final String token = this.invite(admin, "Mia " + number);
        provider.next(person("mia-" + number, null, false, List.of()));
        final HttpTestClient mia = new HttpTestClient(this.port);
        mia.send("GET", "/api/v1/sign-in", null);
        assertThat(this.follow(mia, mia.send("POST", "/api/v1/links/provider", HttpTestClient.json(Map.of("token",
                token, "provider", key))).tree().get("url").stringValue())).isEqualTo("/");
        assertThat(mia.send("POST", "/api/v1/me/identities", HttpTestClient.json(Map.of("provider", key))).status())
                .as("one account of a provider").isEqualTo(409);
        assertThat(mia.send("GET", "/api/v1/me/identities", null).tree().get("connected").get(0).get("confirms")
                .booleanValue()).as("the provider is the only way to confirm").isTrue();

        final String confirm = mia.send("POST", "/api/v1/me/identities/" + key + "/confirm", null).tree()
                .get("url").stringValue();
        assertThat(confirm).contains("prompt=login").contains("max_age=0");
        assertThat(this.follow(mia, confirm)).isEqualTo("/account?confirmed=" + key);

        final String back = mia.send("POST", "/api/v1/me/identities/" + key + "/confirm", HttpTestClient.json(Map.of(
                "returnTo", "/account/security?tab=passkeys"))).tree().get("url").stringValue();
        assertThat(this.follow(mia, back)).as("the page that asked comes back, so it can retry")
                .isEqualTo("/account/security?tab=passkeys&confirmed=" + key);

        provider.next(person("someone-else-" + number, null, false, List.of()));
        final String other = mia.send("POST", "/api/v1/me/identities/" + key + "/confirm", HttpTestClient.json(
                Map.of("returnTo", "/projects"))).tree().get("url").stringValue();
        assertThat(this.follow(mia, other)).isEqualTo("/projects?provider=" + key + "&problem=mismatch");

        final Map<String, Object> stale = new HashMap<>(person("mia-" + number, null, false, List.of()));
        stale.put(FakeProvider.AUTH_TIME, Instant.now().minus(Duration.ofMinutes(5)).getEpochSecond());
        provider.next(stale);
        assertThat(this.follow(mia, mia.send("POST", "/api/v1/me/identities/" + key + "/confirm", null).tree()
                .get("url").stringValue())).as("a silent sign-in at the provider is no confirmation")
                .isEqualTo("/account?provider=" + key + "&problem=not-fresh");
        stale.put(FakeProvider.AUTH_TIME, FakeProvider.OMIT);
        provider.next(stale);
        assertThat(this.follow(mia, mia.send("POST", "/api/v1/me/identities/" + key + "/confirm", null).tree()
                .get("url").stringValue())).as("nor is one that does not say when")
                .isEqualTo("/account?provider=" + key + "&problem=not-fresh");
        final String username = mia.send("GET", "/api/v1/session", null).tree().get("username").stringValue();
        assertThat(this.kinds(admin, username)).contains("IDENTITY_LINKED");
    }

    @Test
    @DisplayName("an account with a password confirms with it, never through a provider")
    void passwordAccountsConfirmLocally() {
        final HttpTestClient admin = this.admin();
        final String key = this.oidc(admin, Map.of());
        final int number = NEXT.incrementAndGet();
        final HttpTestClient max = admin.createUser(this.port, "max" + number);
        provider.next(person("max-" + number, null, false, List.of()));
        assertThat(this.follow(max, max.send("POST", "/api/v1/me/identities", HttpTestClient.json(Map.of("provider",
                key))).tree().get("url").stringValue())).isEqualTo("/account?connected=" + key);
        assertThat(max.send("GET", "/api/v1/me/identities", null).tree().get("connected").get(0).get("confirms")
                .booleanValue()).isFalse();
        assertThat(max.send("POST", "/api/v1/me/identities/" + key + "/confirm", null).status()).isEqualTo(409);

        provider.next(person("max-" + number, null, false, List.of()));
        final HttpTestClient again = new HttpTestClient(this.port);
        assertThat(this.signIn(again, key)).isEqualTo("/");
        final HttpTestClient.Answer refused = again.send("POST", "/api/v1/me/recovery-codes", null);
        assertThat(refused.status()).as("a provider sign-in is no fresh proof for an account with a password")
                .isEqualTo(403);
    }

    @Test
    @DisplayName("connecting and confirming refuse every return path that could leave this server's pages")
    void returnPathsStayHere() {
        final HttpTestClient admin = this.admin();
        final String key = this.oidc(admin, Map.of());
        final int number = NEXT.incrementAndGet();
        final HttpTestClient lea = admin.createUser(this.port, "lea" + number);
        for (final String path : List.of("//evil.example/account", "/\\evil.example", "https://evil.example/",
                "javascript:alert(1)", "evil.example", "/%2F%2Fevil.example", "/%5Cevil.example", "/%252F%252Fevil",
                "/account\r\nLocation: https://evil.example", "/account#x", "/ account", "/api/v1/session",
                "/api", "/\u00e4", "/%0d%0aSet-Cookie:x=1")) {
            assertThat(lea.send("POST", "/api/v1/me/identities/" + key + "/confirm", HttpTestClient.json(Map.of(
                    "returnTo", path))).status()).as("confirm with %s", path).isEqualTo(422);
            assertThat(lea.send("POST", "/api/v1/me/identities", HttpTestClient.json(Map.of("provider", key,
                    "returnTo", path))).status()).as("connect with %s", path).isEqualTo(422);
        }
        provider.next(person("lea-" + number, null, false, List.of()));
        final HttpTestClient.Answer connect = lea.send("POST", "/api/v1/me/identities", HttpTestClient.json(Map.of(
                "provider", key, "returnTo", "/server/people?filter=invited")));
        assertThat(connect.status()).as(connect.body()).isEqualTo(200);
        assertThat(this.follow(lea, connect.tree().get("url").stringValue()))
                .isEqualTo("/server/people?filter=invited&connected=" + key);
    }

    @Test
    @DisplayName("a required second factor applies to provider sign-ins unless the provider shows it checked one")
    void secondFactorRequirement() {
        final HttpTestClient admin = this.admin();
        final String key = this.oidc(admin, Map.of("allowNewAccounts", true, "requiredGroup", "studio"));
        assertThat(admin.send("PATCH", "/api/v1/server/settings", HttpTestClient.json(Map.of("secondFactor",
                Map.of("requiredFor", "EVERYONE", "gracePeriodHours", 0)))).status()).isEqualTo(200);
        try {
            final int number = NEXT.incrementAndGet();
            provider.next(person("pia-" + number, null, false, List.of("studio")));
            final HttpTestClient pia = new HttpTestClient(this.port);
            assertThat(this.signIn(pia, key)).isEqualTo("/");
            final HttpTestClient.Answer step = pia.send("GET", "/api/v1/session", null);
            assertThat(step.status()).as("the provider checks no second factor itself").isEqualTo(202);
            assertThat(step.tree().get("step").stringValue()).isEqualTo("SET_UP_SECOND_FACTOR");
            assertThat(pia.send("GET", "/api/v1/projects", null).status()).isEqualTo(401);

            this.change(admin, key, Map.of("checksSecondFactor", true));
            provider.next(person("pia-" + number, null, false, List.of("studio")));
            assertThat(this.signIn(new HttpTestClient(this.port), key)).as("an ID token without amr or acr")
                    .isEqualTo("/login?provider=" + key + "&problem=second-factor");
            final Map<String, Object> checked = new HashMap<>(person("pia-" + number, null, false,
                    List.of("studio")));
            checked.put("amr", List.of("pwd", "mfa"));
            provider.next(checked);
            final HttpTestClient again = new HttpTestClient(this.port);
            assertThat(this.signIn(again, key)).isEqualTo("/");
            assertThat(again.send("GET", "/api/v1/session", null).status()).isEqualTo(200);

            this.change(admin, key, Map.of("secondFactorValues", List.of("urn:studio:loa:2")));
            provider.next(checked);
            assertThat(this.signIn(new HttpTestClient(this.port), key)).as("only the values the provider names")
                    .isEqualTo("/login?provider=" + key + "&problem=second-factor");
            checked.put("acr", "urn:studio:loa:2");
            provider.next(checked);
            assertThat(this.signIn(new HttpTestClient(this.port), key)).isEqualTo("/");
        } finally {
            admin.send("PATCH", "/api/v1/server/settings", HttpTestClient.json(Map.of("secondFactor",
                    Map.of("requiredFor", "NOBODY"))));
        }
    }

    @Test
    @DisplayName("an account with an authenticator app is asked for its code after the provider's sign-in")
    void ownSecondFactorAfterProvider() {
        final HttpTestClient admin = this.admin();
        final String key = this.oidc(admin, Map.of());
        final int number = NEXT.incrementAndGet();
        final HttpTestClient rosa = admin.createUser(this.port, "rosa" + number);
        provider.next(person("rosa-" + number, null, false, List.of()));
        assertThat(this.follow(rosa, rosa.send("POST", "/api/v1/me/identities", HttpTestClient.json(Map.of(
                "provider", key))).tree().get("url").stringValue())).isEqualTo("/account?connected=" + key);
        final JsonNode setup = rosa.send("POST", "/api/v1/me/totp/setup", null).tree();
        final byte[] secret = Totp.fromBase32(setup.get("secret").stringValue());
        assertThat(rosa.send("POST", "/api/v1/me/totp", HttpTestClient.json(Map.of("code", Totp.code(secret,
                Totp.step(Instant.now()))))).status()).isEqualTo(200);

        provider.next(person("rosa-" + number, null, false, List.of()));
        final HttpTestClient thief = new HttpTestClient(this.port);
        assertThat(this.signIn(thief, key)).isEqualTo("/");
        final HttpTestClient.Answer step = thief.send("GET", "/api/v1/session", null);
        assertThat(step.status()).as("the provider's password alone is not enough").isEqualTo(202);
        assertThat(step.tree().get("step").stringValue()).isEqualTo("SECOND_FACTOR");
        assertThat(thief.send("GET", "/api/v1/projects", null).status()).isEqualTo(401);
        assertThat(this.kinds(admin, "rosa" + number)).contains("SIGN_IN_SECOND_STEP");

        final String key2 = "discord-" + NEXT.incrementAndGet();
        assertThat(admin.send("POST", "/api/v1/server/sign-in/providers", HttpTestClient.json(Map.of("type",
                "DISCORD", "key", key2, "issuer", provider.discordBase(), "clientId", FakeProvider.CLIENT_ID,
                "clientSecret", FakeProvider.CLIENT_SECRET))).status()).isEqualTo(201);
        final long version = admin.send("GET", "/api/v1/server/sign-in/providers/" + key2, null).tree()
                .get("version").longValue();
        assertThat(admin.send("PATCH", "/api/v1/server/sign-in/providers/" + key2, HttpTestClient.json(Map.of(
                "version", version, "checksSecondFactor", true))).status()).as("Discord never says").isEqualTo(422);
    }

    @Test
    @DisplayName("pressing a button and answers without a sign-in store nothing, and need the public address")
    void anonymousRequestsStoreNothing() {
        final HttpTestClient admin = this.admin();
        final String key = this.oidc(admin, Map.of("allowNewAccounts", true, "requiredGroup", "studio"));
        final long sessions = this.jdbc.sql("SELECT COUNT(*) FROM spring_session").query(Long.class).single();
        final long events = this.jdbc.sql("SELECT COUNT(*) FROM security_event").query(Long.class).single();
        for (int press = 0; press < 5; press++) {
            this.start(new HttpTestClient(this.port), key);
            final HttpResponse<String> back = new HttpTestClient(this.port).exchange("GET",
                    "/api/v1/sign-in/providers/no-such-" + press + "/callback?state=x&code=y", Map.of());
            assertThat(back.statusCode()).isEqualTo(302);
        }
        assertThat(this.jdbc.sql("SELECT COUNT(*) FROM spring_session").query(Long.class).single())
                .isEqualTo(sessions);
        assertThat(this.jdbc.sql("SELECT COUNT(*) FROM security_event").query(Long.class).single())
                .isEqualTo(events);

        provider.next(person("tara-" + NEXT.incrementAndGet(), null, false, List.of("studio")));
        final HttpTestClient tara = new HttpTestClient(this.port);
        assertThat(this.signIn(tara, key)).as("the sign-in itself still works without a session first")
                .isEqualTo("/");
        assertThat(admin.send("PATCH", "/api/v1/server/settings", HttpTestClient.json(Map.of("publicUrl", "")))
                .status()).isEqualTo(200);
        final HttpResponse<String> start = new HttpTestClient(this.port).exchange("GET",
                "/api/v1/sign-in/providers/" + key, Map.of());
        assertThat(start.headers().firstValue("Location").orElseThrow())
                .isEqualTo("/login?provider=" + key + "&problem=no-address");
    }

    @Test
    @DisplayName("signing in as someone else in the same browser leaves nothing of the provider sign-in behind")
    void signInClearsTheSession() {
        final HttpTestClient admin = this.admin();
        final String key = this.oidc(admin, Map.of("allowNewAccounts", true, "requiredGroup", "studio",
                "providerLogout", true));
        provider.next(person("ugo-" + NEXT.incrementAndGet(), null, false, List.of("studio")));
        final HttpTestClient browser = new HttpTestClient(this.port);
        assertThat(this.signIn(browser, key)).isEqualTo("/");
        browser.loginAsAdministrator();
        final HttpTestClient.Answer out = browser.send("DELETE", "/api/v1/session", null);
        assertThat(out.status()).as("no provider to sign out of: %s", out.body()).isEqualTo(204);
    }

    @Test
    @DisplayName("Entra ID groups and roles of another tenant only match names that name that tenant")
    void entraForeignGroups() {
        final HttpTestClient admin = this.admin();
        final String key = "entra-" + NEXT.incrementAndGet();
        assertThat(admin.send("POST", "/api/v1/server/sign-in/providers", HttpTestClient.json(Map.of("type", "ENTRA",
                "key", key, "issuer", provider.entraAuthority(), "tenant", "organizations", "allowedTenants",
                List.of(GOOD_TENANT, OTHER_TENANT), "clientId", FakeProvider.CLIENT_ID,
                "clientSecret", FakeProvider.CLIENT_SECRET))).status()).isEqualTo(201);
        this.change(admin, key, Map.of("enabled", true, "allowNewAccounts", true, "requiredGroup", "studio",
                "administratorGroup", "Parison.Admin"));
        final int number = NEXT.incrementAndGet();
        final Map<String, Object> guest = new HashMap<>(entra("oid-" + number, OTHER_TENANT, "Gus " + number));
        guest.put("roles", List.of("studio", "Parison.Admin"));
        provider.next(guest);
        assertThat(this.signIn(new HttpTestClient(this.port), key)).as("a partner tenant's own role names")
                .isEqualTo("/login?provider=" + key + "&problem=not-allowed");

        final Map<String, Object> home = new HashMap<>(entra("oid-h" + number, GOOD_TENANT, "Hal " + number));
        home.put("roles", List.of("studio"));
        provider.next(home);
        final HttpTestClient hal = new HttpTestClient(this.port);
        assertThat(this.signIn(hal, key)).isEqualTo("/");
        assertThat(hal.send("GET", "/api/v1/session", null).status()).isEqualTo(200);
    }

    @Test
    @DisplayName("an administrator group grants administration and takes it back on loss, never from the last one")
    void administratorGroup() {
        final HttpTestClient admin = this.admin();
        final String key = this.oidc(admin, Map.of("allowNewAccounts", true, "requiredGroup", "studio",
                "administratorGroup", "parison-admins", "removeOnLoss", true));
        final int number = NEXT.incrementAndGet();
        final Map<String, Object> nora = new HashMap<>(person("nora-" + number, null, false,
                List.of("studio", "parison-admins")));
        nora.put("preferred_username", "nora" + number);
        provider.next(nora);
        assertThat(this.signIn(new HttpTestClient(this.port), key)).isEqualTo("/");
        assertThat(admin.send("GET", "/api/v1/people/nora" + number, null).tree().get("administrator")
                .booleanValue()).isTrue();

        nora.put("groups", List.of("studio"));
        provider.next(nora);
        assertThat(this.signIn(new HttpTestClient(this.port), key)).isEqualTo("/");
        assertThat(admin.send("GET", "/api/v1/people/nora" + number, null).tree().get("administrator")
                .booleanValue()).isFalse();
        assertThat(this.kinds(admin, "nora" + number)).contains("ADMINISTRATOR_REVOKED", "ADMINISTRATOR_GRANTED");
    }

    @Test
    @DisplayName("an administrator group takes back only what it granted, and does so without the team setting")
    void administratorGroupTakesBackItsOwn() {
        final HttpTestClient admin = this.admin();
        final String key = this.oidc(admin, Map.of("allowNewAccounts", true, "requiredGroup", "studio",
                "administratorGroup", "parison-admins"));
        final int number = NEXT.incrementAndGet();
        final Map<String, Object> ola = new HashMap<>(person("ola-" + number, null, false,
                List.of("studio", "parison-admins")));
        ola.put("preferred_username", "ola" + number);
        provider.next(ola);
        assertThat(this.signIn(new HttpTestClient(this.port), key)).isEqualTo("/");
        ola.put("groups", List.of("studio"));
        provider.next(ola);
        assertThat(this.signIn(new HttpTestClient(this.port), key)).isEqualTo("/");
        assertThat(admin.send("GET", "/api/v1/people/ola" + number, null).tree().get("administrator")
                .booleanValue()).as("taken back although teams stay on loss").isFalse();

        final HttpTestClient local = admin.createUser(this.port, "lou" + number);
        final long version = admin.send("GET", "/api/v1/users", null).tree().valueStream()
                .filter(user -> user.get("username").stringValue().equals("lou" + number)).findFirst()
                .orElseThrow().get("version").longValue();
        assertThat(admin.send("PATCH", "/api/v1/users/lou" + number, HttpTestClient.json(Map.of("administrator",
                true, "version", version))).status()).isEqualTo(200);
        provider.next(person("lou-" + number, null, false, List.of("studio")));
        assertThat(this.follow(local, local.send("POST", "/api/v1/me/identities", HttpTestClient.json(Map.of(
                "provider", key))).tree().get("url").stringValue())).isEqualTo("/account?connected=" + key);
        provider.next(person("lou-" + number, null, false, List.of("studio")));
        assertThat(this.signIn(new HttpTestClient(this.port), key)).isEqualTo("/");
        assertThat(admin.send("GET", "/api/v1/people/lou" + number, null).tree().get("administrator")
                .booleanValue()).as("an administration granted here stays").isTrue();
    }

    @Test
    @DisplayName("a provider that names another issuer is refused when saved, and one in use alone cannot be removed")
    void savingAndRemoving() {
        final HttpTestClient admin = this.admin();
        final HttpTestClient.Answer wrong = admin.send("POST", "/api/v1/server/sign-in/providers",
                HttpTestClient.json(Map.of("type", "OIDC", "key", "typo-" + NEXT.incrementAndGet(),
                        "issuer", provider.issuer() + "/", "clientId", FakeProvider.CLIENT_ID)));
        assertThat(wrong.status()).isEqualTo(422);
        assertThat(wrong.detail()).contains("use exactly the issuer it names");
        assertThat(admin.send("POST", "/api/v1/server/sign-in/providers", HttpTestClient.json(Map.of("type", "OIDC",
                "key", "plain-" + NEXT.incrementAndGet(), "issuer", "http://id.example.com/realms/studio",
                "clientId", FakeProvider.CLIENT_ID))).status()).as("http only to this machine").isEqualTo(422);

        final String key = this.oidc(admin, Map.of());
        final String token = this.invite(admin, "Olga " + NEXT.incrementAndGet());
        provider.next(person("olga-" + NEXT.get(), null, false, List.of()));
        final HttpTestClient olga = new HttpTestClient(this.port);
        olga.send("GET", "/api/v1/sign-in", null);
        assertThat(this.follow(olga, olga.send("POST", "/api/v1/links/provider", HttpTestClient.json(Map.of("token",
                token, "provider", key))).tree().get("url").stringValue())).isEqualTo("/");
        final HttpTestClient.Answer refused = admin.send("DELETE", "/api/v1/server/sign-in/providers/" + key, null);
        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.detail()).contains("signs in only with Studio Keycloak");

        assertThat(olga.send("GET", "/api/v1/server/sign-in/providers", null).status())
                .as("administrators only").isEqualTo(403);
    }

    @Test
    @DisplayName("a test sign-in shows the claims and what a sign-in would do, without signing anybody in")
    void testSignIn() {
        final HttpTestClient admin = this.admin();
        final String key = this.oidc(admin, Map.of());
        this.change(admin, key, Map.of("enabled", false, "providerLogout", true));
        final int number = NEXT.incrementAndGet();
        provider.next(person("kai-" + number, "kai" + number + "@studio.example", true, List.of("artists")));
        final HttpTestClient.Answer started = admin.send("POST", "/api/v1/server/sign-in/providers/" + key
                + "/test", null);
        assertThat(started.status()).as(started.body()).isEqualTo(200);
        assertThat(this.follow(admin, started.tree().get("url").stringValue()))
                .isEqualTo("/server/sign-in?provider=" + key + "&test=done");
        final JsonNode result = admin.send("GET", "/api/v1/server/sign-in/providers/" + key + "/test", null).tree();
        assertThat(result.get("problem").isNull()).isTrue();
        assertThat(result.get("subject").stringValue()).isEqualTo("kai-" + number);
        assertThat(result.get("emailVerified").booleanValue()).isTrue();
        assertThat(result.get("groups").get(0).stringValue()).isEqualTo("artists");
        assertThat(result.get("outcome").stringValue()).isEqualTo("unknown");
        assertThat(result.get("claims").get("email").stringValue()).isEqualTo("kai" + number + "@studio.example");
        assertThat(result.get("claims").has("nonce")).as("what binds a token to its sign-in is not kept").isFalse();
        assertThat(admin.send("GET", "/api/v1/session", null).tree().get("username").stringValue())
                .isEqualTo("admin");

        final HttpTestClient another = this.admin();
        final JsonNode kept = another.send("GET", "/api/v1/server/sign-in/providers/" + key + "/test", null).tree();
        assertThat(kept.get("subject").stringValue()).as("kept for every administrator, in every browser")
                .isEqualTo("kai-" + number);
        assertThat(kept.get("testedBy").stringValue()).isNotBlank();
        assertThat(kept.toString()).doesNotContain("access_token").doesNotContain("id_token");

        provider.next(person("lou-" + number, null, false, List.of()));
        this.follow(another, another.send("POST", "/api/v1/server/sign-in/providers/" + key + "/test", null).tree()
                .get("url").stringValue());
        assertThat(admin.send("GET", "/api/v1/server/sign-in/providers/" + key + "/test", null).tree().get("subject")
                .stringValue()).as("a new test replaces the last").isEqualTo("lou-" + number);

        final String untested = this.oidc(admin, Map.of());
        assertThat(admin.send("GET", "/api/v1/server/sign-in/providers/" + untested + "/test", null).status())
                .isEqualTo(404);
        assertThat(admin.send("DELETE", "/api/v1/server/sign-in/providers/" + key, null).status())
                .as("removing a tested provider removes its result with it").isEqualTo(204);
    }

    @Test
    @DisplayName("signing out of a provider set to sign out too names its end-session address")
    void providerLogout() {
        final HttpTestClient admin = this.admin();
        final String key = this.oidc(admin, Map.of("allowNewAccounts", true, "requiredGroup", "studio",
                "providerLogout", true));
        provider.next(person("lea-" + NEXT.incrementAndGet(), null, false, List.of("studio")));
        final HttpTestClient browser = new HttpTestClient(this.port);
        assertThat(this.signIn(browser, key)).isEqualTo("/");
        browser.send("GET", "/api/v1/session", null);
        final HttpTestClient.Answer out = browser.send("DELETE", "/api/v1/session", null);
        assertThat(out.status()).isEqualTo(200);
        assertThat(out.tree().get("providerLogoutUrl").stringValue())
                .startsWith(provider.issuer() + "/protocol/openid-connect/logout?client_id=parison")
                .contains("id_token_hint=");
        assertThat(browser.send("GET", "/api/v1/session", null).status()).isEqualTo(401);
    }

    /**
     * Returns a browser signed in as the administrator.
     *
     * @return the browser
     */
    @NotNull
    private HttpTestClient admin() {
        return new HttpTestClient(this.port).loginAsAdministrator();
    }

    /**
     * Sets up and turns on an OpenID Connect provider at the fake provider.
     *
     * @param admin  the administrator
     * @param access further settings, applied after creating it
     * @return the provider key
     */
    @NotNull
    private String oidc(@NotNull final HttpTestClient admin, @NotNull final Map<String, Object> access) {
        final String key = "keycloak-" + NEXT.incrementAndGet();
        final HttpTestClient.Answer created = admin.send("POST", "/api/v1/server/sign-in/providers",
                HttpTestClient.json(Map.of("type", "OIDC", "key", key, "label", "Studio Keycloak",
                        "issuer", provider.issuer(), "clientId", FakeProvider.CLIENT_ID,
                        "clientSecret", FakeProvider.CLIENT_SECRET)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        assertThat(created.tree().get("enabled").booleanValue()).isFalse();
        assertThat(created.tree().get("secretSet").booleanValue()).isTrue();
        assertThat(created.body()).doesNotContain(FakeProvider.CLIENT_SECRET);
        final Map<String, Object> change = new HashMap<>(access);
        change.putIfAbsent("enabled", true);
        this.change(admin, key, change);
        return key;
    }

    /**
     * Changes a provider at its current version.
     *
     * @param admin  the administrator
     * @param key    the provider key
     * @param change the change
     */
    private void change(@NotNull final HttpTestClient admin,
                        @NotNull final String key,
                        @NotNull final Map<String, Object> change) {
        final long version = admin.send("GET", "/api/v1/server/sign-in/providers/" + key, null).tree()
                .get("version").longValue();
        final Map<String, Object> body = new HashMap<>(change);
        body.put("version", version);
        final HttpTestClient.Answer changed = admin.send("PATCH", "/api/v1/server/sign-in/providers/" + key,
                HttpTestClient.json(body));
        assertThat(changed.status()).as(changed.body()).isEqualTo(200);
    }

    /**
     * Adds a person and returns the token of their invitation.
     *
     * @param admin       the administrator
     * @param displayName the person's name
     * @return the token
     */
    @NotNull
    private String invite(@NotNull final HttpTestClient admin, @NotNull final String displayName) {
        return this.invite(admin, displayName, null);
    }

    /**
     * Adds a person with an address and returns the token of their invitation.
     *
     * @param admin       the administrator
     * @param displayName the person's name
     * @param email       the address, or {@code null}
     * @return the token
     */
    @NotNull
    private String invite(@NotNull final HttpTestClient admin,
                          @NotNull final String displayName,
                          @Nullable final String email) {
        final Map<String, Object> body = new HashMap<>(Map.of("displayName", displayName));
        if (email != null) {
            body.put("email", email);
        }
        final HttpTestClient.Answer added = admin.send("POST", "/api/v1/people", HttpTestClient.json(body));
        assertThat(added.status()).as(added.body()).isEqualTo(201);
        final String url = added.tree().get("link").get("url").stringValue();
        return url.substring(url.indexOf("/join/") + "/join/".length());
    }

    /**
     * Signs a browser in with a provider, from the sign-in page's button to the page it ends on.
     *
     * @param browser the browser
     * @param key     the provider key
     * @return the page the browser is sent to
     */
    @NotNull
    private String signIn(@NotNull final HttpTestClient browser, @NotNull final String key) {
        return this.follow(browser, this.start(browser, key));
    }

    /**
     * Presses a provider's button.
     *
     * @param browser the browser
     * @param key     the provider key
     * @return the provider's address the browser is sent to
     */
    @NotNull
    private String start(@NotNull final HttpTestClient browser, @NotNull final String key) {
        final HttpResponse<String> start = browser.exchange("GET", "/api/v1/sign-in/providers/" + key, Map.of());
        assertThat(start.statusCode()).as(start.body()).isEqualTo(302);
        return start.headers().firstValue("Location").orElseThrow();
    }

    /**
     * Goes to the provider and back.
     *
     * @param browser    the browser
     * @param toProvider the provider's address
     * @return the page the browser is sent to
     */
    @NotNull
    private String follow(@NotNull final HttpTestClient browser, @NotNull final String toProvider) {
        return this.back(browser, this.atProvider(toProvider));
    }

    /**
     * Visits the provider, which signs the next person in at once.
     *
     * @param toProvider the provider's address
     * @return the server's callback address the provider sends the browser to
     */
    @NotNull
    private String atProvider(@NotNull final String toProvider) {
        assertThat(toProvider).startsWith(provider.base());
        try {
            final HttpResponse<String> answer = BROWSER.send(HttpRequest.newBuilder(URI.create(toProvider))
                    .timeout(Patience.of(Duration.ofSeconds(10))).GET().build(), HttpResponse.BodyHandlers.ofString());
            assertThat(answer.statusCode()).as(answer.body()).isEqualTo(302);
            return answer.headers().firstValue("Location").orElseThrow();
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(exception);
        }
    }

    /**
     * Comes back from the provider.
     *
     * @param browser  the browser
     * @param callback the callback address
     * @return the page the browser is sent to
     */
    @NotNull
    private String back(@NotNull final HttpTestClient browser, @NotNull final String callback) {
        assertThat(callback).startsWith("http://localhost:" + this.port + "/api/v1/sign-in/providers/");
        final HttpResponse<String> back = browser.exchange("GET", FakeProvider.pathOf(callback), Map.of());
        assertThat(back.statusCode()).as(back.body()).isEqualTo(302);
        return back.headers().firstValue("Location").orElseThrow();
    }

    /**
     * Posts a back-channel logout token as the provider would.
     *
     * @param path  the logout address
     * @param token the token
     * @return the answer's status
     */
    private int logout(@NotNull final String path, @NotNull final String token) {
        try {
            return BROWSER.send(HttpRequest.newBuilder(URI.create("http://localhost:" + this.port + path))
                    .timeout(Patience.of(Duration.ofSeconds(10)))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString("logout_token=" + URLEncoder.encode(token,
                            StandardCharsets.UTF_8))).build(), HttpResponse.BodyHandlers.ofString()).statusCode();
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(exception);
        }
    }

    /**
     * Returns the usernames in an organization's first team.
     *
     * @param admin the administrator
     * @param slug  the organization
     * @return the usernames
     */
    @NotNull
    private List<String> members(@NotNull final HttpTestClient admin, @NotNull final String slug) {
        final List<String> names = new ArrayList<>();
        admin.send("GET", "/api/v1/organizations/" + slug + "/teams", null).tree().get(0).get("members")
                .forEach(member -> names.add(member.get("username").stringValue()));
        return names;
    }

    /**
     * Returns the kinds of a person's security log entries, the newest first.
     *
     * @param admin    the administrator
     * @param username the person
     * @return the kinds
     */
    @NotNull
    private List<String> kinds(@NotNull final HttpTestClient admin, @NotNull final String username) {
        final List<String> kinds = new ArrayList<>();
        admin.send("GET", "/api/v1/security-events?person=" + username, null).tree().get("events")
                .forEach(event -> kinds.add(event.get("kind").stringValue()));
        return kinds;
    }

    /**
     * Builds an OpenID Connect person.
     *
     * @param subject  the subject
     * @param email    the address, or {@code null}
     * @param verified whether it is verified
     * @param groups   the groups
     * @return the claims
     */
    @NotNull
    private static Map<String, Object> person(@NotNull final String subject,
                                              @Nullable final String email,
                                              final boolean verified,
                                              @NotNull final List<String> groups) {
        final Map<String, Object> claims = new HashMap<>(Map.of("sub", subject, "name", "Person " + subject,
                "groups", groups));
        if (email != null) {
            claims.put("email", email);
            claims.put("email_verified", verified);
        }
        return claims;
    }

    /**
     * Builds an Entra ID person.
     *
     * @param oid    the object id
     * @param tenant the tenant
     * @param name   the name
     * @return the claims
     */
    @NotNull
    private static Map<String, Object> entra(@NotNull final String oid,
                                             @NotNull final String tenant,
                                             @NotNull final String name) {
        return Map.of("sub", "pairwise-" + oid, "oid", oid, "tid", tenant, "name", name,
                "email", oid + "@contoso.example", "preferred_username", oid + "@contoso.example");
    }
}
