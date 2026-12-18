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

package de.splatgames.parison.server.identity.account.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.content.history.web.v1.SettableClock;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;

/**
 * Checks the hardening of accounts over real HTTP: password rules and hashing, sessions after a password change,
 * session fixation, the sign-in throttle, invited and disabled accounts, and the security log they write.
 *
 * <p>The server runs on a {@link SettableClock}, so a throttle's wait passes without sleeping. Every failed attempt
 * of this class comes from one address; together they stay below the address's free attempts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:account-security;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
@Import(AccountSecurityApiTest.Clocks.class)
final class AccountSecurityApiTest {

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * The clock of the server.
     */
    @Autowired
    private SettableClock clock;

    /**
     * Reads and changes the database directly, where a test needs a state the API cannot create.
     */
    @Autowired
    private JdbcClient jdbc;

    @Test
    @DisplayName("new passwords are hashed with PBKDF2, and a stored bcrypt hash is replaced at the next sign-in")
    void upgradesHashes() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        admin.createUser(this.port, "berta");
        assertThat(this.hash("berta")).startsWith("{pbkdf2@SpringSecurity_v5_8}");

        this.jdbc.sql("UPDATE app_user SET password_hash = ? WHERE username = 'berta'")
                .param("{bcrypt}" + new BCryptPasswordEncoder().encode(HttpTestClient.PASSWORD)).update();
        final long version = this.version("berta");
        new HttpTestClient(this.port).login("berta");

        assertThat(this.hash("berta")).startsWith("{pbkdf2@SpringSecurity_v5_8}");
        new HttpTestClient(this.port).login("berta");
        assertThat(this.version("berta")).isEqualTo(version + 1);
    }

    @Test
    @DisplayName("a password may have 256 characters in any script, and a common one is refused")
    void checksPasswords() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final String japanese = "翻訳".repeat(128);
        assertThat(admin.send("POST", "/api/v1/users", HttpTestClient.json(Map.of("username", "kaori",
                "displayName", "Kaori", "password", japanese))).status()).isEqualTo(201);
        final HttpTestClient kaori = new HttpTestClient(this.port);
        kaori.send("GET", "/api/v1/setup", null);
        assertThat(kaori.send("POST", "/api/v1/session", HttpTestClient.json(Map.of("username", "kaori",
                "password", japanese))).status()).isEqualTo(200);

        assertThat(admin.send("POST", "/api/v1/users", HttpTestClient.json(Map.of("username", "lazy",
                "displayName", "Lazy", "password", "Qwerty123456"))).detail())
                .isEqualTo("This password is one of the most common passwords, so it is guessed first; choose "
                        + "another one");
        assertThat(admin.send("POST", "/api/v1/users", HttpTestClient.json(Map.of("username", "long",
                "displayName", "Long", "password", "x".repeat(257)))).detail())
                .isEqualTo("The password has more than 256 characters");
    }

    @Test
    @DisplayName("changing the password keeps the session that asked, ends the others and revokes tokens if asked")
    void changingThePasswordEndsOtherSessions() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpTestClient laptop = admin.createUser(this.port, "carla");
        final HttpTestClient phone = new HttpTestClient(this.port).login("carla");
        final String token = laptop.send("POST", "/api/v1/me/tokens", HttpTestClient.json(Map.of("name", "CI")))
                .tree().get("text").stringValue();

        assertThat(laptop.send("PUT", "/api/v1/me/password", HttpTestClient.json(Map.of("currentPassword",
                HttpTestClient.PASSWORD, "newPassword", "a brand new long secret", "revokeTokens", true))).status())
                .isEqualTo(204);

        assertThat(laptop.send("GET", "/api/v1/session", null).status()).isEqualTo(200);
        assertThat(phone.send("GET", "/api/v1/session", null).status()).isEqualTo(401);
        assertThat(HttpTestClient.withToken(this.port, token).send("GET", "/api/v1/projects", null).status())
                .isEqualTo(401);
        final JsonNode changed = this.events(admin, "carla", "PASSWORD_CHANGED").getFirst();
        assertThat(changed.get("details").get("endedSessions").stringValue()).isEqualTo("1");
        assertThat(changed.get("details").get("revokedTokens").stringValue()).isEqualTo("1");
        assertThat(this.events(admin, "carla", "TOKEN_REVOKED").getFirst().get("details").get("count")
                .stringValue()).isEqualTo("1");
    }

    @Test
    @DisplayName("a login gives the browser a new session id, and the old id no longer works")
    void loginChangesTheSessionId() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpTestClient browser = admin.createUser(this.port, "dana");
        final String before = browser.cookie("SESSION");
        final HttpTestClient stolen = HttpTestClient.withoutCsrf(browser);

        browser.login("dana");

        assertThat(browser.cookie("SESSION")).isNotNull().isNotEqualTo(before);
        assertThat(browser.send("GET", "/api/v1/session", null).status()).isEqualTo(200);
        assertThat(stolen.send("GET", "/api/v1/session", null).status()).isEqualTo(401);
    }

    @Test
    @DisplayName("after five failures an account waits, gets 429 with Retry-After, and gets in once the wait is over")
    void throttlesSignIns() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        admin.createUser(this.port, "erin");
        final HttpTestClient browser = new HttpTestClient(this.port);
        browser.send("GET", "/api/v1/setup", null);
        for (int attempt = 0; attempt < 5; attempt++) {
            assertThat(browser.send("POST", "/api/v1/session", HttpTestClient.json(Map.of("username", "erin",
                    "password", "not the password"))).status()).isEqualTo(401);
        }

        final HttpResponse<String> refused = this.post("/api/v1/session", browser, Map.of("username", "erin",
                "password", HttpTestClient.PASSWORD));
        assertThat(refused.statusCode()).isEqualTo(429);
        assertThat(refused.headers().firstValue("Retry-After")).hasValue("1");
        assertThat(refused.body()).contains("\"detail\":\"Too many failed sign-ins; try again in 1 second\"");

        this.clock.advance(Duration.ofSeconds(1));
        assertThat(browser.send("POST", "/api/v1/session", HttpTestClient.json(Map.of("username", "erin",
                "password", HttpTestClient.PASSWORD))).status()).isEqualTo(200);

        final List<String> kinds = this.events(admin, "erin", null).stream().map(event -> event.get("kind")
                .stringValue()).toList();
        assertThat(kinds).containsSubsequence("SIGN_IN_SUCCEEDED", "SIGN_IN_THROTTLED", "SIGN_IN_FAILED");
        assertThat(kinds.stream().filter("SIGN_IN_FAILED"::equals)).hasSize(5);
    }

    @Test
    @DisplayName("an account created without a password is invited: it cannot sign in until its invitation is used")
    void invitedAccountsWait() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpTestClient.Answer created = admin.send("POST", "/api/v1/users", HttpTestClient.json(Map.of(
                "username", "fynn", "displayName", "Fynn")));
        assertThat(created.status()).isEqualTo(201);
        assertThat(created.tree().get("state").stringValue()).isEqualTo("INVITED");
        assertThat(created.tree().get("disabled").booleanValue()).isFalse();
        assertThat(created.tree().get("lastSignInAt").isNull()).isTrue();

        final HttpTestClient.Answer link = admin.send("POST", "/api/v1/users/fynn/links",
                HttpTestClient.json(Map.of("purpose", "INVITE")));
        assertThat(link.status()).as(link.body()).isEqualTo(201);
        assertThat(link.tree().get("absolute").booleanValue()).isFalse();
        final String url = link.tree().get("url").stringValue();
        assertThat(url).startsWith("/join/");
        final String token = url.substring("/join/".length());
        assertThat(token).hasSize(43);

        final HttpTestClient newcomer = new HttpTestClient(this.port);
        newcomer.send("GET", "/api/v1/setup", null);
        final HttpTestClient.Answer pending = newcomer.send("POST", "/api/v1/links/lookup",
                HttpTestClient.json(Map.of("token", token)));
        assertThat(pending.status()).as(pending.body()).isEqualTo(200);
        assertThat(pending.tree().get("purpose").stringValue()).isEqualTo("INVITE");
        assertThat(pending.tree().get("user").get("displayName").stringValue()).isEqualTo("Fynn");
        assertThat(pending.tree().get("createdBy").get("username").stringValue()).isEqualTo("admin");

        assertThat(newcomer.send("POST", "/api/v1/links/password", HttpTestClient.json(Map.of("token", token,
                "password", "short"))).status()).isEqualTo(422);
        final HttpTestClient.Answer joined = newcomer.send("POST", "/api/v1/links/password",
                HttpTestClient.json(Map.of("token", token, "password", "fynn's own long secret")));
        assertThat(joined.status()).as(joined.body()).isEqualTo(200);
        assertThat(joined.tree().get("state").stringValue()).isEqualTo("ACTIVE");
        assertThat(newcomer.send("POST", "/api/v1/session", HttpTestClient.json(Map.of("username", "fynn",
                "password", "fynn's own long secret"))).status()).isEqualTo(200);

        final HttpTestClient.Answer again = newcomer.send("POST", "/api/v1/links/password",
                HttpTestClient.json(Map.of("token", token, "password", "another long secret")));
        assertThat(again.status()).isEqualTo(410);
        assertThat(again.detail()).isEqualTo("This link was used already; a link works once. Ask for a new one.");
        assertThat(admin.send("POST", "/api/v1/users/fynn/links", HttpTestClient.json(Map.of("purpose",
                "INVITE"))).detail()).isEqualTo("The account fynn accepted its invitation already; create a reset "
                + "link instead");
        assertThat(this.events(admin, "fynn", null).stream().map(event -> event.get("kind").stringValue()))
                .containsSubsequence("LINK_REFUSED", "SIGN_IN_SUCCEEDED", "LINK_REDEEMED", "PASSWORD_SET_BY_LINK",
                        "LINK_CREATED", "ACCOUNT_CREATED");
    }

    @Test
    @DisplayName("a reset link replaces the older one, expires, and ends every session when used")
    void resetsPasswords() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpTestClient gina = admin.createUser(this.port, "gina");
        final String first = this.token(admin.send("POST", "/api/v1/users/gina/links",
                HttpTestClient.json(Map.of("purpose", "RESET"))));
        final String second = this.token(admin.send("POST", "/api/v1/users/gina/links",
                HttpTestClient.json(Map.of("purpose", "RESET"))));
        final HttpTestClient stranger = new HttpTestClient(this.port);
        stranger.send("GET", "/api/v1/setup", null);

        assertThat(stranger.send("POST", "/api/v1/links/lookup", HttpTestClient.json(Map.of("token", first)))
                .detail()).isEqualTo("This link was replaced by a newer one or taken back. Use the newest link, or "
                + "ask for a new one.");
        assertThat(stranger.send("POST", "/api/v1/links/lookup", HttpTestClient.json(Map.of("token",
                "no-such-token"))).status()).isEqualTo(404);
        assertThat(stranger.send("POST", "/api/v1/links/password", HttpTestClient.json(Map.of("token", second,
                "password", "gina's new long secret"))).status()).isEqualTo(200);
        assertThat(gina.send("GET", "/api/v1/session", null).status()).isEqualTo(401);

        final String third = this.token(admin.send("POST", "/api/v1/users/gina/links",
                HttpTestClient.json(Map.of("purpose", "RESET"))));
        this.clock.advance(Duration.ofHours(1));
        assertThat(stranger.send("POST", "/api/v1/links/password", HttpTestClient.json(Map.of("token", third,
                "password", "yet another long secret"))).detail()).isEqualTo("This link has expired. Ask for a new "
                + "one.");
        assertThat(admin.send("POST", "/api/v1/users/gina/links", HttpTestClient.json(Map.of("purpose",
                "RECOVERY"))).status()).isEqualTo(422);
        final HttpTestClient again = new HttpTestClient(this.port);
        again.send("GET", "/api/v1/setup", null);
        assertThat(again.send("POST", "/api/v1/session", HttpTestClient.json(Map.of("username", "gina",
                "password", "gina's new long secret"))).status()).isEqualTo(200);
        assertThat(again.send("POST", "/api/v1/users/gina/links", HttpTestClient.json(Map.of("purpose", "RESET")))
                .status()).isEqualTo(403);
        assertThat(this.jdbc.sql("SELECT COUNT(*) FROM account_link WHERE token_hash = ? OR token_hash = ?")
                .param(first).param(second).query(Integer.class).single()).isZero();
    }

    @Test
    @DisplayName("a disabled account keeps its links shut, returns to its state when enabled, and joins no project")
    void disabledAccounts() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        admin.send("POST", "/api/v1/users", HttpTestClient.json(Map.of("username", "hugo", "displayName", "Hugo")));
        final String invite = this.token(admin.send("POST", "/api/v1/users/hugo/links",
                HttpTestClient.json(Map.of("purpose", "INVITE"))));
        final String project = admin.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Starfall"))).location();

        final JsonNode disabled = admin.send("PATCH", "/api/v1/users/hugo", HttpTestClient.json(Map.of(
                "disabled", true, "version", this.version("hugo")))).tree();
        assertThat(disabled.get("state").stringValue()).isEqualTo("DISABLED");
        final HttpTestClient stranger = new HttpTestClient(this.port);
        stranger.send("GET", "/api/v1/setup", null);
        assertThat(stranger.send("POST", "/api/v1/links/lookup", HttpTestClient.json(Map.of("token", invite)))
                .detail()).isEqualTo("The account this link leads into is disabled. Ask an administrator.");
        final HttpTestClient.Answer member = admin.send("PUT", project + "/members/hugo",
                HttpTestClient.json(Map.of("role", "EDITOR")));
        assertThat(member.status()).isEqualTo(409);
        assertThat(member.detail()).isEqualTo("Hugo's account is disabled; an administrator has to enable it before "
                + "Hugo can join a project");

        final JsonNode enabled = admin.send("PATCH", "/api/v1/users/hugo", HttpTestClient.json(Map.of(
                "disabled", false, "version", this.version("hugo")))).tree();
        assertThat(enabled.get("state").stringValue()).isEqualTo("INVITED");
        assertThat(admin.send("PUT", project + "/members/hugo", HttpTestClient.json(Map.of("role", "EDITOR")))
                .status()).isEqualTo(200);
        assertThat(this.events(admin, "hugo", "PROJECT_ROLE_CHANGED").getFirst().get("details").get("role")
                .stringValue()).isEqualTo("EDITOR");
    }

    @Test
    @DisplayName("the security log is for administrators, filters by person, kind and time, and pages newest first")
    void readsTheSecurityLog() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpTestClient ines = admin.createUser(this.port, "ines");
        for (int round = 0; round < 3; round++) {
            ines.send("POST", "/api/v1/me/tokens", HttpTestClient.json(Map.of("name", "token " + round)));
        }

        assertThat(ines.send("GET", "/api/v1/security-events", null).status()).isEqualTo(403);
        assertThat(admin.send("GET", "/api/v1/security-events?kind=NOTHING", null).detail())
                .isEqualTo("There is no kind of security event NOTHING");
        assertThat(admin.send("GET", "/api/v1/security-events?limit=201", null).status()).isEqualTo(422);

        final JsonNode page = admin.send("GET", "/api/v1/security-events?person=ines&kind=TOKEN_CREATED&limit=2",
                null).tree();
        assertThat(page.get("events").values().stream().map(event -> event.get("details").get("token")
                .stringValue())).containsExactly("token 2", "token 1");
        assertThat(page.get("events").get(0).get("actor").get("displayName").stringValue()).isEqualTo("ines");
        assertThat(page.get("events").get(0).get("via").stringValue()).isEqualTo("BROWSER");
        assertThat(page.get("events").get(0).get("address").stringValue()).isIn("127.0.0.1", "0:0:0:0:0:0:0:1");
        final long next = page.get("next").longValue();
        final JsonNode older = admin.send("GET", "/api/v1/security-events?person=ines&kind=TOKEN_CREATED&before="
                + next, null).tree();
        assertThat(older.get("events").values().stream().map(event -> event.get("details").get("token")
                .stringValue())).containsExactly("token 0");
        assertThat(older.get("next").isNull()).isTrue();

        final String future = this.clock.instant().plusSeconds(60).toString();
        assertThat(admin.send("GET", "/api/v1/security-events?person=ines&since=" + future, null).tree()
                .get("events").isEmpty()).isTrue();
        assertThat(admin.send("GET", "/api/v1/security-events?person=ines&until=" + future, null).tree()
                .get("events").size()).isGreaterThanOrEqualTo(5);
        assertThat(admin.send("GET", "/api/v1/security-events?limit=200", null).body())
                .doesNotContain(HttpTestClient.PASSWORD).doesNotContain("pat_");
    }

    /**
     * Returns the security log entries that concern a person, newest first.
     *
     * @param admin  an administrator's browser
     * @param person the username
     * @param kind   the kind, or {@code null} for every kind
     * @return the entries
     */
    @NotNull
    private List<JsonNode> events(@NotNull final HttpTestClient admin,
                                  @NotNull final String person,
                                  @Nullable final String kind) {
        final HttpTestClient.Answer answer = admin.send("GET", "/api/v1/security-events?limit=200&person=" + person
                + (kind == null ? "" : "&kind=" + kind), null);
        assertThat(answer.status()).as(answer.body()).isEqualTo(200);
        return new ArrayList<>(answer.tree().get("events").values());
    }

    /**
     * Returns the token of a created link.
     *
     * @param link the answer that created it
     * @return the token, the last part of the link
     */
    @NotNull
    private String token(@NotNull final HttpTestClient.Answer link) {
        assertThat(link.status()).as(link.body()).isEqualTo(201);
        final String url = link.tree().get("url").stringValue();
        return url.substring(url.lastIndexOf('/') + 1);
    }

    /**
     * Returns the stored password hash of an account.
     *
     * @param username the account
     * @return the hash
     */
    @NotNull
    private String hash(@NotNull final String username) {
        return this.jdbc.sql("SELECT password_hash FROM app_user WHERE username = ?").param(username)
                .query(String.class).single();
    }

    /**
     * Returns the version of an account.
     *
     * @param username the account
     * @return the version
     */
    private long version(@NotNull final String username) {
        return this.jdbc.sql("SELECT version FROM app_user WHERE username = ?").param(username).query(Long.class)
                .single();
    }

    /**
     * Sends a JSON POST with the browser's cookies and CSRF token and returns the whole response, headers included.
     *
     * @param path    the path
     * @param browser the browser whose session and CSRF token are sent
     * @param body    the body
     * @return the response
     */
    @NotNull
    private HttpResponse<String> post(@NotNull final String path,
                                      @NotNull final HttpTestClient browser,
                                      @NotNull final Map<String, ?> body) {
        final String cookies = "XSRF-TOKEN=" + browser.cookie("XSRF-TOKEN");
        final HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + this.port + path))
                .timeout(Patience.of(Duration.ofSeconds(10))).header("Content-Type", "application/json")
                .header("Cookie", cookies).header("X-XSRF-TOKEN", String.valueOf(browser.cookie("XSRF-TOKEN")))
                .POST(HttpRequest.BodyPublishers.ofString(HttpTestClient.json(body))).build();
        try (HttpClient client = HttpClient.newBuilder().connectTimeout(Patience.of(Duration.ofSeconds(10))).build()) {
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for the server", exception);
        }
    }

    /**
     * Runs the server on a {@link SettableClock}.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @TestConfiguration(proxyBeanMethods = false)
    static class Clocks {

        /**
         * Creates the configuration.
         */
        Clocks() {
        }

        /**
         * Returns the clock every component of the server uses.
         *
         * @return the clock
         */
        @NotNull
        @Bean
        @Primary
        SettableClock settableClock() {
            return new SettableClock();
        }
    }
}
