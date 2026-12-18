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

package de.splatgames.parison.server.identity.secondfactor.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.content.history.web.v1.SettableClock;
import de.splatgames.parison.server.identity.account.service.signin.SignInThrottle;
import de.splatgames.parison.server.identity.secondfactor.service.Totp;
import de.splatgames.parison.server.platform.host.service.HostCommands;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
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
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;

/**
 * Checks authenticator apps, recovery codes, the second step of signing in, the server's requirement and its grace
 * period, confirming it is you, and an administrator's removal, over real HTTP.
 *
 * <p>The server runs on a {@link SettableClock}, so codes of later time steps and expired steps need no sleeping.
 * Every failed attempt of this class comes from one address; together they stay below the address's free attempts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:second-factors;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
@Import(SecondFactorApiTest.Clocks.class)
final class SecondFactorApiTest {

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
     * Reads the database directly, to check what is stored.
     */
    @Autowired
    private JdbcClient jdbc;

    /**
     * The host commands.
     */
    @Autowired
    private HostCommands commands;

    @Test
    @DisplayName("an authenticator app is set up with a confirmed code, then every password sign-in asks for a code")
    void asksForTheCodeAfterThePassword() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpTestClient aiko = admin.createUser(this.port, "aiko");
        final String secret = this.enableTotp(aiko);
        assertThat(this.jdbc.sql("SELECT t.secret FROM totp_secret t JOIN app_user u ON u.id = t.user_id "
                + "WHERE u.username = 'aiko'").query(String.class).single()).doesNotContain(secret);
        assertThat(aiko.send("GET", "/api/v1/me/security", null).tree().get("totp").get("enabled").booleanValue())
                .isTrue();

        final HttpTestClient browser = new HttpTestClient(this.port);
        browser.send("GET", "/api/v1/setup", null);
        final HttpTestClient.Answer step = this.password(browser, "aiko");
        assertThat(step.status()).isEqualTo(202);
        assertThat(step.tree().get("step").stringValue()).isEqualTo("SECOND_FACTOR");
        assertThat(texts(step.tree().get("methods"))).containsExactly("TOTP", "RECOVERY_CODE");
        assertThat(browser.send("GET", "/api/v1/session", null).status()).isEqualTo(202);
        assertThat(browser.send("GET", "/api/v1/projects", null).status()).isEqualTo(401);
        assertThat(browser.send("GET", "/api/v1/me/security", null).status()).isEqualTo(401);

        assertThat(browser.send("POST", "/api/v1/session/totp", code("000000")).status()).isEqualTo(401);
        this.clock.advance(Duration.ofSeconds(30));
        final HttpTestClient.Answer done = browser.send("POST", "/api/v1/session/totp", code(this.now(secret)));
        assertThat(done.status()).as(done.body()).isEqualTo(200);
        assertThat(done.tree().get("username").stringValue()).isEqualTo("aiko");
        assertThat(browser.send("GET", "/api/v1/projects", null).status()).isEqualTo(200);

        final HttpTestClient again = new HttpTestClient(this.port);
        again.send("GET", "/api/v1/setup", null);
        this.password(again, "aiko");
        assertThat(again.send("POST", "/api/v1/session/totp", code(this.now(secret))).detail())
                .as("a code works once").startsWith("That code is not right");
        final List<String> methods = this.events(admin, "aiko", "SIGN_IN_SUCCEEDED").stream()
                .map(event -> event.get("details").get("method").stringValue()).toList();
        assertThat(methods).contains("password+totp");
        assertThat(this.events(admin, "aiko", "SIGN_IN_SECOND_STEP")).hasSizeGreaterThanOrEqualTo(2);
        assertThat(admin.send("GET", "/api/v1/people", null).body()).contains("\"secondFactor\":true");
    }

    @Test
    @DisplayName("a recovery code finishes the step once, and five wrong codes end the step")
    void recoveryCodesWorkOnce() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpTestClient boris = admin.createUser(this.port, "boris");
        final List<String> codes = new ArrayList<>();
        this.enableTotp(boris, codes);
        assertThat(codes).hasSize(10).allMatch(code -> code.matches("[A-Z2-7]{5}-[A-Z2-7]{5}"));
        assertThat(this.jdbc.sql("SELECT c.code_hash FROM recovery_code c JOIN app_user u ON u.id = c.user_id "
                + "WHERE u.username = 'boris'").query(String.class).list())
                .hasSize(10).noneMatch(hash -> hash.contains(codes.getFirst().replace("-", "")));

        final HttpTestClient browser = new HttpTestClient(this.port);
        browser.send("GET", "/api/v1/setup", null);
        this.password(browser, "boris");
        assertThat(browser.send("POST", "/api/v1/session/recovery-code", code(codes.getFirst().toLowerCase(Locale.ROOT)
                .replace("-", ""))).status()).isEqualTo(200);
        assertThat(boris.send("GET", "/api/v1/me/security", null).tree().get("recoveryCodes").get("left").intValue())
                .isEqualTo(9);

        final HttpTestClient thief = new HttpTestClient(this.port);
        thief.send("GET", "/api/v1/setup", null);
        this.password(thief, "boris");
        assertThat(thief.send("POST", "/api/v1/session/recovery-code", code(codes.getFirst())).status())
                .isEqualTo(401);
        for (int attempt = 2; attempt < 5; attempt++) {
            assertThat(thief.send("POST", "/api/v1/session/totp", code("123456")).status()).isEqualTo(401);
        }
        this.clock.advance(Duration.ofSeconds(1));
        final HttpTestClient.Answer last = thief.send("POST", "/api/v1/session/totp", code("123456"));
        assertThat(last.status()).isEqualTo(410);
        assertThat(thief.send("GET", "/api/v1/session", null).status()).isEqualTo(401);
        this.clock.advance(Duration.ofMinutes(2));
    }

    @Test
    @DisplayName("a step that took longer than five minutes is over")
    void stepsExpire() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpTestClient cleo = admin.createUser(this.port, "cleo");
        final String secret = this.enableTotp(cleo);
        final HttpTestClient browser = new HttpTestClient(this.port);
        browser.send("GET", "/api/v1/setup", null);
        this.password(browser, "cleo");

        this.clock.advance(Duration.ofMinutes(6));

        assertThat(browser.send("POST", "/api/v1/session/totp", code(this.now(secret))).status()).isEqualTo(410);
        assertThat(browser.send("GET", "/api/v1/session", null).status()).isEqualTo(401);
    }

    @Test
    @DisplayName("removing the app needs a recent proof; the password confirms it, and the codes go with the app")
    void removingNeedsAFreshProof() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpTestClient dev = admin.createUser(this.port, "dev");
        this.enableTotp(dev);

        this.clock.advance(Duration.ofMinutes(11));
        final HttpTestClient.Answer refused = dev.send("DELETE", "/api/v1/me/totp", null);
        assertThat(refused.status()).isEqualTo(403);
        assertThat(refused.tree().get("type").stringValue()).isEqualTo("urn:parison:problem:confirm-identity");
        assertThat(dev.send("POST", "/api/v1/me/recovery-codes", null).status()).isEqualTo(403);

        assertThat(dev.send("POST", "/api/v1/session/confirm", HttpTestClient.json(Map.of("password",
                HttpTestClient.PASSWORD))).status()).isEqualTo(204);
        assertThat(dev.send("POST", "/api/v1/me/recovery-codes", null).tree().get("recoveryCodes")).hasSize(10);
        assertThat(dev.send("DELETE", "/api/v1/me/totp", null).status()).isEqualTo(204);

        final JsonNode security = dev.send("GET", "/api/v1/me/security", null).tree();
        assertThat(security.get("totp").get("enabled").booleanValue()).isFalse();
        assertThat(security.get("recoveryCodes").get("total").intValue()).isZero();
        assertThat(new HttpTestClient(this.port).login("dev").send("GET", "/api/v1/session", null).status())
                .isEqualTo(200);
        assertThat(this.events(admin, "dev", "SECOND_FACTOR_REMOVED").stream()
                .map(event -> event.get("details").get("factor").stringValue()).toList())
                .contains("totp", "recovery-codes");
    }

    @Test
    @DisplayName("sensitive administration needs a fresh proof: adding people, tokens, links and settings")
    void administrationNeedsAFreshProof() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        admin.createUser(this.port, "elif");
        this.clock.advance(Duration.ofMinutes(11));
        final Map<String, String> changes = Map.of(
                "/api/v1/people", HttpTestClient.json(Map.of("displayName", "Fresh Person")),
                "/api/v1/me/tokens", HttpTestClient.json(Map.of("name", "Late")),
                "/api/v1/users/elif/links", HttpTestClient.json(Map.of("purpose", "RESET")));
        for (final Map.Entry<String, String> change : changes.entrySet()) {
            final HttpTestClient.Answer refused = admin.send("POST", change.getKey(), change.getValue());
            assertThat(refused.status()).as(change.getKey()).isEqualTo(403);
            assertThat(refused.tree().get("type").stringValue()).isEqualTo("urn:parison:problem:confirm-identity");
        }
        assertThat(admin.send("PATCH", "/api/v1/server/settings", HttpTestClient.json(Map.of("localLogin",
                "EVERYONE"))).status()).isEqualTo(403);
        assertThat(admin.send("PATCH", "/api/v1/users/elif", HttpTestClient.json(Map.of("administrator", true,
                "version", 0))).status()).isEqualTo(403);

        assertThat(admin.send("POST", "/api/v1/session/confirm", HttpTestClient.json(Map.of("password",
                HttpTestClient.PASSWORD))).status()).isEqualTo(204);
        for (final Map.Entry<String, String> change : changes.entrySet()) {
            assertThat(admin.send("POST", change.getKey(), change.getValue()).status()).as(change.getKey())
                    .isEqualTo(201);
        }
    }

    @Test
    @DisplayName("a required factor gets a grace period, then the sign-in sets one up before it finishes")
    void enforcesThePolicy() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        admin.createUser(this.port, "emi");
        assertThat(admin.send("PATCH", "/api/v1/server/settings", HttpTestClient.json(Map.of("secondFactor",
                Map.of("requiredFor", "EVERYONE", "gracePeriodHours", 24)))).status()).isEqualTo(200);
        try {
            final HttpTestClient during = new HttpTestClient(this.port).login("emi");
            final JsonNode security = during.send("GET", "/api/v1/me/security", null).tree();
            assertThat(security.get("required").booleanValue()).isTrue();
            assertThat(security.get("due").isString()).isTrue();

            this.clock.advance(Duration.ofHours(25));
            final HttpTestClient browser = new HttpTestClient(this.port);
            browser.send("GET", "/api/v1/setup", null);
            final HttpTestClient.Answer step = this.password(browser, "emi");
            assertThat(step.status()).isEqualTo(202);
            assertThat(step.tree().get("step").stringValue()).isEqualTo("SET_UP_SECOND_FACTOR");
            assertThat(browser.send("POST", "/api/v1/session/totp", code("123456")).status()).isEqualTo(409);

            final String secret = browser.send("POST", "/api/v1/session/setup/totp", null).tree().get("secret")
                    .stringValue();
            final HttpTestClient.Answer enrolled = browser.send("POST", "/api/v1/session/setup/totp/confirm",
                    code(this.now(secret)));
            assertThat(enrolled.status()).as(enrolled.body()).isEqualTo(200);
            assertThat(enrolled.tree().get("user").get("username").stringValue()).isEqualTo("emi");
            assertThat(enrolled.tree().get("recoveryCodes")).hasSize(10);
            assertThat(browser.send("GET", "/api/v1/projects", null).status()).isEqualTo(200);

            this.clock.advance(Duration.ofMinutes(11));
            browser.send("POST", "/api/v1/session/confirm", code(this.now(secret)));
            assertThat(browser.send("DELETE", "/api/v1/me/totp", null).status()).as("the last required factor")
                    .isEqualTo(409);
        } finally {
            admin.send("PATCH", "/api/v1/server/settings", HttpTestClient.json(Map.of("secondFactor",
                    Map.of("requiredFor", "NOBODY"))));
        }
    }

    @Test
    @DisplayName("an administrator removes a colleague's factors after confirming, and the host command clears them")
    void administratorsAndTheHostRemoveFactors() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpTestClient finn = admin.createUser(this.port, "finn");
        this.enableTotp(finn);
        final HttpTestClient gus = admin.createUser(this.port, "gus");
        this.enableTotp(gus);
        assertThat(finn.send("DELETE", "/api/v1/users/gus/second-factor", null).status()).isEqualTo(403);

        this.clock.advance(Duration.ofMinutes(11));
        assertThat(admin.send("DELETE", "/api/v1/users/finn/second-factor", null).status()).isEqualTo(403);
        admin.send("POST", "/api/v1/session/confirm", HttpTestClient.json(Map.of("password",
                HttpTestClient.PASSWORD)));
        assertThat(admin.send("DELETE", "/api/v1/users/finn/second-factor", null).status()).isEqualTo(204);
        assertThat(admin.send("DELETE", "/api/v1/users/admin/second-factor", null).status()).isEqualTo(409);
        assertThat(this.password(new HttpTestClient(this.port), "finn").status()).isEqualTo(200);
        final JsonNode removed = this.events(admin, "finn", "SECOND_FACTOR_REMOVED").getFirst();
        assertThat(removed.get("actor").get("username").stringValue()).isEqualTo("admin");

        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        this.commands.run(List.of("reset-link", "gus", "--clear-2fa"), new PrintStream(out, true,
                StandardCharsets.UTF_8), new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8));
        assertThat(out.toString(StandardCharsets.UTF_8).replace(System.lineSeparator(), "\n")).contains(
                "Second factors removed (totp): 1.\n", "Second factors removed (recovery-codes): 10.\n");
        assertThat(this.jdbc.sql("SELECT count(*) FROM totp_secret t JOIN app_user u ON u.id = t.user_id "
                + "WHERE u.username = 'gus'").query(Long.class).single()).isZero();
    }

    @Test
    @DisplayName("an API token cannot change second factors or confirm")
    void tokensCannotChangeFactors() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpTestClient hal = admin.createUser(this.port, "hal");
        final String token = hal.send("POST", "/api/v1/me/tokens", HttpTestClient.json(Map.of("name", "CI")))
                .tree().get("text").stringValue();
        final HttpTestClient tool = HttpTestClient.withToken(this.port, token);

        assertThat(tool.send("GET", "/api/v1/me/security", null).status()).isEqualTo(200);
        assertThat(tool.send("POST", "/api/v1/me/totp/setup", null).status()).isEqualTo(403);
        assertThat(tool.send("POST", "/api/v1/session/confirm", HttpTestClient.json(Map.of("password",
                HttpTestClient.PASSWORD))).status()).isEqualTo(403);
    }

    @Test
    @DisplayName("knowing the password does not reset the count of wrong codes: guessing the code soon waits long")
    void rightPasswordKeepsTheCodeCount() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpTestClient hector = admin.createUser(this.port, "hector");
        final String secret = this.enableTotp(hector);
        int refusedAt = -1;
        for (int attempt = 0; attempt < 30 && refusedAt < 0; attempt++) {
            this.clock.advance(Duration.ofMinutes(20));
            final HttpTestClient thief = new HttpTestClient(this.port);
            assertThat(this.password(thief, "hector").status()).as("attempt %d", attempt).isEqualTo(202);
            final int status = thief.send("POST", "/api/v1/session/totp", code("000000")).status();
            if (status == 429) {
                refusedAt = attempt;
                assertThat(thief.send("POST", "/api/v1/session/totp", code(this.now(secret))).status())
                        .as("even the right code waits").isEqualTo(429);
            } else {
                assertThat(status).isEqualTo(401);
            }
        }
        assertThat(refusedAt).as("twenty minutes between tries soon is not enough").isBetween(10, 22);
        this.clock.advance(SignInThrottle.MAX_SECOND_FACTOR_WAIT);
        final HttpTestClient owner = new HttpTestClient(this.port);
        this.password(owner, "hector");
        assertThat(owner.send("POST", "/api/v1/session/totp", code(this.now(secret))).status()).isEqualTo(200);
        this.clock.advance(Duration.ofSeconds(30));
        final HttpTestClient later = new HttpTestClient(this.port);
        this.password(later, "hector");
        assertThat(later.send("POST", "/api/v1/session/totp", code("000000")).status())
                .as("the finished sign-in cleared the count").isEqualTo(401);
        this.clock.advance(Duration.ofDays(2));
    }

    @Test
    @DisplayName("parallel wrong codes are held to the free attempts and never answer 500")
    void parallelCodes() throws Exception {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpTestClient ivo = admin.createUser(this.port, "ivo");
        this.enableTotp(ivo);
        final HttpTestClient thief = new HttpTestClient(this.port);
        assertThat(this.password(thief, "ivo").status()).isEqualTo(202);
        final List<Integer> statuses = Collections.synchronizedList(new ArrayList<>());
        try (ExecutorService pool = Executors.newFixedThreadPool(20)) {
            final List<Future<?>> sent = new ArrayList<>();
            for (int attempt = 0; attempt < 40; attempt++) {
                sent.add(pool.submit(() -> statuses.add(thief.send("POST", "/api/v1/session/totp",
                        code("000000")).status())));
            }
            for (final Future<?> one : sent) {
                one.get(Patience.seconds(30), TimeUnit.SECONDS);
            }
        }
        assertThat(statuses).hasSize(40).doesNotContain(500);
        assertThat(statuses.stream().filter(status -> status == 401 || status == 410).count())
                .as("codes that were checked").isLessThanOrEqualTo(SignInThrottle.FREE_SECOND_FACTOR_FAILURES);
        this.clock.advance(Duration.ofDays(2));
    }

    /**
     * Sets up an authenticator app for a signed-in browser.
     *
     * @param browser the browser
     * @return the app's secret in Base32
     */
    @NotNull
    private String enableTotp(@NotNull final HttpTestClient browser) {
        return this.enableTotp(browser, new ArrayList<>());
    }

    /**
     * Sets up an authenticator app for a signed-in browser and collects the recovery codes.
     *
     * @param browser the browser
     * @param codes   receives the recovery codes
     * @return the app's secret in Base32
     */
    @NotNull
    private String enableTotp(@NotNull final HttpTestClient browser, @NotNull final List<String> codes) {
        final JsonNode setup = browser.send("POST", "/api/v1/me/totp/setup", null).tree();
        final String secret = setup.get("secret").stringValue();
        assertThat(setup.get("uri").stringValue()).startsWith("otpauth://totp/Parison:")
                .contains("secret=" + secret, "issuer=Parison", "digits=6", "period=30");
        assertThat(browser.send("POST", "/api/v1/me/totp", code("000000")).status()).isEqualTo(422);
        final HttpTestClient.Answer enabled = browser.send("POST", "/api/v1/me/totp", code(this.now(secret)));
        assertThat(enabled.status()).as(enabled.body()).isEqualTo(200);
        codes.addAll(texts(enabled.tree().get("recoveryCodes")));
        this.clock.advance(Duration.ofSeconds(30));
        return secret;
    }

    /**
     * Sends the password step of a sign-in.
     *
     * @param browser  the browser
     * @param username the account; the password is {@link HttpTestClient#PASSWORD}
     * @return the answer
     */
    @NotNull
    private HttpTestClient.Answer password(@NotNull final HttpTestClient browser, @NotNull final String username) {
        browser.send("GET", "/api/v1/setup", null);
        return browser.send("POST", "/api/v1/session", HttpTestClient.json(Map.of("username", username,
                "password", HttpTestClient.PASSWORD)));
    }

    /**
     * Returns the code an app with a secret shows now.
     *
     * @param secret the secret in Base32
     * @return the code
     */
    @NotNull
    private String now(@NotNull final String secret) {
        return Totp.code(Totp.fromBase32(secret), Totp.step(this.clock.instant()));
    }

    /**
     * Returns the body of a typed code.
     *
     * @param code the code
     * @return the JSON
     */
    @NotNull
    private static String code(@NotNull final String code) {
        return HttpTestClient.json(Map.of("code", code));
    }

    /**
     * Returns the texts of a JSON array.
     *
     * @param array the array, or {@code null}
     * @return the texts
     */
    @NotNull
    private static List<String> texts(@Nullable final JsonNode array) {
        final List<String> texts = new ArrayList<>();
        if (array != null) {
            array.values().forEach(value -> texts.add(value.stringValue()));
        }
        return texts;
    }

    /**
     * Returns security log entries about a person.
     *
     * @param admin  a browser signed in as administrator
     * @param person the person
     * @param kind   the kind
     * @return the entries, newest first
     */
    @NotNull
    private List<JsonNode> events(@NotNull final HttpTestClient admin,
                                  @NotNull final String person,
                                  @NotNull final String kind) {
        final HttpTestClient.Answer answer = admin.send("GET", "/api/v1/security-events?limit=200&person=" + person
                + "&kind=" + kind, null);
        assertThat(answer.status()).as(answer.body()).isEqualTo(200);
        return new ArrayList<>(answer.tree().get("events").values());
    }

    /**
     * Gives the server a clock the tests move.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @TestConfiguration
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
