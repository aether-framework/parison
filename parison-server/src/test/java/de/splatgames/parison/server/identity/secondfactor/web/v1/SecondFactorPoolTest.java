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

import com.zaxxer.hikari.HikariDataSource;
import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.content.history.web.v1.SettableClock;
import de.splatgames.parison.server.identity.secondfactor.service.Totp;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.sql.SQLException;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import javax.sql.DataSource;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;

/**
 * Checks that refusing a second-factor code needs no more than the one database connection its request holds.
 *
 * <p>Checking a code locks the account's codes. If the refusal were logged in a transaction of its own, it would need
 * a second connection while the first one still holds that lock; parallel attempts that wait for the lock would then
 * hold every connection of the pool, and the server would stall until the pool gives up. With a pool of exactly one
 * connection that stall happens on every single refusal. The server starts with its usual pool, since Flyway needs two
 * connections; once the account is set up, the test shrinks the pool to one connection with a short wait for it, so a
 * refusal that asks for a second connection fails with 500 instead of answering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"spring.datasource.url=jdbc:h2:mem:second-factor-pool;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1",
                "spring.datasource.hikari.connection-timeout=1000"})
@ActiveProfiles("test")
@Import(SecondFactorApiTest.Clocks.class)
final class SecondFactorPoolTest {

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
     * Reads the security log directly.
     */
    @Autowired
    private JdbcClient jdbc;

    /**
     * The server's connection pool.
     */
    @Autowired
    private DataSource dataSource;

    @Test
    @DisplayName("a wrong code at sign-in and when confirming is refused and logged on a single connection")
    void refusesWithOneConnection() throws SQLException {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpTestClient nia = admin.createUser(this.port, "nia");
        final String secret = nia.send("POST", "/api/v1/me/totp/setup", null).tree().get("secret").stringValue();
        assertThat(nia.send("POST", "/api/v1/me/totp", code(this.now(secret))).status()).isEqualTo(200);
        this.clock.advance(Duration.ofSeconds(30));
        this.shrinkPoolToOneConnection();

        final HttpTestClient browser = new HttpTestClient(this.port);
        browser.send("GET", "/api/v1/setup", null);
        assertThat(browser.send("POST", "/api/v1/session", HttpTestClient.json(Map.of("username", "nia",
                "password", HttpTestClient.PASSWORD))).status()).isEqualTo(202);
        final HttpTestClient.Answer wrong = browser.send("POST", "/api/v1/session/totp", code("000000"));
        assertThat(wrong.status()).as(wrong.body()).isEqualTo(401);
        assertThat(this.failures("nia", "totp")).isEqualTo(1);

        final HttpTestClient.Answer confirm = nia.send("POST", "/api/v1/session/confirm", code("000000"));
        assertThat(confirm.status()).as(confirm.body()).isEqualTo(401);
        assertThat(this.failures("nia", "totp")).isEqualTo(2);

        final HttpTestClient.Answer right = browser.send("POST", "/api/v1/session/totp", code(this.now(secret)));
        assertThat(right.status()).as(right.body()).isEqualTo(200);
    }

    /**
     * Shrinks the server's pool to one connection and closes the idle ones above it at once.
     *
     * @throws SQLException if the data source is no Hikari pool
     */
    private void shrinkPoolToOneConnection() throws SQLException {
        final HikariDataSource pool = this.dataSource.unwrap(HikariDataSource.class);
        pool.setMinimumIdle(1);
        pool.setMaximumPoolSize(1);
        Objects.requireNonNull(pool.getHikariPoolMXBean(), "pool").softEvictConnections();
    }

    /**
     * Counts the failed sign-ins of a person with a method in the security log.
     *
     * @param username the person
     * @param method   the method
     * @return the number of entries
     */
    private long failures(@NotNull final String username, @NotNull final String method) {
        return this.jdbc.sql("SELECT count(*) FROM security_event WHERE kind = 'SIGN_IN_FAILED' "
                + "AND subject_username = ? AND details LIKE ?").param(username).param("%\"" + method + "\"%")
                .query(Long.class).single();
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
}
