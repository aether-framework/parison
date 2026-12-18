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
import de.splatgames.parison.server.identity.account.service.signin.SignInThrottle;
import de.splatgames.parison.server.identity.provider.FakeProvider;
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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;

/**
 * Checks that the unauthenticated back-channel logout costs bounded work: kept keys, one log entry a minute, a wait
 * for an address whose tokens keep failing, and nothing fetched for a turned-off provider. It runs in a server of its
 * own, since it makes this machine's address wait.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:back-channel;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
final class BackChannelLogoutApiTest {

    /**
     * Sends the provider's requests.
     */
    private static final HttpClient CLIENT = HttpClient.newBuilder().connectTimeout(Patience.of(Duration.ofSeconds(10)))
            .build();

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
     * Reads the database directly, to count log entries.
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

    @Test
    @DisplayName("junk logout tokens cost one key fetch, one log entry a minute, and then a wait")
    void junkIsBounded() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        assertThat(admin.send("PATCH", "/api/v1/server/settings", HttpTestClient.json(Map.of("publicUrl",
                "http://localhost:" + this.port))).status()).isEqualTo(200);
        final HttpTestClient.Answer created = admin.send("POST", "/api/v1/server/sign-in/providers",
                HttpTestClient.json(Map.of("type", "OIDC", "key", "keycloak", "issuer", provider.issuer(),
                        "clientId", FakeProvider.CLIENT_ID, "clientSecret", FakeProvider.CLIENT_SECRET)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        this.change(admin, Map.of("enabled", true));
        final String path = "/api/v1/sign-in/providers/keycloak/back-channel-logout";
        final String junk = provider.logoutToken(provider.issuer(), "nobody", null).replaceFirst("\\.[^.]+$",
                ".AAAA");
        final long before = this.failures();
        final int fetches = provider.keyFetches();

        final List<Integer> statuses = new ArrayList<>();
        for (int request = 0; request < SignInThrottle.FREE_REQUESTS + 2; request++) {
            statuses.add(this.logout(path, junk));
        }
        assertThat(statuses.subList(0, SignInThrottle.FREE_REQUESTS)).containsOnly(400);
        assertThat(statuses.getLast()).as("the address waits").isEqualTo(429);
        assertThat(provider.keyFetches() - fetches).as("the keys are kept").isLessThanOrEqualTo(1);
        assertThat(this.failures() - before).as("one entry a minute").isEqualTo(1);

        this.change(admin, Map.of("enabled", false));
        final int off = provider.keyFetches();
        this.logout(path, junk);
        assertThat(provider.keyFetches()).as("a turned-off provider fetches nothing").isEqualTo(off);
    }

    /**
     * Counts the failed sign-ins in the security log.
     *
     * @return the number
     */
    private long failures() {
        return this.jdbc.sql("SELECT COUNT(*) FROM security_event WHERE kind = 'SIGN_IN_FAILED'").query(Long.class)
                .single();
    }

    /**
     * Changes the provider at its current version.
     *
     * @param admin  the administrator
     * @param change the change
     */
    private void change(@NotNull final HttpTestClient admin, @NotNull final Map<String, Object> change) {
        final long version = admin.send("GET", "/api/v1/server/sign-in/providers/keycloak", null).tree()
                .get("version").longValue();
        final Map<String, Object> body = new HashMap<>(change);
        body.put("version", version);
        assertThat(admin.send("PATCH", "/api/v1/server/sign-in/providers/keycloak", HttpTestClient.json(body))
                .status()).isEqualTo(200);
    }

    /**
     * Posts a logout token as the provider would.
     *
     * @param path  the logout address
     * @param token the token
     * @return the answer's status
     */
    private int logout(@NotNull final String path, @NotNull final String token) {
        try {
            return CLIENT.send(HttpRequest.newBuilder(URI.create("http://localhost:" + this.port + path))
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
}
