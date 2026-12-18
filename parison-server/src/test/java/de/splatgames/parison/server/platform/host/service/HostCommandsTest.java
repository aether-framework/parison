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

package de.splatgames.parison.server.platform.host.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.identity.account.service.AdministratorGuard;
import de.splatgames.parison.server.platform.settings.service.LocalLoginPolicy;
import de.splatgames.parison.server.platform.settings.service.ServerSettings;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

/**
 * Checks the recovery commands on the host and the protection of the last active administrator, against a running
 * server, so their effect is seen through the API.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:host-commands;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
final class HostCommandsTest {

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * The commands under test.
     */
    @Autowired
    private HostCommands commands;

    /**
     * Reads accounts.
     */
    @Autowired
    private UserRepository users;

    /**
     * Guards the last administrator.
     */
    @Autowired
    private AdministratorGuard guard;

    /**
     * Reads the local-login policy.
     */
    @Autowired
    private ServerSettings settings;

    /**
     * Runs the direct guard call in a transaction.
     */
    @Autowired
    private PlatformTransactionManager transactions;

    @Test
    @DisplayName("reset-link prints a one-hour link that sets a new password and ends every session")
    void printsAResetLink() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpTestClient nora = admin.createUser(this.port, "nora");

        final Run run = this.run("reset-link", "nora", "--clear-2fa");

        assertThat(run.code()).as(run.err()).isEqualTo(HostCommands.OK);
        final Matcher link = Pattern.compile("\n  (/reset/([A-Za-z0-9_-]{43}))\n").matcher(run.out());
        assertThat(link.find()).as(run.out()).isTrue();
        assertThat(run.out()).startsWith("One-time link for nora (nora), valid until ")
                .contains("The server's public address is not set: put it in front of the link, for example\n"
                        + "http://localhost:8080" + link.group(1) + "\n")
                .contains("Sessions ended: 1.\n")
                .contains("Second factors removed (totp): 0.\n", "Second factors removed (recovery-codes): 0.\n")
                .endsWith("Second factors removed (passkey): 0.\n");
        assertThat(nora.send("GET", "/api/v1/session", null).status()).isEqualTo(401);

        final HttpTestClient browser = new HttpTestClient(this.port);
        browser.send("GET", "/api/v1/setup", null);
        final HttpTestClient.Answer pending = browser.send("POST", "/api/v1/links/lookup",
                HttpTestClient.json(Map.of("token", link.group(2))));
        assertThat(pending.tree().get("purpose").stringValue()).isEqualTo("RECOVERY");
        assertThat(pending.tree().get("createdBy").isNull()).isTrue();
        assertThat(browser.send("POST", "/api/v1/links/password", HttpTestClient.json(Map.of("token",
                link.group(2), "password", "nora's recovered secret"))).status()).isEqualTo(200);

        final JsonNode recovery = admin.send("GET", "/api/v1/security-events?person=nora&kind=HOST_RECOVERY", null)
                .tree().get("events").get(0);
        assertThat(recovery.get("via").stringValue()).isEqualTo("HOST");
        assertThat(recovery.get("actor").isNull()).isTrue();
        assertThat(recovery.get("details").get("command").stringValue()).isEqualTo("reset-link --clear-2fa");
        assertThat(this.run("reset-link", "nobody").err()).isEqualTo("There is no user nobody.\n");
        assertThat(this.run("reset-link").code()).isEqualTo(HostCommands.USAGE);
    }

    @Test
    @DisplayName("grant-admin enables a disabled account and makes it an administrator; enable-local-login reopens")
    void grantsAdministration() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        admin.createUser(this.port, "otto");
        admin.send("PATCH", "/api/v1/users/otto", HttpTestClient.json(Map.of("disabled", true, "version",
                this.users.findByUsername("otto").orElseThrow().version())));
        assertThat(this.run("reset-link", "otto").err()).startsWith("The account otto is disabled.");

        final Run granted = this.run("grant-admin", "otto");

        assertThat(granted.out()).isEqualTo("""
                The account otto was disabled and is enabled again.
                otto (otto) is an administrator now.
                """);
        final UserEntity otto = this.users.findByUsername("otto").orElseThrow();
        assertThat(otto.active()).isTrue();
        assertThat(otto.administrator()).isTrue();
        assertThat(this.run("grant-admin", "otto").out()).isEqualTo("otto (otto) is an administrator already.\n");

        admin.send("PATCH", "/api/v1/server/settings", HttpTestClient.json(Map.of("localLogin",
                "NOT_FOR_PROVIDER_ACCOUNTS")));
        assertThat(this.run("enable-local-login").out()).isEqualTo("Everyone with a password can sign in with it "
                + "again.\n");
        assertThat(this.settings.localLogin()).isEqualTo(LocalLoginPolicy.EVERYONE);
        assertThat(admin.send("GET", "/api/v1/security-events?kind=SETTINGS_CHANGED", null).tree().get("events")
                .get(0).get("via").stringValue()).isEqualTo("HOST");
    }

    @Test
    @DisplayName("two administrators who demote each other at once cannot both succeed, and the refusal is logged")
    void keepsTheLastAdministrator() throws Exception {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        assertThat(admin.send("POST", "/api/v1/users", HttpTestClient.json(Map.of("username", "ada",
                "displayName", "Ada", "password", HttpTestClient.PASSWORD, "administrator", true))).status())
                .isEqualTo(201);
        for (final UserEntity other : this.users.findAll()) {
            if (other.administrator() && !other.username().equals("admin") && !other.username().equals("ada")) {
                admin.send("PATCH", "/api/v1/users/" + other.username(), HttpTestClient.json(Map.of(
                        "administrator", false, "version", other.version())));
            }
        }
        final HttpTestClient ada = new HttpTestClient(this.port).login("ada");
        final long adminVersion = this.users.findByUsername("admin").orElseThrow().version();
        final long adaVersion = this.users.findByUsername("ada").orElseThrow().version();

        final CountDownLatch start = new CountDownLatch(1);
        final List<Integer> statuses;
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            final Future<Integer> one = pool.submit(() -> {
                start.await(Patience.seconds(10), TimeUnit.SECONDS);
                return admin.send("PATCH", "/api/v1/users/ada", HttpTestClient.json(Map.of("administrator", false,
                        "version", adaVersion))).status();
            });
            final Future<Integer> two = pool.submit(() -> {
                start.await(Patience.seconds(10), TimeUnit.SECONDS);
                return ada.send("PATCH", "/api/v1/users/admin", HttpTestClient.json(Map.of("administrator", false,
                        "version", adminVersion))).status();
            });
            start.countDown();
            statuses = List.of(one.get(Patience.seconds(20), TimeUnit.SECONDS),
                    two.get(Patience.seconds(20), TimeUnit.SECONDS));
        }

        assertThat(statuses.stream().filter(status -> status == 200)).hasSize(1);
        assertThat(statuses).allMatch(status -> status == 200 || status == 403 || status == 409);
        final List<UserEntity> administrators = this.users.findAll().stream().filter(UserEntity::administrator)
                .filter(UserEntity::active).toList();
        assertThat(administrators).hasSize(1);

        final UserEntity last = administrators.getFirst();
        final TransactionTemplate transaction = new TransactionTemplate(this.transactions);
        assertThatThrownBy(() -> transaction.executeWithoutResult(status -> this.guard.requireAnother(null, last,
                AdministratorGuard.Change.DISABLE))).isInstanceOfSatisfying(ApiException.class, refused -> {
                    assertThat(refused.status().value()).isEqualTo(409);
                    assertThat(refused.getMessage()).isEqualTo(last.displayName() + " is the only active "
                            + "administrator of this server; make somebody else an administrator first");
                });
        final HttpTestClient survivor = new HttpTestClient(this.port).login(last.username());
        final JsonNode logged = survivor.send("GET", "/api/v1/security-events?kind=LAST_ADMINISTRATOR_PROTECTED",
                null).tree().get("events").get(0);
        assertThat(logged.get("subject").get("username").stringValue()).isEqualTo(last.username());
        assertThat(logged.get("details").get("change").stringValue()).isEqualTo("disable");

        final String other = last.username().equals("admin") ? "ada" : "admin";
        assertThat(survivor.send("PATCH", "/api/v1/users/" + other, HttpTestClient.json(Map.of("administrator", true,
                "version", this.users.findByUsername(other).orElseThrow().version()))).status()).isEqualTo(200);
    }

    /**
     * Runs a command and keeps what it printed.
     *
     * @param args the words after {@code admin}
     * @return the exit code and the output
     */
    @NotNull
    private Run run(@NotNull final String... args) {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        final ByteArrayOutputStream err = new ByteArrayOutputStream();
        final int code = this.commands.run(List.of(args), new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8));
        return new Run(code, text(out), text(err));
    }

    /**
     * Returns what was printed, with every line ended by a line feed: the commands end their lines as the platform
     * does.
     *
     * @param printed the printed bytes
     * @return the text
     */
    @NotNull
    private static String text(@NotNull final ByteArrayOutputStream printed) {
        return printed.toString(StandardCharsets.UTF_8).replace(System.lineSeparator(), "\n");
    }

    /**
     * What a command did.
     *
     * @param code the exit code
     * @param out  what it printed to standard output
     * @param err  what it printed to standard error
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Run(int code, @NotNull String out, @NotNull String err) {
    }
}
